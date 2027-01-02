package ru.letspav.jarvis

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.foundation.Image
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class ChatMessage(val text: String, val fromUser: Boolean)

internal object ChatHistoryExport {
    fun format(messages: List<ChatMessage>): String = buildString {
        appendLine("LET'S PAV JARVIS — история переписки")
        appendLine()
        messages.forEachIndexed { index, message ->
            appendLine("${index + 1}. ${if (message.fromUser) "Пользователь" else "JARVIS"}:")
            appendLine(message.text)
            appendLine()
        }
    }
}

private val JarvisBackground = Color(0xFF080D18)
private val JarvisPanel = Color(0xFF111B2B)
private val JarvisBlue = Color(0xFF36C5F0)
private val JarvisCyan = Color(0xFF7BE7FF)
private val JarvisText = Color(0xFFEAF6FF)
private val JarvisMuted = Color(0xFF91A8BC)

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var speechEngine: TextToSpeech? = null
    private var ttsReady = false
    private var speechStartCallback: (() -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        speechEngine = TextToSpeech(this, this)
        setContent { JarvisScreen(onSpeak = { text, onChunkStarted -> speak(text, onChunkStarted) }) }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val languageResult = speechEngine?.setLanguage(Locale("ru", "RU"))
            ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
        }
        speechEngine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                runOnUiThread {
                    if (utteranceId == activeSpeechId) {
                        speechStartCallback?.invoke()
                        speechStartCallback = null
                    }
                }
            }
            override fun onDone(utteranceId: String?) {
                runOnUiThread {
                    // Some TTS engines may omit onStart; publish the chunk before completing it.
                    if (utteranceId == activeSpeechId) {
                        speechStartCallback?.invoke()
                        speechStartCallback = null
                    }
                    finishSpeech(utteranceId, null)
                }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                runOnUiThread {
                    finishSpeech(utteranceId, IllegalStateException("Ошибка озвучивания"))
                }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                runOnUiThread {
                    finishSpeech(utteranceId, IllegalStateException("Ошибка озвучивания: $errorCode"))
                }
            }
        })
    }

    private var activeSpeechId: String? = null
    private var activeSpeechContinuation: kotlinx.coroutines.CancellableContinuation<Unit>? = null

    private fun finishSpeech(id: String?, error: Throwable?) {
        if (id == null || id != activeSpeechId) return
        val continuation = activeSpeechContinuation
        activeSpeechId = null
        activeSpeechContinuation = null
        speechStartCallback = null
        if (continuation?.isActive == true) {
            if (error == null) continuation.resume(Unit)
            else continuation.resumeWithException(error)
        }
    }

    private suspend fun speak(text: String, onChunkStarted: (String) -> Unit) {
        if (!ttsReady || text.isBlank()) return
        for (chunk in splitSpeech(text)) {
            val id = "jarvis_${UUID.randomUUID()}"
            suspendCancellableCoroutine<Unit> { continuation ->
                activeSpeechId = id
                activeSpeechContinuation = continuation
                speechStartCallback = { onChunkStarted(chunk) }
                continuation.invokeOnCancellation {
                    if (activeSpeechId == id) {
                        speechEngine?.stop()
                        activeSpeechId = null
                        activeSpeechContinuation = null
                        speechStartCallback = null
                    }
                }
                val result = speechEngine?.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, id)
                    ?: TextToSpeech.ERROR
                if (result == TextToSpeech.ERROR) {
                    finishSpeech(id, IllegalStateException("Не удалось запустить озвучивание"))
                }
            }
        }
    }

    private fun splitSpeech(text: String): List<String> {
        val sentences = text.trim().split(Regex("(?<=[.!?…])\\s+")).filter { it.isNotBlank() }
        val chunks = mutableListOf<String>()
        var current = StringBuilder()
        for (sentence in sentences) {
            if (current.isNotEmpty() && current.length + sentence.length + 1 > 180) {
                chunks.add(current.toString())
                current = StringBuilder()
            }
            if (sentence.length > 180) {
                for (word in sentence.split(Regex("\\s+"))) {
                    if (current.isNotEmpty() && current.length + word.length + 1 > 180) {
                        chunks.add(current.toString())
                        current = StringBuilder()
                    }
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(word)
                }
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(sentence)
            }
        }
        if (current.isNotEmpty()) chunks.add(current.toString())
        return chunks
    }

    override fun onDestroy() {
        finishSpeech(activeSpeechId, kotlinx.coroutines.CancellationException("Activity destroyed"))
        speechEngine?.stop()
        speechEngine?.shutdown()
        speechEngine = null
        super.onDestroy()
    }
}

