package dev.belyaevad.texttools.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import dev.belyaevad.texttools.app.APP_VERSION
import dev.belyaevad.texttools.app.ui.AppIcon
import dev.belyaevad.texttools.app.ui.AppPrimaryButton
import dev.belyaevad.texttools.app.ui.AppSecondaryButton
import dev.belyaevad.texttools.app.ui.AppTabs
import dev.belyaevad.texttools.app.ui.AppTheme
import dev.belyaevad.texttools.app.ui.SettingsHeight
import dev.belyaevad.texttools.app.ui.SettingsWidth
import dev.belyaevad.texttools.app.ui.fitVisibleFrame
import dev.belyaevad.texttools.app.ui.keepWindowFrame
import dev.belyaevad.texttools.app.ui.rememberPlacement
import dev.belyaevad.texttools.domain.KnownModel
import dev.belyaevad.texttools.domain.OutputLanguage
import dev.belyaevad.texttools.domain.Settings
import org.jetbrains.compose.resources.stringResource
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.settings_busy
import texttools.app.generated.resources.settings_cancel
import texttools.app.generated.resources.settings_default_set
import texttools.app.generated.resources.settings_loading
import texttools.app.generated.resources.settings_ok
import texttools.app.generated.resources.settings_pick_row
import texttools.app.generated.resources.settings_proxy_bad
import texttools.app.generated.resources.settings_save
import texttools.app.generated.resources.settings_tab_api
import texttools.app.generated.resources.settings_tab_langs
import texttools.app.generated.resources.settings_tab_ui
import texttools.app.generated.resources.settings_testing
import texttools.app.generated.resources.settings_title

/**
 * One settings window: API, output languages, and interface, with Save and Cancel under the tabs.
 *
 * The star marks the default model. A double click sets that default. A tick does not reorder rows.
 * Loading the same base URL merges the model list and keeps ticks. Loading another URL replaces the list
 * and clears ticks. A proxy the normalizer rejects is shown on the API tab and the window stays open.
 * The last language cannot be deleted, and a language code cannot be repeated.
 * An empty menu hotkey, two identical hotkeys, or an empty default model do not save.
 * Hotkeys stay in AutoHotkey text, for example `^!Space`.
 *
 * The window does not open the database. [models] are the rows for [settings.baseUrl].
 */
@Composable
fun SettingsWindow(
    settings: Settings,
    apiKey: String,
    models: List<KnownModel>,
    languages: List<OutputLanguage>,
    callbacks: SettingsCallbacks,
) {
    val form = remember { SettingsForm(settings, apiKey, models, languages, callbacks.storedModels) }
    val scope = rememberCoroutineScope()
    val bindings =
        SettingsBindings(
            accepting = remember { mutableStateOf(true) },
            tab = remember { mutableIntStateOf(0) },
            apiStatus = remember { mutableStateOf<SettingsStatus?>(null) },
            dialog = remember { mutableStateOf<SettingsNotice?>(null) },
            ask = remember { mutableStateOf<LangDraft?>(null) },
        )
    val copy =
        SettingsCopy(
            proxyBad = stringResource(Res.string.settings_proxy_bad),
            pickRow = stringResource(Res.string.settings_pick_row),
            defaultSet = stringResource(Res.string.settings_default_set),
            busyText = stringResource(Res.string.settings_busy),
            loadingText = stringResource(Res.string.settings_loading),
            testingText = stringResource(Res.string.settings_testing),
        )
    val ops = SettingsOps(form, callbacks, bindings, copy)
    val networkOps = SettingsNetworkOps(form, scope, callbacks, bindings, copy, ops::showProxy)
    val labels =
        listOf(
            stringResource(Res.string.settings_tab_api),
            stringResource(Res.string.settings_tab_langs),
            stringResource(Res.string.settings_tab_ui),
        )
    val place = rememberPlacement("settings", SettingsWidth, SettingsHeight)
    val windowState = rememberWindowState(width = place.width, height = place.height, position = place.position)
    val actions =
        ApiActions(
            onLoad = networkOps::loadModels,
            onRecommend = networkOps::recommend,
            onTest = networkOps::testApi,
            onRetarget = networkOps::retarget,
            onMakeDefault = networkOps::makeDefault,
            onDismissError = networkOps::dismissError,
        )

    Window(
        onCloseRequest = { ops.dismiss() },
        title = "TextTools - ${stringResource(Res.string.settings_title)}",
        icon = AppIcon,
        state = windowState,
        resizable = true,
        alwaysOnTop = true,
        onPreviewKeyEvent = ops::onKey,
    ) {
        if (!place.restored) fitVisibleFrame(windowState.size) { windowState.size = it }
        keepWindowFrame("settings")
        settingsContent(ops, actions, labels)
    }
}

