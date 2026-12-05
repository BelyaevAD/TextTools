package dev.belyaevad.texttools.app.ui.editor

import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.OutputLanguage

internal fun prefixForEdit(prefix: String): String = prefix.replace("\r\n", "\n").replace("\n", "\\n")

internal fun prefixFromEdit(field: String): String = field.replace("\\n", "\n")

internal fun actionListName(action: Action): String {
    val icon = action.icon.trim()
    return if (icon.isEmpty()) action.name else "$icon ${action.name}"
}

internal fun languageListLabel(
    code: String,
    languages: List<OutputLanguage>,
    autoLabel: String,
): String {
    if (code.isBlank() || code.equals("auto", ignoreCase = true)) return autoLabel
    return languages.firstOrNull { it.code.equals(code, ignoreCase = true) }?.name ?: code
}

internal fun modelListLabel(
    model: String?,
    defaultLabel: String,
): String = model?.trim()?.ifEmpty { null } ?: defaultLabel

internal fun keyListLabel(key: String?): String = normalizedKey(key)?.uppercase() ?: EMPTY_MARK

internal fun titleCell(title: String): String = title.trim().ifEmpty { EMPTY_MARK }

internal fun hintCell(
    hint: String,
    emptyLabel: String,
): String = hint.trim().ifEmpty { emptyLabel }
