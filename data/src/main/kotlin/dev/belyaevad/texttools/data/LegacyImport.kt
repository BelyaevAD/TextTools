package dev.belyaevad.texttools.data

import dev.belyaevad.texttools.domain.KnownModel
import java.io.File

/** Reads an AHK state folder. The key and the proxy URL are returned, not written to SQLite. */
class LegacyImport(
    private val store: TextToolsStore,
) {
    /** Result of one import. Secrets are only in this object. */
    data class Result(
        val apiKey: String,
        val proxyUrl: String,
        val baseUrl: String = "",
        val model: String = "",
        val proxyOn: Boolean = false,
        val hotkey: String = "",
        val hotkeyRepeat: String = "",
        val markdown: Boolean = true,
        val uiLang: String = "",
        val profiling: Boolean = false,
        val clipWaitSeconds: Double = 0.8,
    )

    /**
     * Imports [root] into the store and copies the last-result file plus user language ini files into [dataDir].
     * Does not modify [root]. A file that is missing or not valid UTF-8 leaves the table it owns as it was.
     */
    fun importFolder(
        root: File,
        dataDir: File,
    ): Result {
        importActions(root)
        importApps(root)
        importLangs(root)
        importHistory(root)
        importUsage(root)
        copyUserLangs(root, dataDir)
        copyFile(File(root, "TextTools_last.txt"), File(dataDir, "TextTools_last.txt"), root)
        val settings = readIni(File(root, "TextTools.ini"))
        if (settings != null) {
            importModels(settings)
        }
        return Result(
            apiKey = settings?.get("api.api_key").orEmpty(),
            proxyUrl = settings?.get("api.proxy").orEmpty(),
            baseUrl = settings?.get("api.base_url").orEmpty(),
            model = settings?.get("api.model").orEmpty(),
            proxyOn =
                settings?.get("api.proxy_on").let { raw ->
                    if (raw.isNullOrBlank()) !settings?.get("api.proxy").isNullOrBlank() else raw == "1"
                },
            hotkey = settings?.get("ui.hotkey").orEmpty(),
            hotkeyRepeat = settings?.get("ui.hotkey_repeat").orEmpty(),
            markdown = settings?.get("ui.markdown") != "0",
            uiLang = settings?.get("ui.lang").orEmpty(),
            profiling = settings?.get("apps.profiling") == "1",
            clipWaitSeconds = settings?.get("ui.clip_wait")?.toDoubleOrNull() ?: 0.8,
        )
    }

    private fun importActions(root: File) {
        val ini = readIni(File(root, "actions.ini")) ?: return
        val actions = parseActions(ini)
        if (actions.isNotEmpty()) {
            store.saveActions(actions)
        }
        val quick = parseQuick(ini)
        if (quick.isNotEmpty() || ini["quick.count"] == "0") {
            store.saveQuick(quick)
        }
    }

    private fun importApps(root: File) {
        val ini = readIni(File(root, "apps.ini")) ?: return
        val apps = parseApps(ini)
        if (apps.isNotEmpty()) {
            store.saveApps(apps)
        }
    }

    private fun importLangs(root: File) {
        val ini = readIni(File(root, "langs.ini")) ?: return
        val languages = parseLangs(ini)
        if (languages.isNotEmpty()) {
            store.saveLanguages(languages)
        }
    }

    private fun importHistory(root: File) {
        val text = readStoredText(File(root, "TextTools_history.txt")) ?: return
        val rows = parseHistory(text) ?: return
        store.saveHistory(rows)
    }

    private fun importUsage(root: File) {
        val text = readStoredText(File(root, "TextTools_usage.log")) ?: return
        val rows = parseUsage(text) ?: return
        store.saveUsage(rows)
    }

    private fun importModels(ini: Map<String, String>) {
        val url = ini["api.models_url"].orEmpty().ifEmpty { ini["api.base_url"].orEmpty() }
        if (url.isEmpty()) {
            return
        }
        val selected = splitList(ini["api.models"])
        val known = splitList(ini["api.models_known"])
        if (selected.isEmpty() && known.isEmpty()) {
            return
        }
        val picked = selected.toSet()
        store.saveModels(url, (selected + known).distinct().map { KnownModel(it, it in picked) })
    }

    private fun copyUserLangs(
        root: File,
        dataDir: File,
    ) {
        val srcDir = File(root, "lang/user")
        if (!srcDir.isDirectory) {
            return
        }
        val files = srcDir.listFiles() ?: return
        for (src in files) {
            if (src.isFile && src.name.endsWith(".ini", ignoreCase = true)) {
                copyFile(src, File(dataDir, "lang/user/${src.name}"), root)
            }
        }
    }
}

private fun splitList(raw: String?): List<String> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.split(',', '\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }
}

private fun copyFile(
    src: File,
    dest: File,
    root: File,
) {
    if (!src.isFile || isWithin(root, dest)) return
    dest.parentFile?.mkdirs()
    src.copyTo(dest, overwrite = true)
}

private fun isWithin(
    parent: File,
    child: File,
): Boolean {
    val base = parent.absoluteFile.toPath().normalize()
    val path = child.absoluteFile.toPath().normalize()
    return path.startsWith(base)
}
