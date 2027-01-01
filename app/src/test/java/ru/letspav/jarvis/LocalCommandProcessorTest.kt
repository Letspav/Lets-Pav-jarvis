package ru.letspav.jarvis

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalCommandProcessorTest {
    @Test
    fun addsAndMultipliesNumbers() {
        assertEquals("Получилось: 15.", LocalCommandProcessor.calculate("7+8"))
        assertEquals("Получилось: 1000.", LocalCommandProcessor.calculate("125*8"))
        assertEquals("Получилось: 1000.", LocalCommandProcessor.calculate("125 умножить на 8"))
    }

    @Test
    fun supportsDecimalCommaAndDivision() {
        assertEquals("Получилось: 3.5.", LocalCommandProcessor.calculate("7,0/2"))
    }

    @Test
    fun divisionByZeroReturnsHelpfulMessage() {
        assertEquals("На ноль делить нельзя.", LocalCommandProcessor.calculate("10/0"))
    }

    @Test
    fun invalidExpressionDoesNotProduceAResult() {
        assertNull(LocalCommandProcessor.calculate("это не пример"))
    }

    @Test
    fun routesTimeAndDateUsingInjectedClock() {
        val fixed = LocalDateTime.of(2027, 1, 2, 9, 5)
        assertEquals("Сейчас 09:05.", LocalCommandProcessor.reply("который час", fixed))
        assertEquals("Сегодня 2 января 2027.", LocalCommandProcessor.reply("дата", fixed))
    }

    @Test
    fun unknownCommandGetsOfflineFallback() {
        assertEquals(
            "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и простые вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель.",
            LocalCommandProcessor.reply("включи двигатель")
        )
    }
}
