package ru.letspav.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkingTextFilterTest {
    @Test
    fun removesThinkingBlockAndKeepsAnswer() {
        assertEquals(
            "Привет! Чем помочь?",
            ThinkingTextFilter.clean("<think>Сначала обдумаю вопрос.</think>Привет! Чем помочь?")
        )
    }

    @Test
    fun removesMultipleThinkingBlocksAndTheirTags() {
        assertEquals(
            "Первый ответ. Второй ответ.",
            ThinkingTextFilter.clean(
                "<think>мысль 1</think>Первый ответ. <think>мысль 2</think>Второй ответ."
            )
        )
    }

    @Test
    fun holdsIncompleteOpeningTagUntilNextChunk() {
        assertEquals("Ответ", ThinkingTextFilter.clean("Ответ<thi"))
        assertEquals(
            "Ответ готов.",
            ThinkingTextFilter.clean("Ответ<think>скрытая мысль</think> готов.")
        )
    }

    @Test
    fun removesIncompleteThinkingBlockWithoutLeakingItsContent() {
        assertEquals("Видимая часть.", ThinkingTextFilter.clean("Видимая часть.<think>скрытая мысль"))
    }

    @Test
    fun matchingIsCaseInsensitiveAndOrdinaryComparisonsRemain() {
        assertEquals(
            "2 < 3, ответ: четыре.",
            ThinkingTextFilter.clean("2 < 3, <THINK>служебный текст</THINK>ответ: четыре.")
        )
    }

    @Test
    fun removesStrayClosingTag() {
        assertEquals("Готово.", ThinkingTextFilter.clean("</think>Готово."))
    }
}
