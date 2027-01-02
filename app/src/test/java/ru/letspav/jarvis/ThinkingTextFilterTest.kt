package ru.letspav.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class ThinkingTextFilterTest {
    @Test
    fun removesThinkingBlockAndKeepsAnswer() {
        assertEquals("Привет! Чем помочь?", ThinkingTextFilter.clean("<think>Скрытая мысль.</think>Привет! Чем помочь?"))
    }

    @Test
    fun removesMultipleThinkingBlocksAndTheirTags() {
        assertEquals(
            "Первый ответ. Второй ответ.",
            ThinkingTextFilter.clean("<think>мысль 1</think>Первый ответ. <think>мысль 2</think>Второй ответ.")
        )
    }

    @Test
    fun removesEscapedAndWhitespaceVariantTags() {
        assertEquals(
            "Ответ готов.",
            ThinkingTextFilter.clean("&lt; think &gt;скрыто&lt; / think &gt;Ответ готов.")
        )
    }

    @Test
    fun holdsIncompleteOpeningTagUntilNextStreamUpdate() {
        assertEquals("Ответ", ThinkingTextFilter.clean("Ответ<thi"))
        assertEquals("Ответ готов.", ThinkingTextFilter.clean("Ответ<think>скрыто</think> готов."))
    }

    @Test
    fun doesNotLeakUnclosedThinkingBlock() {
        assertEquals("Видимая часть.", ThinkingTextFilter.clean("Видимая часть.<think>скрытая мысль"))
    }

    @Test
    fun preservesOrdinaryRussianWordsAndComparisons() {
        assertEquals("Мне нужно думать. 2 < 3.", ThinkingTextFilter.clean("Мне нужно думать. 2 < 3."))
    }

    @Test
    fun removesStrayClosingTag() {
        assertEquals("Готово.", ThinkingTextFilter.clean("</think>Готово."))
    }
}
