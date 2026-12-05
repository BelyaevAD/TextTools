package dev.belyaevad.texttools.platform.win

import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinUser.MSG
import java.awt.event.KeyEvent
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

private const val MOD_ALT = 0x0001
private const val MOD_CONTROL = 0x0002
private const val MOD_SHIFT = 0x0004
private const val MOD_WIN = 0x0008
private const val MOD_NOREPEAT = 0x4000
private const val VK_SPACE = 0x20
private const val WM_HOTKEY = 0x0312
private const val WM_QUIT = 0x0012
private const val WM_SWAP = 0x8000

internal const val MENU_HOTKEY_ID = 1
internal const val REPEAT_HOTKEY_ID = 2
private const val FACTORY_MENU_HOTKEY = "^!Space"
private const val FACTORY_REPEAT_HOTKEY = "^+Space"

/** Which global chord fired. */
enum class GlobalChord {
    Menu,
    Repeat,
}

/** One RegisterHotKey chord. Built from an AutoHotkey hotkey string such as `^!Space`. */
internal data class Chord(
    val modifiers: Int,
    val virtualKey: Int,
)

/**
 * Parses `^` Ctrl, `!` Alt, `+` Shift, `#` Win, then a key name.
 * Returns null when the key is missing or unknown. Does not register anything.
 */
internal fun parseChord(spec: String): Chord? {
    if (spec.isEmpty()) return null
    var modifiers = 0
    var index = 0
    while (index < spec.length) {
        val bit =
            when (spec[index]) {
                '^' -> MOD_CONTROL
                '!' -> MOD_ALT
                '+' -> MOD_SHIFT
                '#' -> MOD_WIN
                else -> null
            } ?: break
        modifiers = modifiers or bit
        index++
    }
    return virtualKey(spec.substring(index))?.let { Chord(modifiers, it) }
}

/** True when [spec] parses as a Windows RegisterHotKey chord, such as `^!Space`. */
fun isValidHotkey(spec: String): Boolean = parseChord(spec) != null

internal interface HotkeyPort {
    fun register(
        id: Int,
        chord: Chord,
    ): Boolean

    fun unregister(id: Int)
}

/**
 * Swaps the menu and repeat chords.
 * The previous ids are released first. If both new chords are refused, the previous pair is put back
 * when it existed and the OS accepts it again.
 */
internal class HotkeyRegistration(
    private val port: HotkeyPort,
) {
    private var menu: Chord? = null
    private var repeat: Chord? = null

    fun menuReady(): Boolean = menu != null

    fun replace(
        nextMenu: Chord,
        nextRepeat: Chord?,
    ): Boolean {
        val previousMenu = menu
        val previousRepeat = repeat
        if (menu != null) port.unregister(MENU_HOTKEY_ID)
        if (repeat != null) port.unregister(REPEAT_HOTKEY_ID)
        val menuOk = port.register(MENU_HOTKEY_ID, nextMenu)
        val repeatOk = nextRepeat != null && port.register(REPEAT_HOTKEY_ID, nextRepeat)
        return if (!menuOk && !repeatOk) {
            menu = restore(MENU_HOTKEY_ID, previousMenu)
            repeat = restore(REPEAT_HOTKEY_ID, previousRepeat)
            false
        } else {
            menu = if (menuOk) nextMenu else null
            repeat = if (repeatOk) nextRepeat else null
            menuOk && (repeatOk || nextRepeat == null)
        }
    }

    fun clear() {
        if (menu != null) port.unregister(MENU_HOTKEY_ID)
        if (repeat != null) port.unregister(REPEAT_HOTKEY_ID)
        menu = null
        repeat = null
    }

    private fun restore(
        id: Int,
        chord: Chord?,
    ): Chord? = if (chord != null && port.register(id, chord)) chord else null
}

/**
 * Registers the two TextTools chords on a Windows message loop.
 * [start] registers the saved pair. The factory pair is only the fallback when that pair is refused.
 * [swap] replaces the live pair. Returns false when the strings are invalid, the loop is down,
 * or Windows did not accept both chords.
 */
