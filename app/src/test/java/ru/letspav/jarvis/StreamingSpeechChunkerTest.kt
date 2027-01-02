package ru.letspav.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertEquals("Первое.", chunker.takeCompleted("Первое. Второе! Третье"))
        assertEquals("Второе!", chunker.takeCompleted("Первое. Второе! Третье"))
        assertEquals("Третье.", chunker.finish("Первое. Второе! Третье."))
    }

    @Test
    fun releasesLongClauseAtCommaBeforeSentenceEnds() {
        val chunker = StreamingSpeechChunker()
        val snapshot = "Это достаточно длинная первая часть ответа, а продолжение ещё генерируется"
        assertEquals("Это достаточно длинная первая часть ответа,", chunker.takeCompleted(snapshot))
    }

    @Test
    fun releasesLongSentenceAtWordBoundaryWithoutWaitingForPunctuation() {
        val chunker = StreamingSpeechChunker()
        val first = "Это длинный ответ модели который продолжает объяснять важную мысль без точки"
        val chunk = chunker.takeCompleted(first)
        assertTrue(chunk != null && chunk.length in 24..40)
        val remainder = chunker.finish(first) ?: ""
        assertEquals(first, listOfNotNull(chunk, remainder).joinToString(" "))
    }

    @Test
    fun returnsWholeAnswerWhenNoChunkWasReleased() {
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
    @Test
    fun doesNotLoseRemainderWhenSnapshotEndsWithWhitespace() {
        val chunker = StreamingSpeechChunker()
        val snapshot = "Это первая достаточно длинная часть ответа модели и здесь ещё есть продолжение   "
        val first = chunker.takeCompleted(snapshot)
        val finalText = snapshot.trimEnd() + " которое должно быть произнесено полностью."
        val remainder = chunker.finish(finalText)
        assertEquals(finalText, listOfNotNull(first, remainder).joinToString(" "))
    }

}
