package dev.belyaevad.texttools.app.ui.run

import dev.belyaevad.texttools.app.ui.history.ACTION_MARK
import dev.belyaevad.texttools.app.ui.history.INSTRUCTION_MARK
import dev.belyaevad.texttools.data.HistoryRecord
import dev.belyaevad.texttools.data.TextToolsStore
import dev.belyaevad.texttools.data.UsageEvent
import dev.belyaevad.texttools.data.UsageRecord
import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.ActionRunner
import dev.belyaevad.texttools.domain.AppProfile
import dev.belyaevad.texttools.domain.ChatMessage
import dev.belyaevad.texttools.domain.Delivery
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.HISTORY_LIMIT
import dev.belyaevad.texttools.domain.RequestMetric
import dev.belyaevad.texttools.domain.RunOutcome
import dev.belyaevad.texttools.domain.Settings
import dev.belyaevad.texttools.domain.Usage
import dev.belyaevad.texttools.domain.buildInstruction
import dev.belyaevad.texttools.domain.buildUserContent
import dev.belyaevad.texttools.domain.costOf
import dev.belyaevad.texttools.domain.estimateTokens
import dev.belyaevad.texttools.domain.matchApp
import dev.belyaevad.texttools.platform.ClipboardProtocol
import dev.belyaevad.texttools.platform.PasteAttempt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

internal const val LAST_FILE: String = "TextTools_last.txt"
internal const val LOG_FILE: String = "TextTools.log"

internal val logTime: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault())

/** Text UW can paint. Seconds use a point and one decimal. */
enum class RunPhase { Preparing, Done }

/**
 * Token line for the progress window.
 * [approximate] is the estimate sent with the request. A finished call carries the provider counts.
 */
data class RunUsage(
    val characters: Int,
    val promptTokens: Int,
    val completionTokens: Int?,
    val cost: Double?,
    val approximate: Boolean,
)

/** A language-neutral status; Compose resolves its text. */
data class RunStatus(
    val phase: RunPhase,
    val elapsedMillis: Long,
    val usage: RunUsage? = null,
    val source: String? = null,
)

/** Elapsed time for the banner. A negative count is zero. */
fun statusSeconds(elapsedMillis: Long): String {
    val seconds = elapsedMillis.coerceAtLeast(0).toDouble() / 1000.0
    return String.format(Locale.US, "%.1f", seconds)
}

/** Thousands grouped with a space, as the old script's NumFmt. */
fun groupedCount(value: Int): String {
    val digits = value.coerceAtLeast(0).toString()
    val out = StringBuilder()
    var count = 0
    for (index in digits.indices.reversed()) {
        if (count == 3) {
            out.insert(0, ' ')
            count = 0
        }
        out.insert(0, digits[index])
        count++
    }
    return out.toString()
}

/** Dollar text for the progress window. A missing price is not passed here. */
fun bannerMoney(value: Double): String {
    val pattern =
        when {
            value >= 1.0 -> "%.2f"
            value >= 0.01 -> "%.3f"
            else -> "%.5f"
        }
    return "$" + String.format(Locale.US, pattern, value)
}

/**
 * Clock seam. [onStatus] fires when the banner text changes.
 */
class RunHooks(
    val clock: () -> Long = { System.currentTimeMillis() },
    val onStatus: (RunStatus?) -> Unit = { _ -> },
)

/**
 * Runs one action through [ActionRunner].
 * Busy ends when paste returns. The pasted text stays on the clipboard.
 * Empty model text and errors are not pasted and are not written to history.
 * This type does not read the API key. [hasKey] false returns [RunOutcome.NeedsKey]
 * and does not call the model.
 */
