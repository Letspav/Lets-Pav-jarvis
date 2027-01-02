package ru.letspav.jarvis

/**
 * Releases only completed sentences from cumulative model snapshots.
 * The final remainder is returned once generation has finished.
 */
internal class StreamingSpeechChunker {
    private var latestSnapshot = ""
    private var emittedLength = 0

    fun takeCompleted(snapshot: String): String? {
        if (!snapshot.startsWith(latestSnapshot)) return null
        latestSnapshot = snapshot

        var boundary = -1
        for (index in emittedLength until snapshot.lastIndex) {
            val isSentenceEnd = snapshot[index] in charArrayOf('.', '!', '?', '…')
            if (isSentenceEnd && snapshot[index + 1].isWhitespace()) {
                boundary = index + 1
            }
        }
        if (boundary <= emittedLength) return null

        val chunk = snapshot.substring(emittedLength, boundary).trim()
        emittedLength = boundary
        while (emittedLength < snapshot.length && snapshot[emittedLength].isWhitespace()) {
            emittedLength++
        }
        return chunk.takeIf { it.isNotBlank() }
    }

    fun finish(finalText: String): String? {
        if (emittedLength == 0) return finalText.trim().takeIf { it.isNotBlank() }

        val emittedPrefix = latestSnapshot.take(emittedLength)
        if (!finalText.startsWith(emittedPrefix)) return null

        return finalText.substring(emittedLength.coerceAtMost(finalText.length))
            .trim()
            .takeIf { it.isNotBlank() }
    }
}
