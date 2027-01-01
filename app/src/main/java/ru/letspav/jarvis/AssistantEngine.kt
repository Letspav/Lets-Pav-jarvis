package ru.letspav.jarvis

/**
 * Boundary between the chat UI and the component that generates replies.
 * Future AI providers can implement this interface without changing the UI.
 */
internal interface AssistantEngine {
    fun respond(question: String): String
}

/** Current provider: reliable offline commands, with no network or API key. */
internal class LocalAssistantEngine : AssistantEngine {
    override fun respond(question: String): String = LocalCommandProcessor.reply(question)
}

/** Central place to select the active assistant implementation. */
internal object AssistantEngineFactory {
    fun create(): AssistantEngine = LocalAssistantEngine()
}
