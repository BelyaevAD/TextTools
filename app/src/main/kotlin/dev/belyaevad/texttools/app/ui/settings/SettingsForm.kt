package dev.belyaevad.texttools.app.ui.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.belyaevad.texttools.domain.KnownModel
import dev.belyaevad.texttools.domain.OutputLanguage
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.clipWaitSeconds
import dev.belyaevad.texttools.domain.mergeModels
import dev.belyaevad.texttools.domain.modelIsUseless
import dev.belyaevad.texttools.domain.normalizeProxy
import dev.belyaevad.texttools.domain.replaceModels
import dev.belyaevad.texttools.platform.win.isValidHotkey

internal sealed interface ProxyRead {
    data class Ok(
        val proxy: String,
        val enabled: Boolean,
    ) : ProxyRead

    data class Bad(
        val detail: String,
    ) : ProxyRead
}

internal sealed interface LoadOutcome {
    data class Replaced(
        val count: Int,
        val previousUrl: String,
    ) : LoadOutcome

    data class Merged(
        val providerCount: Int,
        val added: Int,
        val removed: Int,
    ) : LoadOutcome
}

internal enum class DeleteLanguage {
    NoSelection,
    Last,
    Removed,
}

internal sealed interface SaveResult {
    data class Ready(
        val draft: SettingsDraft,
    ) : SaveResult

    data class Blocked(
        val notice: SettingsNotice,
    ) : SaveResult
}

/**
 * Editable copy of the settings passed into [SettingsWindow].
 * Ticking a model or a language replaces that row in place and does not sort the list.
 * [modelsUrl] is the address the current rows belong to.
 */