class WinHotkeys internal constructor(
    private val onChord: (GlobalChord) -> Unit,
    private val port: HotkeyPort,
) {
    constructor(onChord: (GlobalChord) -> Unit) : this(onChord, User32HotkeyPort())

    @Volatile
    private var threadId: Int = 0

    @Volatile
    private var initialMenu: String = FACTORY_MENU_HOTKEY

    @Volatile
    private var initialRepeat: String = FACTORY_REPEAT_HOTKEY

    private val running = AtomicBoolean(false)
    private val both = AtomicBoolean(false)
    private val jobs = LinkedBlockingQueue<SwapJob>()
    private val registration = HotkeyRegistration(port)
    private var thread: Thread? = null

    /**
     * Starts the loop and registers [menu] and [repeat].
     * The factory pair is used only when [menu] cannot be parsed, or when Windows refuses the saved pair.
     * True when the menu chord is registered. The chords are registered on this thread, which is where Windows delivers them.
     */
    fun start(
        menu: String = FACTORY_MENU_HOTKEY,
        repeat: String = FACTORY_REPEAT_HOTKEY,
    ): Boolean {
        var started = false
        if (windowsHost()) {
            if (thread == null) {
                initialMenu = menu
                initialRepeat = repeat
                val ready = CountDownLatch(1)
                val worker = Thread({ threadMain(ready) }, "texttools-hotkeys")
                worker.isDaemon = true
                thread = worker
                worker.start()
                started = ready.await(5, TimeUnit.SECONDS) && both.get()
            } else {
                started = both.get()
            }
        }
        return started
    }

    /**
     * Drops the registered pair and installs [menu] and [repeat].
     * A string Windows would not understand leaves the current pair untouched.
     * When both registrations are refused, the previous pair stays if it can be registered again.
     */
    fun swap(
        menu: String,
        repeat: String,
    ): Boolean {
        val menuChord = parseChord(menu)
        val repeatChord = if (repeat.isBlank()) null else parseChord(repeat)
        val repeatValid = repeat.isBlank() || repeatChord != null
        if (menuChord == null || !repeatValid || !running.get()) return false
        val job = SwapJob(menuChord, repeatChord, CompletableFuture())
        jobs.offer(job)
        val posted = User32.INSTANCE.PostThreadMessage(threadId, WM_SWAP, null, null)
        return if (posted == 0) {
            jobs.remove(job)
            false
        } else {
            awaitSwap(job)
        }
    }

    private fun awaitSwap(job: SwapJob): Boolean =
        try {
            job.answer.get(2, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: ExecutionException) {
            false
        } catch (_: TimeoutException) {
            false
        } catch (_: CancellationException) {
            false
        }

    /** Asks the loop to exit and drop the chords. */
    fun stop() {
        val worker = thread ?: return
        val id = threadId
        if (id != 0) {
            User32.INSTANCE.PostThreadMessage(id, WM_QUIT, null, null)
        }
        worker.join(1_000)
    }

    private fun threadMain(ready: CountDownLatch) {
        try {
            threadId = Kernel32.INSTANCE.GetCurrentThreadId()
            // A chord registered before GetMessage is stored and then never delivered.
            User32.INSTANCE.PeekMessage(MSG(), null, 0, 0, 0)
            running.set(true)
            val menuChord = parseChord(initialMenu) ?: parseChord(FACTORY_MENU_HOTKEY)
            val repeatChord = if (initialRepeat.isBlank()) null else parseChord(initialRepeat) ?: parseChord(FACTORY_REPEAT_HOTKEY)
            if (menuChord != null) {
                jobs.offer(SwapJob(menuChord, repeatChord, CompletableFuture(), initial = true))
                val posted = User32.INSTANCE.PostThreadMessage(threadId, WM_SWAP, null, null)
                if (posted == 0) {
                    jobs.poll()
                    both.set(false)
                    ready.countDown()
                }
            } else {
                both.set(false)
                ready.countDown()
            }
            pumpMessages(ready)
        } finally {
            running.set(false)
            registration.clear()
            ready.countDown()
        }
    }

    private fun pumpMessages(ready: CountDownLatch) {
        val user32 = User32.INSTANCE
        val msg = MSG()
        while (true) {
            val code = user32.GetMessage(msg, null, 0, 0)
            if (code == 0 || code == -1) break
            handleMessage(msg, ready)
            user32.TranslateMessage(msg)
            user32.DispatchMessage(msg)
        }
    }

    private fun handleMessage(
        msg: MSG,
        ready: CountDownLatch,
    ) {
        when (msg.message) {
            WM_HOTKEY -> {
                when (msg.wParam.toInt()) {
                    MENU_HOTKEY_ID -> onChord(GlobalChord.Menu)
                    REPEAT_HOTKEY_ID -> onChord(GlobalChord.Repeat)
                }
            }

            WM_SWAP -> {
                val job = jobs.poll()
                if (job != null) {
                    job.answer.complete(applySwap(job))
                    if (job.initial) ready.countDown()
                }
            }
        }
    }

    private fun applySwap(job: SwapJob): Boolean {
        var accepted = registration.replace(job.menu, job.repeat)
        if (job.initial && !registration.menuReady()) {
            val factoryMenu = parseChord(FACTORY_MENU_HOTKEY)
            val factoryRepeat = parseChord(FACTORY_REPEAT_HOTKEY).takeIf { job.repeat != null }
            if (factoryMenu != null) {
                accepted = registration.replace(factoryMenu, factoryRepeat)
            }
        }
        if (job.initial) both.set(registration.menuReady())
        return accepted
    }
}

private data class SwapJob(
    val menu: Chord,
    val repeat: Chord?,
    val answer: CompletableFuture<Boolean>,
    val initial: Boolean = false,
)

private class User32HotkeyPort : HotkeyPort {
    override fun register(
        id: Int,
        chord: Chord,
    ): Boolean = User32.INSTANCE.RegisterHotKey(null, id, chord.modifiers or MOD_NOREPEAT, chord.virtualKey)

    override fun unregister(id: Int) {
        User32.INSTANCE.UnregisterHotKey(null, id)
    }
}

private val NAMED_VIRTUAL_KEYS =
    mapOf(
        "space" to VK_SPACE,
        "enter" to KeyEvent.VK_ENTER,
        "tab" to KeyEvent.VK_TAB,
        "esc" to KeyEvent.VK_ESCAPE,
        "escape" to KeyEvent.VK_ESCAPE,
    )

private fun virtualKey(name: String): Int? {
    val lower = name.lowercase()
    return NAMED_VIRTUAL_KEYS[lower] ?: when {
        name.length == 1 && (name[0] in 'a'..'z' || name[0] in 'A'..'Z') -> KeyEvent.VK_A + (name[0].uppercaseChar() - 'A')
        name.length == 1 && name[0] in '0'..'9' -> KeyEvent.VK_0 + (name[0] - '0')
        name.length in 2..3 && (name[0] == 'f' || name[0] == 'F') -> functionKey(name.drop(1))
        else -> null
    }
}

private fun functionKey(number: String): Int? {
    val value = number.toIntOrNull()
    return if (value != null && value in 1..12) KeyEvent.VK_F1 + (value - 1) else null
}
