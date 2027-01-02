package ru.letspav.jarvis

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Bundle
import java.io.File
import java.util.UUID
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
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
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.material3.TextButton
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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

internal data class ChatMessage(
    val text: String,
    val fromUser: Boolean,
    val attachments: List<String> = emptyList()
)

private data class PendingAttachment(val displayName: String, val storedName: String)

internal object ChatHistoryExport {
    fun format(messages: List<ChatMessage>): String = buildString {
        appendLine("LET'S PAV JARVIS — история переписки")
        appendLine()
        messages.forEachIndexed { index, message ->
            appendLine("${index + 1}. ${if (message.fromUser) "Пользователь" else "ЖОРА"}:")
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
    private val pendingSpeech = ArrayDeque<Pair<String, Int>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        speechEngine = TextToSpeech(this, this)
        setContent {
            JarvisScreen(
                onSpeak = { speak(it) },
                onSpeakQueued = { speak(it, TextToSpeech.QUEUE_ADD) }
            )
        }
    }

    override fun onInit(status: Int) {
        ttsReady = status == TextToSpeech.SUCCESS
        if (ttsReady) {
            val languageResult = speechEngine?.setLanguage(Locale("ru", "RU"))
            ttsReady = languageResult != TextToSpeech.LANG_MISSING_DATA &&
                languageResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                // Prefer the best installed offline Russian voice. Never download or use a paid service.
                val offlineRussianVoice = speechEngine?.voices
                    ?.filter { it.locale.language == "ru" && !it.isNetworkConnectionRequired }
                    ?.maxByOrNull { it.quality }
                if (offlineRussianVoice != null) {
                    speechEngine?.voice = offlineRussianVoice
                }
                speechEngine?.setSpeechRate(1.18f)
                speechEngine?.setPitch(1.0f)
            }
        }
        // Keep the first streamed phrase if Android is still starting its speech engine.
        if (ttsReady) {
            while (pendingSpeech.isNotEmpty()) {
                val (text, queueMode) = pendingSpeech.removeFirst()
                speechEngine?.speak(text, queueMode, null, "jarvis_reply_${System.nanoTime()}")
            }
        } else {
            pendingSpeech.clear()
        }
    }

    private fun speak(text: String, queueMode: Int = TextToSpeech.QUEUE_FLUSH) {
        if (text.isBlank()) return
        if (!ttsReady) {
            // Bound the queue so a slow TTS startup cannot accumulate an entire long answer.
            if (pendingSpeech.size >= 12) pendingSpeech.removeFirst()
            pendingSpeech.addLast(text to queueMode)
            return
        }
        speechEngine?.speak(text, queueMode, null, "jarvis_reply_${System.nanoTime()}")
    }

    override fun onDestroy() {
        speechEngine?.stop()
        speechEngine?.shutdown()
        speechEngine = null
        super.onDestroy()
    }
}

