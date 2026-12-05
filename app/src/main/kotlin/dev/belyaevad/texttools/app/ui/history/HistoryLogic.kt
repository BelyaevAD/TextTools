package dev.belyaevad.texttools.app.ui.history

import dev.belyaevad.texttools.app.ui.run.LOG_FILE
import dev.belyaevad.texttools.app.ui.run.bannerMoney
import dev.belyaevad.texttools.app.ui.settings.groupDigits
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Copy, paste, and close passed through to [dev.belyaevad.texttools.app.ui.result.ResultWindow].
 * The history table calls [onCopy] with the selected result.
 */
data class ResultHooks(
    val onCopy: (String) -> Unit,
    val onPaste: (String) -> Unit,
    val onClose: () -> Unit,
)

/** One action name and how many times the log recorded it. */
internal data class ActionRun(
    val name: String,
    val count: Int,
)

private const val DASH = "—"
private const val SNIP_AT = 60
internal const val ACTION_MARK = "action: "
private const val CUSTOM_MARK = " (custom)"
internal const val INSTRUCTION_MARK = " (+instruction)"
private const val HISTORY_FILE = "TextTools_history.txt"
private const val LOG_OLD_FILE = "TextTools.log.old"

private val hourClock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val dayClock: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM HH:mm")
private val catalogueClock: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

/**
 * Time cell. [today] in [zone] is drawn as HH:mm. Any other day is dd.MM HH:mm.
 */
internal fun historyClock(
    atEpochMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    today: LocalDate = LocalDate.now(zone),
): String {
    val moment = Instant.ofEpochMilli(atEpochMs).atZone(zone)
    val clock = if (moment.toLocalDate() == today) hourClock else dayClock
    return moment.format(clock)
}

/** One line, at most 60 characters, with an ellipsis when the source was longer. */
internal fun historySnip(text: String): String {
    val flat = text.replace('\r', ' ').replace('\n', ' ').trim()
    if (flat.length <= SNIP_AT) return flat
    return flat.substring(0, SNIP_AT) + "…"
}

/** Token cell. A missing usage, or a sum of zero, is a dash. Otherwise the sum, grouped. */
internal fun historyTokens(
    prompt: Int?,
    completion: Int?,
): String {
    val sum = if (prompt == null && completion == null) 0L else (prompt ?: 0).toLong() + (completion ?: 0).toLong()
    return if (sum == 0L) DASH else groupDigits(sum)
}

/** Cost cell. A missing or negative price is a dash. Zero is a money amount. */
internal fun historyMoney(cost: Double?): String {
    if (cost == null || !cost.isFinite() || cost < 0.0) return DASH
    return bannerMoney(cost)
}

/** Model cell. An empty id is a dash. */
internal fun historyModel(model: String): String = if (model.isEmpty()) DASH else model

/**
 * Counts `action: ` lines in [log]. The name ends at `, selected ` or `, model `.
 * ` (custom)` and ` (+instruction)` are removed. ` (Shift: into window)` stays.
 * The highest count comes first. Equal counts keep the order they first appeared.
 */
internal fun actionRuns(log: String): List<ActionRun> {
    val counts =
        buildMap {
            for (line in log.split('\n')) {
                val at = line.indexOf(ACTION_MARK)
                if (at < 0) continue
                val raw = line.substring(at + ACTION_MARK.length).substringBeforeLast(", model ").substringBeforeLast(", selected ")
                val name = raw.trim().replace(CUSTOM_MARK, "").replace(INSTRUCTION_MARK, "")
                put(name, (this[name] ?: 0) + 1)
            }
        }
    return counts.map { (name, count) -> ActionRun(name, count) }.sortedByDescending { it.count }
}

/** Catalogue time as dd.MM.yyyy HH:mm in [zone]. */
internal fun catalogueStamp(
    epochMs: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String = catalogueClock.withZone(zone).format(Instant.ofEpochMilli(epochMs))

/**
 * Deletes `TextTools_history.txt` in [directory] when that path is a file.
 * `TextTools_last.txt` stays. Stored history rows stay for the caller to replace.
 */
fun clearHistoryFile(directory: Path) {
    deleteQuiet(directory.resolve(HISTORY_FILE))
}

/**
 * Deletes `TextTools.log` and `TextTools.log.old` in [directory] when each path is a file.
 */
fun clearLogFiles(directory: Path) {
    deleteQuiet(directory.resolve(LOG_FILE))
    deleteQuiet(directory.resolve(LOG_OLD_FILE))
}

private fun deleteQuiet(path: Path) {
    try {
        if (Files.isRegularFile(path)) Files.delete(path)
    } catch (_: IOException) {
        return
    }
}
