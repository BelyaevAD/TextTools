package dev.belyaevad.texttools.app.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.belyaevad.texttools.app.ui.AppDangerButton
import dev.belyaevad.texttools.app.ui.AppPrimaryButton
import dev.belyaevad.texttools.app.ui.AppSecondaryButton
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppProfile
import dev.belyaevad.texttools.domain.OutputLanguage
import dev.belyaevad.texttools.domain.QuickRefine

@Composable
internal fun actionsTabPage(
    lists: EditorLists,
    dialogs: EditorDialogs,
    languages: List<OutputLanguage>,
    copySuffix: String,
    lastActionText: String,
) {
    actionsPage(
        rows = lists.actions.value,
        languages = languages,
        selected = lists.actionIndex.value,
        onSelect = { lists.actionIndex.value = it },
        onOpen = { row ->
            lists.actionIndex.value = row
            dialogs.card.value = OpenCard.ActionRow(row, lists.actions.value[row])
        },
        onAdd = { dialogs.card.value = OpenCard.ActionRow(-1, blankAction(freeMenuKey(lists.actions.value))) },
        onDuplicate = { lists.duplicate(copySuffix) },
        onDelete = { lists.requestDeleteAction(dialogs, lastActionText) },
        onUp = { lists.moveRow(lists.actions, lists.actionIndex, -1) },
        onDown = { lists.moveRow(lists.actions, lists.actionIndex, 1) },
    )
}

@Composable
internal fun quickTabPage(
    lists: EditorLists,
    dialogs: EditorDialogs,
) {
    quickPage(
        rows = lists.quick.value,
        selected = lists.quickIndex.value,
        onSelect = { lists.quickIndex.value = it },
        onOpen = { row ->
            lists.quickIndex.value = row
            dialogs.card.value = OpenCard.QuickRow(row, lists.quick.value[row])
        },
        onAdd = { dialogs.card.value = OpenCard.QuickRow(-1, QuickRefine("", "")) },
        onDelete = { lists.removeAt(lists.quick, lists.quickIndex, lists.quickIndex.value) },
        onUp = { lists.moveRow(lists.quick, lists.quickIndex, -1) },
        onDown = { lists.moveRow(lists.quick, lists.quickIndex, 1) },
    )
}

@Composable
internal fun appsTabPage(
    lists: EditorLists,
    dialogs: EditorDialogs,
) {
    appsPage(
        rows = lists.apps.value,
        selected = lists.appIndex.value,
        onSelect = { lists.appIndex.value = it },
        onOpen = { row ->
            lists.appIndex.value = row
            dialogs.card.value = OpenCard.AppRow(row, lists.apps.value[row])
        },
        onAdd = { dialogs.card.value = OpenCard.AppRow(-1, AppProfile("", "", "", "", "")) },
        onDelete = { lists.requestDeleteApp(dialogs) },
    )
}

private fun blankAction(menuKey: String?): Action =
    Action(
        factoryId = null,
        name = "",
        icon = "",
        prefix = "",
        task = "",
        lang = "auto",
        styleOn = true,
        openInWindow = false,
        menuKey = menuKey,
        model = null,
        role = null,
    )

@Composable
private fun wideButton(
    label: String,
    secondary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth()
    val contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
    when {
        danger -> AppDangerButton(label, onClick, modifier, enabled, contentPadding, 13.sp)
        secondary -> AppSecondaryButton(label, onClick, modifier, enabled, contentPadding, 13.sp)
        else -> AppPrimaryButton(label, onClick, modifier, enabled, contentPadding, 13.sp)
    }
}

