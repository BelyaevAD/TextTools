package dev.belyaevad.texttools.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import dev.belyaevad.texttools.app.ui.AppIcon
import dev.belyaevad.texttools.app.ui.AppTheme
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_HEIGHT
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_WIDTH
import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.bannerCorner
import dev.belyaevad.texttools.app.ui.editor.editorWindow
import dev.belyaevad.texttools.app.ui.history.HistoryClearedWindow
import dev.belyaevad.texttools.app.ui.history.HistoryWindow
import dev.belyaevad.texttools.app.ui.history.LastResultWindow
import dev.belyaevad.texttools.app.ui.history.LogClearedWindow
import dev.belyaevad.texttools.app.ui.history.ResultHooks
import dev.belyaevad.texttools.app.ui.history.StatsWindow
import dev.belyaevad.texttools.app.ui.menu.actionMenu
import dev.belyaevad.texttools.app.ui.result.ResultWindow
import dev.belyaevad.texttools.app.ui.run.MENU_WIDTH
import dev.belyaevad.texttools.app.ui.run.MenuRequest
import dev.belyaevad.texttools.app.ui.run.RunPhase
import dev.belyaevad.texttools.app.ui.run.RunStatus
import dev.belyaevad.texttools.app.ui.run.RunUsage
import dev.belyaevad.texttools.app.ui.run.SettingsSlot
import dev.belyaevad.texttools.app.ui.run.ShownResult
import dev.belyaevad.texttools.app.ui.run.bannerMoney
import dev.belyaevad.texttools.app.ui.run.catalogEntries
import dev.belyaevad.texttools.app.ui.run.completeCall
import dev.belyaevad.texttools.app.ui.run.groupedCount
import dev.belyaevad.texttools.app.ui.run.measureProviderCall
import dev.belyaevad.texttools.app.ui.run.rememberDelivery
import dev.belyaevad.texttools.app.ui.run.statusSeconds
import dev.belyaevad.texttools.app.ui.run.toStored
import dev.belyaevad.texttools.app.ui.settings.SettingsCallbacks
import dev.belyaevad.texttools.app.ui.settings.SettingsDraft
import dev.belyaevad.texttools.app.ui.settings.SettingsProbe
import dev.belyaevad.texttools.app.ui.settings.SettingsWindow
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.data.LlmClient
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ChatMessage
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.retarget
import dev.belyaevad.texttools.platform.win.ScreenPoint
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.currentWorkAreas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jetbrains.compose.resources.stringResource
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_editor_saved
import texttools.app.generated.resources.app_run_cancel_hint
import texttools.app.generated.resources.app_run_done
import texttools.app.generated.resources.app_run_done_for
import texttools.app.generated.resources.app_run_estimate
import texttools.app.generated.resources.app_run_estimate_cost
import texttools.app.generated.resources.app_run_preparing
import texttools.app.generated.resources.app_run_preparing_for
import texttools.app.generated.resources.app_run_usage
import texttools.app.generated.resources.app_run_usage_cost
import texttools.app.generated.resources.app_seconds
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener

private const val FOCUS_GRACE_MILLIS = 400L

// Settings probes gave up after 60 s before they moved to the chat clients, whose reads wait 180 s.
private const val PROBE_TIMEOUT_MILLIS = 60_000L

internal data class OpenWindows(
    val showBanner: Boolean,
    val banner: RunStatus?,
    val bannerAt: ScreenPoint,
    val shown: ShownResult?,
    val showSettings: Boolean,
    val showEditor: Boolean,
    val showHistory: Boolean,
    val showLast: Boolean,
    val showStats: Boolean,
    val showHistoryCleared: Boolean,
    val showLogCleared: Boolean,
)

internal data class WindowActions(
    val onSave: (SettingsDraft) -> Boolean,
    val onCancelSettings: () -> Unit,
    val onCloseEditor: () -> Unit,
    val onSaved: (UiText) -> Unit,
    val dismissShown: () -> Unit,
    val dismissHistory: () -> Unit,
    val dismissLast: () -> Unit,
    val dismissStats: () -> Unit,
    val dismissHistoryCleared: () -> Unit,
    val dismissLogCleared: () -> Unit,
    val copy: (String) -> Unit,
    val paste: (String) -> Unit,
    val cancelRun: () -> Unit,
    val dismissAll: () -> Unit,
)