class SettingsForm(
    settings: Settings,
    initialKey: String,
    initialModels: List<KnownModel>,
    initialLanguages: List<OutputLanguage>,
    private val storedModels: (String) -> List<KnownModel> = { emptyList() },
) {
    var baseUrl by mutableStateOf(settings.baseUrl.trim())
    var apiKey by mutableStateOf(initialKey)
    var proxy by mutableStateOf(settings.proxy)
    var proxyOn by mutableStateOf(proxyStartsOn(settings))
    var defaultModel by mutableStateOf(settings.defaultModel.trim())
    var models by mutableStateOf(initialModels.toList())
    var modelsUrl by mutableStateOf(settings.baseUrl.trim())
    var selectedModel by mutableStateOf<Int?>(null)
    var languages by mutableStateOf(initialLanguages.toList())
    var selectedLanguage by mutableStateOf<Int?>(null)
    var hotkey by mutableStateOf(settings.hotkey)
    var hotkeyRepeat by mutableStateOf(settings.hotkeyRepeat)
    var markdown by mutableStateOf(settings.markdown)
    var uiLang by mutableStateOf(settings.uiLang.ifBlank { "en" })
    var profiling by mutableStateOf(settings.appProfiling)
    var profileModel by mutableStateOf(settings.profileModel.trim())
    var autostart by mutableStateOf(settings.autostart)
    var sentryErrors by mutableStateOf(settings.sentryErrors)
    var clipWait by mutableStateOf(formatClip(settings.clipWaitSeconds))
    var busy by mutableStateOf(false)

    /** Address "Retarget" was pressed for. Save retargets the actions then, and only if the address is unchanged. */
    var retargetedUrl: String? = null

    /** A cleared checkbox keeps the text and does not have to be a valid proxy. */
    internal fun readProxy(): ProxyRead {
        if (!proxyOn) return ProxyRead.Ok(proxy.trim(), enabled = false)
        return try {
            ProxyRead.Ok(normalizeProxy(proxy), enabled = true)
        } catch (error: IllegalArgumentException) {
            ProxyRead.Bad(error.message.orEmpty())
        }
    }

    fun probe(
        proxyValue: String,
        enabled: Boolean,
    ): SettingsProbe =
        SettingsProbe(
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            model = defaultModel.trim(),
            proxy = proxyValue,
            proxyOn = enabled,
        )

    fun setModelSelected(
        index: Int,
        selected: Boolean,
    ) {
        val row = models.getOrNull(index) ?: return
        if (row.selected == selected) return
        models = models.mapIndexed { i, item -> if (i == index) item.copy(selected = selected) else item }
    }

    /** Points the default field at this row. The list order stays as it is. */
    fun makeDefault(index: Int): String? {
        val row = models.getOrNull(index) ?: return null
        selectedModel = index
        defaultModel = row.id
        return row.id
    }

    /**
     * A different address replaces the rows and clears ticks.
     * The same address merges, and a ticked model stays even when the provider dropped it.
     */
    internal fun applyLoaded(ids: List<String>): LoadOutcome {
        val url = baseUrl.trim()
        val replace = modelsUrl.isNotEmpty() && modelsUrl != url
        if (replace) {
            val previous = modelsUrl
            val next = replaceModels(ids)
            models = next
            modelsUrl = url
            selectedModel = null
            return LoadOutcome.Replaced(next.size, previous)
        }
        val before = models.map { it.id }.toSet()
        val next = mergeModels(models, ids)
        val after = next.map { it.id }.toSet()
        val fresh = ids.filterNot(::modelIsUseless).distinct()
        models = next
        modelsUrl = url
        selectedModel = null
        return LoadOutcome.Merged(
            providerCount = fresh.size,
            added = fresh.count { it !in before },
            removed = before.count { it !in after },
        )
    }

    /** Ticks recommended ids in place and appends any the list did not have. */
    internal fun applyRecommended(picks: List<RecommendedModel>): List<String> {
        adoptStoredAddress(this, storedModels)
        var next = models
        val missing =
            buildList {
                for (pick in picks) {
                    val (updated, added) = withRecommendation(next, pick)
                    next = updated
                    if (added != null) add(added)
                }
            }
        models = next
        return missing
    }

    /** Ticks retargeted ids in place and appends any the list did not have. */
    fun tickModels(ids: List<String>) {
        adoptStoredAddress(this, storedModels)
        var next = models
        for (raw in ids) {
            val id = raw.trim()
            if (id.isEmpty()) continue
            val index = next.indexOfFirst { it.id == id }
            next =
                when {
                    index < 0 -> next + KnownModel(id, selected = true)
                    !next[index].selected -> next.mapIndexed { i, row -> if (i == index) row.copy(selected = true) else row }
                    else -> next
                }
        }
        models = next
    }

    fun setLanguageEnabled(
        index: Int,
        enabled: Boolean,
    ) {
        val row = languages.getOrNull(index) ?: return
        if (row.enabled == enabled) return
        languages = languages.mapIndexed { i, item -> if (i == index) item.copy(enabled = enabled) else item }
    }

    fun addLanguage(
        code: String,
        name: String,
        prompt: String,
    ): Boolean {
        val trimmed = code.trim()
        val valid = trimmed.isNotEmpty() && languages.none { it.code.equals(trimmed, ignoreCase = true) }
        if (valid) {
            val label = name.trim().ifEmpty { trimmed }
            val promptName = prompt.trim().ifEmpty { label }
            languages = languages + OutputLanguage(trimmed, label, promptName, enabled = true)
        }
        return valid
    }

    internal fun deleteLanguage(): DeleteLanguage {
        val index = selectedLanguage
        return when {
            index == null || index !in languages.indices -> {
                DeleteLanguage.NoSelection
            }

            languages.size <= 1 -> {
                DeleteLanguage.Last
            }

            else -> {
                languages = languages.filterIndexed { i, _ -> i != index }
                selectedLanguage = null
                DeleteLanguage.Removed
            }
        }
    }

    internal fun trySave(): SaveResult {
        val menu = hotkey.trim()
        val repeat = hotkeyRepeat.trim()
        val clip = parseClip(clipWait)
        val proxyRead = if (clip != null) readProxy() else null
        val blocked =
            when {
                menu.isEmpty() -> SettingsNotice.HotkeyEmpty
                repeat.isNotEmpty() && menu.equals(repeat, ignoreCase = true) -> SettingsNotice.HotkeySame
                !isValidHotkey(menu) -> SettingsNotice.HotkeyBad(menu)
                repeat.isNotEmpty() && !isValidHotkey(repeat) -> SettingsNotice.HotkeyBad(repeat)
                defaultModel.trim().isEmpty() -> SettingsNotice.ModelEmpty
                clip == null -> SettingsNotice.ClipBad
                proxyRead is ProxyRead.Bad -> SettingsNotice.ProxyBad(redactSecret(proxyRead.detail, apiKey))
                else -> null
            }
        return if (blocked != null) {
            SaveResult.Blocked(blocked)
        } else {
            val accepted = proxyRead as ProxyRead.Ok
            SaveResult.Ready(buildSettingsDraft(this, menu, repeat, accepted, clip!!))
        }
    }
}

/** Recommended and retargeted ids belong to the address in the field, not to the loaded list. */
private fun adoptStoredAddress(
    form: SettingsForm,
    storedModels: (String) -> List<KnownModel>,
) {
    val url = form.baseUrl.trim()
    if (form.modelsUrl == url) return
    form.models = storedModels(url)
    form.modelsUrl = url
    form.selectedModel = null
}

private fun buildSettingsDraft(
    form: SettingsForm,
    menu: String,
    repeat: String,
    accepted: ProxyRead.Ok,
    clip: Double,
): SettingsDraft =
    SettingsDraft(
        settings =
            Settings(
                baseUrl = form.baseUrl.trim(),
                defaultModel = form.defaultModel.trim(),
                proxy = accepted.proxy,
                proxyOn = accepted.enabled,
                hotkey = menu,
                hotkeyRepeat = repeat,
                markdown = form.markdown,
                uiLang = form.uiLang.trim().ifEmpty { "en" },
                appProfiling = form.profiling,
                clipWaitSeconds = clipWaitSeconds(clip),
                sentryErrors = form.sentryErrors,
                autostart = form.autostart,
                profileModel = form.profileModel.trim(),
            ),
        apiKey = form.apiKey.trim(),
        models = form.models.toList(),
        modelsUrl = form.modelsUrl,
        languages = form.languages.toList(),
        retargetUrl = form.retargetedUrl?.takeIf { it == form.baseUrl.trim() },
    )
