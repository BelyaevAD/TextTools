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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import dev.belyaevad.texttools.app.ui.AppIcon
import dev.belyaevad.texttools.app.ui.AppLocale
import dev.belyaevad.texttools.app.ui.AppTheme
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_HEIGHT
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_WIDTH
import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.applyUiLocale
import dev.belyaevad.texttools.app.ui.bannerCorner
import dev.belyaevad.texttools.app.ui.editor.editorWindow
import dev.belyaevad.texttools.app.ui.history.HistoryClearedWindow
import dev.belyaevad.texttools.app.ui.history.HistoryWindow
import dev.belyaevad.texttools.app.ui.history.LastResultWindow
import dev.belyaevad.texttools.app.ui.history.LogClearedWindow
import dev.belyaevad.texttools.app.ui.history.ResultHooks
import dev.belyaevad.texttools.app.ui.history.StatsWindow
import dev.belyaevad.texttools.app.ui.history.clearHistoryFile
import dev.belyaevad.texttools.app.ui.history.clearLogFiles
import dev.belyaevad.texttools.app.ui.installApplicationIcon
import dev.belyaevad.texttools.app.ui.menu.actionMenu
import dev.belyaevad.texttools.app.ui.resolve
import dev.belyaevad.texttools.app.ui.result.ResultWindow
import dev.belyaevad.texttools.app.ui.run.ActionHooks
import dev.belyaevad.texttools.app.ui.run.ActionRun
import dev.belyaevad.texttools.app.ui.run.LAST_FILE
import dev.belyaevad.texttools.app.ui.run.LOG_FILE
import dev.belyaevad.texttools.app.ui.run.MENU_WIDTH
import dev.belyaevad.texttools.app.ui.run.MenuRequest
import dev.belyaevad.texttools.app.ui.run.RunAction
import dev.belyaevad.texttools.app.ui.run.RunPhase
import dev.belyaevad.texttools.app.ui.run.RunStatus
import dev.belyaevad.texttools.app.ui.run.RunTarget
import dev.belyaevad.texttools.app.ui.run.RunUsage
import dev.belyaevad.texttools.app.ui.run.SettingsSlot
import dev.belyaevad.texttools.app.ui.run.ShownResult
import dev.belyaevad.texttools.app.ui.run.appendLogLine
import dev.belyaevad.texttools.app.ui.run.bannerMoney
import dev.belyaevad.texttools.app.ui.run.captureMenu
import dev.belyaevad.texttools.app.ui.run.captureRepeat
import dev.belyaevad.texttools.app.ui.run.catalogEntries
import dev.belyaevad.texttools.app.ui.run.clearFlash
import dev.belyaevad.texttools.app.ui.run.completeCall
import dev.belyaevad.texttools.app.ui.run.groupedCount
import dev.belyaevad.texttools.app.ui.run.handleChords
import dev.belyaevad.texttools.app.ui.run.measureProviderCall
import dev.belyaevad.texttools.app.ui.run.rememberDelivery
import dev.belyaevad.texttools.app.ui.run.statusSeconds
import dev.belyaevad.texttools.app.ui.run.toStored
import dev.belyaevad.texttools.app.ui.run.trackBanner
import dev.belyaevad.texttools.app.ui.settings.SettingsCallbacks
import dev.belyaevad.texttools.app.ui.settings.SettingsDraft
import dev.belyaevad.texttools.app.ui.settings.SettingsProbe
import dev.belyaevad.texttools.app.ui.settings.SettingsWindow
import dev.belyaevad.texttools.app.ui.systemFormatLocale
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.data.LlmClient
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ChatMessage
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.retarget
import dev.belyaevad.texttools.platform.ClipboardProtocol
import dev.belyaevad.texttools.platform.PasteAttempt
import dev.belyaevad.texttools.platform.win.GlobalChord
import dev.belyaevad.texttools.platform.win.ScreenPoint
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.claimFirstInstance
import dev.belyaevad.texttools.platform.win.currentInstalledExe
import dev.belyaevad.texttools.platform.win.currentWorkAreas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.jetbrains.compose.resources.stringResource
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_copied
import texttools.app.generated.resources.app_copy_failed
import texttools.app.generated.resources.app_editor_saved
import texttools.app.generated.resources.app_folder_failed
import texttools.app.generated.resources.app_hotkey_fail
import texttools.app.generated.resources.app_need_key
import texttools.app.generated.resources.app_no_log
import texttools.app.generated.resources.app_no_source
import texttools.app.generated.resources.app_profile_label
import texttools.app.generated.resources.app_profile_unknown
import texttools.app.generated.resources.app_restart_failed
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
import texttools.app.generated.resources.app_settings_saved
import texttools.app.generated.resources.app_tray_clear_history
import texttools.app.generated.resources.app_tray_clear_log
import texttools.app.generated.resources.app_tray_editor
import texttools.app.generated.resources.app_tray_exit
import texttools.app.generated.resources.app_tray_history
import texttools.app.generated.resources.app_tray_last
import texttools.app.generated.resources.app_tray_open_folder
import texttools.app.generated.resources.app_tray_open_log
import texttools.app.generated.resources.app_tray_restart
import texttools.app.generated.resources.app_tray_settings
import texttools.app.generated.resources.app_tray_stats
import texttools.app.generated.resources.app_tray_tip
import texttools.app.generated.resources.settings_profile_added
import texttools.app.generated.resources.settings_profile_window
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

