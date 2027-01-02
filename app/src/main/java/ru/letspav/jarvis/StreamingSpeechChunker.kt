package ru.letspav.jarvis

/**
 * Releases speech in short, natural chunks while cumulative model output is arriving.
 * It prefers sentence and clause boundaries, then falls back to a safe word boundary
 * so a long sentence without punctuation does not delay the first spoken audio.
 */
internal class StreamingSpeechChunker {
    private var latestSnapshot = ""
    private var emittedLength = 0

    fun takeCompleted(snapshot: String): String? {
        if (!snapshot.startsWith(latestSnapshot)) return null
        latestSnapshot = snapshot

        val available = snapshot.length - emittedLength
        if (available <= 0) return null

        var boundary = -1
        for (index in emittedLength until snapshot.lastIndex) {
            if (!snapshot[index + 1].isWhitespace()) continue
            val length = index + 1 - emittedLength
            val character = snapshot[index]
            val sentenceEnd = character == '.' || character == '!' ||
                character == '?' || character == '…'
            val clauseEnd = (character == ',' || character == ';' || character == ':') &&
                length >= MIN_CLAUSE_CHARS

            if (sentenceEnd || clauseEnd) {
                boundary = index + 1
                break
            }
        }

        // If the model has not produced punctuation, start speaking after a useful
        // phrase-sized chunk. Never split inside a word.
        if (boundary < 0 && available >= MIN_CHUNK_CHARS) {
            val searchEnd = minOf(snapshot.length - 1, emittedLength + MAX_CHUNK_CHARS)
            for (index in emittedLength + MIN_CHUNK_CHARS until searchEnd) {
                if (snapshot[index].isWhitespace()) boundary = index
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

    private companion object {
        const val MIN_CLAUSE_CHARS = 30
        const val MIN_CHUNK_CHARS = 52
        const val MAX_CHUNK_CHARS = 68
    }
}
