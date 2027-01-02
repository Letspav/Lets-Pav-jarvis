package ru.letspav.jarvis

import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalFactGuardTest {
    @Test
    fun assistantPersonalFactsAreAnsweredDeterministically() {
        val prompts = listOf(
            "Где ты живёшь?",
            "А ты живёшь где поточнее?",
            "Кто ты, откуда ты?",
            "Сколько тебе лет?",
            "У тебя есть паспорт?",
            "Твой адрес?",
            "Какая у тебя фамилия?",
            "Где ты родился?",
            "В каком году ты родился?",
            "Когда ты родился?",
            "Ты родился в 1993 году?",
            "Тебе 19 лет?"
        )

        prompts.forEach { prompt ->
            val answer = LocalCommandProcessor.capabilitiesReply(prompt)
            assertTrue("Expected a deterministic answer for: $prompt", !answer.isNullOrBlank())
            assertTrue(
                "Answer must identify Жора as software, not invent a human biography: $answer",
                answer!!.contains("нет человеческой биографии") ||
                    answer.contains("нет человеческого города")
            )
        }
    }

    @Test
    fun userPersonalFactsAreNeverGuessed() {
        val prompts = listOf(
            "Где я живу?",
            "Сколько мне лет?",
            "Сколько мне?",
            "Какой у меня адрес?",
            "У меня есть паспорт?",
            "Откуда я?",
            "Я из какого города?",
            "В каком городе я живу?",
            "Как меня зовут?",
            "Кем я работаю?",
            "Где находится мой дом?"
        )

        prompts.forEach { prompt ->
            val answer = LocalCommandProcessor.capabilitiesReply(prompt)
            assertTrue("Expected a safe answer for: $prompt", !answer.isNullOrBlank())
            assertTrue(
                "Answer must explicitly refuse to guess: $answer",
                answer!!.contains("не знаю") || answer.contains("Не буду угадывать")
            )
        }
    }

    @Test
    fun assistantNameIsAnsweredImmediatelyAndDeterministically() {
        val prompts = listOf("Как тебя зовут?", "Как тебя называть?", "Твоё имя?")
        prompts.forEach { prompt ->
            val answer = LocalCommandProcessor.capabilitiesReply(prompt)
            assertTrue("Expected a fast identity answer for: $prompt", answer?.contains("Меня зовут Жора") == true)
        }
    }

    @Test
    fun rememberCommandAcceptsCommaColonAndSpaceSeparators() {
        val commands = listOf(
            "Запомни, меня зовут Павел" to "меня зовут Павел",
            "Запомни: меня зовут Павел" to "меня зовут Павел",
            "Запомни меня зовут Павел" to "меня зовут Павел"
        )
        commands.forEach { (command, expected) ->
            assertTrue(
                "Remember command should be parsed: $command",
                LocalCommandProcessor.rememberFactFromCommand(command) == expected
            )
        }
        assertTrue(LocalCommandProcessor.rememberFactFromCommand("запомнить меня зовут Павел") == null)
        assertTrue(LocalCommandProcessor.rememberFactFromCommand("запомни") == null)
    }

    @Test
    fun savedUserNameIsReturnedInsteadOfGenericRefusal() {
        val memory = listOf("меня зовут Павел")
        val answer = LocalCommandProcessor.capabilitiesReply("Как меня зовут?", memory)
        assertTrue(answer?.contains("Тебя зовут Павел") == true)
    }

    @Test
    fun userNameIsNotGuessedWhenNoSavedFactExists() {
        val answer = LocalCommandProcessor.capabilitiesReply("Как меня зовут?")
        assertTrue(answer?.contains("не знаю") == true)
    }

    @Test
    fun creatorQuestionDoesNotInvokeModel() {
        val answer = LocalCommandProcessor.capabilitiesReply("Кто тебя создал?")
        assertTrue(!answer.isNullOrBlank())
        assertTrue(answer!!.contains("LET'S PAV JARVIS"))
    }
}