@Composable
internal fun toolWindows(
    open: OpenWindows,
    graph: AppGraph,
    slot: SettingsSlot,
    settings: Settings,
    actions: WindowActions,
    language: String,
) {
    if (open.showBanner) {
        key(language, open.bannerAt) {
            BusyBanner(open.banner ?: RunStatus(RunPhase.Preparing, 0), open.bannerAt, actions.cancelRun)
        }
    }
    open.shown?.let { result ->
        key(result) {
            val refineChars = remember { intArrayOf(0) }
            ResultWindow(
                title = result.title,
                text = result.text,
                onCopy = actions.copy,
                onPaste = actions.paste,
                onClose = actions.dismissShown,
                model = result.model,
                conversation = result.conversation,
                chips = result.chips,
                markdown = result.markdown,
                complete =
                    measureProviderCall(
                        kind = "refine",
                        inputChars = { refineChars[0] },
                        onRequest = { graph.store.appendUsageEvent(it.toStored()) },
                    ) { model, messages ->
                        withContext(Dispatchers.IO) { completeCall(graph, slot.value, model, messages) }
                    },
                onRequest = { refineChars[0] = it },
                onDelivered = { delivery -> rememberDelivery(graph, slot.value, result, delivery) },
                language = language,
                placementId = "result",
                anchor = result.at,
            )
        }
    }
    if (open.showSettings) {
        SettingsScreen(graph = graph, settings = settings, onSave = actions.onSave, onCancel = actions.onCancelSettings)
    }
    if (open.showEditor) {
        EditorScreen(
            graph = graph,
            settings = settings,
            onClose = actions.onCloseEditor,
            onSaved = actions.onSaved,
            language = language,
        )
    }
    key(language) {
        localizedWindows(open, graph, settings, actions)
    }
}

@Composable
private fun localizedWindows(
    open: OpenWindows,
    graph: AppGraph,
    settings: Settings,
    actions: WindowActions,
) {
    val hooks =
        ResultHooks(
            onCopy = actions.copy,
            onPaste = actions.paste,
            onClose = actions.dismissAll,
        )
    if (open.showHistory) {
        val rows = remember { graph.store.history() }
        HistoryWindow(rows, hooks.copy(onClose = actions.dismissHistory))
    }
    if (open.showLast) {
        val text = remember { readLast() }
        LastResultWindow(text, hooks.copy(onClose = actions.dismissLast))
    }
    if (open.showStats) {
        val log = remember { readLog() }
        val usage = remember { graph.store.usage() }
        val events = remember { graph.store.usageEvents() }
        var prices by remember { mutableStateOf(graph.store.prices()) }
        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                graph.catalogue.refresh(graph.store, settings.proxy, settings.proxyOn)
            }
            prices = graph.store.prices()
        }
        StatsWindow(
            log = log,
            usage = usage,
            events = events,
            catalog = remember(prices) { catalogEntries(prices?.body) },
            baseUrl = settings.baseUrl,
            catalogueAtEpochMs = prices?.fetchedAtEpochMs,
            hooks = hooks.copy(onClose = actions.dismissStats),
        )
    }
    if (open.showHistoryCleared) {
        HistoryClearedWindow(hooks.copy(onClose = actions.dismissHistoryCleared))
    }
    if (open.showLogCleared) {
        LogClearedWindow(hooks.copy(onClose = actions.dismissLogCleared))
    }
}

