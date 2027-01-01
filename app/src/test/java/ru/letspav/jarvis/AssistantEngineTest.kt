package ru.letspav.jarvis

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantEngineTest {
    @Test
    fun localEngineKeepsOfflineCommandsWorking() = runBlocking {
        val engine: AssistantEngine = AssistantEngineFactory.create()

        assertEquals("Получилось: 35.", engine.respond("5*7"))
        assertEquals(
            "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель.",
            engine.respond("расскажи сказку")
        )
    }
}
