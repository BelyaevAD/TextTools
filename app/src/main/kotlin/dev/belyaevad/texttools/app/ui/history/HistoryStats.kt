package dev.belyaevad.texttools.app.ui.history

import dev.belyaevad.texttools.app.ui.run.bannerMoney
import dev.belyaevad.texttools.app.ui.settings.groupDigits
import dev.belyaevad.texttools.data.UsageEvent
import dev.belyaevad.texttools.data.UsageRecord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Words the statistics document needs. [stamp] is already formatted, or empty. */
@Suppress("LongParameterList")
internal data class StatsPhrases(
    val heading: String,
    val runsTitle: String,
    val byLog: String,
    val actionColumn: String,
    val runsColumn: String,
    val usageTitle: String,
    val usageEmpty: String,
    val byModel: String,
    val modelColumn: String,
    val requestsColumn: String,
    val promptColumn: String,
    val answerColumn: String,
    val totalColumn: String,
    val costColumn: String,
    val priceUnknown: String,
    val totalLabel: String,
    val estimate: String,
    val catalogue: String,
    val stamp: String,
    val invoice: String,
    val unknownNote: String,
    val eventTitle: String,
    val failedColumn: String,
    val cancelledColumn: String,
    val inputColumn: String,
    val outputColumn: String,
    val timeColumn: String,
    val meanColumn: String,
    val maxColumn: String,
    val eventNote: String,
    val speedColumn: String,
)

/**
 * Markdown for the statistics window.
 * Action runs come from [log]. Token rows sum [usage] by model and ask [price] for the sum.
 * A null or negative price is [StatsPhrases.priceUnknown], and the total then ends with ` +`.
 */
internal fun statsDocument(
    log: String,
    usage: List<UsageRecord>,
    phrases: StatsPhrases,
    price: (model: String, promptTokens: Int, completionTokens: Int) -> Double?,
): String {
    val runs = actionRuns(log)
    val spend = modelSpend(usage, price)
    return buildString {
        append("# ")
        append(phrases.heading)
        append("\n\n## ")
        append(phrases.runsTitle)
        append("\n\n")
        append(phrases.byLog)
        append("\n\n| ")
        append(phrases.actionColumn)
        append(" | ")
        append(phrases.runsColumn)
        append(" |\n|---|---:|\n")
        for (run in runs) {
            append("| ")
            append(run.name)
            append(" | ")
            append(run.count)
            append(" |\n")
        }
        if (spend.isEmpty()) {
            append("\n## ")
            append(phrases.usageTitle)
            append("\n\n")
            append(phrases.usageEmpty)
            append("\n")
        } else {
            appendModelTable(phrases, spend)
        }
    }
}

/** Request statistics without localized log markers. */
internal fun usageDocument(
    events: List<UsageEvent>,
    phrases: StatsPhrases,
): String {
    val totals =
        events
            .groupBy { it.model }
            .map { (model, rows) ->
                ModelUsage(
                    model,
                    rows.size,
                    rows.count { it.outcome == "failure" },
                    rows.count { it.outcome == "cancelled" },
                    rows.sumOf { it.inputChars.toLong() + it.extraChars },
                    rows.sumOf { it.outputChars.toLong() },
                    rows.sumOf { it.durationMs },
                    rows.maxOf { it.durationMs },
                    rows.sumOf { it.promptTokens?.toLong() ?: 0L },
                    rows.sumOf { it.completionTokens?.toLong() ?: 0L },
                    tokenText(rows),
                )
            }.sortedByDescending { it.totalMs }
    return buildString {
        appendUsageHeader(events, phrases)
        for (row in totals) {
            append("| ${row.model} | ${row.count} | ${row.failed} | ${row.cancelled} | ")
            append("${groupDigits(row.inputChars)} | ${groupDigits(row.outputChars)} | ")
            append("${milliseconds(row.totalMs)} | ${groupDigits(row.totalMs / row.count)} | ${groupDigits(row.maxMs)} | ")
            append("${row.tokens} | ")
            append(String.format(Locale.US, "%.1f/s", row.outputChars * 1000.0 / row.totalMs.coerceAtLeast(1)))
            append(" |\n")
        }
        appendUsageTotalRow(events, phrases)
        append("\n> ${phrases.eventNote}\n")
    }
}

private fun StringBuilder.appendUsageHeader(
    events: List<UsageEvent>,
    phrases: StatsPhrases,
) {
    append("# ${phrases.eventTitle}\n\n")
    if (events.isNotEmpty()) {
        val clock = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        append(clock.format(Instant.ofEpochMilli(events.minOf { it.atEpochMs })))
        append(" – ")
        append(clock.format(Instant.ofEpochMilli(events.maxOf { it.atEpochMs })))
        append("\n\n")
    }
    append("| ${phrases.modelColumn} | ${phrases.requestsColumn} | ${phrases.failedColumn} | ${phrases.cancelledColumn} | ")
    append("${phrases.inputColumn} | ${phrases.outputColumn} | ${phrases.timeColumn} | ")
    append("${phrases.meanColumn} | ${phrases.maxColumn} | ${phrases.totalColumn} | ${phrases.speedColumn} |\n")
    append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n")
}

