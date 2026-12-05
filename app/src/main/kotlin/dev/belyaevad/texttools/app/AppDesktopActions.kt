package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.run.LAST_FILE
import dev.belyaevad.texttools.app.ui.run.LOG_FILE
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.platform.ClipboardProtocol
import dev.belyaevad.texttools.platform.PasteAttempt
import dev.belyaevad.texttools.platform.win.currentInstalledExe
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_copied
import texttools.app.generated.resources.app_copy_failed
import texttools.app.generated.resources.app_folder_failed
import texttools.app.generated.resources.app_no_log
import texttools.app.generated.resources.app_no_source
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val RESTART_ENV = "TEXTTOOLS_RESTART"
private val NO_SOURCE = uiText(Res.string.app_no_source)

internal fun copyText(
    text: String,
    flash: (UiText) -> Unit,
) {
    try {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        flash(uiText(Res.string.app_copied))
    } catch (_: IllegalStateException) {
        flash(uiText(Res.string.app_copy_failed))
    } catch (_: UnsupportedOperationException) {
        flash(uiText(Res.string.app_copy_failed))
    } catch (_: IOException) {
        flash(uiText(Res.string.app_copy_failed))
    }
}

internal suspend fun pasteText(
    clipboard: ClipboardProtocol,
    text: String,
    flash: (UiText) -> Unit,
) {
    // Activation polling and the settle pauses stay off the UI thread; flash runs back on the caller's thread.
    when (withContext(Dispatchers.IO) { clipboard.paste(text) }) {
        is PasteAttempt.Sent -> Unit
        PasteAttempt.ShowInWindow -> flash(NO_SOURCE)
    }
}

internal fun openLog(): UiText? {
    val log = dataDirectory().resolve(LOG_FILE)
    if (!Files.isRegularFile(log)) return uiText(Res.string.app_no_log)
    return try {
        Desktop.getDesktop().open(log.toFile())
        null
    } catch (_: IOException) {
        uiText(Res.string.app_no_log)
    }
}

internal fun openDataFolder(): UiText? =
    try {
        val dir = dataDirectory()
        Files.createDirectories(dir)
        Desktop.getDesktop().open(dir.toFile())
        null
    } catch (_: IOException) {
        uiText(Res.string.app_folder_failed)
    }

internal fun relaunch(): Boolean =
    try {
        val builder =
            currentInstalledExe()?.let { ProcessBuilder(it.toString()) } ?: run {
                val javaBin = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString()
                val classpath = System.getProperty("java.class.path")
                ProcessBuilder(javaBin, "-cp", classpath, "dev.belyaevad.texttools.app.MainKt")
            }
        builder.directory(Path.of(System.getProperty("user.dir")).toFile())
        builder.environment()[RESTART_ENV] = "1"
        builder.start()
        true
    } catch (_: IOException) {
        false
    }

internal fun readLast(): String? {
    val file = dataDirectory().resolve(LAST_FILE)
    if (!Files.isRegularFile(file)) return null
    return try {
        Files.readString(file)
    } catch (_: IOException) {
        null
    }
}

internal fun readLog(): String {
    val file = dataDirectory().resolve(LOG_FILE)
    if (!Files.isRegularFile(file)) return ""
    return try {
        Files.readString(file)
    } catch (_: IOException) {
        ""
    }
}
