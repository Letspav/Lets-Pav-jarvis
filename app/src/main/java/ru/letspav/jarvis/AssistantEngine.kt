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

/** Local provider: use the selected on-device model when available, otherwise keep offline commands. */
internal class LocalAssistantEngine : AssistantEngine {
    @Volatile
    private var modelLoaded = false

    @Volatile
    private var status = "ИИ-модель не выбрана. Доступны офлайн-команды."

    override suspend fun respond(
        question: String,
        conversation: List<ConversationTurn>
    ): String {
        if (modelLoaded) {
            val prompt = buildString {
                append("<|im_start|>system\n")
                append("Ты LET'S PAV JARVIS, русскоязычный локальный помощник. ")
                append("Отвечай естественно, по существу и учитывай историю диалога. ")
                append("Если не знаешь ответа, честно скажи об этом.\n<|im_end|>\n")
                conversation.forEach { turn ->
                    val role = if (turn.role == ConversationRole.USER) "user" else "assistant"
                    append("<|im_start|>").append(role).append("\\n")
                    append(turn.content).append("\\n<|im_end|>\\n")
                }
                append("<|im_start|>user\\n").append(question)
                append("\\n<|im_end|>\\n<|im_start|>assistant\\n")
            }
            val generated = LlamaNative.generate(prompt, 160)?.trim()
            if (!generated.isNullOrBlank()) return generated
            status = "Модель загружена, но генерация не удалась. Используются офлайн-команды."
        }
        return withContext(Dispatchers.Default) { LocalCommandProcessor.reply(question) }
    }

    suspend fun loadModel(absolutePath: String): Boolean {
        status = "Загружаю локальную модель…"
        modelLoaded = false
        val result = LlamaNative.loadModel(absolutePath) == 0
        modelLoaded = result
        status = if (result) "Локальная ИИ-модель загружена." else
            "Не удалось загрузить модель. Офлайн-команды доступны."
        return result
    }

    fun status(): String = status
}

/** Central place to select the active assistant implementation. */
internal object AssistantEngineFactory {
    fun create(): LocalAssistantEngine = LocalAssistantEngine()
}
