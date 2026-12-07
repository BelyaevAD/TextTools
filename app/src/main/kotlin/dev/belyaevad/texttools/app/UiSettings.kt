package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.settings.SettingsDraft
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.data.LegacyImport
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.retarget
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.SecretStoreException
import dev.belyaevad.texttools.platform.win.UserSecrets
import dev.belyaevad.texttools.platform.win.WindowsRunKey
import dev.belyaevad.texttools.platform.win.autostartEnabled
import dev.belyaevad.texttools.platform.win.currentInstalledExe
import dev.belyaevad.texttools.platform.win.installedAutostart
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_hotkey_fail
import texttools.app.generated.resources.app_save_failed
import texttools.app.generated.resources.app_settings_saved
import java.io.File
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException

private val HOTKEY_FAIL = uiText(Res.string.app_hotkey_fail)
private val SAVE_FAILED = uiText(Res.string.app_save_failed)

internal fun importScriptSettings(
    graph: AppGraph,
    dataDir: Path = dataDirectory(),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
) {
    val marker = dataDir.resolve("legacy-imported")
    if (Files.exists(marker) || secretUnreadable(graph.secrets, SecretSlot.ApiKey)) return
    if (hasApiKey(graph.secrets)) {
        try {
            Files.createDirectories(dataDir)
            Files.write(marker, byteArrayOf())
        } catch (_: IOException) {
            // A read-only data folder must not stop startup.
        }
        return
    }
    val local = localAppData?.takeIf { it.isNotBlank() }
    val root = local?.let { Path.of(it, "Scripts", "TextTools").toFile() }
    if (root != null && root.resolve("TextTools.ini").isFile) {
        runLegacyImport(graph, root, dataDir, marker)
    }
}

private fun runLegacyImport(
    graph: AppGraph,
    root: File,
    dataDir: Path,
    marker: Path,
) {
    try {
        val result = LegacyImport(graph.store).importFolder(root, dataDir.toFile())
        if (result.apiKey.isNotBlank()) graph.secrets.put(SecretSlot.ApiKey, result.apiKey)
        if (result.proxyUrl.isNotBlank()) graph.secrets.put(SecretSlot.ProxyUrl, result.proxyUrl)
        val factory = Factory.defaultSettings
        writeUiSettings(
            factory.copy(
                baseUrl = result.baseUrl.ifBlank { factory.baseUrl },
                defaultModel = result.model.ifBlank { factory.defaultModel },
                proxy = result.proxyUrl,
                proxyOn = result.proxyOn,
                hotkey = result.hotkey.ifBlank { factory.hotkey },
                hotkeyRepeat = result.hotkeyRepeat.ifBlank { factory.hotkeyRepeat },
                markdown = result.markdown,
                uiLang = result.uiLang.ifBlank { factory.uiLang },
                appProfiling = result.profiling,
                clipWaitSeconds = result.clipWaitSeconds,
            ),
            persistAutostart = false,
            dataDir = dataDir,
        )
        Files.createDirectories(dataDir)
        Files.write(marker, byteArrayOf())
    } catch (_: IOException) {
        // The next start tries again. A failed import must not stop the tray.
    } catch (_: UncheckedIOException) {
        // The next start tries again. A failed import must not stop the tray.
    } catch (_: SecretStoreException) {
        // The next start tries again. A failed import must not stop the tray.
    } catch (_: SQLException) {
        // The next start tries again. A failed import must not stop the tray.
    } catch (_: IllegalStateException) {
        // The next start tries again. A failed import must not stop the tray.
    } catch (_: IllegalArgumentException) {
        // The next start tries again. A failed import must not stop the tray.
    }
}

internal fun loadSettings(
    secrets: UserSecrets,
    dataDir: Path = dataDirectory(),
): Settings {
    val loaded = readUi(secrets, dataDir)
    val exe = currentInstalledExe()
    val next =
        if (exe == null) {
            loaded.settings
        } else {
            val matches = WindowsRunKey().read() == installedAutostart(exe).command
            val enabled = autostartEnabled(loaded.autostartStored, matches)
            WindowsRunKey().apply(enabled, exe)
            loaded.settings.copy(autostart = enabled)
        }
    if (loaded.rewrite || next != loaded.settings) {
        try {
            writeUiSettings(next, persistAutostart = loaded.autostartStored != null || exe != null, dataDir = dataDir)
        } catch (_: IOException) {
            // A read-only or unreadable settings file must not stop startup.
        } catch (_: IllegalArgumentException) {
            // A malformed settings file must not stop startup.
        }
    }
    return next
}

internal fun saveSettings(
    graph: AppGraph,
    draft: SettingsDraft,
    sentryFile: SentryFile,
    publish: (Settings) -> Unit,
): Boolean =
    try {
        putUnlessUnreadable(graph.secrets, SecretSlot.ApiKey, draft.apiKey)
        // Saving with the proxy switched off is the way to drop a proxy file that cannot be read.
        putUnlessUnreadable(graph.secrets, SecretSlot.ProxyUrl, draft.settings.proxy, cleared = draft.settings.proxyOn == false)
        graph.store.saveLanguages(draft.languages)
        if (draft.modelsUrl.isNotBlank()) graph.store.saveModels(draft.modelsUrl, draft.models)
        // The table is read now, so edits saved in the action editor meanwhile are kept.
        draft.retargetUrl?.let { graph.store.saveActions(retarget(graph.store.actions(), it)) }
        writeUiSettings(draft.settings, persistAutostart = true)
        publish(draft.settings)
        applySentry(sentryFile, draft.settings)
        currentInstalledExe()?.let { WindowsRunKey().apply(draft.settings.autostart, it) }
        true
    } catch (error: IOException) {
        reportFailure(error)
        false
    } catch (error: SecretStoreException) {
        reportFailure(error)
        false
    } catch (error: SQLException) {
        reportFailure(error)
        false
    } catch (error: IllegalStateException) {
        reportFailure(error)
        false
    } catch (error: IllegalArgumentException) {
        reportFailure(error)
        false
    }

internal fun applySavedSettings(
    graph: AppGraph,
    draft: SettingsDraft,
    sentryFile: SentryFile,
    publish: (Settings) -> Unit,
    flash: (UiText) -> Unit,
): Boolean {
    val saved = saveSettings(graph, draft, sentryFile, publish)
    val hotkeysOk = saved && graph.hotkeys.swap(draft.settings.hotkey, draft.settings.hotkeyRepeat)
    val done = if (hotkeysOk) uiText(Res.string.app_settings_saved, draft.settings.hotkey) else HOTKEY_FAIL
    // A save that leaves a secret unreadable does not report plain success.
    flash(if (saved) secretNote(graph.secrets) ?: done else SAVE_FAILED)
    return saved
}
