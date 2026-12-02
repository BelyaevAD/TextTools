package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.settings.SettingsDraft
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.data.LegacyImport
import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.clipWaitSeconds
import dev.belyaevad.texttools.domain.retarget
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.SecretStoreException
import dev.belyaevad.texttools.platform.win.UserSecrets
import dev.belyaevad.texttools.platform.win.WindowsRunKey
import dev.belyaevad.texttools.platform.win.autostartEnabled
import dev.belyaevad.texttools.platform.win.currentInstalledExe
import dev.belyaevad.texttools.platform.win.installedAutostart
import dev.belyaevad.texttools.platform.win.userDataRoot
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_hotkey_fail
import texttools.app.generated.resources.app_save_failed
import texttools.app.generated.resources.app_secret_unreadable
import texttools.app.generated.resources.app_settings_saved
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties

internal const val UI_FILE = "ui.properties"
internal const val UI_SETTINGS_VERSION = 1

private val HOTKEY_FAIL = uiText(Res.string.app_hotkey_fail)
private val SECRET_UNREADABLE = uiText(Res.string.app_secret_unreadable)
private val SAVE_FAILED = uiText(Res.string.app_save_failed)

internal fun dataDirectory(): Path = userDataRoot()

internal fun uiSettingsVersion(props: Properties): Int = props.getProperty("version")?.trim()?.toIntOrNull() ?: 0

internal fun uiSettingsStale(props: Properties): Boolean = uiSettingsVersion(props) < UI_SETTINGS_VERSION

/**
 * Values already stored stay. A missing key, and a blank menu hotkey, take the factory value.
 * [proxyUnreadable] keeps the proxy switched on, so an undecryptable proxy file is never read as "no proxy".
 */
internal fun settingsFromProperties(
    props: Properties,
    proxy: String,
    factory: Settings = Factory.defaultSettings,
    proxyUnreadable: Boolean = false,
): Settings {
    val clip = props.getProperty("clipWaitSeconds")?.toDoubleOrNull() ?: factory.clipWaitSeconds
    return factory.copy(
        baseUrl = textOr(props, "baseUrl", factory.baseUrl).ifBlank { factory.baseUrl },
        defaultModel = textOr(props, "defaultModel", factory.defaultModel).ifBlank { factory.defaultModel },
        proxy = proxy,
        proxyOn = if (proxyUnreadable) proxyFlag(props, true) ?: true else proxyFlag(props, proxy.isNotEmpty()),
        hotkey = textOr(props, "hotkey", factory.hotkey).ifBlank { factory.hotkey },
        hotkeyRepeat = textOr(props, "hotkeyRepeat", factory.hotkeyRepeat),
        markdown = boolOr(props, "markdown", factory.markdown),
        uiLang = textOr(props, "uiLang", factory.uiLang).ifBlank { factory.uiLang },
        appProfiling = boolOr(props, "appProfiling", factory.appProfiling),
        clipWaitSeconds = clipWaitSeconds(clip),
        sentryErrors = boolOr(props, "sentryErrors", factory.sentryErrors),
        autostart = props.getProperty("autostart")?.equals("true", ignoreCase = true) ?: factory.autostart,
        profileModel = textOr(props, "profileModel", factory.profileModel),
    )
}

/** [previous] keys that this version does not know are kept. [version] becomes the current one. */
internal fun currentUiProperties(
    previous: Properties,
    settings: Settings,
    persistAutostart: Boolean,
): Properties {
    val props = Properties()
    for (name in previous.stringPropertyNames()) {
        props.setProperty(name, previous.getProperty(name).orEmpty())
    }
    props.setProperty("version", UI_SETTINGS_VERSION.toString())
    props.setProperty("baseUrl", settings.baseUrl)
    props.setProperty("defaultModel", settings.defaultModel)
    props.setProperty("proxyOn", settings.proxyOn?.toString().orEmpty())
    props.setProperty("hotkey", settings.hotkey)
    props.setProperty("hotkeyRepeat", settings.hotkeyRepeat)
    props.setProperty("markdown", settings.markdown.toString())
    props.setProperty("uiLang", settings.uiLang)
    props.setProperty("appProfiling", settings.appProfiling.toString())
    props.setProperty("clipWaitSeconds", settings.clipWaitSeconds.toString())
    props.setProperty("sentryErrors", settings.sentryErrors.toString())
    props.setProperty("profileModel", settings.profileModel)
    if (persistAutostart || previous.containsKey("autostart")) {
        props.setProperty("autostart", settings.autostart.toString())
    } else {
        props.remove("autostart")
    }
    return props
}

