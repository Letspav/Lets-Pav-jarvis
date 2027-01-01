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
import java.util.Locale

private data class ChatMessage(val text: String, val fromUser: Boolean)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var speechEngine: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechEngine = TextToSpeech(this, this)

        setContent {
            JarvisScreen(
                onSpeak = { speak(it) }
            )
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            speechEngine?.language = Locale("ru", "RU")
        }
    }

    private fun speak(text: String) {
        if (ttsReady) {
            speechEngine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis_reply")
        }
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
                "Привет! Я LET'S PAV JARVIS. Пока я работаю в тестовом локальном режиме. Напиши сообщение или нажми «Голос».",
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
            if (!recognized.isNullOrBlank()) input = recognized
        }
    }

    MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("LET'S PAV JARVIS", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Голосовой помощник · прототип 0.1.0",
                    style = MaterialTheme.typography.bodyMedium
                )

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(messages) { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = if (message.fromUser) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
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
                                putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                                )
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
                    ) {
                        Text("Голос")
                    }

                    Button(
                        onClick = {
                            val question = input.trim()
                            if (question.isNotEmpty()) {
                                messages.add(ChatMessage(question, true))
                                val answer = localReply(question)
                                messages.add(ChatMessage(answer, false))
                                onSpeak(answer)
                                input = ""
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Отправить")
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    "Сейчас ответы локальные. Подключение ИИ и управление телефоном добавим отдельными безопасными этапами.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun localReply(question: String): String {
    val normalized = question.lowercase(Locale.ROOT)
    return when {
        "привет" in normalized || "здравствуй" in normalized ->
            "Привет! Я на связи. Пока это тестовый режим без подключения к облачному ИИ."
        "как дела" in normalized ->
            "Работаю штатно. Мой мозг пока учебный, но интерфейс уже ожил."
        "помощь" in normalized || "что умеешь" in normalized ->
            "Сейчас я принимаю текст и голосовой ввод, а ответы могу озвучивать. Следующий этап — подключение интеллектуального движка."
        else ->
            "Команду получил: «$question». Пока я умею принимать и озвучивать сообщения. Для полноценного ответа позже подключим выбранную модель."
    }
}
