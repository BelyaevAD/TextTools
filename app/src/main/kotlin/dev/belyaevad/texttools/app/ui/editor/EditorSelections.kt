package dev.belyaevad.texttools.app.ui.editor

import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.OutputLanguage

internal fun languageOptions(
    action: Action,
    languages: List<OutputLanguage>,
    autoLabel: String,
    missingSuffix: String,
): List<Labeled> =
    buildList {
        add(Labeled("auto", autoLabel))
        languages.filter { it.enabled && it.code.isNotBlank() }.forEach { language ->
            if (none { it.id.equals(language.code, ignoreCase = true) }) {
                add(Labeled(language.code, language.name))
            }
        }
        val code = action.lang.trim()
        val known = any { it.id.equals(code, ignoreCase = true) }
        val custom = code.isNotEmpty() && !code.equals("auto", ignoreCase = true) && !known
        if (custom) {
            val label = languages.firstOrNull { it.code.equals(code, ignoreCase = true) }?.name ?: code
            add(Labeled(code, "$label $missingSuffix"))
        }
    }

internal fun selectedLanguageIndex(
    action: Action,
    options: List<Labeled>,
): Int {
    val current = action.lang.trim().ifEmpty { "auto" }
    val found = options.indexOfFirst { it.id.equals(current, ignoreCase = true) }
    return if (found < 0) 0 else found
}

internal fun modelChoices(
    action: Action,
    models: List<String>,
    defaultModel: String,
): List<String> {
    val fallback = defaultModel.trim()
    val extras =
        models
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(fallback, ignoreCase = true) }
            .distinctBy { it.lowercase() }
    val current =
        action.model?.trim()?.takeIf { it.isNotEmpty() && !it.equals(fallback, ignoreCase = true) }
            ?: return extras
    return if (extras.none { it.equals(current, ignoreCase = true) }) extras + current else extras
}

internal fun selectedModelIndex(
    action: Action,
    extras: List<String>,
    defaultModel: String,
): Int {
    val current = action.model?.trim().orEmpty()
    if (current.isEmpty() || current.equals(defaultModel.trim(), ignoreCase = true)) return 0
    val found = extras.indexOfFirst { it.equals(current, ignoreCase = true) }
    return if (found < 0) 0 else found + 1
}

internal fun selectedKeyIndex(action: Action): Int {
    val key = normalizedKey(action.menuKey) ?: return 0
    val found = Factory.menuKeys.indexOfFirst { it.equals(key, ignoreCase = true) }
    return if (found < 0) 0 else found + 1
}

internal fun keyAt(index: Int): String? = if (index <= 0) null else Factory.menuKeys.getOrNull(index - 1)
