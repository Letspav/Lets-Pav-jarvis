package ru.letspav.jarvis

/**
 * Removes Qwen-style private reasoning blocks before text reaches the chat UI
 * or text-to-speech. Input is cumulative, so incomplete tags at the end are
 * held back until the next streamed update completes them.
 */
internal object ThinkingTextFilter {
    private const val OPEN_TAG = "<think>"
    private const val CLOSE_TAG = "</think>"

    fun clean(text: String): String {
        val visible = StringBuilder()
        var index = 0
        var insideThinking = false

        while (index < text.length) {
            if (insideThinking) {
                val closingTag = text.indexOf(CLOSE_TAG, index, ignoreCase = true)
                if (closingTag < 0) return visible.toString()
                index = closingTag + CLOSE_TAG.length
                insideThinking = false
                continue
            }

            if (text.regionMatches(index, OPEN_TAG, 0, OPEN_TAG.length, ignoreCase = true)) {
                index += OPEN_TAG.length
                insideThinking = true
                continue
            }

            if (text.regionMatches(index, CLOSE_TAG, 0, CLOSE_TAG.length, ignoreCase = true)) {
                index += CLOSE_TAG.length
                continue
            }

            val remaining = text.substring(index)
            if (OPEN_TAG.startsWith(remaining, ignoreCase = true) ||
                CLOSE_TAG.startsWith(remaining, ignoreCase = true)
            ) {
                break
            }

            visible.append(text[index])
            index++
        }

        return visible.toString()
    }
}
