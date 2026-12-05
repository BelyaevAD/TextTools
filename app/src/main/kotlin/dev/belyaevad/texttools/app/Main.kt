package dev.belyaevad.texttools.app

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
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import dev.belyaevad.texttools.app.ui.AppIcon
import dev.belyaevad.texttools.app.ui.AppLocale
import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.applyUiLocale
import dev.belyaevad.texttools.app.ui.history.clearHistoryFile
import dev.belyaevad.texttools.app.ui.history.clearLogFiles
import dev.belyaevad.texttools.app.ui.installApplicationIcon
import dev.belyaevad.texttools.app.ui.resolve
import dev.belyaevad.texttools.app.ui.run.ActionHooks
import dev.belyaevad.texttools.app.ui.run.ActionRun
import dev.belyaevad.texttools.app.ui.run.MenuRequest
import dev.belyaevad.texttools.app.ui.run.RunAction
import dev.belyaevad.texttools.app.ui.run.RunStatus
import dev.belyaevad.texttools.app.ui.run.RunTarget
import dev.belyaevad.texttools.app.ui.run.SettingsSlot
import dev.belyaevad.texttools.app.ui.run.ShownResult
import dev.belyaevad.texttools.app.ui.run.captureMenu
import dev.belyaevad.texttools.app.ui.run.captureRepeat
import dev.belyaevad.texttools.app.ui.run.clearFlash
import dev.belyaevad.texttools.app.ui.run.completeCall
import dev.belyaevad.texttools.app.ui.run.handleChords
import dev.belyaevad.texttools.app.ui.run.toStored
import dev.belyaevad.texttools.app.ui.run.trackBanner
import dev.belyaevad.texttools.app.ui.systemFormatLocale
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.platform.win.GlobalChord
import dev.belyaevad.texttools.platform.win.ScreenPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.jetbrains.compose.resources.stringResource
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_copied
import texttools.app.generated.resources.app_editor_saved
import texttools.app.generated.resources.app_profile_label
import texttools.app.generated.resources.app_profile_unknown
import texttools.app.generated.resources.app_restart_failed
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
import java.io.IOException
import java.io.UncheckedIOException
import java.nio.file.Path
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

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
            onDispose { closeGraph(graph, closed) }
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

private class TrayShellState(
    initialSettings: Settings,
    startupNote: UiText?,
) {
    var settings by mutableStateOf(initialSettings)
    var menu by mutableStateOf<MenuRequest?>(null)
    var showSettings by mutableStateOf(false)
    var showEditor by mutableStateOf(false)
    var showHistory by mutableStateOf(false)
    var showLast by mutableStateOf(false)
    var showStats by mutableStateOf(false)
    var showHistoryCleared by mutableStateOf(false)
    var showLogCleared by mutableStateOf(false)
    var shown by mutableStateOf<ShownResult?>(null)
    var showBanner by mutableStateOf(false)
    var banner by mutableStateOf<RunStatus?>(null)
    var bannerAt by mutableStateOf(ScreenPoint(0, 0))
    var lastAction by mutableStateOf<Action?>(null)
    var lastExtra by mutableStateOf("")
    var runToken by mutableIntStateOf(0)
    var flashed by mutableStateOf<UiText?>(startupNote)
    var flashToken by mutableIntStateOf(if (startupNote == null) 0 else 1)

    fun flash(message: UiText) {
        flashed = message
        flashToken++
    }

    fun dismissAll() {
        showHistory = false
        showLast = false
        showStats = false
        showHistoryCleared = false
        showLogCleared = false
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
    val state = remember { TrayShellState(slot.value, startupNote) }
    val refineChars = remember { intArrayOf(0) }
    val trayState = rememberTrayState()
    val flashedText = state.flashed?.let { resolve(it) }
    val runJob = remember { AtomicReference<Job?>() }
    val runs = rememberActionRun(runJob, graph, runner, scope, slot, state)
    val currentRuns = remember { mutableStateOf<ActionRun?>(null) }
    currentRuns.value = runs

    ChordEffects(graph, commands, slot, runner, state, currentRuns)
    TextToolsTray(language, state, graph, trayState, flashedText)

    val notice = flashedText?.takeUnless { state.flashed?.resource in TOOLTIP_ONLY }
    LaunchedEffect(state.flashToken) {
        // TrayState drops a notification nobody is collecting; the Tray above launches its collector in this frame.
        yield()
        notice?.let { trayState.sendNotification(Notification("TextTools", it)) }
        clearFlash(state.flashToken) { state.flashed = null }
    }

    state.menu?.let { request ->
        ActionMenuWindow(
            request = request,
            onDismiss = { state.menu = null },
            onRun = { action, extra, shift ->
                val selection = request.selection
                state.menu = null
                runs.start(action, selection, extra, shift, RunTarget(request.at, request.source, request.anchor, request.cursor))
            },
            onEditor = {
                state.menu = null
                state.showEditor = true
            },
            language = language,
        )
    }

    toolWindows(
        open = state.toOpenWindows(),
        graph = graph,
        slot = slot,
        settings = state.settings,
        actions = buildWindowActions(graph, slot, sentryFile, uiLanguage, scope, state, runs),
        refineChars = refineChars,
        language = language,
    )
}

@Composable
private fun rememberActionRun(
    runJob: AtomicReference<Job?>,
    graph: AppGraph,
    runner: RunAction,
    scope: CoroutineScope,
    slot: SettingsSlot,
    state: TrayShellState,
): ActionRun =
    ActionRun(
        job = runJob,
        graph = graph,
        runner = runner,
        scope = scope,
        slot = slot,
        profileAdded = stringResource(Res.string.settings_profile_added),
        profileWindow = stringResource(Res.string.settings_profile_window),
        profileUnknown = stringResource(Res.string.app_profile_unknown),
        profileLabel = stringResource(Res.string.app_profile_label),
        hooks =
            ActionHooks(
                flash = state::flash,
                openSettings = { state.showSettings = true },
                nextToken = {
                    val token = state.runToken + 1
                    state.runToken = token
                    token
                },
                rememberRun = { action, extra ->
                    state.lastAction = action
                    state.lastExtra = extra
                },
                showBanner = { visible -> state.showBanner = visible },
                placeBanner = { state.bannerAt = it },
                showResult = { result -> state.shown = result },
                currentToken = { state.runToken },
            ),
    )

@Composable
private fun ChordEffects(
    graph: AppGraph,
    commands: Channel<GlobalChord>,
    slot: SettingsSlot,
    runner: RunAction,
    state: TrayShellState,
    currentRuns: MutableState<ActionRun?>,
) {
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            graph.catalogue.refresh(graph.store, slot.value.proxy, slot.value.proxyOn)
        }
    }
    LaunchedEffect(state.showBanner) {
        trackBanner(visible = { state.showBanner }, setBanner = { state.banner = it }, current = runner::banner)
    }
    LaunchedEffect(Unit) {
        handleChords(
            commands = commands,
            menuOpen = { state.menu != null },
            busy = { runner.busy },
            flash = state::flash,
            onMenu = {
                val note = secretNote(graph.secrets)
                if (note != null || !hasApiKey(graph.secrets)) {
                    note?.let(state::flash)
                    state.showSettings = true
                } else {
                    captureMenu(graph, slot.value.clipWaitSeconds, { state.menu != null }, state::flash) { state.menu = it }
                }
            },
            onRepeat = {
                val note = secretNote(graph.secrets)
                if (note != null || !hasApiKey(graph.secrets)) {
                    note?.let(state::flash)
                    state.showSettings = true
                } else {
                    currentRuns.value?.let { active ->
                        captureRepeat(graph, slot.value.clipWaitSeconds, state.lastAction, state.lastExtra, { state.menu != null }, active)
                    }
                }
            },
        )
    }
}

