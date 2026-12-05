package dev.belyaevad.texttools.platform.win

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinDef.POINT
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.platform.win32.WinUser
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

/**
 * Process, title, window class and screen rectangle captured before focus moves.
 * Empty strings and a null rectangle mean the source window was not available.
 */
data class SourceSnapshot(
    val proc: String,
    val title: String,
    val windowClass: String,
    val bounds: WindowBounds?,
)

/** The tracker has a user window that can receive Ctrl+C. */
fun hasUserSource(watch: ForegroundWatch): Boolean = watch.sourceNow() != null

/** The foreground user window, read before the clipboard capture and before this process opens a window. */
fun sourceSnapshot(watch: ForegroundWatch): SourceSnapshot {
    val hwnd = if (windowsHost()) watch.sourceNow() else null
    return if (hwnd == null) {
        SourceSnapshot("", "", "", null)
    } else {
        SourceSnapshot(processImageName(hwnd), windowTitle(hwnd), windowClassName(hwnd), windowBounds(hwnd))
    }
}

/** The box the action menu and the result window must sit beside. Read before focus moves. */
fun selectionAnchor(
    watch: ForegroundWatch,
    caret: ScreenPoint?,
    cursor: ScreenPoint,
    window: WindowBounds?,
): WindowBounds {
    val hwnd = watch.sourceNow()
    val field = if (hwnd == null) null else focusedInputBounds(hwnd) ?: controlBounds(hwnd)
    return anchorBox(field, caret, cursor, window)
}

@Suppress("TooGenericExceptionCaught") // JNA User32 GUI thread lookup boundary; native failures must not crash the tray.
internal fun controlBounds(hwnd: HWND): WindowBounds? {
    if (!windowsHost()) return null
    return try {
        readControlBounds(hwnd)
    } catch (_: Throwable) {
        null
    }
}

private fun readControlBounds(hwnd: HWND): WindowBounds? {
    val threadId = User32.INSTANCE.GetWindowThreadProcessId(hwnd, null)
    val info = WinUser.GUITHREADINFO().apply { cbSize = size() }
    val control =
        if (threadId != 0 && User32.INSTANCE.GetGUIThreadInfo(threadId, info)) {
            info.hwndCaret ?: info.hwndFocus
        } else {
            null
        }
    val rect = RECT()
    val valid = control != null && User32.INSTANCE.GetWindowRect(control, rect) && rect.right > rect.left && rect.bottom > rect.top
    return if (valid) userSpace(WindowBounds(rect.left, rect.top, rect.right, rect.bottom)) else null
}

/**
 * Caret of [hwnd], in AWT user space like [java.awt.MouseInfo], read before the clipboard capture moves focus.
 * An empty caret rectangle means the control did not publish one.
 */
@Suppress("TooGenericExceptionCaught") // JNA User32/CaretUser32 interop boundary; native failures must not crash the tray.
fun caretScreenPoint(hwnd: HWND): ScreenPoint? {
    if (!windowsHost()) return null
    return try {
        readCaretScreenPoint(hwnd)
    } catch (_: Throwable) {
        null
    }
}

private fun readCaretScreenPoint(hwnd: HWND): ScreenPoint? {
    val threadId = User32.INSTANCE.GetWindowThreadProcessId(hwnd, null)
    val info = WinUser.GUITHREADINFO().apply { cbSize = size() }
    val caret =
        if (threadId != 0 && User32.INSTANCE.GetGUIThreadInfo(threadId, info)) {
            info.hwndCaret?.takeIf { it.pointer != null && Pointer.nativeValue(it.pointer) != 0L }
        } else {
            null
        }
    val rect = info.rcCaret
    val point =
        POINT().apply {
            x = rect.left
            y = rect.top
        }
    val ok = caret != null && rect.right > rect.left && rect.bottom > rect.top && CaretUser32.INSTANCE.ClientToScreen(caret, point)
    return if (ok) userSpace(ScreenPoint(point.x, point.y)) else null
}

private fun windowBounds(hwnd: HWND): WindowBounds? {
    val rect = RECT()
    val valid = User32.INSTANCE.GetWindowRect(hwnd, rect) && rect.right > rect.left && rect.bottom > rect.top
    return if (valid) userSpace(WindowBounds(rect.left, rect.top, rect.right, rect.bottom)) else null
}

internal fun windowClassName(hwnd: HWND): String {
    val buffer = CharArray(256)
    User32.INSTANCE.GetClassName(hwnd, buffer, buffer.size)
    return String(buffer).trimEnd('\u0000')
}

private fun windowTitle(hwnd: HWND): String {
    val buffer = CharArray(512)
    User32.INSTANCE.GetWindowText(hwnd, buffer, buffer.size)
    return String(buffer).trimEnd('\u0000')
}

private fun processImageName(hwnd: HWND): String {
    val pid = IntByReference()
    User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
    val process =
        if (pid.value != 0) {
            Kernel32.INSTANCE.OpenProcess(WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, pid.value)
        } else {
            null
        }
    if (process == null) return ""
    return try {
        val buffer = CharArray(1024)
        val size = IntByReference(buffer.size)
        if (Kernel32.INSTANCE.QueryFullProcessImageName(process, 0, buffer, size)) {
            exeFileName(String(buffer, 0, size.value.coerceAtMost(buffer.size)))
        } else {
            ""
        }
    } finally {
        Kernel32.INSTANCE.CloseHandle(process)
    }
}

private interface CaretUser32 : StdCallLibrary {
    @Suppress("ktlint:standard:function-naming", "FunctionNaming")
    fun ClientToScreen(
        hwnd: HWND,
        point: POINT,
    ): Boolean

    companion object {
        val INSTANCE: CaretUser32 = Native.load("user32", CaretUser32::class.java)
    }
}