private fun StringBuilder.appendUsageTotalRow(
    events: List<UsageEvent>,
    phrases: StatsPhrases,
) {
    if (events.isEmpty()) return
    val totalMs = events.sumOf { it.durationMs }
    val output = events.sumOf { it.outputChars.toLong() }
    append("| **${phrases.totalLabel}** | **${events.size}** | **${events.count { it.outcome == "failure" }}** | ")
    append(
        "**${events.count { it.outcome == "cancelled" }}** | **${groupDigits(
            events.sumOf { it.inputChars.toLong() + it.extraChars },
        )}** | ",
    )
    append("**${groupDigits(output)}** | **${milliseconds(totalMs)}** | **${groupDigits(totalMs / events.size)}** | ")
    append("**${groupDigits(events.maxOf { it.durationMs })}** | ")
    append("**${tokenText(events)}** | ")
    append("**${String.format(Locale.US, "%.1f/s", output * 1000.0 / totalMs.coerceAtLeast(1))}** |\n")
}

private data class ModelUsage(
    val model: String,
    val count: Int,
    val failed: Int,
    val cancelled: Int,
    val inputChars: Long,
    val outputChars: Long,
    val totalMs: Long,
    val maxMs: Long,
    val promptTokens: Long,
    val completionTokens: Long,
    val tokens: String,
)

private fun tokenText(rows: List<UsageEvent>): String {
    if (rows.none { it.promptTokens != null || it.completionTokens != null }) return DASH
    return groupDigits(rows.sumOf { (it.promptTokens ?: 0).toLong() + (it.completionTokens ?: 0).toLong() })
}

private fun milliseconds(value: Long): String = String.format(Locale.US, "%.1f s", value / 1000.0)

private data class ModelSpend(
    val model: String,
    val requests: Int,
    val promptTokens: Long,
    val completionTokens: Long,
    val cost: Double?,
)

private data class TokenAcc(
    val requests: Int,
    val prompt: Long,
    val completion: Long,
)

private fun modelSpend(
    usage: List<UsageRecord>,
    price: (model: String, promptTokens: Int, completionTokens: Int) -> Double?,
): List<ModelSpend> {
    val totals = linkedMapOf<String, TokenAcc>()
    val order =
        buildList {
            for (row in usage) {
                val current = totals[row.model]
                if (current == null) {
                    add(row.model)
                    totals[row.model] = TokenAcc(1, row.promptTokens.toLong(), row.completionTokens.toLong())
                } else {
                    totals[row.model] =
                        TokenAcc(
                            current.requests + 1,
                            current.prompt + row.promptTokens,
                            current.completion + row.completionTokens,
                        )
                }
            }
        }
    return order
        .map { model ->
            val acc = totals.getValue(model)
            ModelSpend(model, acc.requests, acc.prompt, acc.completion, priced(model, acc, price))
        }.sortedByDescending { it.promptTokens + it.completionTokens }
}

private fun priced(
    model: String,
    acc: TokenAcc,
    price: (model: String, promptTokens: Int, completionTokens: Int) -> Double?,
): Double? {
    val withinRange = acc.prompt <= Int.MAX_VALUE && acc.completion <= Int.MAX_VALUE
    val cost = if (withinRange) price(model, acc.prompt.toInt(), acc.completion.toInt()) else null
    return if (cost != null && cost.isFinite() && cost >= 0.0) cost else null
}

private const val BOLD_JOIN = "** | **"
private const val DASH = "—"

private fun StringBuilder.appendModelTable(
    phrases: StatsPhrases,
    spend: List<ModelSpend>,
) {
    append("\n## ")
    append(phrases.byModel)
    append("\n\n| ")
    append(phrases.modelColumn)
    append(" | ")
    append(phrases.requestsColumn)
    append(" | ")
    append(phrases.promptColumn)
    append(" | ")
    append(phrases.answerColumn)
    append(" | ")
    append(phrases.totalColumn)
    append(" | ")
    append(phrases.costColumn)
    append(" |\n|---|---:|---:|---:|---:|---:|\n")
    var requests = 0
    var prompt = 0L
    var completion = 0L
    var grand = 0.0
    var unknown = false
    for (row in spend) {
        requests += row.requests
        prompt += row.promptTokens
        completion += row.completionTokens
        val cost = row.cost
        if (cost == null) unknown = true else grand += cost
        appendModelRow(row, cost, phrases.priceUnknown)
    }
    val totalMoney = bannerMoney(grand) + if (unknown) " +" else ""
    appendModelFooter(phrases, requests, prompt, completion, totalMoney, unknown)
}

private fun StringBuilder.appendModelRow(
    row: ModelSpend,
    cost: Double?,
    priceUnknown: String,
) {
    append("| ")
    append(row.model)
    append(" | ")
    append(row.requests)
    append(" | ")
    append(groupDigits(row.promptTokens))
    append(" | ")
    append(groupDigits(row.completionTokens))
    append(" | ")
    append(groupDigits(row.promptTokens + row.completionTokens))
    append(" | ")
    append(if (cost == null) priceUnknown else bannerMoney(cost))
    append(" |\n")
}

@Suppress("LongParameterList")
private fun StringBuilder.appendModelFooter(
    phrases: StatsPhrases,
    requests: Int,
    prompt: Long,
    completion: Long,
    totalMoney: String,
    unknown: Boolean,
) {
    append("| **")
    append(phrases.totalLabel)
    append(BOLD_JOIN)
    append(requests)
    append(BOLD_JOIN)
    append(groupDigits(prompt))
    append(BOLD_JOIN)
    append(groupDigits(completion))
    append(BOLD_JOIN)
    append(groupDigits(prompt + completion))
    append(BOLD_JOIN)
    append(totalMoney)
    append("** |\n\n> ")
    append(phrases.estimate)
    append(" ")
    append(phrases.catalogue)
    if (phrases.stamp.isNotEmpty()) {
        append(" ")
        append(phrases.stamp)
    }
    append(" ")
    append(phrases.invoice)
    append("\n")
    if (unknown) {
        append("\n> ")
        append(phrases.unknownNote)
        append("\n")
    }
}
