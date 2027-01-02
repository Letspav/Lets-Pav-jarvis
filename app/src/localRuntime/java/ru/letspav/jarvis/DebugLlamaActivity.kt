package ru.letspav.jarvis

import androidx.activity.ComponentActivity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Debug-only device harness. It is compiled only into the isolated
 * localRuntime variant (applicationId suffix .localtest).
 */
class DebugLlamaActivity : ComponentActivity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var status: TextView
    private lateinit var prompt: EditText
    private lateinit var generateButton: Button
    @Volatile private var modelLoaded = false
    @Volatile private var closing = false

    private val pickModel = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) loadSelectedModel(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "JARVIS Local Runtime Test"

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        status = TextView(this).apply {
            textSize = 14f
            text = "Проверка нативной библиотеки…"
        }
        prompt = EditText(this).apply {
            hint = "Напиши тестовый запрос"
            setText("Привет! Ответь коротко по-русски.")
            minLines = 2
        }
        val chooseButton = Button(this).apply {
            text = "Выбрать GGUF-модель"
            setOnClickListener { pickModel.launch(arrayOf("*/*")) }
        }
        generateButton = Button(this).apply {
            text = "Сгенерировать ответ"
            isEnabled = false
            setOnClickListener { generateReply() }
        }
        val unloadButton = Button(this).apply {
            text = "Выгрузить модель"
            setOnClickListener { unloadModel() }
        }
        content.addView(status, matchWidth())
        content.addView(chooseButton, matchWidth())
        content.addView(prompt, matchWidth())
        content.addView(generateButton, matchWidth())
        content.addView(unloadButton, matchWidth())
        setContentView(scroll)

        worker.execute {
            val available = LlamaNative.loadLibraryIfAvailable()
            val details = if (available) {
                runCatching { LlamaNative.nativeSystemInfo() }
                    .getOrElse { "Ошибка nativeSystemInfo: ${it.message}" }
            } else {
                "Нативная библиотека не загружена: ${LlamaNative.availabilityMessage()}"
            }
            showStatus(if (available) "JNI загружен. Модель ещё не выбрана.\n\n$details"
                else details)
        }
    }

    private fun loadSelectedModel(uri: Uri) {
        generateButton.isEnabled = false
        showStatus("Копирую модель во временную папку приложения…")
        worker.execute {
            try {
                check(LlamaNative.loadLibraryIfAvailable()) {
                    LlamaNative.availabilityMessage() ?: "JNI недоступен"
                }
                val modelFile = File(cacheDir, "local-runtime-test.gguf")
                contentResolver.openInputStream(uri)?.use { input ->
                    modelFile.outputStream().use { output -> input.copyTo(output) }
                } ?: error("Не удалось открыть выбранный файл")
                showStatus("Проверяю размер и SHA-256 модели…")
                check(modelFile.length() == EXPECTED_MODEL_SIZE) {
                    "Неверный размер модели: ${modelFile.length()} байт"
                }
                val actualSha256 = sha256(modelFile)
                check(actualSha256.equals(EXPECTED_MODEL_SHA256, ignoreCase = true)) {
                    "SHA-256 модели не совпадает. Файл повреждён или выбран не тот GGUF."
                }
                showStatus("Контрольная сумма верна. Загружаю модель в память…")
                val result = LlamaNative.nativeLoadModel(modelFile.absolutePath)
                modelLoaded = result == 0
                showStatus(
                    if (modelLoaded) "Модель загружена. Можно запускать генерацию."
                    else "Не удалось загрузить модель. Код ошибки: $result"
                )
                runOnUiThread { generateButton.isEnabled = modelLoaded }
            } catch (error: Exception) {
                modelLoaded = false
                showStatus("Ошибка загрузки: ${error.message}")
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }

    private companion object {
        const val EXPECTED_MODEL_SIZE = 428_970_080L
        const val EXPECTED_MODEL_SHA256 =
            "da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4"
        const val JARVIS_SYSTEM_PROMPT =
            "Ты Жора, локальный программный помощник JARVIS на устройстве пользователя. " +
            "Общайся естественно, дружелюбно и по-русски, если пользователь не просит другой язык. " +
            "Ты являешься программой, а не человеком. У тебя нет физического тела, паспорта, " +
            "гражданства, возраста, семьи, личного адреса или места проживания. Не выдумывай " +
            "личную биографию, реальные воспоминания, действия или доступ к интернету. " +
            "Если спрашивают о таких вещах, честно объясняй, что ты программный помощник. " +
            "Не утверждай текущие дату, время или другие динамические факты без предоставленного контекста. " +
            "Отвечай по существу, не повторяй вопрос и не обрывай мысль намеренно."
    }

    private fun generateReply() {
        val question = prompt.text.toString().trim()
        if (!modelLoaded || question.isEmpty()) return
        generateButton.isEnabled = false
        showStatus("Модель генерирует ответ…")
        worker.execute {
            val started = System.nanoTime()
            val result = runCatching { LlamaNative.nativeGenerate(JARVIS_SYSTEM_PROMPT, question, 192) }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            showStatus(
                result.fold(
                    onSuccess = { "Время генерации: ${elapsedMs} мс\nПричина остановки: ${LlamaNative.nativeLastStopReason()}\n\n${if (it.isBlank()) "Пустой ответ: генерация не удалась или модель завершила ответ без текста." else it}" },
                    onFailure = { "Ошибка генерации: ${it.message}" }
                )
            )
            runOnUiThread { generateButton.isEnabled = modelLoaded }
        }
    }

    private fun unloadModel() {
        generateButton.isEnabled = false
        worker.execute {
            runCatching { LlamaNative.nativeUnloadModel() }
            modelLoaded = false
            showStatus("Модель выгружена.")
        }
    }

    private fun showStatus(message: String) {
        if (!closing) runOnUiThread { if (!closing) status.text = message }
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = 18 }

    override fun onDestroy() {
        closing = true
        worker.execute {
            runCatching { LlamaNative.nativeUnloadModel() }
            modelLoaded = false
        }
        worker.shutdown()
        super.onDestroy()
    }
}
