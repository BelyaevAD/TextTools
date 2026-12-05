package dev.belyaevad.texttools.platform

/** What the OS clipboard and key injection can do. Tests use a fake. */
interface ClipIo {
    /** Current text, "" when it holds no text, or null when the clipboard is locked. */
    fun readText(): String?

    /** Writes text. False when the clipboard is locked. */
    fun writeText(text: String): Boolean

    /** Sends the copy chord into the previous window. */
    fun sendCopy()

    /** Sends the paste chord. */
    fun sendPaste()

    /** True when the remembered source window became active. */
    fun activateSource(): Boolean

    /** True when the clipboard holds an image or a file list and no usable text is required to notice it. */
    fun hasImageOrFiles(): Boolean = false

    /**
     * True when the source field can take the result.
     * A Win32 caret counts. So does a focused editable control that does not publish one.
     * Tests paste unless they override this.
     */
    fun canAcceptText(): Boolean = true

    /**
     * True when the source window belongs to another process and is elevated,
     * or its token cannot be read. Paste must not be sent.
     */
    fun elevatedForeign(): Boolean = false

    /** Drops the window remembered by [sendCopy], so the next paste targets the live window. */
    fun forgetSource() = Unit

    /** True while the window remembered by [sendCopy] is still held. Fakes without a capture count as holding one. */
    fun hasCapturedSource(): Boolean = true
}

/** Shown once per [ClipboardProtocol] when a capture finds an image or files and no text. */
const val NON_TEXT_CLIPBOARD_WARNING =
    "The clipboard has no text (an image or files). TextTools keeps text only."

/** Result of trying to put text back into the source window. */
sealed class PasteAttempt {
    /** The paste chord was sent. The pasted text stays on the clipboard. */
    data object Sent : PasteAttempt()

    /** The source window could not take the text, so the UI must show it. */
    data object ShowInWindow : PasteAttempt()
}

/**
 * The AHK clipboard order: remember, clear, copy, wait, read, restore.
 * A locked clipboard does not start an action.
 * The wait sleeps. An image or a file list is left in place and warned about once.
 */
class ClipboardProtocol internal constructor(
    private val io: ClipIo,
    private val wait: WaitClock,
) {
    constructor(io: ClipIo) : this(io, SystemWaitClock)

    private var warnedNonText = false
    private var pendingNonText: String? = null
    private var pendingBusy = false

    /**
     * Reads the selection.
     * [waitSeconds] is the caller's `clipWaitSeconds` value, already clamped to 0.2–5.
     * Returns an empty string when the copy did not arrive.
     */
    fun captureSeconds(waitSeconds: Double): String = capture(secondsToMillis(waitSeconds))

    /**
     * Reads the selection. [waitMillis] is the caller's wait, in milliseconds.
     * Serialised with [paste]: a capture between a paste's write and its Ctrl+V would clear the text or its target.
     * Both are called from Dispatchers.IO only, never from the UI thread.
     */
    @Synchronized
    fun capture(waitMillis: Long): String {
        io.forgetSource()
        val nonText = io.hasImageOrFiles()
        val saved = io.readText()
        return when {
            saved == null -> {
                pendingBusy = true
                ""
            }

            saved.isEmpty() && nonText -> {
                warnNonTextOnce()
                ""
            }

            !io.writeText("") -> {
                io.writeText(saved)
                pendingBusy = true
                ""
            }

            else -> {
                io.sendCopy()
                val text = waitForCopy(waitMillis)
                // shortcut: only plain text is restored, upgrade when users report lost formatting
                io.writeText(saved)
                if (text.isEmpty()) io.forgetSource()
                text
            }
        }
    }

    /** True once after a capture was refused because another program held the clipboard. */
    fun takeBusyNotice(): Boolean {
        val busy = pendingBusy
        pendingBusy = false
        return busy
    }

    /**
     * The one-shot notice for an image or a file list, or null when this session already delivered it.
     * The text is fixed. Clipboard contents are not included.
     */
    fun takeNonTextWarning(): String? {
        val notice = pendingNonText
        pendingNonText = null
        return notice
    }

    /**
     * Puts the result into the source window, or asks the UI to show it.
     * A locked clipboard is left untouched. An elevated foreign window is not pasted into.
     * Only the run's own paste passes [captured]: it targets the window of the capture.
     * Any other paste targets the live window. The captured window is forgotten either way.
     * The clipboard is written only after the window is known to take the text.
     */
    @Synchronized
    fun paste(
        text: String,
        captured: Boolean = false,
    ): PasteAttempt {
        if (captured && !io.hasCapturedSource()) return PasteAttempt.ShowInWindow
        if (!captured) io.forgetSource()
        return try {
            tryPaste(text)
        } finally {
            io.forgetSource()
        }
    }

    private fun tryPaste(text: String): PasteAttempt {
        val saved = io.readText()
        val ready = saved != null && !io.elevatedForeign() && io.activateSource() && io.canAcceptText()
        return if (!ready) {
            PasteAttempt.ShowInWindow
        } else if (!io.writeText(text)) {
            io.writeText(saved) // AWT keeps answering reads from the text it failed to write
            PasteAttempt.ShowInWindow
        } else {
            io.sendPaste()
            PasteAttempt.Sent
        }
    }

    private fun warnNonTextOnce() {
        if (warnedNonText) return
        warnedNonText = true
        pendingNonText = NON_TEXT_CLIPBOARD_WARNING
    }

    private fun waitForCopy(waitMillis: Long): String {
        val limit = waitMillis.coerceAtLeast(0)
        val deadline = wait.nowMillis() + limit
        var result = ""
        var done = false
        while (!done) {
            val current = io.readText()
            val now = wait.nowMillis()
            val slice = minOf(CLIP_POLL_MILLIS, deadline - now)
            when {
                !current.isNullOrEmpty() -> {
                    result = current
                    done = true
                }

                now >= deadline || slice <= 0L -> {
                    done = true
                }

                else -> {
                    wait.sleepMillis(slice)
                }
            }
        }
        return result
    }
}

/** Clock for the copy wait. Production sleeps. Tests advance time only inside [sleepMillis]. */
internal interface WaitClock {
    fun nowMillis(): Long

    fun sleepMillis(millis: Long)
}

private const val CLIP_POLL_MILLIS = 20L

private object SystemWaitClock : WaitClock {
    override fun nowMillis(): Long = System.currentTimeMillis()

    override fun sleepMillis(millis: Long) {
        Thread.sleep(millis)
    }
}

private fun secondsToMillis(waitSeconds: Double): Long {
    val millis = waitSeconds * 1000.0
    return when {
        waitSeconds <= 0.0 -> 0L
        millis >= Long.MAX_VALUE -> Long.MAX_VALUE
        else -> millis.toLong()
    }
}
