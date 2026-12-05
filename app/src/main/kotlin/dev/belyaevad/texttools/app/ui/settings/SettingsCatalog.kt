package dev.belyaevad.texttools.app.ui.settings

import dev.belyaevad.texttools.app.ui.run.bannerMoney
import dev.belyaevad.texttools.domain.CatalogEntry
import dev.belyaevad.texttools.domain.KnownModel
import dev.belyaevad.texttools.domain.isLoopback

internal const val MISSING = "—"

internal fun priceSlug(
    modelId: String,
    baseUrl: String,
): String {
    if ('/' in modelId) return modelId
    val url = baseUrl.lowercase()
    return when {
        "openai.com" in url -> "openai/$modelId"
        "anthropic.com" in url -> "anthropic/$modelId"
        else -> modelId
    }
}

internal fun catalogRow(
    catalog: List<CatalogEntry>,
    modelId: String,
    baseUrl: String,
): CatalogEntry? {
    val slug = priceSlug(modelId, baseUrl)
    return catalog.firstOrNull { it.id.equals(slug, ignoreCase = true) }
        ?: catalog.firstOrNull { it.id.equals(modelId, ignoreCase = true) }
        // A local model that shares a hosted model's name is not that vendor's model and has no price.
        ?: catalog.takeUnless { isLoopback(baseUrl) }?.firstOrNull { it.id.substringAfter('/').equals(modelId, ignoreCase = true) }
}

internal fun contextText(entry: CatalogEntry?): String {
    val length = entry?.contextLength
    return if (length == null || length <= 0) MISSING else groupDigits(length.toLong())
}

internal fun priceText(perToken: Double?): String {
    if (perToken == null) return MISSING
    return moneyPerMillion(perToken * 1_000_000.0)
}

internal fun moneyPerMillion(value: Double): String {
    if (value < 0.0 || value.isNaN()) return MISSING
    return bannerMoney(value)
}

internal fun groupDigits(value: Long): String {
    val digits = value.toString()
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

internal fun withRecommendation(
    current: List<KnownModel>,
    pick: RecommendedModel,
): Pair<List<KnownModel>, String?> {
    val index = if (pick.id.isEmpty()) -1 else current.indexOfFirst { it.id == pick.id }
    return when {
        pick.id.isEmpty() -> current to null
        index < 0 -> (current + KnownModel(pick.id, selected = true)) to pick.id
        current[index].selected -> current to null
        else -> current.mapIndexed { i, row -> if (i == index) row.copy(selected = true) else row } to null
    }
}