private const val FOCUS_GRACE_MILLIS = 400L
private const val BANNER_WIDTH = BANNER_OUTER_WIDTH
private const val BANNER_HEIGHT = BANNER_OUTER_HEIGHT
private const val RESTART_ENV = "TEXTTOOLS_RESTART"

// Settings probes gave up after 60 s before they moved to the chat clients, whose reads wait 180 s.
private const val PROBE_TIMEOUT_MILLIS = 60_000L

private val NO_SOURCE = uiText(Res.string.app_no_source)
private val NEED_KEY = uiText(Res.string.app_need_key)
private val HOTKEY_FAIL = uiText(Res.string.app_hotkey_fail)

/** Routine successes stay in the tray tooltip; everything else also becomes a Windows notification. */
private val TOOLTIP_ONLY = setOf(Res.string.app_settings_saved, Res.string.app_copied, Res.string.app_editor_saved)

/** Tray entry. Hotkeys are started here; [AppGraph] construction does not start them. */
fun main() {
    installApplicationIcon()
    Locale.setDefault(Locale.Category.FORMAT, systemFormatLocale)
    ownTheInstance()
    try {
        prepareUserData()
    } catch (error: IOException) {
        logLine("data copy failed: ${error.javaClass.simpleName}")
    } catch (error: UncheckedIOException) {
        logLine("data copy failed: ${error.javaClass.simpleName}")
    }
    val commands = Channel<GlobalChord>(Channel.UNLIMITED)
    val graph = AppGraph { commands.trySend(it) }
    val closed = AtomicBoolean(false)
    Runtime.getRuntime().addShutdownHook(Thread { closeGraph(graph, closed) })
    graph.watch.start()
    importScriptSettings(graph)
    val slot = SettingsSlot(loadSettings(graph.secrets))
    val hotkeysOk = graph.hotkeys.start(slot.value.hotkey, slot.value.hotkeyRepeat)
    applyUiLocale(slot.value.uiLang)
    val sentryFile = loadSentryFile(sentryConfigFile(Path.of(System.getProperty("user.dir")), dataDirectory()))
    applySentry(sentryFile, slot.value)
    val startupNote = startupNote(graph, hotkeysOk)
    noteStartup(slot.value.hotkey, slot.value.hotkeyRepeat, hotkeysOk, !hotkeysOk)
    application {
        val runner =
            remember {
                RunAction(
                    complete = { model, messages -> completeCall(graph, slot.value, model, messages) },
                    clipboard = graph.clipboard,
                    store = graph.store,
                    dataDir = dataDirectory(),
                    settings = { slot.value },
                    hasKey = { hasApiKey(graph.secrets) },
                    onRequest = { event -> graph.store.appendUsageEvent(event.toStored()) },
                )
            }
        DisposableEffect(Unit) {
            onDispose {
                closeGraph(graph, closed)
            }
        }
        TextToolsApp(graph, commands, slot, runner, startupNote, sentryFile)
    }
}

@Composable
private fun ApplicationScope.TextToolsApp(
    graph: AppGraph,
    commands: Channel<GlobalChord>,
    slot: SettingsSlot,
    runner: RunAction,
    startupNote: UiText?,
    sentryFile: SentryFile,
) {
    val uiLanguage = remember { mutableStateOf(slot.value.uiLang) }
    AppLocale(uiLanguage.value) {
        textToolsContent(graph, commands, slot, runner, startupNote, sentryFile, uiLanguage)
    }
}

