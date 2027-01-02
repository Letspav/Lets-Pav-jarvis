package ru.letspav.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamingSpeechChunkerTest {
    @Test
    fun releasesSentenceAsSoonAsFollowingWhitespaceArrives() {
        val chunker = StreamingSpeechChunker()
        assertNull(chunker.takeCompleted("Первое предложение."))
        assertEquals("Первое предложение.", chunker.takeCompleted("Первое предложение. Второе"))
    }

    @Test
    fun releasesMultipleCompletedSentencesWithoutRepeatingThem() {
        val chunker = StreamingSpeechChunker()
        assertEquals(
            "Первое. Второе!",
            chunker.takeCompleted("Первое. Второе! Третье")
        )
        assertEquals("Третье.", chunker.finish("Первое. Второе! Третье."))
    }

    @Test
    fun returnsWholeAnswerWhenNoSentenceWasReleased() {
        val chunker = StreamingSpeechChunker()
        assertNull(chunker.takeCompleted("Короткий ответ"))
        assertEquals("Короткий ответ", chunker.finish("Короткий ответ"))
    }

    @Test
    fun doesNotRepeatAlreadyReleasedSentenceAtFinish() {
        val chunker = StreamingSpeechChunker()
        assertEquals("Первое.", chunker.takeCompleted("Первое. Второе"))
        assertEquals("Второе.", chunker.finish("Первое. Второе."))
    }

    @Test
    fun ignoresNonCumulativeSnapshot() {
        val chunker = StreamingSpeechChunker()
        assertEquals("Первое.", chunker.takeCompleted("Первое. Второе"))
        assertNull(chunker.takeCompleted("Изменённый текст."))
    }
}
