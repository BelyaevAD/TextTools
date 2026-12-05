package dev.belyaevad.texttools.domain

private val uselessNeedles =
    listOf(
        "embed",
        "whisper",
        "tts",
        "dall-e",
        "moderation",
        "audio",
        "realtime",
        "transcribe",
        "image",
        "sora",
        "babbage",
        "davinci",
        "codex",
        "search-preview",
        "computer-use",
        "guard",
    )

/** True when the id is not a chat model. The needle list matches ModelIsUseless. */
fun modelIsUseless(id: String): Boolean = uselessNeedles.any { id.lowercase().contains(it) }

/** A new address replaces the list and clears ticks. */
fun replaceModels(ids: List<String>): List<KnownModel> =
    ids
        .filterNot(::modelIsUseless)
        .distinct()
        .sorted()
        .map { KnownModel(it, selected = false) }

/** The same address merges. A ticked model stays even if the provider dropped it. */
fun mergeModels(
    current: List<KnownModel>,
    fetched: List<String>,
): List<KnownModel> {
    val selected = current.filter { it.selected }.map { it.id }.toSet()
    val fresh = fetched.filterNot(::modelIsUseless).toSet()
    return (selected + fresh).distinct().sorted().map { KnownModel(it, selected = it in selected) }
}

private val recommendations: Map<String, List<Pair<String, String>>> =
    mapOf(
        "openai" to listOf("mech" to "gpt-4.1-nano", "main" to "gpt-4.1-mini", "deep" to "gpt-4.1", "alt" to "gpt-5.6-luna"),
        "openrouter" to
            listOf(
                "mech" to "qwen/qwen3.7-flash",
                "main" to "openai/gpt-5.6-luna",
                "deep" to "anthropic/claude-sonnet-5",
                "alt" to "deepseek/deepseek-v4-pro",
            ),
        "anthropic" to
            listOf("mech" to "claude-haiku-4-5", "main" to "claude-sonnet-5", "deep" to "claude-opus-5", "alt" to "claude-sonnet-4-6"),
        "google" to
            listOf(
                "mech" to "gemini-3.5-flash-lite",
                "main" to "gemini-3.5-flash",
                "deep" to "gemini-3.6-flash",
                "alt" to "gemini-3.1-flash-lite",
            ),
        "deepseek" to listOf("main" to "deepseek-chat", "deep" to "deepseek-reasoner"),
        "mistral" to
            listOf(
                "mech" to "mistral-small-latest",
                "main" to "mistral-medium-latest",
                "deep" to "mistral-large-latest",
                "alt" to "ministral-8b-latest",
            ),
        "xai" to listOf("main" to "grok-4.3", "deep" to "grok-4.5", "alt" to "grok-4.20"),
        "ollama" to listOf("mech" to "qwen3:1.7b", "main" to "qwen3:4b", "deep" to "gemma3:4b", "alt" to "phi4-mini"),
    )

/** Role slug for a provider. An empty role stays empty. A missing role falls back to main. */
fun roleModel(
    role: String,
    baseUrl: String,
): String {
    if (role.isEmpty()) return ""
    val rows = recommendations[providerOf(baseUrl)].orEmpty()
    return rows.firstOrNull { it.first == role }?.second
        ?: rows.firstOrNull { it.first == "main" }?.second.orEmpty()
}

/** Retargets factory ids from the seed roles. A copy with a new id is left alone. */
fun retarget(
    actions: List<Action>,
    baseUrl: String,
): List<Action> {
    val seed = Factory.actions.associateBy { it.factoryId }
    return actions.map { action ->
        val source = action.factoryId?.let { seed[it] } ?: return@map action
        val model = roleModel(source.role.orEmpty(), baseUrl)
        action.copy(model = model.ifEmpty { null })
    }
}

/** A copy of a factory action must not keep the original id. */
fun duplicateFactory(action: Action): Action = action.copy(factoryId = null)
