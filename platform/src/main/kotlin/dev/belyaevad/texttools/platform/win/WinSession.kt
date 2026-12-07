package dev.belyaevad.texttools.platform.win

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.ptr.IntByReference
import dev.belyaevad.texttools.platform.ClipIo
import java.awt.EventQueue
import java.awt.Robot
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.event.KeyEvent
import java.io.IOException

private const val SW_RESTORE = 9
private const val ACTIVATE_WAIT_MILLIS = 2_000L
private const val ACTIVATE_POLL_MILLIS = 20L
private const val PASTE_SETTLE_MILLIS = 150L
private const val PASTE_AFTER_WRITE_MILLIS = 50L
private const val MODIFIER_WAIT_MILLIS = 1_000L
private const val MODIFIER_POLL_MILLIS = 10L
private const val CLIP_LOCK_TRIES = 5
private const val CLIP_LOCK_PAUSE_MILLIS = 20L

// VK_MENU (Alt), VK_SHIFT, VK_LWIN, VK_RWIN. A held Ctrl is fine: Ctrl+C is what we send.
private val heldModifiers = intArrayOf(0x12, 0x10, 0x5B, 0x5C)

/** Remembers the last user window, skipping this process and the shell. */
class ForegroundWatch {
    @Volatile
    var source: HWND? = null
        private set

    /** Polls the foreground window. Same 400 ms interval as the old tracker. */
    fun start() {
        if (!windowsHost()) return
        Thread(
            {
                val user32 = User32.INSTANCE
                while (true) {
                    val hwnd = user32.GetForegroundWindow()
                    if (hwnd != null && !isOwnProcess(hwnd) && !isShellWindow(hwnd)) {
                        source = hwnd
                    }
                    Thread.sleep(400)
                }
            },
            "texttools-foreground",
        ).apply { isDaemon = true }.start()
    }

    /** The window that should receive Ctrl+C: the live one, or the last remembered. */
    fun sourceNow(): HWND? {
        if (!windowsHost()) return null
        val live = User32.INSTANCE.GetForegroundWindow()
        return if (live != null && !isOwnProcess(live) && !isShellWindow(live)) live else source
    }

    /** Caret of the source window, read before the clipboard capture changes focus. */
    fun caretNow(): ScreenPoint? = sourceNow()?.let(::caretScreenPoint)
}

/** Clipboard bound to the remembered source window. The window handle stays inside this module. */
fun windowsClipboard(watch: ForegroundWatch): ClipIo = AwtClip(focus = { watch.sourceNow() })

/** Clipboard and synthetic Ctrl+C / Ctrl+V for the focused window. */
internal class AwtClip(
    private val focus: () -> HWND?,
    private val onWindows: Boolean = windowsHost(),
) : ClipIo {
    private val clipboard by lazy { Toolkit.getDefaultToolkit().systemClipboard }
    private val robot: Robot by lazy { Robot() }

    @Volatile
    private var target: HWND? = null

    override fun readText(): String? =
        whenUnlocked {
            try {
                clipboard.getData(DataFlavor.stringFlavor) as? String ?: ""
            } catch (_: UnsupportedFlavorException) {
                "" // no text on the clipboard is not a lock
            } catch (_: IOException) {
                "" // advertised text that cannot be fetched is not a lock either
            }
        }

    override fun writeText(text: String): Boolean =
        whenUnlocked {
            clipboard.setContents(StringSelection(text), null)
            true
        } ?: false

    /** AWT throws IllegalStateException while another process holds the clipboard. */
    private fun <T : Any> whenUnlocked(block: () -> T): T? {
        // No retry pause if a caller ever reads the clipboard from the UI thread; capture and paste run on IO.
        val tries = if (EventQueue.isDispatchThread()) 1 else CLIP_LOCK_TRIES
        var result: T? = null
        var attempt = 0
        var done = false
        while (!done && attempt < tries) {
            try {
                result = block()
                done = true
            } catch (_: IllegalStateException) {
                if (attempt < tries - 1) Thread.sleep(CLIP_LOCK_PAUSE_MILLIS)
                attempt++
            } catch (_: IOException) {
                done = true
            }
        }
        return result
    }

    override fun sendCopy() {
        if (!onWindows) return
        waitForModifiersUp()
        target = focus()
        sendCtrlChord(robot, KeyEvent.VK_C)
    }

    override fun sendPaste() {
        if (!onWindows) return
        Thread.sleep(PASTE_AFTER_WRITE_MILLIS) // let clipboard watchers release the update before Ctrl+V
        sendCtrlChord(robot, KeyEvent.VK_V)
    }

    override fun forgetSource() {
        target = null
    }

    override fun hasCapturedSource(): Boolean = target != null

    override fun activateSource(): Boolean {
        val hwnd = if (onWindows) target ?: focus() else null
        return hwnd != null && activateWindow(hwnd)
    }

    override fun canAcceptText(): Boolean {
        val hwnd = if (onWindows) target ?: focus() else null
        return hwnd != null && (caretScreenPoint(hwnd) != null || focusedInputAcceptsText(hwnd))
    }

    override fun hasImageOrFiles(): Boolean = onWindows && clipboardHasImageOrFiles()

    override fun elevatedForeign(): Boolean {
        val hwnd = if (onWindows) target ?: focus() else null
        return hwnd != null && isElevatedForeignWindow(hwnd)
    }
}

private fun activateWindow(hwnd: HWND): Boolean {
    val user32 = User32.INSTANCE
    if (shouldRestoreWindow(isIconic(hwnd))) user32.ShowWindow(hwnd, SW_RESTORE)
    if (!user32.SetForegroundWindow(hwnd)) return false
    val deadline = System.currentTimeMillis() + ACTIVATE_WAIT_MILLIS
    var active = false
    while (!active && System.currentTimeMillis() < deadline) {
        active = sameWindow(user32.GetForegroundWindow(), hwnd)
        if (!active) Thread.sleep(ACTIVATE_POLL_MILLIS)
    }
    if (active) Thread.sleep(PASTE_SETTLE_MILLIS)
    return active
}

private fun isElevatedForeignWindow(hwnd: HWND): Boolean {
    val pid = IntByReference()
    User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
    val own = Kernel32.INSTANCE.GetCurrentProcessId()
    return pid.value != 0 &&
        pid.value != own &&
        blocksPaste(sameProcess = false, elevated = elevationOf(pid.value))
}

private fun waitForModifiersUp() {
    val deadline = System.currentTimeMillis() + MODIFIER_WAIT_MILLIS
    while (System.currentTimeMillis() < deadline &&
        heldModifiers.any { User32.INSTANCE.GetAsyncKeyState(it).toInt() < 0 }
    ) {
        Thread.sleep(MODIFIER_POLL_MILLIS)
    }
}

private fun sendCtrlChord(
    robot: Robot,
    key: Int,
) {
    robot.keyPress(KeyEvent.VK_CONTROL)
    robot.keyPress(key)
    robot.keyRelease(key)
    robot.keyRelease(KeyEvent.VK_CONTROL)
}

private fun isOwnProcess(hwnd: HWND): Boolean {
    val pid = IntByReference()
    User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
    return pid.value != 0 && pid.value == Kernel32.INSTANCE.GetCurrentProcessId()
}

private fun isShellWindow(hwnd: HWND): Boolean = isShellClass(windowClassName(hwnd))
