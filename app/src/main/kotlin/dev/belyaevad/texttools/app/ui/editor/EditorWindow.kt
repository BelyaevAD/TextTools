package dev.belyaevad.texttools.app.ui.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import dev.belyaevad.texttools.app.ui.AppIcon
import dev.belyaevad.texttools.app.ui.AppPrimaryButton
import dev.belyaevad.texttools.app.ui.AppSecondaryButton
import dev.belyaevad.texttools.app.ui.AppTabs
import dev.belyaevad.texttools.app.ui.AppTheme
import dev.belyaevad.texttools.app.ui.EditorHeight
import dev.belyaevad.texttools.app.ui.EditorWidth
import dev.belyaevad.texttools.app.ui.fitVisibleFrame
import dev.belyaevad.texttools.app.ui.keepWindowFrame
import dev.belyaevad.texttools.app.ui.rememberPlacement
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppProfile
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.OutputLanguage
import dev.belyaevad.texttools.domain.QuickRefine

/**
 * Action editor with menu buttons, quick refinements and application profiles.
 * The lists are copied on entry. [onSave] receives those copies, including an empty quick list.
 * [onCancel] and Escape discard them. Reset restores the factory copies and still waits for Save.
 * Profile order is kept as given. This window does not open the database.
 */
@Suppress("LongParameterList")
@Composable
fun editorWindow(
    actions: List<Action>,
    quick: List<QuickRefine>,
    apps: List<AppProfile>,
    languages: List<OutputLanguage>,
    models: List<String>,
    defaultModel: String,
    onSave: (List<Action>, List<QuickRefine>, List<AppProfile>) -> Unit,
    onCancel: () -> Unit,
    language: String,
) {
    val lists =
        EditorLists(
            actions = remember { mutableStateOf(actions.toList()) },
            quick = remember { mutableStateOf(quick.toList()) },
            apps = remember { mutableStateOf(apps.toList()) },
            actionIndex = remember { mutableStateOf(-1) },
            quickIndex = remember { mutableStateOf(-1) },
            appIndex = remember { mutableStateOf(-1) },
        )
    val dialogs =
        EditorDialogs(
            card = remember { mutableStateOf<OpenCard?>(null) },
            deleteActionAt = remember { mutableStateOf<Int?>(null) },
            deleteAppAt = remember { mutableStateOf<Int?>(null) },
            confirmReset = remember { mutableStateOf(false) },
            notice = remember { mutableStateOf<String?>(null) },
        )
    val tab = remember { mutableStateOf(0) }
    val copySuffix = tr(Ed.COPY_SUFFIX)
    val lastActionText = tr(Ed.LAST_ACTION)
    val place = rememberPlacement("editor", EditorWidth, EditorHeight)
    val windowState = rememberWindowState(width = place.width, height = place.height, position = place.position)

    Window(
        onCloseRequest = onCancel,
        title = tr(Ed.WINDOW_TITLE),
        icon = AppIcon,
        state = windowState,
        onPreviewKeyEvent = { event ->
            if (!editorBlocked(dialogs) && event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                onCancel()
                true
            } else {
                false
            }
        },
    ) {
        if (!place.restored) fitVisibleFrame(windowState.size) { windowState.size = it }
        keepWindowFrame("editor")
        key(language) {
            EditorContent(
                lists = lists,
                dialogs = dialogs,
                tab = tab,
                languages = languages,
                copySuffix = copySuffix,
                lastActionText = lastActionText,
                onSave = {
                    onSave(lists.actions.value.toList(), lists.quick.value.toList(), lists.apps.value.toList())
                },
                onCancel = onCancel,
            )
            editorOverlays(lists, dialogs, languages, models, defaultModel)
        }
    }
}

