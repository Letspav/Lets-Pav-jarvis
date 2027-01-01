package ru.letspav.jarvis

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class ConversationRole {
    USER,
    ASSISTANT
}

internal data class ConversationTurn(
    val role: ConversationRole,
    val content: String
)

/**
 * Keeps the most recent conversation context within predictable size limits.
 * This is local preparation only; it does not send data anywhere.
 */
internal object ConversationContext {
    fun limit(
        turns: List<ConversationTurn>,
        maxTurns: Int = 12,
        maxCharacters: Int = 6_000
    ): List<ConversationTurn> {
        if (maxTurns <= 0 || maxCharacters <= 0) return emptyList()

        val result = mutableListOf<ConversationTurn>()
        var remainingCharacters = maxCharacters

        for (turn in turns.takeLast(maxTurns).asReversed()) {
            if (remainingCharacters <= 0) break
            if (turn.content.isEmpty()) continue

            val content = turn.content.takeLast(remainingCharacters)
            result.add(turn.copy(content = content))
            remainingCharacters -= content.length
        }

        return result.asReversed()
    }
}

/**
 * Boundary between the chat UI and the component that generates replies.
 * Network-backed implementations can suspend without blocking the UI thread.
 */
internal interface AssistantEngine {
    suspend fun respond(
        question: String,
        conversation: List<ConversationTurn>
    ): String
}

/** Current provider: reliable offline commands, with no network or API key. */
internal class LocalAssistantEngine : AssistantEngine {
    override suspend fun respond(
        question: String,
        conversation: List<ConversationTurn>
    ): String = withContext(Dispatchers.Default) {
        LocalCommandProcessor.reply(question)
    }
}

/** Central place to select the active assistant implementation. */
internal object AssistantEngineFactory {
    fun create(): AssistantEngine = LocalAssistantEngine()
}
