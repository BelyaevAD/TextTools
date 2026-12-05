package dev.belyaevad.texttools.app.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.belyaevad.texttools.app.ui.ActionCardHeight
import dev.belyaevad.texttools.app.ui.ActionCardWidth
import dev.belyaevad.texttools.app.ui.AppField
import dev.belyaevad.texttools.app.ui.AppPrimaryButton
import dev.belyaevad.texttools.app.ui.AppSecondaryButton
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.KeyConflict
import dev.belyaevad.texttools.domain.OutputLanguage

private class ActionCardState(
    action: Action,
    val langChoices: List<Labeled>,
    val extras: List<String>,
    defaultModel: String,
) {
    var nameText by mutableStateOf(action.name)
    var iconText by mutableStateOf(action.icon)
    var prefixText by mutableStateOf(prefixForEdit(action.prefix))
    var promptText by mutableStateOf(action.task)
    var styleOn by mutableStateOf(action.styleOn)
    var openInWindow by mutableStateOf(action.openInWindow)
    var langIndex by mutableStateOf(selectedLanguageIndex(action, langChoices))
    var modelIndex by mutableStateOf(selectedModelIndex(action, extras, defaultModel))
    var keyIndex by mutableStateOf(selectedKeyIndex(action))
    var pending by mutableStateOf<Int?>(null)
    var notice by mutableStateOf<String?>(null)

    fun toAction(
        base: Action,
        chosenKey: String?,
    ): Action =
        base.copy(
            name = nameText.trim(),
            icon = iconText.trim(),
            prefix = prefixFromEdit(prefixText),
            task = promptText.trim(),
            lang = langChoices.getOrElse(langIndex) { langChoices.first() }.id,
            styleOn = styleOn,
            openInWindow = openInWindow,
            menuKey = chosenKey,
            model = if (modelIndex <= 0) null else extras.getOrNull(modelIndex - 1),
        )
}

/**
 * Edits one action. An empty name or prompt does not save.
 * A key owned by another row opens [keyConflictDialog], then [yieldMenuKey].
 * An [index] below zero appends the action.
 */
@Suppress("LongParameterList")
@Composable
fun actionCard(
    action: Action,
    actions: List<Action>,
    index: Int,
    languages: List<OutputLanguage>,
    models: List<String>,
    defaultModel: String,
    onSave: (List<Action>) -> Unit,
    onCancel: () -> Unit,
) {
    val langChoices = languageOptions(action, languages, tr(Ed.LANG_AUTO), tr(Ed.LANG_OFF))
    val extras = modelChoices(action, models, defaultModel)
    val state = remember(action, index) { ActionCardState(action, langChoices, extras, defaultModel) }
    val title = if (action.name.isBlank()) tr(Ed.ACT_NEW) else tr(Ed.ACT_EDIT, action.name)
    val nameEmpty = tr(Ed.NAME_EMPTY)
    val promptEmpty = tr(Ed.PROMPT_EMPTY)

    fun publish(mode: KeyConflict?) {
        publishAction(state, action, actions, index, mode, nameEmpty, promptEmpty, onSave)
    }

    framedDialog(title, ActionCardWidth, ActionCardHeight, onCancel, placementId = "action-card") {
        ActionCardBody(
            state = state,
            keyLabels = listOf(tr(Ed.KEY_NONE)) + Factory.menuKeys.map { it.uppercase() },
            defaultChoice = defaultModelLabel(defaultModel),
            onSaveClick = { publish(null) },
            onCancel = onCancel,
        )
        val occupant = state.pending
        val chosen = keyAt(state.keyIndex)
        if (occupant != null && chosen != null) {
            keyConflictDialog(
                key = chosen,
                otherName = actions.getOrNull(occupant)?.name.orEmpty(),
                oldKey = normalizedKey(action.menuKey),
                onChoice = { choice ->
                    if (choice == KeyConflict.Cancel) state.pending = null else publish(choice)
                },
            )
        }
        state.notice?.let { text -> noticeWindow(text, tr(Ed.OK)) { state.notice = null } }
    }
}

@Composable
private fun defaultModelLabel(defaultModel: String): String =
    if (defaultModel.isBlank()) {
        tr(Ed.MODEL_DEFAULT)
    } else {
        tr(Ed.MODEL_DEFAULT) + " (" + defaultModel + ")"
    }

