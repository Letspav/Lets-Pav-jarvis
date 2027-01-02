package ru.letspav.jarvis

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Optional JNI boundary for the on-device llama.cpp runtime.
 * No model is downloaded and no network request is made by this wrapper.
 */
internal object LlamaNative {
    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loadSucceeded = false

    @Volatile
    private var loadFailure: String? = null

    private const val GENERATION_TIMEOUT_MS = 120_000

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

    suspend fun loadModel(absolutePath: String): Int = withContext(Dispatchers.IO) {
        if (!loadLibraryIfAvailable()) return@withContext -1
        nativeLoadModel(absolutePath)
    }

    suspend fun generate(
        prompt: String,
        maxTokens: Int = 160,
        onPartial: (String) -> Unit = {}
    ): String? = kotlinx.coroutines.coroutineScope {
        if (!loadLibraryIfAvailable()) return@coroutineScope null
        val generation = async(Dispatchers.IO) {
            runCatching { nativeGenerate(prompt, maxTokens, GENERATION_TIMEOUT_MS) }.getOrNull()
        }
        var lastText = ""
        var lastVisibleText = ""
        try {
            while (generation.isActive) {
                val current = withContext(Dispatchers.IO) {
                    runCatching { nativeGeneratedText() }.getOrDefault("")
                }
                if (current.length > lastText.length && current.startsWith(lastText)) {
                    lastText = current
                    val visible = ThinkingTextFilter.clean(current)
                    if (visible.isNotBlank() && visible != lastVisibleText &&
                        visible.startsWith(lastVisibleText)
                    ) {
                        lastVisibleText = visible
                        onPartial(visible)
                    }
                }
                delay(25)
            }
            val result = generation.await()
            val finalText = result?.takeIf { it.isNotEmpty() } ?: lastText
            val visibleResult = ThinkingTextFilter.clean(finalText)
            if (visibleResult.isNotBlank() && visibleResult != lastVisibleText) {
                onPartial(visibleResult)
            }
            visibleResult.takeIf { it.isNotBlank() }
        } finally {
            if (generation.isActive) generation.cancel()
        }
    }

    suspend fun contextSize(): Int? = withContext(Dispatchers.IO) {
        if (!loadLibraryIfAvailable()) return@withContext null
        runCatching { nativeContextSize().takeIf { it > 0 } }.getOrNull()
    }

    suspend fun tokenCount(prompt: String): Int? = withContext(Dispatchers.IO) {
        if (!loadLibraryIfAvailable()) return@withContext null
        runCatching { nativeTokenCount(prompt).takeIf { it >= 0 } }.getOrNull()
    }

    suspend fun generationStageMessage(): String = withContext(Dispatchers.IO) {
        if (!loadLibraryIfAvailable()) return@withContext "Нативный движок недоступен"
        val stage = runCatching { nativeGenerationStage() }.getOrDefault(0)
        val generated = if (stage == 3 || stage == 4) {
            runCatching { nativeGeneratedTokens() }.getOrDefault(0)
        } else 0
        when (stage) {
            1 -> "Подготовка запроса…"
            2 -> "Токенизация запроса…"
            3 -> "Читаю контекст: обработано $generated токенов…"
            4 -> "Генерация ответа… токенов: $generated"
            5 -> "Генерация завершена, готовлю ответ…"
            6 -> "Ошибка на этапе генерации"
            7 -> "Превышено время ожидания генерации"
            else -> "Ожидание локальной модели…"
        }
    }

    suspend fun generationError(): String? = withContext(Dispatchers.IO) {
        if (!loadLibraryIfAvailable()) return@withContext availabilityMessage()
        runCatching { nativeLastError() }.getOrNull()
    }

    suspend fun unloadModel() = withContext(Dispatchers.IO) {
        if (loadLibraryIfAvailable()) runCatching { nativeUnloadModel() }
    }

    external fun nativeSystemInfo(): String

    /** Returns 0 on success; negative or positive values describe a failed stage. */
    external fun nativeLoadModel(absolutePath: String): Int

    external fun nativeGenerate(prompt: String, maxTokens: Int, timeoutMs: Int): String?

    external fun nativeGenerationStage(): Int

    external fun nativeGeneratedTokens(): Int

    external fun nativeGeneratedText(): String

    external fun nativeLastError(): String

    external fun nativeContextSize(): Int

    external fun nativeTokenCount(prompt: String): Int

    external fun nativeUnloadModel()
}
