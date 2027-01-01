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
                "Привет! Я на связи. Могу сообщить дату и время, решить простой пример и рассказать о своих командах."
            "как дела" in normalized ->
                "Работаю штатно. Офлайн-команды готовы. Полноценный ИИ пока не подключён."
            "помощь" in normalized || "что умеешь" in normalized || "какие команды" in normalized ->
                "Пока я умею сообщать время и дату, считать простые примеры, принимать голосовой ввод и озвучивать ответы. Например, скажи: 125 умножить на 8."
            else ->
                "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и простые вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель."
        }
    }

    internal fun calculate(question: String): String? {
        val spokenExpression = question.lowercase(Locale.ROOT).trim()
            .replace(Regex("""\\s+умножить\\s+на\\s+"""), "*")
            .replace(Regex("""\\s+разделить\\s+на\\s+"""), "/")
            .replace(Regex("""\\s+плюс\\s+"""), "+")
            .replace(Regex("""\\s+минус\\s+"""), "-")
        val expression = Regex("""^(-?\d+(?:[.,]\d+)?)\s*([+*/×хx-])\s*(-?\d+(?:[.,]\d+)?)$""")
        val match = expression.matchEntire(spokenExpression) ?: return null
        val left = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val operator = match.groupValues[2]
        val right = match.groupValues[3].replace(',', '.').toDoubleOrNull() ?: return null

        val result = when (operator) {
            "+" -> left + right
            "-" -> left - right
            "*", "×", "х", "x" -> left * right
            "/" -> {
                if (right == 0.0) return "На ноль делить нельзя."
                left / right
            }
            else -> return null
        }

        val formatted = String.format(Locale.US, "%.4f", result).trimEnd('0').trimEnd('.')
        return "Получилось: $formatted."
    }
}
