package dev.belyaevad.texttools.app.ui.run

import dev.belyaevad.texttools.app.AppGraph
import dev.belyaevad.texttools.app.dataDirectory
import dev.belyaevad.texttools.app.hasApiKey
import dev.belyaevad.texttools.app.readApiKey
import dev.belyaevad.texttools.app.reportFailure
import dev.belyaevad.texttools.app.secretNote
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_HEIGHT
import dev.belyaevad.texttools.app.ui.BANNER_OUTER_WIDTH
import dev.belyaevad.texttools.app.ui.MENU_OUTER_WIDTH
import dev.belyaevad.texttools.app.ui.ResultWidth
import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.history.ACTION_MARK
import dev.belyaevad.texttools.app.ui.menuOuterHeight
import dev.belyaevad.texttools.app.ui.resource
import dev.belyaevad.texttools.app.ui.result.RefineDelivery
import dev.belyaevad.texttools.app.ui.resultOuterHeight
import dev.belyaevad.texttools.app.ui.settings.fill
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.data.UsageRecord
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.ChatMessage
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.QuickRefine
import dev.belyaevad.texttools.domain.RunOutcome
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.Usage
import dev.belyaevad.texttools.domain.profilingModel
import dev.belyaevad.texttools.domain.searchModel
import dev.belyaevad.texttools.platform.win.GlobalChord
import dev.belyaevad.texttools.platform.win.ScreenPoint
import dev.belyaevad.texttools.platform.win.SourceSnapshot
import dev.belyaevad.texttools.platform.win.WindowBounds
import dev.belyaevad.texttools.platform.win.currentWorkAreas
import dev.belyaevad.texttools.platform.win.hasUserSource
import dev.belyaevad.texttools.platform.win.popupBeside
import dev.belyaevad.texttools.platform.win.selectionAnchor
import dev.belyaevad.texttools.platform.win.sourceSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_clipboard_busy
import texttools.app.generated.resources.app_need_key
import texttools.app.generated.resources.app_no_selection
import texttools.app.generated.resources.app_no_source
import texttools.app.generated.resources.app_nothing_to_repeat
import texttools.app.generated.resources.app_request_failed
import texttools.app.generated.resources.app_request_running
import java.awt.MouseInfo
import java.io.IOException
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicReference

internal const val TOOLTIP_MILLIS = 1_600L
internal const val BANNER_HOLD_MILLIS = 2_000L
internal const val MENU_WIDTH = MENU_OUTER_WIDTH

private val NO_SELECTION = uiText(Res.string.app_no_selection)
private val NO_SOURCE = uiText(Res.string.app_no_source)
private val NOTHING_TO_REPEAT = uiText(Res.string.app_nothing_to_repeat)
private val REQUEST_RUNNING = uiText(Res.string.app_request_running)
private val NEED_KEY = uiText(Res.string.app_need_key)
private val REQUEST_FAILED = uiText(Res.string.app_request_failed)

internal class SettingsSlot(
    initial: Settings,
) {
    @Volatile
    var value: Settings = initial
}

internal data class MenuRequest(
    val selection: String,
    val actions: List<Action>,
    val at: ScreenPoint,
    val heightPx: Int,
    val source: SourceSnapshot,
    val anchor: WindowBounds,
    val cursor: ScreenPoint,
)

// Not a data class: two runs with the same answer are still two results, so the window state resets.
internal class ShownResult(
    val title: String,
    val text: String,
    val model: String,
    val conversation: List<ChatMessage>,
    val chips: List<QuickRefine>,
    val markdown: Boolean,
    val at: ScreenPoint? = null,
)

internal data class ActionHooks(
    val flash: (UiText) -> Unit,
    val openSettings: () -> Unit,
    val nextToken: () -> Int,
    val rememberRun: (Action, String) -> Unit,
    val showBanner: (Boolean) -> Unit,
    val placeBanner: (ScreenPoint) -> Unit,
    val showResult: (ShownResult) -> Unit,
    val currentToken: () -> Int,
)