class RunAction(
    complete: suspend (model: String, messages: List<ChatMessage>) -> Pair<String, Usage?>,
    private val clipboard: ClipboardProtocol,
    private val store: TextToolsStore,
    private val dataDir: Path,
    private val settings: () -> Settings,
    private val hasKey: () -> Boolean,
    private val hooks: RunHooks = RunHooks(),
    private val monotonic: () -> Long = { System.nanoTime() },
    private val onRequest: (RequestMetric) -> Unit = {},
) {
    private val gate = AtomicBoolean(false)

    @Volatile
    private var phase: Phase? = null

    @Volatile
    private var measuredInput: Int = 0

    @Volatile
    private var measuredExtra: Int = 0

    @Volatile
    private var reported: Usage? = null

    @Volatile
    private var pricedModel: String = ""

    private val runner = ActionRunner(measureCall(complete), ::deliver)

    /** True from the start of [run] until paste has returned and the result is stored. */
    val busy: Boolean
        get() = gate.get()

    /**
     * Preparing text with a live clock, or done text with the clock stopped.
     * Null before a call and after a failure.
     */
    fun banner(nowMillis: Long = hooks.clock()): RunStatus? {
        val current = phase ?: return null
        return RunStatus(
            current.phase,
            current.frozenMillis ?: (nowMillis - current.startedAt).coerceAtLeast(0),
            current.usage,
            current.source,
        )
    }

    /**
     * Runs [action]. [shift] or [Action.openInWindow] shows a window.
     * A paste that does not land returns [RunOutcome.InWindow] as well.
     * A second call while [busy] returns [RunOutcome.Busy].
     * [instruction] is the extra field. Blank adds nothing.
     * [proc] and [title] select the source hint through [matchApp].
     */
    suspend fun run(
        action: Action,
        selection: String,
        instruction: String,
        shift: Boolean,
        proc: String,
        title: String,
    ): RunOutcome {
        if (!gate.compareAndSet(false, true)) return RunOutcome.Busy
        var completed = false
        return try {
            val outcome =
                if (!hasKey()) {
                    RunOutcome.NeedsKey
                } else {
                    executeRun(action, selection, instruction, shift, proc, title)
                }
            completed = true
            outcome
        } catch (cancelled: CancellationException) {
            appendLogLine(dataDir, hooks.clock(), "cancelled")
            throw cancelled
        } finally {
            if (!completed) hide()
            gate.set(false)
        }
    }

    @Suppress("LongParameterList")
    private suspend fun executeRun(
        action: Action,
        selection: String,
        instruction: String,
        shift: Boolean,
        proc: String,
        title: String,
    ): RunOutcome {
        val current = settings()
        val extra = instruction.trim()
        measuredInput = selection.length
        measuredExtra = extra.length
        reported = null
        val profile = matchApp(profiles(), proc, title)
        val hint = profile?.hint.orEmpty()
        val source = profile?.takeIf { it.hint.isNotEmpty() }?.name?.takeIf { it.isNotEmpty() }
        val languages = store.languages().ifEmpty { Factory.languages }
        val system = buildInstruction(action, languages, hint)
        val user = buildUserContent(action, selection, extra)
        val estimated = estimateTokens(system + "\n" + user)
        val modelName = action.model ?: current.defaultModel
        pricedModel = modelName
        showPreparing(
            hooks.clock(),
            RunUsage(
                characters = system.length + user.length,
                promptTokens = estimated,
                completionTokens = null,
                cost = costOf(priceEntry(store.prices()?.body, modelName, current.baseUrl), estimated, 0),
                approximate = true,
            ),
            source,
        )
        val outcome = runner.run(action, selection, extra, current, languages, hint, shift)
        handleOutcome(outcome, action, selection, extra, shift, current.baseUrl)
        return outcome
    }

    @Suppress("LongParameterList")
    private fun handleOutcome(
        outcome: RunOutcome,
        action: Action,
        selection: String,
        extra: String,
        shift: Boolean,
        baseUrl: String,
    ) {
        when (outcome) {
            is RunOutcome.Pasted -> {
                recordCompletedRun(
                    store,
                    dataDir,
                    hooks.clock(),
                    action,
                    selection,
                    extra,
                    shift,
                    baseUrl,
                    outcome.text,
                    outcome.model,
                    outcome.usage,
                )
            }

            is RunOutcome.InWindow -> {
                recordCompletedRun(
                    store,
                    dataDir,
                    hooks.clock(),
                    action,
                    selection,
                    extra,
                    shift,
                    baseUrl,
                    outcome.text,
                    outcome.model,
                    outcome.usage,
                )
            }

            is RunOutcome.Failed -> {
                appendLogLine(dataDir, hooks.clock(), "failed: ${outcome.message}")
                hide()
            }

            RunOutcome.Busy, RunOutcome.NeedsKey -> {
                hide()
            }
        }
    }

    /** Measures only the provider call, not clipboard delivery. */
    private fun measureCall(
        call: suspend (String, List<ChatMessage>) -> Pair<String, Usage?>,
    ): suspend (String, List<ChatMessage>) -> Pair<String, Usage?> =
        measureProviderCall(
            kind = "action",
            inputChars = { measuredInput },
            extraChars = { measuredExtra },
            clock = hooks.clock,
            monotonic = monotonic,
            onStart = { pricedModel = it },
            onUsage = { reported = it },
            onRequest = onRequest,
            complete = call,
        )

    /** One line in the run log. Profiling uses this for the lookup. */
    fun note(line: String) {
        appendLogLine(dataDir, hooks.clock(), line)
    }

    private suspend fun deliver(
        text: String,
        delivery: Delivery,
    ): Boolean {
        // An answer that arrived after cancel is dropped; a paste already past this line finishes.
        currentCoroutineContext().ensureActive()
        showDone(hooks.clock())
        if (delivery == Delivery.Window) return true
        return when (clipboard.paste(text, captured = true)) {
            is PasteAttempt.Sent -> true
            PasteAttempt.ShowInWindow -> false
        }
    }

    private fun profiles(): List<AppProfile> {
        val stored = store.apps()
        if (stored.isEmpty()) return Factory.apps
        return stored
    }

    private fun showPreparing(
        at: Long,
        usage: RunUsage,
        source: String?,
    ) {
        phase = Phase(RunPhase.Preparing, at, null, usage, source)
        hooks.onStatus(banner(at))
    }

    private fun showDone(at: Long) {
        val started = phase?.startedAt ?: at
        val previous = phase?.usage
        val actual = reported
        val line =
            if (actual == null) {
                previous
            } else {
                val modelName = pricedModel
                RunUsage(
                    characters = previous?.characters ?: 0,
                    promptTokens = actual.promptTokens,
                    completionTokens = actual.completionTokens,
                    cost = requestCost(store.prices()?.body, modelName, settings().baseUrl, actual),
                    approximate = false,
                )
            }
        phase = Phase(RunPhase.Done, started, (at - started).coerceAtLeast(0), line, phase?.source)
        hooks.onStatus(banner(at))
    }

    private fun hide() {
        phase = null
        hooks.onStatus(null)
    }
}