@Suppress("LongParameterList")
@Composable
private fun EditorContent(
    lists: EditorLists,
    dialogs: EditorDialogs,
    tab: MutableState<Int>,
    languages: List<OutputLanguage>,
    copySuffix: String,
    lastActionText: String,
    onSave: () -> Unit,
    onCancel: () -> Unit,
) {
    AppTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                AppTabs(
                    selected = tab.value,
                    labels = listOf(tr(Ed.TAB_ACTIONS), tr(Ed.TAB_QUICK), tr(Ed.TAB_APPS)),
                    onSelect = { tab.value = it },
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        .padding(8.dp),
                ) {
                    editorPage(lists, dialogs, tab.value, languages, copySuffix, lastActionText)
                }
                Text(
                    if (tab.value == 1) tr(Ed.HINT_QUICK) else tr(Ed.HINT, Factory.menuKeys.size),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Row(
                    Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppPrimaryButton(
                        text = tr(Ed.SAVE),
                        onClick = onSave,
                        modifier = Modifier.width(150.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    )
                    AppSecondaryButton(
                        text = tr(Ed.CANCEL),
                        onClick = onCancel,
                        modifier = Modifier.width(120.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    )
                    AppSecondaryButton(
                        text = tr(Ed.RESET),
                        onClick = { dialogs.confirmReset.value = true },
                        modifier = Modifier.width(200.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    )
                }
            }
        }
    }
}

internal data class EditorLists(
    val actions: MutableState<List<Action>>,
    val quick: MutableState<List<QuickRefine>>,
    val apps: MutableState<List<AppProfile>>,
    val actionIndex: MutableState<Int>,
    val quickIndex: MutableState<Int>,
    val appIndex: MutableState<Int>,
) {
    fun duplicate(copySuffix: String) {
        val next = duplicated(actions.value, actionIndex.value, copySuffix) ?: return
        actions.value = next
        actionIndex.value += 1
    }

    fun <T> moveRow(
        list: MutableState<List<T>>,
        selection: MutableState<Int>,
        delta: Int,
    ) {
        val moved = moveItem(list.value, selection.value, delta) ?: return
        list.value = moved.first
        selection.value = moved.second
    }

    fun requestDeleteAction(
        dialogs: EditorDialogs,
        lastActionText: String,
    ) {
        if (!canDeleteAction(actions.value.size)) {
            dialogs.notice.value = lastActionText
        } else if (actionIndex.value in actions.value.indices) {
            dialogs.deleteActionAt.value = actionIndex.value
        }
    }

    fun requestDeleteApp(dialogs: EditorDialogs) {
        if (appIndex.value in apps.value.indices) dialogs.deleteAppAt.value = appIndex.value
    }

    fun saveAction(
        open: OpenCard.ActionRow,
        updated: List<Action>,
    ) {
        actions.value = updated
        if (open.index < 0) actionIndex.value = updated.lastIndex
    }

    fun <T> saveRow(
        list: MutableState<List<T>>,
        selection: MutableState<Int>,
        index: Int,
        item: T,
    ) {
        val next = list.value.toMutableList()
        if (index in next.indices) next[index] = item else next.add(item)
        list.value = next
        selection.value = if (index in next.indices) index else next.lastIndex
    }

    fun <T> removeAt(
        list: MutableState<List<T>>,
        selection: MutableState<Int>,
        index: Int,
    ) {
        val next = list.value.toMutableList()
        if (index in next.indices) next.removeAt(index)
        list.value = next
        selection.value = index.coerceAtMost(next.lastIndex)
    }

    fun resetToFactory() {
        actions.value = Factory.actions.toList()
        quick.value = Factory.quick.toList()
        apps.value = Factory.apps.toList()
        actionIndex.value = if (actions.value.isEmpty()) -1 else 0
        quickIndex.value = if (quick.value.isEmpty()) -1 else 0
        appIndex.value = if (apps.value.isEmpty()) -1 else 0
    }
}

internal data class EditorDialogs(
    val card: MutableState<OpenCard?>,
    val deleteActionAt: MutableState<Int?>,
    val deleteAppAt: MutableState<Int?>,
    val confirmReset: MutableState<Boolean>,
    val notice: MutableState<String?>,
)

private fun editorBlocked(dialogs: EditorDialogs): Boolean =
    dialogs.card.value != null ||
        dialogs.deleteActionAt.value != null ||
        dialogs.deleteAppAt.value != null ||
        dialogs.confirmReset.value ||
        dialogs.notice.value != null

@Composable
private fun editorPage(
    lists: EditorLists,
    dialogs: EditorDialogs,
    tab: Int,
    languages: List<OutputLanguage>,
    copySuffix: String,
    lastActionText: String,
) {
    when (tab) {
        0 -> actionsTabPage(lists, dialogs, languages, copySuffix, lastActionText)
        1 -> quickTabPage(lists, dialogs)
        else -> appsTabPage(lists, dialogs)
    }
}

@Composable
private fun editorOverlays(
    lists: EditorLists,
    dialogs: EditorDialogs,
    languages: List<OutputLanguage>,
    models: List<String>,
    defaultModel: String,
) {
    editorCardOverlay(lists, dialogs, languages, models, defaultModel)
    editorConfirmOverlays(lists, dialogs)
    dialogs.notice.value?.let { text -> noticeWindow(text, tr(Ed.OK)) { dialogs.notice.value = null } }
}

@Composable
private fun editorCardOverlay(
    lists: EditorLists,
    dialogs: EditorDialogs,
    languages: List<OutputLanguage>,
    models: List<String>,
    defaultModel: String,
) {
    when (val open = dialogs.card.value) {
        is OpenCard.ActionRow -> {
            actionCard(
                action = open.action,
                actions = lists.actions.value,
                index = open.index,
                languages = languages,
                models = models,
                defaultModel = defaultModel,
                onSave = { updated ->
                    lists.saveAction(open, updated)
                    dialogs.card.value = null
                },
                onCancel = { dialogs.card.value = null },
            )
        }

        is OpenCard.QuickRow -> {
            quickCard(
                item = open.item,
                onSave = { item ->
                    lists.saveRow(lists.quick, lists.quickIndex, open.index, item)
                    dialogs.card.value = null
                },
                onCancel = { dialogs.card.value = null },
            )
        }

        is OpenCard.AppRow -> {
            appCard(
                profile = open.profile,
                onSave = { profile ->
                    lists.saveRow(lists.apps, lists.appIndex, open.index, profile)
                    dialogs.card.value = null
                },
                onCancel = { dialogs.card.value = null },
            )
        }

        null -> {
            Unit
        }
    }
}

@Composable
private fun editorConfirmOverlays(
    lists: EditorLists,
    dialogs: EditorDialogs,
) {
    dialogs.deleteActionAt.value?.let { index ->
        confirmWindow(
            text =
                tr(
                    Ed.DEL_ACTION,
                    lists.actions.value
                        .getOrNull(index)
                        ?.name
                        .orEmpty(),
                ),
            yes = tr(Ed.YES),
            no = tr(Ed.NO),
            onYes = {
                dialogs.deleteActionAt.value = null
                lists.removeAt(lists.actions, lists.actionIndex, index)
            },
            onNo = { dialogs.deleteActionAt.value = null },
        )
    }
    dialogs.deleteAppAt.value?.let { index ->
        confirmWindow(
            text =
                tr(
                    Ed.DEL_APP,
                    lists.apps.value
                        .getOrNull(index)
                        ?.name
                        .orEmpty(),
                ),
            yes = tr(Ed.YES),
            no = tr(Ed.NO),
            onYes = {
                dialogs.deleteAppAt.value = null
                lists.removeAt(lists.apps, lists.appIndex, index)
            },
            onNo = { dialogs.deleteAppAt.value = null },
        )
    }
    if (dialogs.confirmReset.value) {
        confirmWindow(
            text = tr(Ed.RESET_ASK),
            yes = tr(Ed.YES),
            no = tr(Ed.NO),
            onYes = {
                dialogs.confirmReset.value = false
                lists.resetToFactory()
            },
            onNo = { dialogs.confirmReset.value = false },
        )
    }
}

internal sealed interface OpenCard {
    data class ActionRow(
        val index: Int,
        val action: Action,
    ) : OpenCard

    data class QuickRow(
        val index: Int,
        val item: QuickRefine,
    ) : OpenCard

    data class AppRow(
        val index: Int,
        val profile: AppProfile,
    ) : OpenCard
}
