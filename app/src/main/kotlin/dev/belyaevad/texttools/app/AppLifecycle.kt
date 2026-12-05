package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.run.appendLogLine
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.platform.win.claimFirstInstance
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_hotkey_fail
import texttools.app.generated.resources.app_need_key
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

private const val RESTART_ENV = "TEXTTOOLS_RESTART"

private val NEED_KEY = uiText(Res.string.app_need_key)
private val HOTKEY_FAIL = uiText(Res.string.app_hotkey_fail)

internal fun ownTheInstance() {
    if (System.getenv(RESTART_ENV) == "1") {
        if (!waitToOwnInstance()) exitProcess(0)
    } else {
        if (!claimFirstInstance()) exitProcess(0)
    }
}

private fun waitToOwnInstance(): Boolean {
    val deadline = System.currentTimeMillis() + 15_000
    while (true) {
        if (claimFirstInstance()) return true
        if (System.currentTimeMillis() >= deadline) return false
        Thread.sleep(200)
    }
}

internal fun noteStartup(
    hotkey: String,
    repeat: String,
    registered: Boolean,
    failed: Boolean,
) {
    val line =
        if (failed) {
            "hotkey refused: $hotkey / $repeat (factory registered=$registered)"
        } else {
            "hotkey active: $hotkey / $repeat"
        }
    logLine(line)
}

internal fun logLine(line: String) {
    appendLogLine(dataDirectory(), System.currentTimeMillis(), line)
}

internal fun startupNote(
    graph: AppGraph,
    hotkeysOk: Boolean,
): UiText? =
    secretNote(graph.secrets) ?: when {
        !hotkeysOk -> HOTKEY_FAIL
        !hasApiKey(graph.secrets) -> NEED_KEY
        else -> null
    }

@Suppress("TooGenericExceptionCaught") // Shutdown hook and Compose dispose boundary: cleanup must not abort process exit.
internal fun closeGraph(
    graph: AppGraph,
    closed: AtomicBoolean,
) {
    if (!closed.compareAndSet(false, true)) return
    try {
        graph.close()
    } catch (error: Exception) {
        reportFailure(error)
    } finally {
        flushSentry()
    }
}
