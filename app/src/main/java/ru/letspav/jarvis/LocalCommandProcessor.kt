package ru.letspav.jarvis

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Handles commands that can be answered without network access.
 * The clock is injectable so date/time routing can be tested deterministically.
 */
internal object LocalCommandProcessor {
    /** Extracts an explicit remember command, accepting space, colon or comma separators. */
    internal fun rememberFactFromCommand(question: String): String? {
        val trimmed = question.trim()
        if (trimmed.length < 7 || !trimmed.regionMatches(0, "запомни", 0, 7, ignoreCase = true)) return null
        if (trimmed.length > 7 && !trimmed[7].isWhitespace() && trimmed[7] != ':' && trimmed[7] != ',') return null
        val fact = trimmed.substring(7).trimStart(' ', '\t', ':', ',').trim().trimEnd('.', '!')
        return fact.takeIf { it.isNotBlank() }
    }

    fun capabilitiesReply(question: String, memory: List<String> = emptyList()): String? {
        val normalized = question.lowercase(Locale.ROOT).trim()
            .replace(Regex("[!?.,]+$"), "")
            .replace(Regex("\\s+"), " ")

        // Жора's own name is fixed application identity, not a model-generated fact.
        if (normalized in setOf("как тебя зовут", "как тебя называть", "твое имя", "твоё имя", "кто ты")) {
            return "Меня зовут Жора. Я локальный помощник в LET'S PAV JARVIS."
        }

        // Personal facts must never be guessed by a small language model. Answer
        // identity questions deterministically before inference can invent details.
        val asksAboutAssistantResidence =
            Regex("""\bты\b.*\b(живешь|живёшь|находишься)\b|\b(живешь|живёшь|находишься)\b.*\bты\b""")
                .containsMatchIn(normalized) ||
                Regex(
                    """\\b(откуда ты|ты откуда|из какого ты города|ты из какого города)\\b"""
                ).containsMatchIn(normalized) ||
                normalized in setOf(
                    "где живешь", "где живёшь", "твой адрес",
                    "ты откуда", "откуда ты", "из какого ты города",
                    "ты из какого города", "где ты живешь", "где ты живёшь"
                )
        val asksAboutAssistantAgeOrPassport =
            Regex("""(сколько|какой).*тебе.*лет|тебе.*лет""").containsMatchIn(normalized) ||
                normalized in setOf(
                    "какой у тебя возраст", "у тебя есть паспорт", "у тебя паспорт есть",
                    "ты человек", "у тебя есть семья"
                )
        val asksAboutAssistantBiography =
            Regex(
                """\b(твоя\s+фамилия|как(ая|ой)\s+у\s+тебя\s+фамилия|у\s+тебя\s+есть\s+фамилия|где\s+ты\s+родился|в\s+каком\s+городе\s+ты\s+родился|когда\s+ты\s+родился|в\s+каком\s+году\s+ты\s+родился|твоя\s+дата\s+рождения|год\s+твоего\s+рождения)\b"""
            ).containsMatchIn(normalized) ||
                Regex("""\b(ты\s+родился\s+в\s+\d{4}|тебе\s+\d+\s+лет)\b""")
                    .containsMatchIn(normalized)
        if (asksAboutAssistantResidence) {
            return "Я Жора, локальный помощник в LET'S PAV JARVIS. Работаю прямо на этом телефоне, поэтому у меня нет человеческого города или места рождения."
        }
        if (asksAboutAssistantAgeOrPassport || asksAboutAssistantBiography) {
            return "Я программа, у меня нет человеческой биографии. Так что вопрос забавный, но немного глупый. Давай лучше о чём-нибудь полезном."
        }

        val asksAboutUserPersonalFacts =
            Regex(
                """\b(где\s+я\s+(живу|проживаю|нахожусь)|я\s+(живу|проживаю)\s+где|(?:в\s+каком|из\s+какого)\s+городе\s+(?:я\s+)?(?:живу|нахожусь|проживаю)|я\s+из\s+какого\s+города|откуда\s+я)\b"""
            ).containsMatchIn(normalized) ||
                Regex(
                    """\b(сколько\s+мне(?:\s+лет)?|как\s+меня\s+зовут|кем\s+я\s+работаю|где\s+я\s+работаю|какой\s+у\s+меня\s+адрес|мой\s+адрес|мой\s+город|мой\s+возраст|моя\s+работа|где\s+находится\s+мой\s+дом)\b"""
                ).containsMatchIn(normalized) ||
                normalized in setOf(
                    "мой адрес", "какой у меня адрес", "сколько мне лет", "сколько мне",
                    "какой у меня возраст", "у меня есть паспорт", "где находится мой дом",
                    "мой город", "как меня зовут", "кем я работаю", "где я работаю"
                )
        if (asksAboutUserPersonalFacts) {
            val asksForName = normalized in setOf("как меня зовут", "мое имя", "моё имя")
            if (asksForName) {
                val savedName = memory.asReversed().firstNotNullOfOrNull { fact ->
                    Regex("""(?:меня зовут|мо[её] имя)\s+([^.!?,\n]+)""", RegexOption.IGNORE_CASE)
                        .find(fact)?.groupValues?.get(1)?.trim()
                }
                if (!savedName.isNullOrBlank()) return "Тебя зовут $savedName."
            }
            return "Я не знаю этого достоверно. Не буду угадывать твой адрес, место жительства, возраст или личные данные. Сообщай такие сведения только если сам считаешь нужным."
        }

        if (normalized in setOf("кто тебя создал", "кто тебя разработал", "кто твой создатель")) {
            return "Я локальный помощник Жора в приложении LET'S PAV JARVIS. Меня разработали для этого приложения; я не человек и не обладаю собственной биографией."
        }
        val asksAboutCapabilities = normalized in setOf(
            "что ты умеешь", "что умеешь", "что ты можешь", "что можешь",
            "какие у тебя возможности", "расскажи что ты умеешь", "чем ты можешь помочь"
        )
        if (!asksAboutCapabilities) return null
        return "Я Жора, локальный помощник на этом телефоне. Я могу вести короткий диалог с загруженной ИИ-моделью, считать примеры, а также отвечать голосом и принимать голосовой ввод, если он включён."
    }

