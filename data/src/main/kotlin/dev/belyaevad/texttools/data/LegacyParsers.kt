package dev.belyaevad.texttools.data

import dev.belyaevad.texttools.domain.Action
import dev.belyaevad.texttools.domain.AppProfile
import dev.belyaevad.texttools.domain.Factory
import dev.belyaevad.texttools.domain.HISTORY_LIMIT
import dev.belyaevad.texttools.domain.OutputLanguage
import dev.belyaevad.texttools.domain.QuickRefine
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val minuteStamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
private val secondStamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

internal fun parseActions(ini: Map<String, String>): List<Action> =
    (1..Factory.MAX_ACTIONS)
        .asSequence()
        .map { index -> index to ini["action$index.name"].orEmpty() }
        .takeWhile { (_, rawName) -> rawName.isNotEmpty() }
        .mapNotNull { (index, rawName) -> actionFromIni(ini, index, rawName) }
        .toList()

private fun actionFromIni(
    ini: Map<String, String>,
    index: Int,
    rawName: String,
): Action? {
    val rawTask = ini["action$index.task"].orEmpty()
    if (rawTask.isEmpty()) return null
    val rawId = ini["action$index.id"].orEmpty()
    val rawKey = ini["action$index.key"] ?: Factory.menuKeys.getOrElse(index - 1) { "" }
    val rawModel = ini["action$index.model"].orEmpty()
    return Action(
        factoryId = rawId.takeUnless { it.isEmpty() || it == "-" },
        name = jsonUnesc(rawName),
        icon = jsonUnesc(ini["action$index.icon"].orEmpty()),
        prefix = jsonUnesc(ini["action$index.prefix"].orEmpty()),
        task = jsonUnesc(rawTask),
        lang = ini["action$index.lang"] ?: "auto",
        styleOn = (ini["action$index.ru"] ?: "1") == "1",
        openInWindow = (ini["action$index.win"] ?: "0") == "1",
        menuKey = rawKey.takeUnless { it.isEmpty() || it == "-" },
        model = rawModel.takeUnless { it.isEmpty() || it == "-" },
        role = null,
    )
}

internal fun parseQuick(ini: Map<String, String>): List<QuickRefine> =
    (1..Factory.MAX_ACTIONS)
        .asSequence()
        .map { index -> index to ini["quick$index.label"].orEmpty() }
        .takeWhile { (_, rawLabel) -> rawLabel.isNotEmpty() }
        .mapNotNull { (index, rawLabel) ->
            val rawInstr = ini["quick$index.instr"].orEmpty()
            if (rawInstr.isEmpty()) null else QuickRefine(jsonUnesc(rawLabel), jsonUnesc(rawInstr))
        }.toList()

internal fun parseApps(ini: Map<String, String>): List<AppProfile> =
    (1..Factory.MAX_ACTIONS)
        .asSequence()
        .map { index -> index to ini["app$index.proc"]?.let(::jsonUnesc).orEmpty() }
        .takeWhile { (_, proc) -> proc.isNotEmpty() }
        .map { (index, proc) ->
            AppProfile(
                proc = proc,
                title = emptyDash(jsonUnesc(ini["app$index.title"].orEmpty())),
                name = emptyDash(jsonUnesc(ini["app$index.name"].orEmpty())),
                description = emptyDash(jsonUnesc(ini["app$index.desc"].orEmpty())),
                hint = emptyDash(jsonUnesc(ini["app$index.hint"].orEmpty())),
            )
        }.toList()

internal fun parseLangs(ini: Map<String, String>): List<OutputLanguage> =
    (1..Factory.MAX_ACTIONS)
        .asSequence()
        .map { index -> index to ini["lang$index.code"].orEmpty() }
        .takeWhile { (_, code) -> code.isNotEmpty() }
        .map { (index, code) ->
            val name = jsonUnesc(ini["lang$index.name"] ?: code)
            val rawPrompt = ini["lang$index.prompt"]
            val prompt = if (rawPrompt.isNullOrEmpty()) name else jsonUnesc(rawPrompt)
            OutputLanguage(code, name, prompt, (ini["lang$index.on"] ?: "0") == "1")
        }.toList()

/** The file is newest first. An empty file clears history; unreadable rows leave it alone. */
internal fun parseHistory(text: String): List<HistoryRecord>? {
    val nonEmpty =
        text
            .split('\n')
            .asSequence()
            .map { it.trim('\r', ' ', '\t') }
            .filter { it.isNotEmpty() }
    val newestFirst = nonEmpty.mapNotNull(::historyLine).take(HISTORY_LIMIT).toList()
    return if (newestFirst.isEmpty() && nonEmpty.any()) null else newestFirst
}

private fun historyLine(line: String): HistoryRecord? {
    val fields = line.split('|')
    val tokens = fields.getOrNull(3)?.trim()?.toIntOrNull()
    val cost = fields.getOrNull(4)?.trim()?.toDoubleOrNull()
    val at = if (fields.size >= 7) epochMillis(fields[0].trim(), seconds = false) else null
    return if (tokens == null || cost == null || at == null) {
        null
    } else {
        val known = tokens.takeIf { it > 0 }
        HistoryRecord(
            atEpochMs = at,
            actionName = jsonUnesc(fields[1]),
            model = jsonUnesc(fields[2]),
            promptTokens = known,
            completionTokens = if (known == null) null else 0,
            cost = cost.takeIf { it >= 0.0 },
            source = jsonUnesc(fields[5]),
            result = jsonUnesc(fields[6]),
        )
    }
}

/** An empty file clears the log; a file with no readable rows leaves it alone. */
internal fun parseUsage(text: String): List<UsageRecord>? {
    val nonEmpty =
        text
            .split('\n')
            .asSequence()
            .map { it.trim('\r', ' ', '\t') }
            .filter { it.isNotEmpty() }
    val out = nonEmpty.mapNotNull(::usageLine).toList()
    return if (out.isEmpty() && nonEmpty.any()) null else out
}

private fun usageLine(line: String): UsageRecord? {
    val fields = line.split('|')
    val prompt = fields.getOrNull(3)?.trim()?.toIntOrNull()
    val completion = fields.getOrNull(4)?.trim()?.toIntOrNull()
    val at = if (fields.size >= 5) epochMillis(fields[0].trim(), seconds = true) else null
    return if (prompt == null || completion == null || at == null) {
        null
    } else {
        UsageRecord(at, jsonUnesc(fields[1]), jsonUnesc(fields[2]), prompt, completion)
    }
}

private fun epochMillis(
    text: String,
    seconds: Boolean,
): Long? {
    val formatter = if (seconds) secondStamp else minuteStamp
    val parsed = runCatching { LocalDateTime.parse(text, formatter) }.getOrNull() ?: return null
    return parsed.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

private fun emptyDash(value: String): String = if (value == "-") "" else value