@Composable
private fun JarvisScreen(
    onSpeak: (String) -> Unit,
    onSpeakQueued: (String) -> Unit,
    attachmentNames: List<String> = emptyList()
) {
    var input by remember { mutableStateOf("") }
    val context = LocalContext.current.applicationContext
    val assistantEngine = remember { AssistantEngineFactory.create() }
    var modelStatus by remember { mutableStateOf(assistantEngine.status()) }
    var personalityLabel by remember { mutableStateOf(ZhoraPersonality.currentTitle(context)) }
    var isImportingModel by remember { mutableStateOf(false) }
    var isPickingModel by remember { mutableStateOf(false) }
    var isPickingHistory by remember { mutableStateOf(false) }
    var isWritingHistory by remember { mutableStateOf(false) }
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
    val pendingAttachments = remember { mutableStateListOf<PendingAttachment>() }
    var isPickingAttachments by remember { mutableStateOf(false) }
    var attachmentStatus by remember { mutableStateOf("") }

    val attachmentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        isPickingAttachments = false
        if (uris.isNotEmpty()) {
            scope.launch {
                attachmentStatus = "Добавляю вложения…"
                val added = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        try {
                            val displayName = context.contentResolver.query(
                                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
                            )?.use { cursor ->
                                if (cursor.moveToFirst()) cursor.getString(0) else null
                            } ?: "файл"
                            val safeName = displayName
                                .replace(Regex("[^A-Za-zА-Яа-яЁё0-9._ -]"), "_")
                                .take(100)
                            val storedName = UUID.randomUUID().toString() + "_" + safeName
                            val directory = File(context.filesDir, "chat_attachments").apply { mkdirs() }
                            val target = File(directory, storedName)
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                target.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("Не удалось открыть файл")
                            PendingAttachment(displayName, storedName)
                        } catch (_: Exception) {
                            null
                        }
                    }
                }
                pendingAttachments.addAll(added)
                attachmentStatus = if (added.size == uris.size) {
                    "Добавлено файлов: ${added.size}"
                } else {
                    "Добавлено ${added.size} из ${uris.size}. Некоторые файлы не удалось прочитать."
                }
            }
        }
    }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        isPickingModel = false
        if (uri != null && !isImportingModel) {
            isImportingModel = true
            scope.launch {
                modelStatus = "Копирую файл модели в память приложения…"
                try {
                    val modelFile = LocalModelStore.importModel(context, uri)
                    modelStatus = "Файл скопирован. Загружаю модель…"
                    assistantEngine.loadModel(modelFile.absolutePath)
                    modelStatus = assistantEngine.status()
                } catch (error: Exception) {
                    modelStatus = error.message ?: "Не удалось импортировать модель"
                } finally {
                    isImportingModel = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val existing = LocalModelStore.existingModel(context)
        if (existing != null) {
            assistantEngine.loadModel(existing.absolutePath)
            modelStatus = assistantEngine.status()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        // The document picker has returned. Clear the picker state immediately, before
        // starting any IO, so a delayed/cancelled coroutine cannot leave the button stuck.
        isPickingHistory = false
        if (uri == null) {
            exportStatus = "Сохранение отменено"
        } else if (!isWritingHistory) {
            val snapshot = messages.toList()
            isWritingHistory = true
            exportStatus = "Записываю историю в выбранный файл…"
            scope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val output = context.contentResolver.openOutputStream(uri, "wt")
                            ?: error("Android не открыл выбранный файл для записи")
                        output.use {
                            it.write(ChatHistoryExport.format(snapshot).toByteArray(Charsets.UTF_8))
                            it.flush()
                        }
                    }
                    exportStatus = "История сохранена в выбранный файл"
                } catch (error: Exception) {
                    exportStatus = "Ошибка сохранения: " + (error.message ?: "неизвестная ошибка")
                } finally {
                    isWritingHistory = false
                }
            }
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
                            handleQuestion(context, recognized, messages, assistantEngine, onSpeak, onSpeakQueued)
                            modelStatus = assistantEngine.status()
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

                Button(
                    onClick = { personalityLabel = ZhoraPersonality.cycle(context) },
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153047),
                        contentColor = JarvisCyan
                    )
                ) {
                    Text("Характер Жоры: $personalityLabel", fontWeight = FontWeight.SemiBold)
                }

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

                if (pendingAttachments.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Вложения: " + pendingAttachments.joinToString { it.displayName },
                            color = JarvisCyan,
                            style = MaterialTheme.typography.labelSmall
                        )
                        TextButton(onClick = {
                            pendingAttachments.forEach {
                                File(File(context.filesDir, "chat_attachments"), it.storedName).delete()
                            }
                            pendingAttachments.clear()
                            attachmentStatus = "Вложения удалены"
                        }) { Text("Убрать вложения") }
                    }
                }
                if (attachmentStatus.isNotEmpty()) {
                    Text(attachmentStatus, color = JarvisMuted, style = MaterialTheme.typography.labelSmall)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        enabled = !isPickingAttachments && !isResponding,
                        onClick = {
                            isPickingAttachments = true
                            try {
                                attachmentPicker.launch(arrayOf("*/*"))
                            } catch (error: Exception) {
                                isPickingAttachments = false
                                attachmentStatus = "Не удалось открыть файлы: " + (error.message ?: "ошибка Android")
                            }
                        },
                        modifier = Modifier.size(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF153C55),
                            contentColor = JarvisCyan
                        )
                    ) { Text("＋", style = MaterialTheme.typography.titleLarge) }
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        label = { Text("Сообщение для Жоры", color = JarvisMuted) },
                        maxLines = 3,
                        shape = RoundedCornerShape(18.dp)
                    )
                }

                Button(
                    enabled = !isPickingModel && !isImportingModel && !isResponding,
                    onClick = {
                        isPickingModel = true
                        modelStatus = "Открываю выбор файла модели…"
                        try {
                            modelPicker.launch(arrayOf("application/octet-stream", "*/*"))
                        } catch (error: Exception) {
                            isPickingModel = false
                            modelStatus = "Не удалось открыть выбор файла: " + (error.message ?: "ошибка Android")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153047),
                        contentColor = JarvisCyan
                    )
                ) {
                    Text(
                        when {
                            isPickingModel -> "Выбери файл модели…"
                            isImportingModel -> "Загрузка модели…"
                            modelStatus.contains("локальная ИИ-модель загружена", ignoreCase = true) ->
                                "Модель активна · выбрать другую"
                            else -> "Выбрать локальную ИИ-модель (.gguf)"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Text(modelStatus, color = JarvisMuted, style = MaterialTheme.typography.labelSmall)
                if (modelStatus.contains("локальная ИИ-модель загружена", ignoreCase = true)) {
                    Text(
                        "Модель уже сохранена в памяти приложения и активна. Кнопка выше нужна только для замены модели.",
                        color = JarvisCyan,
                        style = MaterialTheme.typography.labelSmall
                    )
                }

                Button(
                    enabled = !isPickingHistory && !isWritingHistory && !isImportingModel,
                    onClick = {
                        exportStatus = ""
                        isPickingHistory = true
                        try {
                            exportLauncher.launch("lets-pav-jarvis-history.txt")
                        } catch (error: Exception) {
                            isPickingHistory = false
                            exportStatus = "Не удалось открыть сохранение: " + (error.message ?: "ошибка Android")
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(42.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF153047),
                        contentColor = JarvisCyan
                    )
                ) {
                    Text(
                        when {
                            isPickingHistory -> "Выбери место сохранения…"
                            isWritingHistory -> "Записываю файл…"
                            else -> "Сохранить историю в файл"
                        },
                        fontWeight = FontWeight.SemiBold
                    )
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
                            val typedText = input.trim()
                            val attachments = pendingAttachments.toList()
                            val question = buildString {
                                if (typedText.isNotEmpty()) append(typedText)
                                if (attachments.isNotEmpty()) {
                                    if (isNotEmpty()) append("\n")
                                    append("Прикреплены файлы: ")
                                    append(attachments.joinToString { it.displayName })
                                    append(". Пока я могу сохранить вложения, но не умею анализировать изображения и содержимое документов.")
                                }
                            }
                            if (question.isNotEmpty() && !isResponding) {
                                scope.launch {
                                    isResponding = true
                                    try {
                                        handleQuestion(
                                            context, question, messages, assistantEngine, onSpeak, onSpeakQueued,
                                            attachments.map { it.storedName }
                                        )
                                        modelStatus = assistantEngine.status()
                                        pendingAttachments.clear()
                                        attachmentStatus = ""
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
                    "JARVIS 0.4.14  •  ЛОКАЛЬНЫЙ РЕЖИМ",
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
                "Ж О Р А",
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
                    if (message.fromUser) "ТЫ" else "ЖОРА",
                    color = if (message.fromUser) JarvisCyan else Color(0xFF78DDF8),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                SelectionContainer {
                    Text(message.text, color = JarvisText, style = MaterialTheme.typography.bodyLarge)
                }
                message.attachments.forEach { storedName ->
                    Text(
                        "📎 " + storedName.substringAfter('_', storedName),
                        color = JarvisCyan,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private suspend fun handleQuestion(
    context: Context,
    question: String,
    messages: MutableList<ChatMessage>,
    assistantEngine: AssistantEngine,
    onSpeak: (String) -> Unit,
    onSpeakQueued: (String) -> Unit
) {
    val normalized = question.lowercase(Locale.ROOT).trim()
    val trimmed = question.trim()
    val normalizedCommand = trimmed.lowercase(Locale.ROOT)
        .replace(Regex("[!?.,]+$"), "")
        .replace(Regex("\\s+"), " ")
    if (normalized in setOf("очистить историю", "очисти историю", "сбросить чат", "очисти чат")) {
        messages.clear()
        val answer = "История диалога очищена. Начинаем с чистого листа."
        messages.add(ChatMessage(answer, false))
        onSpeak(answer)
        return
    }

    val factToRemember = LocalCommandProcessor.rememberFactFromCommand(question)
    if (factToRemember != null) {
        val fact = factToRemember
        val answer = if (fact.isNotBlank() && LocalAssistantMemory.remember(context, fact)) {
            "Запомнил и сохранил на этом телефоне: $fact"
        } else {
            "Не получилось сохранить. Напиши после команды, что именно нужно запомнить."
        }
        messages.add(ChatMessage(question, true))
        messages.add(ChatMessage(answer, false))
        onSpeak(answer)
        return
    }

    if (normalizedCommand in setOf("что ты помнишь", "покажи память", "моя память")) {
        val facts = LocalAssistantMemory.load(context)
        val answer = if (facts.isEmpty()) {
            "Пока ничего отдельно не сохранено. Можешь написать: «Запомни: ...»"
        } else {
            "Вот что я храню в локальной памяти:\n" + facts.mapIndexed { index, fact -> (index + 1).toString() + ". " + fact }.joinToString("\n")
        }
        messages.add(ChatMessage(question, true))
        messages.add(ChatMessage(answer, false))
        onSpeak(answer)
        return
    }

    if (normalizedCommand in setOf("забудь память", "очисти память", "удали память")) {
        LocalAssistantMemory.clear(context)
        val answer = "Отдельная память очищена. История переписки не затронута."
        messages.add(ChatMessage(question, true))
        messages.add(ChatMessage(answer, false))
        onSpeak(answer)
        return
    }

    if (normalizedCommand.startsWith("забудь:")) {
        val phrase = trimmed.substringAfter(':').trim()
        val removed = LocalAssistantMemory.forget(context, phrase)
        val answer = if (removed) "Удалил из памяти запись: $phrase" else "Такой записи в памяти не нашёл."
        messages.add(ChatMessage(question, true))
        messages.add(ChatMessage(answer, false))
        onSpeak(answer)
        return
    }

    messages.add(ChatMessage(question, true, attachmentNames))
    val previousTurns = messages.dropLast(1).map { message ->
        ConversationTurn(
            role = if (message.fromUser) ConversationRole.USER else ConversationRole.ASSISTANT,
            content = message.text
        )
    }
    val conversation = ConversationContext.limit(previousTurns, maxTurns = 6, maxCharacters = 2000)
    val assistantMessageIndex = messages.size
    messages.add(ChatMessage("Жора готовит ответ…", false))
    var latestStreamedText = ""
    val speechChunker = StreamingSpeechChunker()
    var hasQueuedSpeech = false
    val rawAnswer = assistantEngine.respond(
        question,
        conversation,
        LocalAssistantMemory.load(context),
        ZhoraPersonality.instruction(context)
    ) { rawPartial ->
        val partial = ThinkingTextFilter.clean(rawPartial)
        if (partial.startsWith(latestStreamedText)) {
            latestStreamedText = partial

            // Queue speech before publishing the same text to Compose. This keeps the
            // visible answer close to the spoken progress instead of printing the whole
            // response while Android TTS is still waiting for its first phrase.
            speechChunker.takeCompleted(partial)?.let { chunk ->
                if (!hasQueuedSpeech) {
                    onSpeak(chunk)
                    hasQueuedSpeech = true
                } else {
                    onSpeakQueued(chunk)
                }
                messages[assistantMessageIndex] = ChatMessage(partial, false)
            }
        }
    }
    val answer = ThinkingTextFilter.clean(rawAnswer)
    messages[assistantMessageIndex] = ChatMessage(answer, false)
    speechChunker.finish(answer)?.let { remainder ->
        if (hasQueuedSpeech) onSpeakQueued(remainder) else onSpeak(remainder)
    }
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
                        val attachmentArray = item.optJSONArray("attachments") ?: org.json.JSONArray()
                        val attachments = buildList {
                            for (attachmentIndex in 0 until attachmentArray.length()) {
                                val name = attachmentArray.optString(attachmentIndex)
                                if (name.isNotBlank()) add(name)
                            }
                        }
                        add(ChatMessage(text, item.optBoolean("fromUser", false), attachments))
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
                        .put("attachments", org.json.JSONArray(message.attachments))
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