@Suppress("LongParameterList")
private fun recordCompletedRun(
    store: TextToolsStore,
    dataDir: Path,
    at: Long,
    action: Action,
    selection: String,
    extra: String,
    shift: Boolean,
    baseUrl: String,
    text: String,
    model: String,
    usage: Usage?,
) {
    val note =
        buildString {
            append(ACTION_MARK)
            append(action.name)
            if (extra.isNotEmpty()) append(INSTRUCTION_MARK)
            if (shift) append(" (Shift: into window)")
            append(", selected ")
            append(selection.length)
            append(" characters, model ")
            append(model)
        }
    val logLines =
        buildList {
            add(note)
            add("ok, response ${text.length} characters")
            if (usage != null) {
                add("spend: prompt ${usage.promptTokens}, completion ${usage.completionTokens} tokens, model $model")
            }
            add("action finished")
        }
    recordRunResult(
        store = store,
        dataDir = dataDir,
        entry =
            RecordedRun(
                atEpochMs = at,
                actionName = action.name,
                model = model,
                baseUrl = baseUrl,
                source = selection,
                result = text,
                usage = usage,
                logLines = logLines,
            ),
    )
}

internal fun RequestMetric.toStored(): UsageEvent =
    UsageEvent(atEpochMs, kind, model, outcome, inputChars, extraChars, outputChars, durationMs, promptTokens, completionTokens)

