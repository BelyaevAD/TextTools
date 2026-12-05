package dev.belyaevad.texttools.domain

/** Effective proxy. A missing checkbox means the URL is in force. A cleared checkbox means direct. */
fun effectiveProxy(
    proxy: String,
    proxyOn: Boolean?,
): String = if (proxyOn == false) "" else proxy.trim()

/** Accepts the six curl schemes. A bare host:port becomes http. */
fun normalizeProxy(raw: String): String {
    var value = raw.trim()
    if (value.startsWith("\"") && value.endsWith("\"") && value.length >= 2) {
        value = value.substring(1, value.length - 1)
    }
    if (value.isEmpty()) return ""
    require(!(value.contains('"') || value.contains('\n') || value.contains('\r'))) {
        "invalid proxy: quotes or line breaks"
    }
    val known = listOf("http://", "https://", "socks4://", "socks4a://", "socks5://", "socks5h://")
    val low = value.lowercase()
    return if (known.any { low.startsWith(it) }) {
        value
    } else {
        require(!value.contains("://")) {
            "invalid proxy scheme: use http://, https://, socks4://, socks4a://, socks5:// or socks5h://"
        }
        "http://$value"
    }
}

/** Loopback targets skip the proxy, including IPv6 localhost. Only the exact host counts; an unparsable URL is not loopback. */
fun isLoopback(url: String): Boolean {
    val host =
        try {
            java.net.URI(url.trim()).host
        } catch (_: java.net.URISyntaxException) {
            null
        }
    return host?.lowercase() in LOOPBACK_HOSTS
}

private val LOOPBACK_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")

/** Clipboard wait clamped to the AHK range of 0.2–5 seconds. */
fun clipWaitSeconds(value: Double): Double = value.coerceIn(0.2, 5.0)

/** Eight dropdown addresses. ProviderOf may recognise more hosts than this list. */
fun providerUrls(): List<Pair<String, String>> =
    listOf(
        "https://api.openai.com/v1" to "openai",
        "https://openrouter.ai/api/v1" to "openrouter",
        "https://api.anthropic.com/v1" to "anthropic",
        "https://generativelanguage.googleapis.com/v1beta/openai" to "google",
        "https://api.deepseek.com/v1" to "deepseek",
        "https://api.mistral.ai/v1" to "mistral",
        "https://api.x.ai/v1" to "xai",
        "http://localhost:11434/v1" to "ollama",
    )

/** Host substring detector. Do not narrow it to the eight dropdown URLs. */
fun providerOf(baseUrl: String): String {
    val url = baseUrl.lowercase()
    return when {
        "openrouter.ai" in url -> "openrouter"
        "api.openai.com" in url -> "openai"
        "anthropic.com" in url -> "anthropic"
        "generativelanguage" in url || "googleapis.com" in url -> "google"
        "deepseek.com" in url -> "deepseek"
        "mistral.ai" in url -> "mistral"
        "api.x.ai" in url -> "xai"
        "localhost" in url || "127.0.0.1" in url || ":11434" in url -> "ollama"
        else -> ""
    }
}

/** Title-specific profiles match before a generic process row. */
fun matchApp(
    apps: List<AppProfile>,
    proc: String,
    title: String,
): AppProfile? {
    if (proc.isEmpty()) return null
    val same = apps.filter { it.proc.equals(proc, ignoreCase = true) }
    return same.firstOrNull { it.title.isNotEmpty() && title.contains(it.title, ignoreCase = true) }
        ?: same.firstOrNull { it.title.isEmpty() }
}

/**
 * Rough token count used before the provider answers.
 * ASCII-heavy text is about 4 characters per token. Other text is about 2.
 * A sample of the first 4000 characters sets the mix. Matches the old script's EstTokens.
 */
fun estimateTokens(text: String): Int {
    val count = text.length
    if (count == 0) return 0
    val sample = if (count > 4000) text.substring(0, 4000) else text
    val ascii = sample.count { it.code < 128 }
    val share = ascii.toDouble() / sample.length
    return kotlin.math.round((count * share / 4.0) + (count * (1.0 - share) / 2.0)).toInt()
}

/** Cost estimate. Null when the catalogue has no price, never a fake zero. */
fun costOf(
    entry: CatalogEntry?,
    promptTokens: Int,
    completionTokens: Int,
): Double? {
    val prompt = entry?.promptPerToken
    val completion = entry?.completionPerToken
    return if (prompt == null || completion == null) {
        null
    } else {
        promptTokens * prompt + completionTokens * completion
    }
}
