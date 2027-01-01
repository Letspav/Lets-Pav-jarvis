package ru.letspav.jarvis

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Handles commands that can be answered without network access.
 * The clock is injectable so date/time routing can be tested deterministically.
 */
internal object LocalCommandProcessor {
    fun reply(question: String, now: LocalDateTime = LocalDateTime.now()): String {
        val normalized = question.lowercase(Locale.ROOT).trim()
        val nowTime = now.format(DateTimeFormatter.ofPattern("HH:mm"))
        val today = now.toLocalDate().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))

        calculate(normalized)?.let { return it }

        return when {
            "который час" in normalized || "сколько времени" in normalized || normalized == "время" ->
                "Сейчас $nowTime."
            "какое сегодня число" in normalized || "какая сегодня дата" in normalized ||
                normalized == "дата" || "сегодняшняя дата" in normalized ->
                "Сегодня $today."
            "привет" in normalized || "здравствуй" in normalized ->
                "Привет! Я на связи. Могу сообщить дату и время, решить пример с несколькими действиями и рассказать о своих командах."
            "как дела" in normalized ->
                "Работаю штатно. Офлайн-команды готовы. Полноценный ИИ пока не подключён."
            "помощь" in normalized || "что умеешь" in normalized || "какие команды" in normalized ->
                "Пока я умею сообщать время и дату, считать примеры с несколькими действиями и скобками, принимать голосовой ввод и озвучивать ответы. Например: сколько будет 125 умножить на 8 плюс 20."
            else ->
                "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель."
        }
    }

    internal fun calculate(question: String): String? {
        val expressionText = question.lowercase(Locale.ROOT).trim()
            .replace(Regex("""^(сколько будет|посчитай|вычисли|реши пример|реши)\s*"""), "")
            .replace(Regex("""\s+умножить\s+на\s+"""), "*")
            .replace(Regex("""\s+умножить\s+"""), "*")
            .replace(Regex("""\s+разделить\s+на\s+"""), "/")
            .replace(Regex("""\s+разделить\s+"""), "/")
            .replace(Regex("""\s+плюс\s+"""), "+")
            .replace(Regex("""\s+минус\s+"""), "-")
            .replace(',', '.')
            .replace('×', '*')
            .replace('х', '*')
            .replace('x', '*')
            .replace(Regex("""[=?]"""), "")
            .trim()

        return try {
            val parser = ArithmeticParser(expressionText)
            val result = parser.parse()
            if (!result.isFinite()) return "Слишком большое или некорректное число."
            val formatted = String.format(Locale.US, "%.6f", result).trimEnd('0').trimEnd('.')
            "Получилось: $formatted."
        } catch (_: NumberFormatException) {
            "Слишком большое или некорректное число."
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: ArithmeticException) {
            "На ноль делить нельзя."
        }
    }

    /**
     * Small recursive-descent parser: parentheses, unary signs and normal
     * arithmetic precedence. It never evaluates user text as executable code.
     */
    private class ArithmeticParser(private val source: String) {
        private var position = 0

        fun parse(): Double {
            require(source.isNotBlank()) { "Empty expression" }
            val value = parseExpression()
            skipSpaces()
            require(position == source.length) { "Unexpected character" }
            return value
        }

        private fun parseExpression(): Double {
            var value = parseTerm()
            while (true) {
                skipSpaces()
                value = when {
                    consume('+') -> value + parseTerm()
                    consume('-') -> value - parseTerm()
                    else -> return value
                }
            }
        }

        private fun parseTerm(): Double {
            var value = parseFactor()
            while (true) {
                skipSpaces()
                value = when {
                    consume('*') -> value * parseFactor()
                    consume('/') -> {
                        val divisor = parseFactor()
                        if (divisor == 0.0) throw ArithmeticException("Division by zero")
                        value / divisor
                    }
                    else -> return value
                }
            }
        }

        private fun parseFactor(): Double {
            skipSpaces()
            if (consume('+')) return parseFactor()
            if (consume('-')) return -parseFactor()
            if (consume('(')) {
                val value = parseExpression()
                skipSpaces()
                require(consume(')')) { "Missing closing parenthesis" }
                return value
            }

            val start = position
            var hasDigit = false
            while (position < source.length && source[position].isDigit()) {
                position++
                hasDigit = true
            }
            if (position < source.length && source[position] == '.') {
                position++
                while (position < source.length && source[position].isDigit()) {
                    position++
                    hasDigit = true
                }
            }
            require(hasDigit) { "Expected a number" }
            val number = source.substring(start, position).toDouble()
            if (!number.isFinite()) throw NumberFormatException("Number is outside the supported range")
            return number
        }

        private fun consume(char: Char): Boolean {
            if (position < source.length && source[position] == char) {
                position++
                return true
            }
            return false
        }

        private fun skipSpaces() {
            while (position < source.length && source[position].isWhitespace()) position++
        }
    }
}