@Composable
internal fun ActionMenuWindow(
    request: MenuRequest,
    onDismiss: () -> Unit,
    onRun: (Action, String, Boolean) -> Unit,
    onEditor: () -> Unit,
    language: String,
) {
    val instruction = remember(request) { mutableStateOf("") }
    val width = MENU_WIDTH.dp
    val height = request.heightPx.dp
    val x = request.at.x.dp
    val y = request.at.y.dp
    Window(
        onCloseRequest = onDismiss,
        title = "TextTools",
        icon = AppIcon,
        state = rememberWindowState(width = width, height = height, position = WindowPosition(x, y)),
        undecorated = true,
        alwaysOnTop = true,
        resizable = false,
        onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && instruction.value.isNotBlank()) {
                onRun(Factory.custom, instruction.value.trim(), event.isShiftPressed)
                true
            } else {
                false
            }
        },
    ) {
        val host = window
        val openedAt = remember { System.currentTimeMillis() }
        DisposableEffect(host) {
            val listener =
                object : WindowFocusListener {
                    override fun windowGainedFocus(event: WindowEvent) = Unit

                    override fun windowLostFocus(event: WindowEvent) {
                        if (System.currentTimeMillis() - openedAt > FOCUS_GRACE_MILLIS) onDismiss()
                    }
                }
            host.addWindowFocusListener(listener)
            onDispose { host.removeWindowFocusListener(listener) }
        }
        key(language) {
            AppTheme {
                Surface {
                    actionMenu(
                        actions = request.actions,
                        instruction = instruction,
                        onRun = onRun,
                        openEditor = onEditor,
                        dismiss = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun BusyBanner(
    status: RunStatus,
    anchor: ScreenPoint,
    onCancel: () -> Unit,
) {
    val corner = bannerCorner(anchor, currentWorkAreas())
    val width = BANNER_OUTER_WIDTH.dp
    val height = BANNER_OUTER_HEIGHT.dp
    val x = corner.first.dp
    val y = corner.second.dp
    Window(
        onCloseRequest = {},
        title = "TextTools",
        icon = AppIcon,
        state = rememberWindowState(width = width, height = height, position = WindowPosition(x, y)),
        undecorated = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = false,
    ) {
        AppTheme {
            BusyBannerBody(status, onCancel)
        }
    }
}

@Composable
private fun BusyBannerBody(
    status: RunStatus,
    onCancel: () -> Unit,
) {
    Surface(Modifier.clickable(enabled = status.phase == RunPhase.Preparing, onClick = onCancel)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(bannerHeading(status), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            val seconds = stringResource(Res.string.app_seconds, statusSeconds(status.elapsedMillis))
            Text(
                if (status.phase == RunPhase.Preparing) "$seconds · ${stringResource(Res.string.app_run_cancel_hint)}" else seconds,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )
            status.usage?.let { usage ->
                Text(
                    usageLine(usage),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun bannerHeading(status: RunStatus): String {
    val program = status.source
    val preparing = status.phase == RunPhase.Preparing
    return if (program.isNullOrEmpty()) {
        stringResource(if (preparing) Res.string.app_run_preparing else Res.string.app_run_done)
    } else {
        stringResource(if (preparing) Res.string.app_run_preparing_for else Res.string.app_run_done_for, program)
    }
}

@Composable
private fun SettingsScreen(
    graph: AppGraph,
    settings: Settings,
    onSave: (SettingsDraft) -> Boolean,
    onCancel: () -> Unit,
) {
    val apiKey = remember(settings) { secretOrNull(graph.secrets, SecretSlot.ApiKey).orEmpty() }
    val models = remember(settings.baseUrl) { graph.store.models(settings.baseUrl) }
    val languages = remember { graph.store.languages().ifEmpty { Factory.languages } }
    var catalog by remember { mutableStateOf(catalogEntries(graph.store.prices()?.body)) }
    LaunchedEffect(settings.baseUrl, settings.proxy, settings.proxyOn) {
        withContext(Dispatchers.IO) {
            graph.catalogue.refresh(graph.store, settings.proxy, settings.proxyOn)
        }
        catalog = catalogEntries(graph.store.prices()?.body)
    }
    SettingsWindow(
        settings = settings,
        apiKey = apiKey,
        models = models,
        languages = languages,
        callbacks =
            SettingsCallbacks(
                onLoadModels = { probe -> probeApi(graph, probe) { it.modelIds(probe.baseUrl, probe.apiKey, probe.proxy, probe.proxyOn) } },
                onTestApi = { probe ->
                    probeApi(graph, probe) {
                        val ask = listOf(ChatMessage("user", "Reply with ok"))
                        it.complete(probe.baseUrl, probe.apiKey, probe.model, ask, probe.proxy, probe.proxyOn).first
                    }
                },
                onRetarget = { url -> retarget(graph.store.actions(), url).mapNotNull { it.model }.filter { it.isNotBlank() }.distinct() },
                onSave = onSave,
                onCancel = onCancel,
                catalog = catalog,
                storedModels = graph.store::models,
            ),
    )
}

@Composable
private fun EditorScreen(
    graph: AppGraph,
    settings: Settings,
    onClose: () -> Unit,
    onSaved: (UiText) -> Unit,
    language: String,
) {
    val actions = remember { graph.store.actions() }
    val quick = remember { graph.store.quick() }
    val apps = remember { graph.store.apps().ifEmpty { Factory.apps } }
    val languages = remember { graph.store.languages().ifEmpty { Factory.languages } }
    // The action's own model and the default are added back by modelChoices. No ticks at all shows every model.
    val models =
        remember(settings.baseUrl) {
            graph.store
                .models(settings.baseUrl)
                .let { all -> all.filter { it.selected }.ifEmpty { all } }
                .map { it.id }
        }
    editorWindow(
        actions = actions,
        quick = quick,
        apps = apps,
        languages = languages,
        models = models,
        defaultModel = settings.defaultModel,
        onSave = { nextActions, nextQuick, nextApps ->
            graph.store.saveActions(nextActions)
            graph.store.saveQuick(nextQuick)
            graph.store.saveApps(nextApps)
            onSaved(
                uiText(
                    Res.string.app_editor_saved,
                    nextActions.size.toString(),
                    nextQuick.size.toString(),
                    nextApps.size.toString(),
                ),
            )
            onClose()
        },
        onCancel = onClose,
        language = language,
    )
}

@Composable
private fun usageLine(usage: RunUsage): String {
    val prompt = groupedCount(usage.promptTokens)
    val cost = usage.cost?.let { bannerMoney(it) }
    return if (usage.approximate) {
        val chars = groupedCount(usage.characters)
        if (cost == null) {
            stringResource(Res.string.app_run_estimate, chars, prompt)
        } else {
            stringResource(Res.string.app_run_estimate_cost, chars, prompt, cost)
        }
    } else {
        val completion = groupedCount(usage.completionTokens ?: 0)
        if (cost == null) {
            stringResource(Res.string.app_run_usage, prompt, completion)
        } else {
            stringResource(Res.string.app_run_usage_cost, prompt, completion, cost)
        }
    }
}

/** "Load models" and "Test API": the chat clients and route rules, with the unsaved key, address and proxy. */
private suspend fun <T : Any> probeApi(
    graph: AppGraph,
    probe: SettingsProbe,
    block: suspend (LlmClient) -> T,
): T =
    withContext(Dispatchers.IO) {
        withTimeoutOrNull(PROBE_TIMEOUT_MILLIS) { graph.probe(probe.proxy, block) }
            ?: throw AppException(ErrorReason.PROVIDER_UNAVAILABLE)
    }
