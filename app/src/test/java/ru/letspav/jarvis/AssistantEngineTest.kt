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
            "Пока не умею это делать. Сейчас доступны дата, время и вычисления. Не буду изображать гения на пустом месте: для свободного диалога нужна локальная ИИ-модель.",
            engine.respond("расскажи сказку", emptyList())
        )
    }

    @Test
    fun conversationContextKeepsOnlyRecentTurnsWithinLimits() {
        val turns = (1..5).map {
            ConversationTurn(ConversationRole.USER, "сообщение-$it")
        }

        val result = ConversationContext.limit(turns, maxTurns = 3, maxCharacters = 24)

        assertEquals(listOf("-3", "сообщение-4", "сообщение-5"), result.map { it.content })
    }

    @Test
    fun defaultConversationContextKeepsOnlyOneShortRecentTurn() {
        val turns = listOf(
            ConversationTurn(ConversationRole.USER, "старый вопрос"),
            ConversationTurn(ConversationRole.ASSISTANT, "старый ответ"),
            ConversationTurn(ConversationRole.USER, "последний вопрос")
        )

        val result = ConversationContext.limit(turns)

        assertEquals(1, result.size)
        assertEquals("последний вопрос", result.single().content)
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
        assertEquals("ный-вопрос", result.last().content)
    }

    @Test
    fun promptBudgetDropsOldestConversationBeforeMemory() = runBlocking {
        val turns = listOf(
            ConversationTurn(ConversationRole.USER, "old"),
            ConversationTurn(ConversationRole.ASSISTANT, "recent")
        )
        val prompt = PromptContextBudget.fit(
            memory = listOf("memory"),
            conversation = turns,
            maxPromptTokens = 12,
            tokenCount = { it.length },
            buildPrompt = { memory, history -> memory.joinToString() + history.joinToString { it.content } }
        )

        assertEquals("memoryrecent", prompt)
    }

    @Test
    fun promptBudgetDropsMemoryWhenConversationAloneIsTooLarge() = runBlocking {
        val prompt = PromptContextBudget.fit(
            memory = listOf("old-memory", "new-memory"),
            conversation = listOf(ConversationTurn(ConversationRole.USER, "question")),
            maxPromptTokens = 8,
            tokenCount = { it.length },
            buildPrompt = { memory, _ -> memory.joinToString() + "question" }
        )

        assertEquals("question", prompt)
    }

    @Test
    fun promptBudgetReturnsNullWhenRequiredPromptCannotFit() = runBlocking {
        val prompt = PromptContextBudget.fit(
            memory = emptyList(),
            conversation = emptyList(),
            maxPromptTokens = 4,
            tokenCount = { it.length },
            buildPrompt = { _, _ -> "required-question" }
        )

        assertEquals(null, prompt)
    }

    @Test
    fun conversationContextReturnsEmptyForInvalidLimits() {
        val turns = listOf(ConversationTurn(ConversationRole.USER, "привет"))

        assertEquals(emptyList<ConversationTurn>(), ConversationContext.limit(turns, maxTurns = 0))
        assertEquals(emptyList<ConversationTurn>(), ConversationContext.limit(turns, maxCharacters = 0))
    }
}