/** Writes [props] beside [file] and then moves that file into place. A live file that cannot be read is left as it is. */
internal fun writeUiFile(
    file: Path,
    props: Properties,
) {
    if (Files.isRegularFile(file)) {
        try {
            Files.newBufferedReader(file, Charsets.UTF_8).use { reader -> Properties().load(reader) }
        } catch (_: IOException) {
            return
        }
    }
    val tmp = file.resolveSibling("${file.fileName}.tmp")
    try {
        file.parent?.let { Files.createDirectories(it) }
        Files.newBufferedWriter(tmp, Charsets.UTF_8).use { props.store(it, null) }
        try {
            Files.move(tmp, file, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: FileAlreadyExistsException) {
            // ATOMIC_MOVE ignores REPLACE_EXISTING, so an existing file fails this way.
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING)
        }
    } catch (error: IOException) {
        Files.deleteIfExists(tmp)
        throw error
    }
}

/** A blank value must not replace a stored secret that cannot be read here, unless [cleared] says the user turned it off. */
internal fun secretWritable(
    value: String,
    storedUnreadable: Boolean,
    cleared: Boolean = false,
): Boolean = value.isNotBlank() || !storedUnreadable || cleared

/** The reason to show when a saved key or proxy exists but cannot be decrypted here. */
internal fun secretNote(secrets: UserSecrets): UiText? =
    SECRET_UNREADABLE.takeIf { secretUnreadable(secrets, SecretSlot.ApiKey) || secretUnreadable(secrets, SecretSlot.ProxyUrl) }

internal fun hasApiKey(secrets: UserSecrets): Boolean = !secretOrNull(secrets, SecretSlot.ApiKey).isNullOrBlank()

/** An unreadable secret (a blob from another account) reads as absent here; startup tells the user why. */
internal fun secretOrNull(
    secrets: UserSecrets,
    slot: SecretSlot,
): String? =
    try {
        secrets.get(slot)
    } catch (_: SecretStoreException) {
        null
    }

internal fun secretUnreadable(
    secrets: UserSecrets,
    slot: SecretSlot,
): Boolean =
    try {
        secrets.get(slot)
        false
    } catch (_: SecretStoreException) {
        true
    }

internal fun readApiKey(secrets: UserSecrets): String =
    try {
        secrets.get(SecretSlot.ApiKey).orEmpty()
    } catch (e: SecretStoreException) {
        throw AppException(ErrorReason.SECRET_STORE_UNAVAILABLE, cause = e)
    }

private fun putUnlessUnreadable(
    secrets: UserSecrets,
    slot: SecretSlot,
    value: String,
    cleared: Boolean = false,
) {
    if (secretWritable(value, secretUnreadable(secrets, slot), cleared)) secrets.put(slot, value)
}

internal fun prepareUserData(
    dest: Path = userDataRoot(),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
) {
    val local = localAppData?.takeIf { it.isNotBlank() } ?: return
    val source = Path.of(local, "TextTools")
    if (source == dest) return
    Files.createDirectories(dest)
    for (name in listOf(
        "texttools.db",
        "texttools.db-wal",
        "texttools.db-shm",
        "ui.properties",
        "TextTools_last.txt",
        "sentry.properties",
    )) {
        copyIfMissing(source.resolve(name), dest.resolve(name))
    }
    moveNewerWindowPositions(source.resolve("windows.properties"), dest.resolve("windows.properties"))
    val secrets = source.resolve("secrets")
    if (!Files.isDirectory(secrets)) return
    val secretDest = dest.resolve("secrets")
    Files.createDirectories(secretDest)
    Files.list(secrets).use { stream ->
        stream
            .filter { file -> Files.isRegularFile(file) && file.fileName.toString().endsWith(".dpapi") }
            .forEach { file ->
                copyIfMissing(file, secretDest.resolve(file.fileName))
            }
    }
}

