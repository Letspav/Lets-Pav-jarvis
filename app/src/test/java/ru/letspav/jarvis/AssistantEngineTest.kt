package ru.letspav.jarvis

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantEngineTest {
    @Test
    fun localEngineKeepsOfflineCommandsWorking() = runBlocking {
        val engine: AssistantEngine = AssistantEngineFactory.create()

        assertEquals("Получилось: 35.", engine.respond("5*7", emptyList()))
        assertEquals(
            "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель.",
            engine.respond("расскажи сказку", emptyList())
        )
    }

    @Test
    fun conversationContextKeepsOnlyRecentTurnsWithinLimits() {
        val turns = (1..5).map {
            ConversationTurn(ConversationRole.USER, "сообщение-$it")
        }

        val result = ConversationContext.limit(turns, maxTurns = 3, maxCharacters = 24)

        assertEquals(listOf("е-3", "сообщение-4", "сообщение-5"), result.map { it.content })
    }

    @Test
    fun conversationContextTruncatesLongTurnToCharacterBudget() {
        val turns = listOf(
            ConversationTurn(ConversationRole.USER, "старое"),
            ConversationTurn(ConversationRole.ASSISTANT, "ответ"),
            ConversationTurn(ConversationRole.USER, "очень-длинный-вопрос")
        )

        val result = ConversationContext.limit(turns, maxTurns = 12, maxCharacters = 10)

        assertEquals(10, result.sumOf { it.content.length })
        assertEquals("ый-вопрос", result.last().content)
    }

    @Test
    fun conversationContextReturnsEmptyForInvalidLimits() {
        val turns = listOf(ConversationTurn(ConversationRole.USER, "привет"))

        assertEquals(emptyList<ConversationTurn>(), ConversationContext.limit(turns, maxTurns = 0))
        assertEquals(emptyList<ConversationTurn>(), ConversationContext.limit(turns, maxCharacters = 0))
    }
}