@Suppress("LongParameterList")
private fun publishAction(
    state: ActionCardState,
    action: Action,
    actions: List<Action>,
    index: Int,
    mode: KeyConflict?,
    nameEmpty: String,
    promptEmpty: String,
    onSave: (List<Action>) -> Unit,
) {
    val chosen = keyAt(state.keyIndex)
    val owner = occupantIndex(actions, chosen, index)
    when {
        state.nameText.trim().isEmpty() -> {
            state.notice = nameEmpty
        }

        state.promptText.trim().isEmpty() -> {
            state.notice = promptEmpty
        }

        owner >= 0 && mode == null -> {
            state.pending = owner
        }

        else -> {
            val saved = state.toAction(action, chosen)
            val updated =
                commitAction(
                    actions = actions,
                    index = index,
                    edited = saved,
                    occupant = if (mode == null) -1 else owner,
                    oldKey = normalizedKey(action.menuKey),
                    mode = mode,
                )
            state.pending = null
            if (updated != null) onSave(updated)
        }
    }
}

@Composable
private fun ActionCardBody(
    state: ActionCardState,
    keyLabels: List<String>,
    defaultChoice: String,
    onSaveClick: () -> Unit,
    onCancel: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ActionHeaderRow(state, keyLabels)
        ActionResultRow(state)
        ActionLanguageRow(state)
        ActionModelRow(state, defaultChoice)
        ActionPromptSection(state)
        ActionCardButtons(onSaveClick, onCancel)
    }
}

@Composable
private fun ActionHeaderRow(
    state: ActionCardState,
    keyLabels: List<String>,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(Ed.FIELD_NAME), modifier = Modifier.width(110.dp))
        AppField(state.nameText, { state.nameText = it }, Modifier.width(250.dp))
        Text(tr(Ed.ICON), modifier = Modifier.padding(start = 12.dp))
        AppField(state.iconText, { state.iconText = it }, Modifier.padding(start = 8.dp).width(64.dp))
        Text(tr(Ed.FIELD_KEY), modifier = Modifier.padding(start = 12.dp))
        picker(keyLabels, state.keyIndex, { state.keyIndex = it }, Modifier.padding(start = 8.dp).width(96.dp))
    }
}

@Composable
private fun ActionResultRow(state: ActionCardState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(Ed.FIELD_RESULT), modifier = Modifier.width(110.dp))
        RadioButton(selected = !state.openInWindow, onClick = { state.openInWindow = false })
        Text(tr(Ed.RESULT_REPLACE), modifier = Modifier.clickable { state.openInWindow = false })
        Spacer(Modifier.width(12.dp))
        RadioButton(selected = state.openInWindow, onClick = { state.openInWindow = true })
        Text(tr(Ed.RESULT_OPEN), modifier = Modifier.clickable { state.openInWindow = true })
    }
}

@Composable
private fun ActionLanguageRow(state: ActionCardState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(Ed.FIELD_LANG), modifier = Modifier.width(110.dp))
        picker(
            state.langChoices.map { it.label },
            state.langIndex,
            { state.langIndex = it },
            Modifier.width(180.dp),
        )
        Checkbox(checked = state.styleOn, onCheckedChange = { state.styleOn = it })
        Text(tr(Ed.LANG_STYLE))
    }
}

@Composable
private fun ActionModelRow(
    state: ActionCardState,
    defaultChoice: String,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(Ed.FIELD_MODEL), modifier = Modifier.width(110.dp))
        picker(
            listOf(defaultChoice) + state.extras,
            state.modelIndex,
            { state.modelIndex = it },
            Modifier.width(250.dp),
        )
        Text(
            if (state.extras.isEmpty()) tr(Ed.MODEL_HINT_EMPTY) else tr(Ed.MODEL_HINT),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
        )
    }
}

@Composable
private fun ColumnScope.ActionPromptSection(state: ActionCardState) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(Ed.FIELD_PREFIX), modifier = Modifier.width(110.dp))
        AppField(state.prefixText, { state.prefixText = it }, Modifier.weight(1f))
    }
    Text(
        tr(Ed.PREFIX_HINT),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        modifier = Modifier.padding(start = 110.dp),
    )
    Text(tr(Ed.FIELD_PROMPT))
    AppField(
        state.promptText,
        { state.promptText = it },
        Modifier.fillMaxWidth().heightIn(min = 180.dp).weight(1f),
        singleLine = false,
    )
}

@Composable
private fun ActionCardButtons(
    onSaveClick: () -> Unit,
    onCancel: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppPrimaryButton(
            text = tr(Ed.SAVE),
            onClick = onSaveClick,
            modifier = Modifier.width(150.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        )
        AppSecondaryButton(
            text = tr(Ed.CANCEL),
            onClick = onCancel,
            modifier = Modifier.width(120.dp),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        )
    }
}
