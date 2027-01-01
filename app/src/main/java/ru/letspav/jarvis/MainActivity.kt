package ru.letspav.jarvis

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class ChatMessage(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var speechEngine: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechEngine = TextToSpeech(this, this)
        setContent { JarvisScreen(onSpeak = { speak(it) }) }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) speechEngine?.language = Locale("ru", "RU")
    }

    private fun speak(text: String) {
        if (ttsReady) speechEngine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
    }

    override fun onDestroy() {
        speechEngine?.stop()
        speechEngine?.shutdown()
        speechEngine = null
        super.onDestroy()
    }
}

@Composable
private fun JarvisScreen(onSpeak: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    val messages = remember {
        mutableStateListOf(
            ChatMessage(
                "Привет! Я LET'S PAV JARVIS. Уже умею отвечать на простые офлайн-команды, считать, сообщать дату и время. Скажи команду голосом или напиши её.",
                false
            )
        )
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognized = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!recognized.isNullOrBlank()) {
                handleQuestion(recognized, messages, onSpeak)
                input = ""
            }
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("LET'S PAV JARVIS", style = MaterialTheme.typography.headlineSmall)
                Text("Голосовой помощник · версия 0.2.0 · офлайн-команды", style = MaterialTheme.typography.bodyMedium)

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages) { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = message.text,
                                modifier = Modifier.padding(12.dp),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Напиши команду") },
                    maxLines = 3
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори, я слушаю")
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (_: Exception) {
                                messages.add(ChatMessage("На этом устройстве не найден сервис распознавания речи.", false))
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Голос") }

                    Button(
                        onClick = {
                            val question = input.trim()
                            if (question.isNotEmpty()) {
                                handleQuestion(question, messages, onSpeak)
                                input = ""
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("Отправить") }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    "Базовые команды работают без интернета. Полноценный ИИ пока не подключён.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun handleQuestion(question: String, messages: MutableList<ChatMessage>, onSpeak: (String) -> Unit) {
    messages.add(ChatMessage(question, true))
    val answer = localReply(question)
    messages.add(ChatMessage(answer, false))
    onSpeak(answer)
}

private fun localReply(question: String): String {
    val normalized = question.lowercase(Locale.ROOT).trim()
    val nowTime = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
    val today = LocalDate.now().format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))

    calculate(normalized)?.let { return it }

    return when {
        "который час" in normalized || "сколько времени" in normalized || normalized == "время" ->
            "Сейчас $nowTime."
        "какое сегодня число" in normalized || "какая сегодня дата" in normalized ||
            normalized == "дата" || "сегодняшняя дата" in normalized ->
            "Сегодня $today."
        "привет" in normalized || "здравствуй" in normalized ->
            "Привет! Я на связи. Могу сообщить дату и время, решить простой пример и рассказать о своих командах."
        "как дела" in normalized ->
            "Работаю штатно. Офлайн-команды готовы. Полноценный ИИ пока не подключён."
        "помощь" in normalized || "что умеешь" in normalized || "какие команды" in normalized ->
            "Пока я умею сообщать время и дату, считать простые примеры, принимать голосовой ввод и озвучивать ответы. Например, скажи: 125 умножить на 8."
        else ->
            "Пока я не знаю, как выполнить эту команду. Сейчас доступны дата, время и простые вычисления. Для свободного интеллектуального диалога позже подключим отдельную модель."
    }
}

private fun calculate(question: String): String? {
    val expression = Regex("""^(-?\d+(?:[.,]\d+)?)\s*([+*/×хx-])\s*(-?\d+(?:[.,]\d+)?)$""")
    val match = expression.matchEntire(question) ?: return null
    val left = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
    val operator = match.groupValues[2]
    val right = match.groupValues[3].replace(',', '.').toDoubleOrNull() ?: return null

    val result = when (operator) {
        "+" -> left + right
        "-" -> left - right
        "*", "×", "х", "x" -> left * right
        "/" -> {
            if (right == 0.0) return "На ноль делить нельзя."
            left / right
        }
        else -> return null
    }

    val formatted = String.format(Locale.US, "%.4f", result).trimEnd('0').trimEnd('.')
    return "Получилось: $formatted."
}