@Composable
private fun JarvisScreen(onSpeak: suspend (String, (String) -> Unit) -> Unit) {
    var input by remember { mutableStateOf("") }
    val context = LocalContext.current.applicationContext
    val assistantEngine = remember { AssistantEngineFactory.create() }
    val scope = rememberCoroutineScope()
    var isResponding by remember { mutableStateOf(false) }
    val messages = remember {
        mutableStateListOf<ChatMessage>().apply {
            addAll(LocalChatHistory.load(context))
            if (isEmpty()) {
                add(
                    ChatMessage(
                        "Привет! Я LET'S PAV JARVIS. Работаю без интернета: могу сообщить дату и время и решить пример. Напиши команду или нажми «Голос». История чата сохраняется на этом телефоне.",
                        false
                    )
                )
            }
        }
    }
    val listState = rememberLazyListState()
    var exportStatus by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val result = runCatching {
                val output = context.contentResolver.openOutputStream(uri)
                    ?: error("Не удалось открыть файл для записи")
                output.use { it.write(ChatHistoryExport.format(messages.toList()).toByteArray(Charsets.UTF_8)) }
            }
            exportStatus = if (result.isSuccess) "История сохранена в файл" else "Не удалось сохранить историю"
        }
    }

    LaunchedEffect(messages.toList()) {
        LocalChatHistory.save(context, messages)
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val recognized = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!recognized.isNullOrBlank()) {
                if (!isResponding) {
                    scope.launch {
                        isResponding = true
                        try {
                            handleQuestion(recognized, messages, assistantEngine, onSpeak)
                        } catch (_: Exception) {
                            messages.add(ChatMessage("Не удалось обработать запрос. Попробуй ещё раз.", false))
                        } finally {
                            isResponding = false
                        }
                    }
                    input = ""
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = JarvisBlue,
            onPrimary = Color(0xFF00131B),
            secondary = JarvisCyan,
            background = JarvisBackground,
            surface = JarvisPanel,
            onSurface = JarvisText,
            onBackground = JarvisText,
            primaryContainer = Color(0xFF12364A),
            onPrimaryContainer = JarvisText,
            surfaceVariant = Color(0xFF172638),
            onSurfaceVariant = Color(0xFFD6E8F4)
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = JarvisBackground) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF0D1A2B), JarvisBackground, Color(0xFF080D18))
                        )
                    )
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Header()

                Surface(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = JarvisPanel.copy(alpha = 0.88f),
                    tonalElevation = 2.dp
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(messages) { message ->
                            MessageBubble(message)
                        }
                    }
                }

                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Сообщение для Джарвиса", color = JarvisMuted) },
                    maxLines = 3,
                    shape = RoundedCornerShape(18.dp)
                )

                Button(
                    onClick = {
                        exportStatus = ""
                        exportLauncher.launch("lets-pav-jarvis-history.txt")
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153047),
                        contentColor = JarvisCyan
                    )
                ) {
                    Text("Сохранить историю в файл", fontWeight = FontWeight.SemiBold)
                }
                if (exportStatus.isNotEmpty()) {
                    Text(exportStatus, color = JarvisMuted, style = MaterialTheme.typography.labelSmall)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        enabled = !isResponding,
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори, я слушаю")
                            }
                            try {
                                speechLauncher.launch(intent)
                            } catch (_: Exception) {
                                messages.add(ChatMessage("На устройстве не найден сервис распознавания речи.", false))
                            }
                        },
                        modifier = Modifier.weight(1f).height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF153C55),
                            contentColor = JarvisCyan
                        )
                    ) {
                        Text("◉  Голос", fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        enabled = !isResponding,
                        onClick = {
                            val question = input.trim()
                            if (question.isNotEmpty() && !isResponding) {
                                scope.launch {
                                    isResponding = true
                                    try {
                                        handleQuestion(question, messages, assistantEngine, onSpeak)
                                    } catch (_: Exception) {
                                        messages.add(ChatMessage("Не удалось обработать запрос. Попробуй ещё раз.", false))
                                    } finally {
                                        isResponding = false
                                    }
                                }
                                input = ""
                            }
                        },
                        modifier = Modifier.weight(1f).height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = JarvisBlue,
                            contentColor = Color(0xFF00131B)
                        )
                    ) {
                        Text(if (isResponding) "Думаю..." else "Отправить  ➤", fontWeight = FontWeight.Bold)
                    }
                }

                Text(
                    "JARVIS 0.4.7  •  ЛОКАЛЬНЫЙ РЕЖИМ",
                    modifier = Modifier.fillMaxWidth(),
                    color = JarvisMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

@Composable
private fun Header() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(listOf(Color(0xFF2BC8F4), Color(0xFF12364A), Color(0xFF0B1725)))
                )
                .border(1.dp, JarvisCyan.copy(alpha = 0.75f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_jarvis_crown),
                contentDescription = "LET'S PAV crown",
                modifier = Modifier.size(43.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "LET'S PAV",
                color = JarvisText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                "J A R V I S",
                color = JarvisCyan,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold
            )
            Text("Персональный голосовой помощник", color = JarvisMuted, style = MaterialTheme.typography.bodySmall)
        }
        Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF263449)) {
            Text(
                "● OFFLINE",
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                color = JarvisCyan,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun MessageBubble(message: ChatMessage) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.90f),
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomEnd = if (message.fromUser) 5.dp else 18.dp,
                bottomStart = if (message.fromUser) 18.dp else 5.dp
            ),
            color = if (message.fromUser) Color(0xFF12364A) else Color(0xFF1A293B)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                Text(
                    if (message.fromUser) "ТЫ" else "JARVIS",
                    color = if (message.fromUser) JarvisCyan else Color(0xFF78DDF8),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(message.text, color = JarvisText, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

private suspend fun handleQuestion(
    question: String,
    messages: MutableList<ChatMessage>,
    assistantEngine: AssistantEngine,
    onSpeak: suspend (String, (String) -> Unit) -> Unit
) {
    val normalized = question.lowercase(Locale.ROOT).trim()
    if (normalized in setOf("очистить историю", "очисти историю", "сбросить чат", "очисти чат")) {
        messages.clear()
        val answer = "История диалога очищена. Начинаем с чистого листа."
        messages.add(ChatMessage("", false))
        var spoken = ""
        onSpeak(answer) { chunk ->
            spoken = if (spoken.isEmpty()) chunk else "$spoken $chunk"
            messages[messages.lastIndex] = ChatMessage(spoken, false)
        }
        if (spoken.isEmpty()) messages[messages.lastIndex] = ChatMessage(answer, false)
        return
    }

    messages.add(ChatMessage(question, true))
    val previousTurns = messages.dropLast(1).map { message ->
        ConversationTurn(
            role = if (message.fromUser) ConversationRole.USER else ConversationRole.ASSISTANT,
            content = message.text
        )
    }
    val conversation = ConversationContext.limit(previousTurns)
    val answer = assistantEngine.respond(question, conversation)
    messages.add(ChatMessage("", false))
    var spoken = ""
    onSpeak(answer) { chunk ->
        spoken = if (spoken.isEmpty()) chunk else "$spoken $chunk"
        messages[messages.lastIndex] = ChatMessage(spoken, false)
    }
    if (spoken.isEmpty()) messages[messages.lastIndex] = ChatMessage(answer, false)
}

private object LocalChatHistory {
    private const val PREFERENCES = "lets_pav_jarvis_history"
    private const val HISTORY_KEY = "messages"
    private const val MAX_MESSAGES = 100

    fun load(context: Context): List<ChatMessage> {
        return try {
            val stored = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getString(HISTORY_KEY, "[]") ?: "[]"
            val array = org.json.JSONArray(stored)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val text = item.optString("text")
                    if (text.isNotBlank()) {
                        add(ChatMessage(text, item.optBoolean("fromUser", false)))
                    }
                }
            }.takeLast(MAX_MESSAGES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, messages: List<ChatMessage>) {
        try {
            val array = org.json.JSONArray()
            messages.takeLast(MAX_MESSAGES).forEach { message ->
                array.put(
                    org.json.JSONObject()
                        .put("text", message.text)
                        .put("fromUser", message.fromUser)
                )
            }
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit()
                .putString(HISTORY_KEY, array.toString())
                .apply()
        } catch (_: Exception) {
            // A storage failure must never crash the chat.
        }
    }
}
