package ru.letspav.jarvis

/**
 * Thin, optional JNI boundary for the on-device llama.cpp runtime.
 *
 * The native library is deliberately not loaded during app startup. Until the
 * native runtime is packaged with the app, or a future integration explicitly
 * enables it, existing offline assistant features remain unaffected.
 */
internal object LlamaNative {
    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loadSucceeded = false

    @Volatile
    private var loadFailure: String? = null

    @Synchronized
    fun loadLibraryIfAvailable(): Boolean {
        if (loadAttempted) return loadSucceeded
        loadAttempted = true
        return try {
            System.loadLibrary("jarvis-llama")
            loadSucceeded = true
            true
        } catch (error: UnsatisfiedLinkError) {
            loadFailure = error.message ?: "Native library is unavailable"
            false
        } catch (error: SecurityException) {
            loadFailure = error.message ?: "Native library loading was blocked"
            false
        }
    }

    fun availabilityMessage(): String? = loadFailure

    external fun nativeSystemInfo(): String

    /** Stop condition from the most recent generation: EOS, EOT, MAX_TOKENS, etc. */
    external fun nativeLastStopReason(): String

    /** Returns 0 on success; non-zero values describe a failed load stage. */
    external fun nativeLoadModel(absolutePath: String): Int

    /** Runs bounded greedy decoding on the loaded local model. Empty means unavailable or failed. */
    external fun nativeGenerate(systemPrompt: String, prompt: String, maxTokens: Int): String

    external fun nativeUnloadModel()
}