@Composable
private fun settingsContent(
    ops: SettingsOps,
    actions: ApiActions,
    labels: List<String>,
) {
    AppTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(10.dp)) {
                AppTabs(selected = ops.bindings.tab.intValue, labels = labels, onSelect = { ops.bindings.tab.intValue = it })
                Box(Modifier.weight(1f).padding(top = 8.dp).fillMaxWidth()) {
                    settingsPage(ops, actions)
                }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppPrimaryButton(
                        text = stringResource(Res.string.settings_save),
                        onClick = { ops.save() },
                        modifier = Modifier.width(160.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    )
                    AppSecondaryButton(
                        text = stringResource(Res.string.settings_cancel),
                        onClick = { ops.dismiss() },
                        modifier = Modifier.width(120.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "TextTools $APP_VERSION",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
        }
        settingsDialogs(ops)
    }
}

@Composable
private fun settingsPage(
    ops: SettingsOps,
    actions: ApiActions,
) {
    val status = ops.bindings.apiStatus.value
    when (ops.bindings.tab.intValue) {
        0 -> {
            SettingsApiTab(
                form = ops.form,
                catalog = ops.callbacks.catalog,
                status = status?.text,
                statusIsError = status?.error == true,
                actions = actions,
            )
        }

        1 -> {
            SettingsLanguagesTab(
                form = ops.form,
                onAdd = { ops.bindings.ask.value = LangDraft(step = 0, code = "", name = "", value = "") },
                onDelete = { ops.deleteLanguage() },
            )
        }

        else -> {
            SettingsInterfaceTab(
                form = ops.form,
                uiLanguages = ops.callbacks.uiLanguages,
            )
        }
    }
}

@Composable
private fun settingsDialogs(ops: SettingsOps) {
    val current = ops.bindings.dialog.value
    if (current != null) {
        AlertDialog(
            onDismissRequest = { ops.bindings.dialog.value = null },
            title = { Text("TextTools") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    Text(noticeText(current))
                }
            },
            confirmButton = {
                Button(onClick = { ops.bindings.dialog.value = null }) { Text(stringResource(Res.string.settings_ok)) }
            },
        )
    }
    val question = ops.bindings.ask.value
    if (question != null) {
        LanguageQuestion(
            draft = question,
            onValue = { value ->
                ops.bindings.ask.value =
                    ops.bindings.ask.value
                        ?.copy(value = value)
            },
            onDismiss = { ops.bindings.ask.value = null },
            onConfirm = { ops.confirmCurrent() },
        )
    }
}

private class SettingsOps(
    val form: SettingsForm,
    val callbacks: SettingsCallbacks,
    val bindings: SettingsBindings,
    private val copy: SettingsCopy,
) {
    fun showProxy(detail: String) {
        bindings.tab.intValue = 0
        val text = if (detail.isBlank()) copy.proxyBad else copy.proxyBad + "\n" + detail
        bindings.apiStatus.value = SettingsStatus(text, error = true)
    }

    fun route(notice: SettingsNotice) {
        when (notice) {
            is SettingsNotice.ProxyBad -> {
                showProxy(notice.detail)
            }

            SettingsNotice.HotkeyEmpty,
            SettingsNotice.HotkeySame,
            is SettingsNotice.HotkeyBad,
            SettingsNotice.ClipBad,
            -> {
                bindings.tab.intValue = 2
                bindings.dialog.value = notice
            }

            SettingsNotice.ModelEmpty -> {
                bindings.tab.intValue = 0
                bindings.dialog.value = notice
            }

            else -> {
                bindings.dialog.value = notice
            }
        }
    }

    fun save() {
        if (!bindings.accepting.value) return
        when (val result = form.trySave()) {
            is SaveResult.Ready -> {
                bindings.accepting.value = false
                if (!callbacks.onSave(result.draft)) bindings.accepting.value = true
            }

            is SaveResult.Blocked -> {
                route(result.notice)
            }
        }
    }

    fun dismiss() {
        if (!bindings.accepting.value) return
        bindings.accepting.value = false
        callbacks.onCancel()
    }

    fun confirmAsk(draft: LangDraft) {
        when (draft.step) {
            0 -> {
                confirmCode(draft)
            }

            1 -> {
                val name = draft.value.trim().ifEmpty { draft.code }
                bindings.ask.value = LangDraft(step = 2, code = draft.code, name = name, value = name)
            }

            else -> {
                confirmPrompt(draft)
            }
        }
    }

    fun confirmCurrent() {
        val question = bindings.ask.value ?: return
        confirmAsk(question.copy(value = bindings.ask.value?.value ?: question.value))
    }

    private fun confirmCode(draft: LangDraft) {
        val code = draft.value.trim()
        if (code.isEmpty()) {
            bindings.ask.value = null
            return
        }
        if (form.languages.any { it.code.equals(code, ignoreCase = true) }) {
            bindings.ask.value = null
            bindings.dialog.value = SettingsNotice.LangDuplicate
            return
        }
        bindings.ask.value = LangDraft(step = 1, code = code, name = "", value = code)
    }

    private fun confirmPrompt(draft: LangDraft) {
        val prompt = draft.value.trim().ifEmpty { draft.name }
        val added = form.addLanguage(draft.code, draft.name, prompt)
        bindings.ask.value = null
        if (!added) bindings.dialog.value = SettingsNotice.LangDuplicate
    }

    fun deleteLanguage() {
        when (form.deleteLanguage()) {
            DeleteLanguage.Last -> bindings.dialog.value = SettingsNotice.LangLast
            DeleteLanguage.NoSelection, DeleteLanguage.Removed -> Unit
        }
    }

    fun onKey(event: KeyEvent): Boolean =
        when {
            event.type == KeyEventType.KeyDown && event.key == Key.Escape -> {
                when {
                    bindings.ask.value != null -> bindings.ask.value = null
                    bindings.dialog.value != null -> bindings.dialog.value = null
                    else -> dismiss()
                }
                true
            }

            event.type == KeyEventType.KeyUp && event.key == Key.Enter -> {
                handleEnterKey()
            }

            else -> {
                false
            }
        }

    private fun handleEnterKey(): Boolean {
        val question = bindings.ask.value
        val handled = question != null || bindings.dialog.value != null
        when {
            question != null -> confirmAsk(question.copy(value = bindings.ask.value?.value ?: question.value))
            bindings.dialog.value != null -> bindings.dialog.value = null
        }
        return handled
    }
}