/** Writes the latest delivered text to [LAST_FILE], ignoring [IOException] so disk errors never break runs. */
internal fun writeLastFile(
    dataDir: Path,
    text: String,
) {
    try {
        Files.createDirectories(dataDir)
        Files.writeString(dataDir.resolve(LAST_FILE), text, StandardCharsets.UTF_8)
    } catch (_: IOException) {
        return
    }
}

/** Appends one timestamped line to [LOG_FILE], ignoring [IOException] so logging never breaks runs or hotkeys. */
internal fun appendLogLine(
    dataDir: Path,
    at: Long,
    line: String,
) {
    try {
        Files.createDirectories(dataDir)
        val stamp = logTime.format(Instant.ofEpochMilli(at))
        Files.writeString(
            dataDir.resolve(LOG_FILE),
            "$stamp  $line\n",
            StandardCharsets.UTF_8,
            StandardOpenOption.CREATE,
            StandardOpenOption.APPEND,
        )
    } catch (_: IOException) {
        return
    }
}

/** Wraps a provider call to record monotonic duration, character counts, tokens, and outcome. */
@Suppress("LongParameterList")
internal fun measureProviderCall(
    kind: String,
    inputChars: () -> Int,
    extraChars: () -> Int = { 0 },
    clock: () -> Long = { System.currentTimeMillis() },
    monotonic: () -> Long = { System.nanoTime() },
    onStart: (String) -> Unit = {},
    onUsage: (Usage?) -> Unit = {},
    onRequest: (RequestMetric) -> Unit,
    complete: suspend (String, List<ChatMessage>) -> Pair<String, Usage?>,
): suspend (String, List<ChatMessage>) -> Pair<String, Usage?> =
    { model, messages ->
        onStart(model)
        val started = monotonic()
        val at = clock()
        var output = 0
        var usage: Usage? = null
        var outcome = "failure"
        try {
            val answer = complete(model, messages)
            output = answer.first.trim().length
            usage = answer.second
            onUsage(usage)
            outcome = if (output == 0) "failure" else "success"
            answer
        } catch (cancelled: CancellationException) {
            outcome = "cancelled"
            throw cancelled
        } finally {
            onRequest(
                RequestMetric(
                    atEpochMs = at,
                    kind = kind,
                    model = model,
                    outcome = outcome,
                    inputChars = inputChars(),
                    extraChars = extraChars(),
                    outputChars = output,
                    durationMs = ((monotonic() - started) / 1_000_000).coerceAtLeast(0),
                    promptTokens = usage?.promptTokens,
                    completionTokens = usage?.completionTokens,
                ),
            )
        }
    }

/** Data persisted after a completed action or refine delivery. */
internal data class RecordedRun(
    val atEpochMs: Long,
    val actionName: String,
    val model: String,
    val baseUrl: String,
    val source: String,
    val result: String,
    val usage: Usage?,
    val logLines: List<String>,
)

/** Stores history, optional token usage, [LAST_FILE], and [LOG_FILE] lines for one completed run. */
internal fun recordRunResult(
    store: TextToolsStore,
    dataDir: Path,
    entry: RecordedRun,
) {
    val row =
        HistoryRecord(
            atEpochMs = entry.atEpochMs,
            actionName = entry.actionName,
            model = entry.model,
            promptTokens = entry.usage?.promptTokens,
            completionTokens = entry.usage?.completionTokens,
            cost = requestCost(store.prices()?.body, entry.model, entry.baseUrl, entry.usage),
            source = entry.source,
            result = entry.result,
        )
    store.saveHistory((listOf(row) + store.history()).take(HISTORY_LIMIT))
    entry.usage?.let { usage ->
        store.appendUsage(
            UsageRecord(entry.atEpochMs, entry.actionName, entry.model, usage.promptTokens, usage.completionTokens),
        )
    }
    writeLastFile(dataDir, entry.result)
    for (line in entry.logLines) {
        appendLogLine(dataDir, entry.atEpochMs, line)
    }
}

private class Phase(
    val phase: RunPhase,
    val startedAt: Long,
    val frozenMillis: Long?,
    val usage: RunUsage?,
    val source: String?,
)
