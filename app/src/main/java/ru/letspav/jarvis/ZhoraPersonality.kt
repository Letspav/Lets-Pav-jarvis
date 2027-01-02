package ru.letspav.jarvis

import android.content.Context

/** User-controlled response style. Settings are stored locally on this device. */
internal object ZhoraPersonality {
    private const val PREFERENCES = "lets_pav_jarvis_settings"
    private const val STYLE_KEY = "personality_style"

    private data class Style(val title: String, val instruction: String)

    private val styles = listOf(
        Style(
            "Свой парень",
            "Стиль общения: дружелюбный и прямой, как со старым товарищем. Уместный юмор и редкая крепкая лексика допустимы. Не перегибай."
        ),
        Style(
            "Спокойный",
            "Стиль общения: сдержанный, спокойный и деловой. Без мата и лишних шуток. Объясняй ясно и уважительно."
        ),
        Style(
            "С юмором",
            "Стиль общения: остроумный, слегка язвительный и энергичный. Шути коротко и по делу, но не превращай каждый ответ в стендап."
        )
    )

    fun currentTitle(context: Context): String {
        val index = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getInt(STYLE_KEY, 0).coerceIn(styles.indices)
        return styles[index].title
    }

    fun instruction(context: Context): String {
        val index = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getInt(STYLE_KEY, 0).coerceIn(styles.indices)
        return styles[index].instruction
    }

    @Synchronized
    fun cycle(context: Context): String {
        val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val current = preferences.getInt(STYLE_KEY, 0).coerceIn(styles.indices)
        val next = (current + 1) % styles.size
        preferences.edit().putInt(STYLE_KEY, next).apply()
        return styles[next].title
    }
}
