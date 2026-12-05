package dev.belyaevad.texttools.domain

import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/** Where a finished result should land. */
enum class Delivery { Paste, Window }

/**
 * Runs one action against a caller-supplied model. The caller serialises calls.
 */
class ActionRunner(
    private val model: suspend (model: String, messages: List<ChatMessage>) -> Pair<String, Usage?>,
    private val deliver: suspend (text: String, delivery: Delivery) -> Boolean,
) {
    /** Executes the action. An empty model text does not paste and does not become history. */
    suspend fun run(
        action: Action,
        selection: String,
        customText: String,
        settings: Settings,
        languages: List<OutputLanguage>,
        sourceHint: String,
        forceWindow: Boolean,
    ): RunOutcome {
        val chosen = action.model ?: settings.defaultModel
        val system = buildInstruction(action, languages, sourceHint)
        val user = buildUserContent(action, selection, customText)
        val outcome = callModel(chosen, system, user)
        val failed = outcome.exceptionOrNull()
        return if (failed != null) {
            RunOutcome.Failed(failed.errorReason(), failed.message ?: "request failed", failed.errorHttpStatus())
        } else {
            val (raw, usage) = outcome.getOrThrow()
            deliverOutcome(action, chosen, system, user, raw.trim(), usage, forceWindow)
        }
    }

    private suspend fun callModel(
        chosen: String,
        system: String,
        user: String,
    ): Result<Pair<String, Usage?>> =
        try {
            Result.success(model(chosen, listOf(ChatMessage("system", system), ChatMessage("user", user))))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            Result.failure(error)
        } catch (error: IllegalStateException) {
            Result.failure(error)
        } catch (error: IllegalArgumentException) {
            Result.failure(error)
        }

    private suspend fun deliverOutcome(
        action: Action,
        chosen: String,
        system: String,
        user: String,
        text: String,
        usage: Usage?,
        forceWindow: Boolean,
    ): RunOutcome {
        if (text.isEmpty()) {
            return RunOutcome.Failed(ErrorReason.EMPTY_RESPONSE, "empty response")
        }
        val delivery = if (action.openInWindow || forceWindow) Delivery.Window else Delivery.Paste
        val pasted = deliver(text, delivery)
        val conversation =
            listOf(
                ChatMessage("system", system),
                ChatMessage("user", user),
                ChatMessage("assistant", text),
            )
        return if (delivery == Delivery.Window || !pasted) {
            RunOutcome.InWindow(text, chosen, usage, conversation)
        } else {
            RunOutcome.Pasted(text, chosen, usage)
        }
    }
}
