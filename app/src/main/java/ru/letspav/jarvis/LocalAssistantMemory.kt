package ru.letspav.jarvis

import android.content.Context
import org.json.JSONArray

/**
 * Explicit, user-controlled long-term notes stored only in this app's private preferences.
 * Nothing is collected automatically and nothing is sent over the network.
 */
internal object LocalAssistantMemory {
    private const val PREFERENCES = "lets_pav_jarvis_memory"
    private const val MEMORY_KEY = "facts"
    private const val MAX_FACTS = 50
    private const val MAX_FACT_LENGTH = 500

    @Synchronized
    fun load(context: Context): List<String> {
        return runCatching {
            val raw = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(MEMORY_KEY, "[]") ?: "[]"
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val fact = array.optString(index).trim()
                    if (fact.isNotBlank()) add(fact)
                }
            }.takeLast(MAX_FACTS)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun remember(context: Context, fact: String): Boolean {
        val cleaned = fact.trim().take(MAX_FACT_LENGTH)
        if (cleaned.isBlank()) return false
        val facts = load(context).toMutableList()
        if (facts.any { it.equals(cleaned, ignoreCase = true) }) return true
        facts.add(cleaned)
        val saved = save(context, facts.takeLast(MAX_FACTS))
        // Confirm the synchronous preference write is readable before reporting success.
        return saved && load(context).any { it.equals(cleaned, ignoreCase = true) }
    }

    @Synchronized
    fun forget(context: Context, phrase: String): Boolean {
        val cleaned = phrase.trim()
        if (cleaned.isBlank()) return false
        val facts = load(context)
        val updated = facts.filterNot { it.equals(cleaned, ignoreCase = true) }
        if (updated.size == facts.size) return false
        return save(context, updated)
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .remove(MEMORY_KEY)
            .apply()
    }

    private fun save(context: Context, facts: List<String>): Boolean = runCatching {
        val array = JSONArray()
        facts.forEach(array::put)
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putString(MEMORY_KEY, array.toString())
            .commit()
    }.getOrDefault(false)
}