private fun copyIfMissing(
    from: Path,
    to: Path,
) {
    if (!Files.isRegularFile(from) || Files.exists(to)) return
    Files.copy(from, to)
}

/** Older builds wrote this file into the install folder. Keep the newer copy, then remove the install-folder one. */
private fun moveNewerWindowPositions(
    from: Path,
    to: Path,
) {
    if (!Files.isRegularFile(from) || from == to) return
    val sourceTime = Files.getLastModifiedTime(from)
    val destTime = if (Files.isRegularFile(to)) Files.getLastModifiedTime(to) else null
    if (destTime == null || sourceTime > destTime) {
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
    Files.deleteIfExists(from)
}

internal fun importScriptSettings(
    graph: AppGraph,
    dataDir: Path = dataDirectory(),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
) {
    val marker = dataDir.resolve("legacy-imported")
    if (Files.exists(marker)) return
    if (secretUnreadable(graph.secrets, SecretSlot.ApiKey)) return
    if (hasApiKey(graph.secrets)) {
        Files.createDirectories(dataDir)
        Files.write(marker, byteArrayOf())
        return
    }
    val local = localAppData?.takeIf { it.isNotBlank() } ?: return
    val root = Path.of(local, "Scripts", "TextTools").toFile()
    if (!root.resolve("TextTools.ini").isFile) return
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
    } catch (_: Exception) {
        // The next start tries again. A failed import must not stop the tray.
    }
}

internal data class LoadedUi(
    val settings: Settings,
    val autostartStored: Boolean?,
    val rewrite: Boolean,
)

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
        writeUiSettings(next, persistAutostart = loaded.autostartStored != null || exe != null, dataDir = dataDir)
    }
    return next
}

internal fun readUi(
    secrets: UserSecrets,
    dataDir: Path = dataDirectory(),
): LoadedUi =
    readUi(
        proxy = secretOrNull(secrets, SecretSlot.ProxyUrl).orEmpty(),
        proxyUnreadable = secretUnreadable(secrets, SecretSlot.ProxyUrl),
        dataDir = dataDir,
    )

internal fun readUi(
    proxy: String,
    proxyUnreadable: Boolean = false,
    dataDir: Path = dataDirectory(),
): LoadedUi {
    val factory = Factory.defaultSettings
    val file = dataDir.resolve(UI_FILE)
    val props = Properties()
    val missing = !Files.isRegularFile(file)
    var failed = false
    if (!missing) {
        try {
            Files.newBufferedReader(file, StandardCharsets.UTF_8).use { props.load(it) }
        } catch (_: IOException) {
            failed = true
        }
    }
    val stored = if (props.containsKey("autostart")) props.getProperty("autostart") else null
    return LoadedUi(
        settingsFromProperties(props, proxy, factory, proxyUnreadable),
        stored?.equals("true", ignoreCase = true),
        rewrite = !failed && (missing || uiSettingsStale(props)),
    )
}

internal fun writeUiSettings(
    settings: Settings,
    persistAutostart: Boolean,
    dataDir: Path = dataDirectory(),
) {
    val previous = Properties()
    val file = dataDir.resolve(UI_FILE)
    if (Files.isRegularFile(file)) {
        try {
            Files.newBufferedReader(file, StandardCharsets.UTF_8).use { previous.load(it) }
        } catch (_: IOException) {
            return
        }
    }
    val props = currentUiProperties(previous, settings, persistAutostart)
    Files.createDirectories(dataDir)
    writeUiFile(file, props)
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
    } catch (error: Exception) {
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

private fun textOr(
    props: Properties,
    key: String,
    fallback: String,
): String = if (props.containsKey(key)) props.getProperty(key).orEmpty().trim() else fallback

private fun boolOr(
    props: Properties,
    key: String,
    fallback: Boolean,
): Boolean = props.getProperty(key)?.toBooleanStrictOrNull() ?: fallback

private fun proxyFlag(
    props: Properties,
    fallback: Boolean,
): Boolean? {
    if (!props.containsKey("proxyOn")) return fallback
    val raw = props.getProperty("proxyOn").orEmpty()
    if (raw.isEmpty()) return null
    return raw.toBooleanStrictOrNull() ?: fallback
}