@Composable
private fun ApplicationScope.TextToolsTray(
    language: String,
    state: TrayShellState,
    graph: AppGraph,
    trayState: TrayState,
    flashedText: String?,
) {
    key(language) {
        val idleTip = uiText(Res.string.app_tray_tip, state.settings.hotkey)
        Tray(
            icon = AppIcon,
            state = trayState,
            tooltip = flashedText?.replace('\n', ' ')?.take(240) ?: resolve(idleTip),
            onAction = { state.showSettings = true },
            menu = {
                Item(stringResource(Res.string.app_tray_last)) { state.showLast = true }
                Item(stringResource(Res.string.app_tray_history)) { state.showHistory = true }
                Item(stringResource(Res.string.app_tray_stats)) { state.showStats = true }
                Separator()
                Item(stringResource(Res.string.app_tray_editor)) { state.showEditor = true }
                Item(stringResource(Res.string.app_tray_settings)) { state.showSettings = true }
                Separator()
                Item(stringResource(Res.string.app_tray_open_log)) { openLog()?.let(state::flash) }
                Item(stringResource(Res.string.app_tray_open_folder)) { openDataFolder()?.let(state::flash) }
                Separator()
                Item(stringResource(Res.string.app_tray_clear_history)) {
                    state.showHistory = false
                    clearHistoryFile(dataDirectory())
                    graph.store.saveHistory(emptyList())
                    state.showHistoryCleared = true
                }
                Item(stringResource(Res.string.app_tray_clear_log)) {
                    state.showStats = false
                    clearLogFiles(dataDirectory())
                    state.showLogCleared = true
                }
                Separator()
                Item(stringResource(Res.string.app_tray_restart)) {
                    if (relaunch()) exitApplication() else state.flash(uiText(Res.string.app_restart_failed))
                }
                Item(stringResource(Res.string.app_tray_exit)) { exitApplication() }
            },
        )
    }
}

private fun TrayShellState.toOpenWindows(): OpenWindows =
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

private fun buildWindowActions(
    graph: AppGraph,
    slot: SettingsSlot,
    sentryFile: SentryFile,
    uiLanguage: MutableState<String>,
    scope: CoroutineScope,
    state: TrayShellState,
    runs: ActionRun,
): WindowActions =
    WindowActions(
        onSave = { draft ->
            val saved =
                applySavedSettings(
                    graph,
                    draft,
                    sentryFile,
                    publish = { next ->
                        slot.value = next
                        state.settings = next
                        uiLanguage.value = next.uiLang
                    },
                    flash = state::flash,
                )
            if (saved) state.showSettings = false
            saved
        },
        onCancelSettings = { state.showSettings = false },
        onCloseEditor = { state.showEditor = false },
        onSaved = state::flash,
        dismissShown = { state.shown = null },
        dismissHistory = { state.showHistory = false },
        dismissLast = { state.showLast = false },
        dismissStats = { state.showStats = false },
        dismissHistoryCleared = { state.showHistoryCleared = false },
        dismissLogCleared = { state.showLogCleared = false },
        copy = { text -> copyText(text, state::flash) },
        paste = { text -> scope.launch { pasteText(graph.clipboard, text, state::flash) } },
        cancelRun = runs::cancel,
        dismissAll = state::dismissAll,
    )
