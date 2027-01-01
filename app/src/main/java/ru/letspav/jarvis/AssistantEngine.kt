package ru.letspav.jarvis

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Boundary between the chat UI and the component that generates replies.
 * Network-backed implementations can suspend without blocking the UI thread.
 */
internal interface AssistantEngine {
    suspend fun respond(question: String): String
}

/** Current provider: reliable offline commands, with no network or API key. */
internal class LocalAssistantEngine : AssistantEngine {
    override suspend fun respond(question: String): String =
        withContext(Dispatchers.Default) { LocalCommandProcessor.reply(question) }
}

/** Central place to select the active assistant implementation. */
internal object AssistantEngineFactory {
    fun create(): AssistantEngine = LocalAssistantEngine()
}