@Composable
private fun orderButtons(
    label: String,
    upEnabled: Boolean,
    downEnabled: Boolean,
    onUp: () -> Unit,
    onDown: () -> Unit,
) {
    Text(label, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        AppSecondaryButton(
            text = tr(Ed.UP),
            onClick = onUp,
            enabled = upEnabled,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            fontSize = 13.sp,
        )
        AppSecondaryButton(
            text = tr(Ed.DOWN),
            onClick = onDown,
            enabled = downEnabled,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            fontSize = 13.sp,
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun actionsPage(
    rows: List<Action>,
    languages: List<OutputLanguage>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
) {
    val autoShort = tr(Ed.LANG_AUTO_SHORT)
    val inWindow = tr(Ed.RESULT_WINDOW)
    val replace = tr(Ed.RESULT_REPLACE)
    val defaultModel = tr(Ed.MODEL_DEFAULT)
    val chosen = selected in rows.indices
    Row(Modifier.fillMaxSize()) {
        editorTable(
            headers = listOf(tr(Ed.COL_KEY), tr(Ed.COL_NAME), tr(Ed.COL_RESULT), tr(Ed.COL_LANG), tr(Ed.COL_MODEL)),
            weights = listOf(0.7f, 1.8f, 1.5f, 1.1f, 1.3f),
            count = rows.size,
            selected = selected,
            onSelect = onSelect,
            onOpen = onOpen,
            modifier = Modifier.weight(1f).fillMaxSize(),
            text = { row, column ->
                val action = rows[row]
                when (column) {
                    0 -> keyListLabel(action.menuKey)
                    1 -> actionListName(action)
                    2 -> if (action.openInWindow) inWindow else replace
                    3 -> languageListLabel(action.lang, languages, autoShort)
                    else -> modelListLabel(action.model, defaultModel)
                }
            },
        )
        Column(
            Modifier.padding(start = 8.dp).width(160.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            wideButton(tr(Ed.ADD), onClick = onAdd)
            wideButton(tr(Ed.EDIT), secondary = true, enabled = chosen, onClick = { if (chosen) onOpen(selected) })
            wideButton(tr(Ed.DUP), secondary = true, enabled = chosen, onClick = onDuplicate)
            wideButton(tr(Ed.DELETE), danger = true, enabled = chosen, onClick = onDelete)
            orderButtons(
                tr(Ed.GRID_ORDER),
                upEnabled = selected > 0,
                downEnabled = chosen && selected < rows.lastIndex,
                onUp = onUp,
                onDown = onDown,
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun quickPage(
    rows: List<QuickRefine>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
) {
    val chosen = selected in rows.indices
    Row(Modifier.fillMaxSize()) {
        editorTable(
            headers = listOf(tr(Ed.COL_NAME), tr(Ed.COL_INSTR)),
            weights = listOf(1.2f, 3f),
            count = rows.size,
            selected = selected,
            onSelect = onSelect,
            onOpen = onOpen,
            modifier = Modifier.weight(1f).fillMaxSize(),
            text = { row, column -> if (column == 0) rows[row].label else rows[row].instruction },
        )
        Column(
            Modifier.padding(start = 8.dp).width(160.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            wideButton(tr(Ed.ADD), onClick = onAdd)
            wideButton(tr(Ed.EDIT), secondary = true, enabled = chosen, onClick = { if (chosen) onOpen(selected) })
            wideButton(tr(Ed.DELETE), danger = true, enabled = chosen, onClick = onDelete)
            orderButtons(
                tr(Ed.ROW_ORDER),
                upEnabled = selected > 0,
                downEnabled = chosen && selected < rows.lastIndex,
                onUp = onUp,
                onDown = onDown,
            )
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun appsPage(
    rows: List<AppProfile>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOpen: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: () -> Unit,
) {
    val emptyHint = tr(Ed.NO_HINT)
    val chosen = selected in rows.indices
    Row(Modifier.fillMaxSize()) {
        editorTable(
            headers = listOf(tr(Ed.COL_PROC), tr(Ed.COL_TITLE), tr(Ed.COL_NAME), tr(Ed.COL_HINT)),
            weights = listOf(1.2f, 1.3f, 1.3f, 1.6f),
            count = rows.size,
            selected = selected,
            onSelect = onSelect,
            onOpen = onOpen,
            modifier = Modifier.weight(1f).fillMaxSize(),
            text = { row, column ->
                val app = rows[row]
                when (column) {
                    0 -> app.proc
                    1 -> titleCell(app.title)
                    2 -> app.name
                    else -> hintCell(app.hint, emptyHint)
                }
            },
        )
        Column(
            Modifier.padding(start = 8.dp).width(160.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            wideButton(tr(Ed.ADD), onClick = onAdd)
            wideButton(tr(Ed.EDIT), secondary = true, enabled = chosen, onClick = { if (chosen) onOpen(selected) })
            wideButton(tr(Ed.DELETE), danger = true, enabled = chosen, onClick = onDelete)
            Text(tr(Ed.APP_ORDER), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            Text(tr(Ed.APP_ORDER_HINT), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        }
    }
}