@Composable
private fun ApplicationScope.textToolsContent(
    graph: AppGraph,
    commands: Channel<GlobalChord>,
    slot: SettingsSlot,
    runner: RunAction,
    startupNote: UiText?,
    sentryFile: SentryFile,
    uiLanguage: MutableState<String>,
) {
    val language = uiLanguage.value
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(slot.value) }
    var menu by remember { mutableStateOf<MenuRequest?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var showEditor by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showLast by remember { mutableStateOf(false) }
    var showStats by remember { mutableStateOf(false) }
    var showHistoryCleared by remember { mutableStateOf(false) }
    var showLogCleared by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<ShownResult?>(null) }
    var showBanner by remember { mutableStateOf(false) }
    var banner by remember { mutableStateOf<RunStatus?>(null) }
    val refineChars = remember { intArrayOf(0) }
    var bannerAt by remember { mutableStateOf(ScreenPoint(0, 0)) }
    var lastAction by remember { mutableStateOf<Action?>(null) }
    var lastExtra by remember { mutableStateOf("") }
    var runToken by remember { mutableIntStateOf(0) }
    var flashed by remember { mutableStateOf<UiText?>(startupNote) }
    var flashToken by remember { mutableIntStateOf(if (startupNote == null) 0 else 1) }
    val trayState = rememberTrayState()
    val flashedText = flashed?.let { resolve(it) }
    val profileAdded = stringResource(Res.string.settings_profile_added)
    val profileWindow = stringResource(Res.string.settings_profile_window)
    val profileUnknown = stringResource(Res.string.app_profile_unknown)
    val profileLabel = stringResource(Res.string.app_profile_label)

    fun flash(message: UiText) {
        flashed = message
        flashToken++
    }

    fun publish(next: Settings) {
        slot.value = next
        settings = next
        uiLanguage.value = next.uiLang
    }

    // ActionRun is rebuilt on every recomposition, so the running job lives outside it.
    val runJob = remember { AtomicReference<Job?>() }
    val runs =
        ActionRun(
            job = runJob,
            graph = graph,
            runner = runner,
            scope = scope,
            slot = slot,
            profileAdded = profileAdded,
            profileWindow = profileWindow,
            profileUnknown = profileUnknown,
            profileLabel = profileLabel,
            hooks =
                ActionHooks(
                    flash = ::flash,
                    openSettings = { showSettings = true },
                    nextToken = {
                        val token = runToken + 1
                        runToken = token
                        token
                    },
                    rememberRun = { action, extra ->
                        lastAction = action
                        lastExtra = extra
                    },
                    showBanner = { visible -> showBanner = visible },
                    placeBanner = { bannerAt = it },
                    showResult = { result -> shown = result },
                    currentToken = { runToken },
                ),
        )
    val currentRuns = remember { mutableStateOf<ActionRun?>(null) }
    currentRuns.value = runs

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            graph.catalogue.refresh(graph.store, slot.value.proxy, slot.value.proxyOn)
        }
    }
    LaunchedEffect(showBanner) {
        trackBanner(visible = { showBanner }, setBanner = { banner = it }, current = runner::banner)
    }
    LaunchedEffect(Unit) {
        handleChords(
            commands = commands,
            menuOpen = { menu != null },
            busy = { runner.busy },
            flash = ::flash,
            onMenu = {
                val secretNote = secretNote(graph.secrets)
                if (secretNote != null || !hasApiKey(graph.secrets)) {
                    secretNote?.let(::flash)
                    showSettings = true
                } else {
                    captureMenu(
                        graph = graph,
                        seconds = slot.value.clipWaitSeconds,
                        menuOpen = { menu != null },
                        flash = ::flash,
                    ) { request ->
                        menu = request
                    }
                }
            },
            onRepeat = {
                val secretNote = secretNote(graph.secrets)
                if (secretNote != null || !hasApiKey(graph.secrets)) {
                    secretNote?.let(::flash)
                    showSettings = true
                } else {
                    val active = currentRuns.value
                    if (active != null) {
                        captureRepeat(
                            graph = graph,
                            seconds = slot.value.clipWaitSeconds,
                            action = lastAction,
                            extra = lastExtra,
                            menuOpen = { menu != null },
                            runs = active,
                        )
                    }
                }
            },
        )
    }

    key(language) {
        val idleTip = uiText(Res.string.app_tray_tip, settings.hotkey)
        Tray(
            icon = AppIcon,
            state = trayState,
            tooltip = flashedText?.replace('\n', ' ')?.take(240) ?: resolve(idleTip),
            onAction = { showSettings = true },
            menu = {
                Item(stringResource(Res.string.app_tray_last)) { showLast = true }
                Item(stringResource(Res.string.app_tray_history)) { showHistory = true }
                Item(stringResource(Res.string.app_tray_stats)) { showStats = true }
                Separator()
                Item(stringResource(Res.string.app_tray_editor)) { showEditor = true }
                Item(stringResource(Res.string.app_tray_settings)) { showSettings = true }
                Separator()
                Item(stringResource(Res.string.app_tray_open_log)) { openLog()?.let { flash(it) } }
                Item(stringResource(Res.string.app_tray_open_folder)) { openDataFolder()?.let { flash(it) } }
                Separator()
                Item(stringResource(Res.string.app_tray_clear_history)) {
                    showHistory = false
                    clearHistoryFile(dataDirectory())
                    graph.store.saveHistory(emptyList())
                    showHistoryCleared = true
                }
                Item(stringResource(Res.string.app_tray_clear_log)) {
                    showStats = false
                    clearLogFiles(dataDirectory())
                    showLogCleared = true
                }
                Separator()
                Item(stringResource(Res.string.app_tray_restart)) {
                    if (relaunch()) exitApplication() else flash(uiText(Res.string.app_restart_failed))
                }
                Item(stringResource(Res.string.app_tray_exit)) { exitApplication() }
            },
        )
    }
    val notice = flashedText?.takeUnless { flashed?.resource in TOOLTIP_ONLY }
    LaunchedEffect(flashToken) {
        // TrayState drops a notification nobody is collecting; the Tray above launches its collector in this frame.
        yield()
        notice?.let { trayState.sendNotification(Notification("TextTools", it)) }
        clearFlash(flashToken) { flashed = null }
    }

    menu?.let { request ->
        ActionMenuWindow(
            request = request,
            onDismiss = { menu = null },
            onRun = { action, extra, shift ->
                val selection = request.selection
                menu = null
                runs.start(action, selection, extra, shift, RunTarget(request.at, request.source, request.anchor, request.cursor))
            },
            onEditor = {
                menu = null
                showEditor = true
            },
            language = language,
        )
    }

    val open =
        OpenWindows(
            showBanner = showBanner,
            banner = banner,
            bannerAt = bannerAt,
            shown = shown,
            showSettings = showSettings,
            showEditor = showEditor,
            showHistory = showHistory,
            showLast = showLast,
            showStats = showStats,
            showHistoryCleared = showHistoryCleared,
            showLogCleared = showLogCleared,
        )
    val windowActions =
        WindowActions(
            onSave = { draft ->
                val saved = applySavedSettings(graph, draft, sentryFile, ::publish, ::flash)
                if (saved) showSettings = false
                saved
            },
            onCancelSettings = { showSettings = false },
            onCloseEditor = { showEditor = false },
            onSaved = ::flash,
            dismissShown = { shown = null },
            dismissHistory = { showHistory = false },
            dismissLast = { showLast = false },
            dismissStats = { showStats = false },
            dismissHistoryCleared = { showHistoryCleared = false },
            dismissLogCleared = { showLogCleared = false },
            copy = { text -> copyText(text, ::flash) },
            paste = { text -> scope.launch { pasteText(graph.clipboard, text, ::flash) } },
            cancelRun = runs::cancel,
            dismissAll = {
                showHistory = false
                showLast = false
                showStats = false
                showHistoryCleared = false
                showLogCleared = false
            },
        )
    toolWindows(
        open,
        graph,
        slot,
        settings,
        windowActions,
        refineChars,
        language,
    )
}

