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
    fun supportsAdditionalSpokenOperatorFormsWithoutChangingOtherWords() {
        assertEquals("Получилось: 15.", LocalCommandProcessor.calculate("5 х 3"))
        assertEquals("Получилось: 15.", LocalCommandProcessor.calculate("5 умножь на 3"))
        assertEquals("Получилось: 7.", LocalCommandProcessor.calculate("10 вычти 3"))
        assertEquals("Получилось: 12.", LocalCommandProcessor.calculate("8 прибавь 4"))
        assertNull(LocalCommandProcessor.calculate("хочу поговорить"))
    }

    @Test
    fun resolvesFollowUpArithmeticUsingPreviousAssistantResult() {
        val conversation = listOf(
            ConversationTurn(ConversationRole.USER, "128 плюс 128"),
            ConversationTurn(ConversationRole.ASSISTANT, "Получилось: 256.")
        )
        assertEquals(
            "Получилось: 128.",
            LocalCommandProcessor.calculateFollowUp("а теперь раздели на два", conversation)
        )
        assertEquals(
            "Получилось: 258.",
            LocalCommandProcessor.calculateFollowUp("прибавь два", conversation)
        )
        assertNull(LocalCommandProcessor.calculateFollowUp("раздели на два", emptyList()))
    }

    @Test
    fun malformedCalculatorRequestsNeverBecomeAiPrompts() {
        assertTrue(LocalCommandProcessor.isCalculationRequest("посчитай 12 плюс"))
        assertTrue(LocalCommandProcessor.isCalculationRequest("сколько будет 12 умножить на"))
        assertEquals(
            "Не разобрал выражение. Повтори пример целиком, не добавляя лишних действий.",
            LocalCommandProcessor.reply("посчитай 12 плюс")
        )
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
            LocalCommandProcessor.calculate("9".repeat(400))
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
    fun answersCapabilityQuestionFromItsOwnPerspective() {
        val answer = LocalCommandProcessor.capabilitiesReply("Что ты умеешь?")
        assertTrue(answer!!.startsWith("Я Жора"))
        assertTrue(answer.contains("Я могу"))
        assertNull(LocalCommandProcessor.capabilitiesReply("что умею я"))
    }

    @Test
    fun routesGreetingHelpAndStatus() {
        val greeting = LocalCommandProcessor.reply("привет")
        assertTrue(greeting.contains("Жора на связи"))

        val help = LocalCommandProcessor.reply("что умеешь")
        assertTrue(help.contains("считать примеры"))
        assertTrue(help.contains("скобками"))

        val status = LocalCommandProcessor.reply("как дела")
        assertTrue(status.contains("без большой модели"))
    }

    @Test
    fun unknownCommandGetsOfflineFallback() {
        assertEquals(
            "Пока не умею это делать. Сейчас доступны дата, время и вычисления. Не буду изображать гения на пустом месте: для свободного диалога нужна локальная ИИ-модель.",
            LocalCommandProcessor.reply("включи двигатель")
        )
    }
}