    fun reply(question: String, now: LocalDateTime = LocalDateTime.now()): String {
        val normalized = question.lowercase(Locale.ROOT).trim()
        val nowTime = now.format(DateTimeFormatter.ofPattern("HH:mm"))
        val today = now.toLocalDate().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))

        calculate(normalized)?.let { return it }
        if (isCalculationRequest(normalized)) {
            return "Не разобрал выражение. Повтори пример целиком, не добавляя лишних действий."
        }

        return when {
            "который час" in normalized || "сколько времени" in normalized || normalized == "время" ->
                "Сейчас $nowTime."
            "какое сегодня число" in normalized || "какая сегодня дата" in normalized ||
                normalized == "дата" || "сегодняшняя дата" in normalized ->
                "Сегодня $today."
            "привет" in normalized || "здравствуй" in normalized ->
                "Здорово! Жора на связи. Дату, время и расчёты знаю. А вот читать мысли пока не научился, так что формулируй задачу."
            "как дела" in normalized ->
                "Жив, здоров и готов работать. Пока без большой модели, так что мои мозги сейчас в эконом-режиме."
            "помощь" in normalized || "что умеешь" in normalized || "какие команды" in normalized ->
                "Я Жора. Пока умею сообщать дату и время, считать примеры со скобками, принимать голосовой ввод и озвучивать ответы. Свободный умный диалог заработает после подключения локальной модели. Например: «сколько будет 125 умножить на 8 плюс 20»."
            else ->
                "Пока не умею это делать. Сейчас доступны дата, время и вычисления. Не буду изображать гения на пустом месте: для свободного диалога нужна локальная ИИ-модель."
        }
    }

    /**
     * Resolves short follow-up arithmetic commands against the latest assistant result.
     * Example: assistant said "Получилось: 256."; user says "а теперь раздели на два".
     */
    internal fun calculateFollowUp(
        question: String,
        conversation: List<ConversationTurn>
    ): String? {
        val normalized = question.lowercase(Locale.ROOT).trim()
            .replace(Regex("""^(?:а\s+)?(?:теперь\s+)?"""), "")
        val command = Regex(
            """^(раздели|разделить|дели|делить|умножь|умножить|прибавь|прибавить|плюс|вычти|вычесть|минус)\s+(?:на\s+)?(.+)$"""
        ).matchEntire(normalized) ?: return null

        val previousResult = conversation.asReversed()
            .firstOrNull { it.role == ConversationRole.ASSISTANT }
            ?.content
            ?.let { Regex("""Получилось:\s*(-?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1) }
            ?: return null

        val operator = when (command.groupValues[1]) {
            "раздели", "разделить", "дели", "делить" -> "/"
            "умножь", "умножить" -> "*"
            "прибавь", "прибавить", "плюс" -> "+"
            "вычти", "вычесть", "минус" -> "-"
            else -> return null
        }
        val operand = command.groupValues[2]
            .replace(Regex("""^на\s+"""), "")
            .replace(Regex("""^ноль$"""), "0")
            .replace(Regex("""^один$"""), "1")
            .replace(Regex("""^два$"""), "2")
            .replace(Regex("""^три$"""), "3")
            .replace(Regex("""^четыре$"""), "4")
            .replace(Regex("""^пять$"""), "5")
            .replace(Regex("""^десять$"""), "10")
        return calculate("$previousResult $operator $operand")
    }

    internal fun isCalculationRequest(question: String): Boolean {
        val normalized = question.lowercase(Locale.ROOT).trim()
        val explicitCommand = Regex("""^(сколько будет|посчитай|вычисли|реши пример|реши)\b""")
            .containsMatchIn(normalized)
        val hasNumber = Regex("""\d""").containsMatchIn(normalized)
        val hasOperator = Regex("""[+*/×÷-]""").containsMatchIn(normalized) ||
            Regex("""\b(плюс|минус|умножить|умножь|разделить|раздели|делить|вычесть|вычти|прибавить|прибавь)\b""")
                .containsMatchIn(normalized)
        return explicitCommand || (hasNumber && hasOperator)
    }

    internal fun calculate(question: String): String? {
        val expressionText = question.lowercase(Locale.ROOT).trim()
            .replace(Regex("""^(сколько будет|посчитай|вычисли|реши пример|реши)\s*"""), "")
            .replace(Regex("""\s+(?:умножить|умножь)\s+на\s+"""), "*")
            .replace(Regex("""\s+(?:умножить|умножь)\s+"""), "*")
            .replace(Regex("""\s+(?:разделить|раздели)\s+на\s+"""), "/")
            .replace(Regex("""\s+(?:разделить|раздели)\s+"""), "/")
            .replace(Regex("""\s+(?:плюс|прибавить|прибавь)\s+"""), "+")
            .replace(Regex("""\s+(?:минус|вычесть|вычти)\s+"""), "-")
            .replace(',', '.')
            .replace('×', '*')
            .replace(Regex("""(?<=\d)\s*[хx]\s*(?=\d)"""), "*")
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
