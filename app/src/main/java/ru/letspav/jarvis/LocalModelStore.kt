package ru.letspav.jarvis

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Imports a user-selected GGUF model into app-private storage. No network access. */
internal object LocalModelStore {
    private const val MODEL_NAME = "jarvis-model.gguf"
    private const val BACKUP_NAME = "$MODEL_NAME.bak"
    private const val SAFETY_MARGIN_BYTES = 32L * 1024L * 1024L
    private const val STAGED_FILE_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    fun existingModel(context: Context): File? {
        val modelsDir = File(context.filesDir, "models")
        recoverInterruptedCommit(modelsDir)
        cleanupStaleStagedModels(modelsDir)
        return File(modelsDir, MODEL_NAME).takeIf { it.isFile && it.length() > 0L }
    }

    /**
     * Copies and validates a candidate without touching the currently installed model.
     * The caller loads this staged file before [commitStagedModel] replaces the stable file.
     */
    suspend fun importModel(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }.orEmpty()
        require(displayName.endsWith(".gguf", ignoreCase = true)) {
            "Выбери файл модели с расширением .gguf"
        }

        val modelsDir = File(context.filesDir, "models")
        check(modelsDir.exists() || modelsDir.mkdirs()) { "Не удалось создать папку модели" }
        val availableBeforeCopy = StatFs(context.filesDir.absolutePath).availableBytes
        val reportedSize = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
        if (reportedSize > 0L) {
            require(reportedSize + SAFETY_MARGIN_BYTES < availableBeforeCopy) {
                "Недостаточно свободного места для копирования модели"
            }
        }

        val staged = File.createTempFile("jarvis-model-", ".pending.gguf", modelsDir)
        try {
            val input = resolver.openInputStream(uri) ?: error("Не удалось открыть выбранный файл")
            input.use { source ->
                FileOutputStream(staged).use { destination ->
                    source.copyTo(destination, bufferSize = 1024 * 1024)
                    destination.fd.sync()
                }
            }
            require(staged.length() >= 4L) { "Файл модели слишком маленький" }
            if (reportedSize <= 0L) {
                require(staged.length() + SAFETY_MARGIN_BYTES < availableBeforeCopy) {
                    "Недостаточно свободного места для безопасного импорта модели"
                }
            }
            require(isGguf(staged)) { "Это не GGUF-файл модели" }
            staged
        } catch (error: Exception) {
            staged.delete()
            throw error
        }
    }

    /** Stable target path for a staged candidate, or null when [file] is not a staged import. */
    fun stableModelFor(file: File): File? {
        val canonical = file.canonicalFile
        if (!canonical.name.endsWith(".pending.gguf")) return null
        return File(canonical.parentFile, MODEL_NAME)
    }

    /**
     * Atomically promotes a successfully loaded staged model. The previous model is kept as
     * a backup until the new file is in place, so a failed rename cannot destroy it.
     */
    fun commitStagedModel(staged: File): File {
        val candidate = staged.canonicalFile
        val modelsDir = candidate.parentFile ?: error("Некорректная папка модели")
        require(candidate.name.endsWith(".pending.gguf") && candidate.isFile && isGguf(candidate)) {
            "Файл-кандидат модели не прошёл проверку"
        }

        recoverInterruptedCommit(modelsDir)
        val target = File(modelsDir, MODEL_NAME)
        val backup = File(modelsDir, BACKUP_NAME)

        if (target.exists() && !target.renameTo(backup)) {
            error("Не удалось сохранить предыдущую модель")
        }
        if (!candidate.renameTo(target)) {
            if (backup.exists() && !backup.renameTo(target)) {
                error("Не удалось установить новую модель и восстановить предыдущую")
            }
            error("Не удалось сохранить новую модель")
        }

        // The new model is committed. A stale backup is safe to remove best-effort.
        backup.delete()
        return target
    }

    fun discardStagedModel(file: File) {
        val candidate = file.canonicalFile
        if (candidate.name.endsWith(".pending.gguf")) candidate.delete()
    }

    /** Removes abandoned imports only after a full day, never a currently active import. */
    internal fun cleanupStaleStagedModels(modelsDir: File, nowMillis: Long = System.currentTimeMillis()) {
        modelsDir.listFiles()
            ?.filter { file ->
                file.isFile && file.name.endsWith(".pending.gguf") &&
                    nowMillis - file.lastModified() > STAGED_FILE_MAX_AGE_MS
            }
            ?.forEach { it.delete() }
    }

    private fun recoverInterruptedCommit(modelsDir: File) {
        val target = File(modelsDir, MODEL_NAME)
        val backup = File(modelsDir, BACKUP_NAME)
        if (!target.exists() && backup.exists()) {
            backup.renameTo(target)
        } else if (target.exists() && backup.exists()) {
            backup.delete()
        }
    }

    private fun isGguf(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        val magic = ByteArray(4)
        return FileInputStream(file).use { input ->
            input.read(magic) == 4 &&
                magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))
        }
    }
}
