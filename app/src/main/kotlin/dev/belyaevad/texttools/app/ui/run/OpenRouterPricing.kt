package dev.belyaevad.texttools.app.ui.run

import dev.belyaevad.texttools.domain.CatalogEntry
import dev.belyaevad.texttools.domain.Usage
import dev.belyaevad.texttools.domain.costOf

/** Cost of one call. Null when [usage] or the catalogue price is missing. */
internal fun requestCost(
    body: String?,
    model: String,
    baseUrl: String,
    usage: Usage?,
): Double? {
    val tokens = usage ?: return null
    return costOf(priceEntry(body, model, baseUrl), tokens.promptTokens, tokens.completionTokens)
}

internal fun priceEntry(
    body: String?,
    model: String,
    baseUrl: String,
): CatalogEntry? {
    if (body.isNullOrEmpty() || model.contains('"') || model.contains('\\')) return null
    val slug = priceSlug(model, baseUrl)
    val quoted = "\"$slug\""
    var from = 0
    var entry: CatalogEntry? = null
    while (entry == null && from < body.length) {
        val at = body.indexOf(quoted, from)
        if (at < 0) {
            from = body.length
        } else if (isIdKey(body, at)) {
            entry = pricesAfter(body, slug, at)
            from = body.length
        } else {
            from = at + quoted.length
        }
    }
    return entry
}

private fun pricesAfter(
    body: String,
    slug: String,
    at: Int,
): CatalogEntry? {
    val next = body.indexOf("\"id\"", at + 4).let { if (it < 0) body.length else it }
    val pricing = pricingSlice(body.substring(at, next))
    val prompt = pricing?.let { numberAfter(it, "prompt") }
    val completion = pricing?.let { numberAfter(it, "completion") }
    return if (prompt != null && completion != null) CatalogEntry(slug, prompt, completion, null) else null
}

private fun pricingSlice(slice: String): String? {
    val pricingAt = slice.indexOf("\"pricing\"")
    if (pricingAt < 0) return null
    val endBrace = slice.indexOf('}', pricingAt)
    return if (endBrace < 0) slice.substring(pricingAt) else slice.substring(pricingAt, endBrace)
}

internal fun catalogEntries(body: String?): List<CatalogEntry> {
    if (body.isNullOrBlank()) return emptyList()
    var from = 0
    val marks =
        buildList {
            while (from < body.length) {
                val at = body.indexOf("\"id\"", from)
                if (at < 0) break
                val id = jsonStringFieldAt(body, at + 4)
                if (!id.isNullOrEmpty()) add(id to at)
                from = at + 4
            }
        }
    return marks.mapIndexed { index, (id, at) ->
        val end = marks.getOrNull(index + 1)?.second ?: body.length
        val slice = body.substring(at, end)
        val pricing = pricingSlice(slice)
        CatalogEntry(
            id = id,
            promptPerToken = pricing?.let { numberAfter(it, "prompt") },
            completionPerToken = pricing?.let { numberAfter(it, "completion") },
            contextLength = numberAfter(slice, "context_length")?.toInt(),
        )
    }
}

private fun skipJsonSpace(
    body: String,
    from: Int,
): Int {
    var index = from
    while (index < body.length && body[index].isWhitespace()) index++
    return index
}

private fun jsonUnescape(next: Char): Char =
    when (next) {
        'n' -> '\n'
        'r' -> '\r'
        't' -> '\t'
        '"' -> '"'
        '\\' -> '\\'
        else -> next
    }

private fun jsonStringFieldAt(
    body: String,
    from: Int,
): String? {
    var index = skipJsonSpace(body, from)
    val validColon = index < body.length && body[index] == ':'
    index = if (validColon) skipJsonSpace(body, index + 1) else body.length
    if (!validColon || index >= body.length || body[index] != '"') return null
    index++
    val out = StringBuilder()
    var result: String? = null
    while (result == null && index < body.length) {
        val char = body[index]
        when {
            char == '\\' && index + 1 < body.length -> {
                out.append(jsonUnescape(body[index + 1]))
                index += 2
            }

            char == '"' -> {
                result = out.toString()
            }

            else -> {
                out.append(char)
                index++
            }
        }
    }
    return result
}

private fun isIdKey(
    body: String,
    valueStart: Int,
): Boolean {
    var index = valueStart - 1
    while (index >= 0 && body[index].isWhitespace()) index--
    val hasColon = index >= 0 && body[index] == ':'
    if (hasColon) {
        index--
        while (index >= 0 && body[index].isWhitespace()) index--
    }
    return hasColon && index >= 3 && body.regionMatches(index - 3, "\"id\"", 0, 4)
}

internal fun numberAfter(
    slice: String,
    key: String,
): Double? {
    val keyAt = slice.indexOf("\"$key\"")
    var index = if (keyAt >= 0) keyAt + key.length + 2 else slice.length
    while (index < slice.length && (slice[index].isWhitespace() || slice[index] == ':')) index++
    return when {
        index >= slice.length || slice.startsWith("null", index) -> {
            null
        }

        slice[index] == '"' -> {
            val end = slice.indexOf('"', index + 1)
            if (end < 0) null else slice.substring(index + 1, end).toDoubleOrNull()
        }

        else -> {
            val end =
                slice.indexOfAny(charArrayOf(',', '}', ' ', '\n', '\r', '\t'), index).let { found ->
                    if (found < 0) slice.length else found
                }
            slice.substring(index, end).toDoubleOrNull()
        }
    }
}

private fun priceSlug(
    model: String,
    baseUrl: String,
): String {
    if ('/' in model) return model
    val url = baseUrl.lowercase()
    return when {
        "openai.com" in url -> "openai/$model"
        "anthropic.com" in url -> "anthropic/$model"
        else -> model
    }
}
