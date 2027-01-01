package ru.letspav.jarvis

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatHistoryExportTest {
    @Test
    fun formatsUserAndAssistantMessagesInOrder() {
        val messages = listOf(
            ChatMessage("Привет", true),
            ChatMessage("Здравствуй", false)
        )

        assertEquals(
            "LET'S PAV JARVIS — история переписки\n\n1. Пользователь:\nПривет\n\n2. JARVIS:\nЗдравствуй\n\n",
            ChatHistoryExport.format(messages)
        )
    }

    @Test
    fun formatsEmptyHistoryWithHeader() {
        assertEquals(
            "LET'S PAV JARVIS — история переписки\n\n",
            ChatHistoryExport.format(emptyList())
        )
    }
}
