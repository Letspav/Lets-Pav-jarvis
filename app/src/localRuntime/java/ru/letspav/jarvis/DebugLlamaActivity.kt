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
                check(modelFile.length() > 0L) { "Файл модели пустой" }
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

    private fun generateReply() {
        val question = prompt.text.toString().trim()
        if (!modelLoaded || question.isEmpty()) return
        generateButton.isEnabled = false
        showStatus("Модель генерирует ответ…")
        worker.execute {
            val started = System.nanoTime()
            val result = runCatching { LlamaNative.nativeGenerate(question, 128) }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            showStatus(
                result.fold(
                    onSuccess = { "Время генерации: ${elapsedMs} мс\n\n${if (it.isBlank()) "Пустой ответ: генерация не удалась или модель завершила ответ без текста." else it}" },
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
