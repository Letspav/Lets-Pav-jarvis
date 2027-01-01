package ru.letspav.jarvis

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalCommandProcessorTest {
    @Test
    fun addsMultipliesAndSupportsSpokenCommands() {
        assertEquals("Получилось: 15.", LocalCommandProcessor.calculate("7+8"))
        assertEquals("Получилось: 1000.", LocalCommandProcessor.calculate("125*8"))
        assertEquals("Получилось: 1000.", LocalCommandProcessor.calculate("125 умножить на 8"))
        assertEquals("Получилось: 1020.", LocalCommandProcessor.calculate("сколько будет 125 умножить на 8 плюс 20"))
    }

    @Test
    fun supportsPrecedenceAndParentheses() {
        assertEquals("Получилось: 14.", LocalCommandProcessor.calculate("2+3*4"))
        assertEquals("Получилось: 20.", LocalCommandProcessor.calculate("(2+3)*4"))
        assertEquals("Получилось: -6.", LocalCommandProcessor.calculate("-(2+4)"))
    }

    @Test
    fun supportsDecimalCommaAndDivision() {
        assertEquals("Получилось: 3.5.", LocalCommandProcessor.calculate("7,0/2"))
        assertEquals("Получилось: 2.5.", LocalCommandProcessor.calculate("посчитай 10 разделить на 4"))
    }

    @Test
    fun divisionByZeroReturnsHelpfulMessage() {
        assertEquals("На ноль делить нельзя.", LocalCommandProcessor.calculate("10/0"))
        assertEquals("На ноль делить нельзя.", LocalCommandProcessor.calculate("10/(3-3)"))
    }

    @Test
    fun rejectsMalformedAndIncompleteExpressions() {
        assertNull(LocalCommandProcessor.calculate("это не пример"))
        assertNull(LocalCommandProcessor.calculate("2+"))
        assertNull(LocalCommandProcessor.calculate("2+3)"))
        assertNull(LocalCommandProcessor.calculate("(2+3"))
        assertNull(LocalCommandProcessor.calculate("2**3"))
    }

    @Test
    fun rejectsOverflowInsteadOfReturningInfinity() {
        assertEquals(
            "Слишком большое или некорректное число.",
            LocalCommandProcessor.calculate("999999999999999999999999999999999999999999999999999999999")
        )
    }

    @Test
    fun routesTimeAndDateUsingInjectedClock() {
        val fixed = LocalDateTime.of(2027, 1, 2, 9, 5)
        assertEquals("Сейчас 09:05.", LocalCommandProcessor.reply("который час", fixed))
        assertEquals("Сегодня 2 января 2027.", LocalCommandProcessor.reply("дата", fixed))
        assertEquals("Сегодня 2 января 2027.", LocalCommandProcessor.reply("какая сегодня дата", fixed))
    }

    @Test
    fun routesGreetingHelpAndStatus() {
        val greeting = LocalCommandProcessor.reply("привет")
        assertTrue(greeting.contains("Я на связи"))

        val help = LocalCommandProcessor.reply("что умеешь")
        assertTrue(help.contains("вычисления"))
        assertTrue(help.contains("скобками"))

        val status = LocalCommandProcessor.reply("как дела")
        assertTrue(status.contains("Полноценный ИИ пока не подключён"))
    }

    @Test
    fun unknownCommandGetsOfflineFallback() {
        assertEquals(
            "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель.",
            LocalCommandProcessor.reply("включи двигатель")
        )
    }
}