private data class OpenWindows(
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

private data class WindowActions(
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
private fun toolWindows(
    open: OpenWindows,
    graph: AppGraph,
    slot: SettingsSlot,
    settings: Settings,
    actions: WindowActions,
    refineChars: IntArray,
    language: String,
) {
    if (open.showBanner) {
        key(language, open.bannerAt) {
            BusyBanner(open.banner ?: RunStatus(RunPhase.Preparing, 0), open.bannerAt, actions.cancelRun)
        }
    }
    open.shown?.let { result ->
        key(result) {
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
        SettingsScreen(
            graph = graph,
            settings = settings,
            onSave = actions.onSave,
            onCancel = actions.onCancelSettings,
        )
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
private fun ActionMenuWindow(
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
    val width = BANNER_WIDTH.dp
    val height = BANNER_HEIGHT.dp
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
            Surface(Modifier.clickable(enabled = status.phase == RunPhase.Preparing, onClick = onCancel)) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val program = status.source
                    val heading =
                        if (program.isNullOrEmpty()) {
                            stringResource(
                                if (status.phase == RunPhase.Preparing) {
                                    Res.string.app_run_preparing
                                } else {
                                    Res.string.app_run_done
                                },
                            )
                        } else {
                            stringResource(
                                if (status.phase == RunPhase.Preparing) {
                                    Res.string.app_run_preparing_for
                                } else {
                                    Res.string.app_run_done_for
                                },
                                program,
                            )
                        }
                    Text(heading, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

private fun ownTheInstance() {
    if (System.getenv(RESTART_ENV) == "1") {
        if (!waitToOwnInstance()) exitProcess(0)
    } else {
        if (!claimFirstInstance()) exitProcess(0)
    }
}

private fun waitToOwnInstance(): Boolean {
    val deadline = System.currentTimeMillis() + 15_000
    while (true) {
        if (claimFirstInstance()) return true
        if (System.currentTimeMillis() >= deadline) return false
        Thread.sleep(200)
    }
}

private fun noteStartup(
    hotkey: String,
    repeat: String,
    registered: Boolean,
    failed: Boolean,
) {
    val line =
        if (failed) {
            "hotkey refused: $hotkey / $repeat (factory registered=$registered)"
        } else {
            "hotkey active: $hotkey / $repeat"
        }
    logLine(line)
}

private fun logLine(line: String) {
    appendLogLine(dataDirectory(), System.currentTimeMillis(), line)
}

private fun startupNote(
    graph: AppGraph,
    hotkeysOk: Boolean,
): UiText? =
    secretNote(graph.secrets) ?: when {
        !hotkeysOk -> HOTKEY_FAIL
        !hasApiKey(graph.secrets) -> NEED_KEY
        else -> null
    }

private fun closeGraph(
    graph: AppGraph,
    closed: AtomicBoolean,
) {
    if (!closed.compareAndSet(false, true)) return
    try {
        graph.close()
    } catch (error: Exception) {
        reportFailure(error)
    } finally {
        flushSentry()
    }
}

private fun copyText(
    text: String,
    flash: (UiText) -> Unit,
) {
    try {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        flash(uiText(Res.string.app_copied))
    } catch (_: Exception) {
        flash(uiText(Res.string.app_copy_failed))
    }
}

private suspend fun pasteText(
    clipboard: ClipboardProtocol,
    text: String,
    flash: (UiText) -> Unit,
) {
    // Activation polling and the settle pauses stay off the UI thread; flash runs back on the caller's thread.
    when (withContext(Dispatchers.IO) { clipboard.paste(text) }) {
        is PasteAttempt.Sent -> Unit
        PasteAttempt.ShowInWindow -> flash(NO_SOURCE)
    }
}

private fun openLog(): UiText? {
    val log = dataDirectory().resolve(LOG_FILE)
    if (!Files.isRegularFile(log)) return uiText(Res.string.app_no_log)
    return try {
        Desktop.getDesktop().open(log.toFile())
        null
    } catch (_: IOException) {
        uiText(Res.string.app_no_log)
    }
}

private fun openDataFolder(): UiText? =
    try {
        val dir = dataDirectory()
        Files.createDirectories(dir)
        Desktop.getDesktop().open(dir.toFile())
        null
    } catch (_: IOException) {
        uiText(Res.string.app_folder_failed)
    }

private fun relaunch(): Boolean =
    try {
        val builder =
            currentInstalledExe()?.let { ProcessBuilder(it.toString()) } ?: run {
                val javaBin = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString()
                val classpath = System.getProperty("java.class.path")
                ProcessBuilder(javaBin, "-cp", classpath, "dev.belyaevad.texttools.app.MainKt")
            }
        builder.directory(Path.of(System.getProperty("user.dir")).toFile())
        builder.environment()[RESTART_ENV] = "1"
        builder.start()
        true
    } catch (_: IOException) {
        false
    }

private fun readLast(): String? {
    val file = dataDirectory().resolve(LAST_FILE)
    if (!Files.isRegularFile(file)) return null
    return try {
        Files.readString(file)
    } catch (_: IOException) {
        null
    }
}

private fun readLog(): String {
    val file = dataDirectory().resolve(LOG_FILE)
    if (!Files.isRegularFile(file)) return ""
    return try {
        Files.readString(file)
    } catch (_: IOException) {
        ""
    }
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
