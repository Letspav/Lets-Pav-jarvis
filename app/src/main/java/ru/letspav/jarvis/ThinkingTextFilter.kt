package ru.letspav.jarvis

/**
 * Removes private reasoning markup before text reaches the UI or text-to-speech.
 * Handles literal and HTML-escaped tags, optional whitespace and streamed partial tags.
 */
internal object ThinkingTextFilter {
    private val tagPattern = Regex("(?i)<\\s*(/?)\\s*think\\s*>")
    private val incompleteOpenTag = Regex("(?i)<\\s*t(?:h(?:i(?:n(?:k)?)?)?)?\\s*")

    fun clean(text: String): String {
        val normalized = text
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&#60;", "<", ignoreCase = true)
            .replace("&#62;", ">", ignoreCase = true)

        val output = StringBuilder()
        val matcher = tagPattern.toPattern().matcher(normalized)
        var cursor = 0
        var insideThinking = false

        while (matcher.find()) {
            if (!insideThinking) {
                output.append(normalized.substring(cursor, matcher.start()))
                if (matcher.group(1).isNullOrEmpty()) insideThinking = true
            } else if (!matcher.group(1).isNullOrEmpty()) {
                insideThinking = false
            }
            cursor = matcher.end()
        }

        if (!insideThinking) {
            var tail = normalized.substring(cursor)
            val incomplete = incompleteOpenTag.find(tail)
            if (incomplete != null && incomplete.range.last == tail.lastIndex) {
                tail = tail.substring(0, incomplete.range.first)
            }
            output.append(tail)
        }
        return output.toString()
    }
}