internal data class RunTarget(
    val at: ScreenPoint,
    val source: SourceSnapshot,
    val anchor: WindowBounds,
    val cursor: ScreenPoint,
)

internal class ActionRun(
    private val job: AtomicReference<Job?>,
    private val graph: AppGraph,
    private val runner: RunAction,
    private val scope: CoroutineScope,
    private val slot: SettingsSlot,
    private val profileAdded: String,
    private val profileWindow: String,
    private val profileUnknown: String,
    private val profileLabel: String,
    private val hooks: ActionHooks,
) {
    fun start(
        action: Action,
        selection: String,
        instruction: String,
        shift: Boolean,
        target: RunTarget,
    ) {
        if (runner.busy) {
            hooks.flash(REQUEST_RUNNING)
            return
        }
        val secretNote = secretNote(graph.secrets)
        if (secretNote != null || !hasApiKey(graph.secrets)) {
            hooks.flash(secretNote ?: NEED_KEY)
            hooks.openSettings()
            return
        }
        val token = hooks.nextToken()
        hooks.rememberRun(action, instruction)
        hooks.placeBanner(target.at)
        job.set(
            scope.launch {
                runBody(action, selection, instruction, shift, target, token)
            },
        )
    }

    /** Stops the running request. The busy gate and the banner clear in their finally blocks. */
    fun cancel() {
        job.get()?.cancel()
    }

    fun flash(message: UiText) = hooks.flash(message)

    private suspend fun runBody(
        action: Action,
        selection: String,
        instruction: String,
        shift: Boolean,
        target: RunTarget,
        token: Int,
    ) {
        val proc = target.source.proc
        val title = target.source.title
        val windowClass = target.source.windowClass
        try {
            val current = slot.value
            val description = profileDescription(title.trim().take(60), profileAdded, profileWindow)
            val model =
                searchModel(
                    profilingModel(current.profileModel, current.defaultModel),
                    current.baseUrl,
                )
            AppProfiler(
                apps = { graph.store.apps().ifEmpty { Factory.apps } },
                save = graph.store::saveApps,
                search = { procName, windowTitle ->
                    graph.search.notes(procName, windowTitle, current.proxy, current.proxyOn)
                },
                complete =
                    measureProviderCall(
                        kind = "profile",
                        inputChars = { proc.length + title.length },
                        onRequest = { graph.store.appendUsageEvent(it.toStored()) },
                        complete = { name, messages -> completeCall(graph, current, name, messages) },
                    ),
                background = { block -> scope.launch(Dispatchers.IO) { block() } },
                profilingModel = model,
                note = runner::note,
                onUsage = { usage ->
                    graph.store.appendUsage(
                        UsageRecord(
                            System.currentTimeMillis(),
                            profileLabel,
                            model,
                            usage.promptTokens,
                            usage.completionTokens,
                        ),
                    )
                },
            ).consider(
                proc = proc,
                title = title,
                windowClass = windowClass,
                enabled = current.appProfiling && model.isNotBlank(),
                description = description,
                addedPrefix = profileAdded,
                unknownDescription = profileUnknown,
            )
            hooks.showBanner(true)
            scope.launch(Dispatchers.IO) {
                graph.catalogue.refresh(graph.store, current.proxy, current.proxyOn)
            }
            val outcome = actionOutcome(action, selection, instruction, shift, proc, title)
            val hold = publishOutcome(action, outcome, target.anchor, target.cursor)
            if (hold && token == hooks.currentToken()) delay(BANNER_HOLD_MILLIS)
        } finally {
            if (token == hooks.currentToken()) hooks.showBanner(false)
        }
    }

    private suspend fun actionOutcome(
        action: Action,
        selection: String,
        instruction: String,
        shift: Boolean,
        proc: String,
        title: String,
    ): RunOutcome? =
        try {
            withContext(Dispatchers.IO) {
                runner.run(action, selection, instruction, shift, proc, title)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            reportFailure(error)
            null
        } catch (error: IllegalStateException) {
            reportFailure(error)
            null
        } catch (error: IllegalArgumentException) {
            reportFailure(error)
            null
        } catch (error: SQLException) {
            reportFailure(error)
            null
        }

    private fun publishOutcome(
        action: Action,
        outcome: RunOutcome?,
        anchor: WindowBounds,
        cursor: ScreenPoint,
    ): Boolean {
        when (outcome) {
            null -> {
                hooks.flash(REQUEST_FAILED)
            }

            is RunOutcome.Pasted -> {
                return true
            }

            is RunOutcome.InWindow -> {
                val chips = graph.store.quick()
                val height =
                    resultOuterHeight(outcome.conversation.isNotEmpty(), chips.isNotEmpty()).value.toInt()
                hooks.showResult(
                    ShownResult(
                        title = action.name,
                        text = outcome.text,
                        model = outcome.model,
                        conversation = outcome.conversation,
                        chips = chips,
                        markdown = slot.value.markdown,
                        at = popupBeside(anchor, ResultWidth.value.toInt(), height, currentWorkAreas(), cursor),
                    ),
                )
            }

            is RunOutcome.Failed -> {
                hooks.flash(uiText(outcome.reason.resource, outcome.httpStatus?.toString().orEmpty()))
            }

            RunOutcome.Busy -> {
                hooks.flash(REQUEST_RUNNING)
            }

            RunOutcome.NeedsKey -> {
                hooks.flash(secretNote(graph.secrets) ?: NEED_KEY)
                hooks.openSettings()
            }
        }
        return false
    }
}

internal fun profileDescription(
    shortTitle: String,
    added: String,
    window: String,
): String = if (shortTitle.isEmpty()) added else "$added ${fill(window, shortTitle)}"

internal suspend fun clearFlash(
    token: Int,
    clear: () -> Unit,
) {
    if (token == 0) return
    delay(TOOLTIP_MILLIS)
    clear()
}

internal suspend fun trackBanner(
    visible: () -> Boolean,
    setBanner: (RunStatus?) -> Unit,
    current: () -> RunStatus?,
) {
    if (!visible()) {
        setBanner(null)
        return
    }
    while (visible()) {
        setBanner(current())
        delay(100)
    }
}

internal suspend fun handleChords(
    commands: Channel<GlobalChord>,
    menuOpen: () -> Boolean,
    busy: () -> Boolean,
    flash: (UiText) -> Unit,
    onMenu: suspend () -> Unit,
    onRepeat: suspend () -> Unit,
) {
    for (chord in commands) {
        if (!menuOpen()) {
            if (busy()) {
                flash(REQUEST_RUNNING)
            } else {
                when (chord) {
                    GlobalChord.Menu -> onMenu()
                    GlobalChord.Repeat -> onRepeat()
                }
            }
        }
    }
}

internal suspend fun takeSelection(
    graph: AppGraph,
    seconds: Double,
): Pair<String, UiText?> =
    withContext(Dispatchers.IO) {
        val text = graph.clipboard.captureSeconds(seconds)
        val busy = graph.clipboard.takeBusyNotice()
        val nonText = graph.clipboard.takeNonTextWarning()
        text to
            when {
                busy -> uiText(Res.string.app_clipboard_busy)
                nonText != null -> uiText(Res.string.app_no_selection)
                else -> null
            }
    }

internal suspend fun captureMenu(
    graph: AppGraph,
    seconds: Double,
    menuOpen: () -> Boolean,
    flash: (UiText) -> Unit,
    open: (MenuRequest) -> Unit,
) {
    if (!hasUserSource(graph.watch)) {
        flash(NO_SOURCE)
        return
    }
    val source = sourceSnapshot(graph.watch)
    val caret = graph.watch.caretNow()
    val cursor = pointerNow()
    val anchor = selectionAnchor(graph.watch, caret, cursor, source.bounds)
    val (selection, warning) = takeSelection(graph, seconds)
    if (!menuOpen()) {
        if (selection.isEmpty()) {
            flash(warning ?: NO_SELECTION)
        } else {
            val actions = graph.store.actions()
            val placed = placeMenu(actions.size, anchor, cursor)
            open(MenuRequest(selection, actions, placed.first, placed.second, source, anchor, cursor))
        }
    }
}

internal suspend fun captureRepeat(
    graph: AppGraph,
    seconds: Double,
    action: Action?,
    extra: String,
    menuOpen: () -> Boolean,
    runs: ActionRun,
) {
    if (action == null) {
        runs.flash(NOTHING_TO_REPEAT)
        return
    }
    if (!hasUserSource(graph.watch)) {
        runs.flash(NO_SOURCE)
        return
    }
    val source = sourceSnapshot(graph.watch)
    val caret = graph.watch.caretNow()
    val cursor = pointerNow()
    val anchor = selectionAnchor(graph.watch, caret, cursor, source.bounds)
    val at = popupBeside(anchor, BANNER_OUTER_WIDTH, BANNER_OUTER_HEIGHT, currentWorkAreas(), cursor)
    val (selection, warning) = takeSelection(graph, seconds)
    if (!menuOpen()) {
        if (selection.isEmpty()) {
            runs.flash(warning ?: NO_SELECTION)
        } else {
            runs.start(action, selection, extra, false, RunTarget(at, source, anchor, cursor))
        }
    }
}

internal fun placeMenu(
    actionCount: Int,
    anchor: WindowBounds,
    cursor: ScreenPoint,
): Pair<ScreenPoint, Int> {
    val height = menuOuterHeight(actionCount)
    return popupBeside(anchor, MENU_WIDTH, height, currentWorkAreas(), cursor) to height
}

internal fun pointerNow(): ScreenPoint {
    val pointer = MouseInfo.getPointerInfo()?.location
    return ScreenPoint(pointer?.x ?: 0, pointer?.y ?: 0)
}

internal suspend fun completeCall(
    graph: AppGraph,
    settings: Settings,
    model: String,
    messages: List<ChatMessage>,
): Pair<String, Usage?> =
    try {
        val key = readApiKey(graph.secrets)
        graph.llm.complete(
            baseUrl = settings.baseUrl,
            apiKey = key,
            model = model,
            messages = messages,
            proxy = settings.proxy,
            proxyOn = settings.proxyOn,
        )
    } catch (cancelled: CancellationException) {
        if (cancelled is TimeoutCancellationException) reportFailure(cancelled)
        throw cancelled
    } catch (error: IOException) {
        throw error.also(::reportFailure)
    } catch (error: IllegalStateException) {
        throw error.also(::reportFailure)
    } catch (error: IllegalArgumentException) {
        throw error.also(::reportFailure)
    }

internal suspend fun rememberDelivery(
    graph: AppGraph,
    settings: Settings,
    shown: ShownResult,
    delivery: RefineDelivery,
) {
    try {
        withContext(Dispatchers.IO) {
            graph.catalogue.refresh(graph.store, settings.proxy, settings.proxyOn)
            val at = System.currentTimeMillis()
            val name = if (delivery.label.isBlank()) shown.title else "${shown.title} (${delivery.label})"
            recordRunResult(
                graph.store,
                dataDirectory(),
                RecordedRun(
                    atEpochMs = at,
                    actionName = name,
                    model = delivery.model,
                    baseUrl = settings.baseUrl,
                    source = delivery.instruction,
                    result = delivery.text,
                    usage = delivery.usage,
                    logLines =
                        listOf(
                            "$ACTION_MARK$name, model ${delivery.model}",
                            "ok, response ${delivery.text.length} characters",
                        ),
                ),
            )
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: IOException) {
        reportFailure(error)
    } catch (error: SQLException) {
        reportFailure(error)
    } catch (error: IllegalStateException) {
        reportFailure(error)
    } catch (error: IllegalArgumentException) {
        reportFailure(error)
    }
}
