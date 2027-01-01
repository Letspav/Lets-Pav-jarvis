package ru.letspav.jarvis

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Imports a user-selected GGUF model into app-private storage. No network access. */
internal object LocalModelStore {
    private const val MODEL_NAME = "jarvis-model.gguf"

    fun existingModel(context: Context): File? =
        File(File(context.filesDir, "models"), MODEL_NAME).takeIf { it.isFile && it.length() > 0L }

    suspend fun importModel(context: Context, uri: Uri): File = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }.orEmpty()
        require(displayName.endsWith(".gguf", ignoreCase = true)) {
            "Выбери файл модели с расширением .gguf"
        }

        val modelsDir = File(context.filesDir, "models")
        check(modelsDir.exists() || modelsDir.mkdirs()) { "Не удалось создать папку модели" }
        val target = File(modelsDir, MODEL_NAME)
        val temp = File(modelsDir, "$MODEL_NAME.part")
        val backup = File(modelsDir, "$MODEL_NAME.bak")
        val available = StatFs(context.filesDir.absolutePath).availableBytes
        val reportedSize = resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else -1L
            } ?: -1L
        if (reportedSize > 0L) {
            require(reportedSize + 32L * 1024L * 1024L < available) {
                "Недостаточно свободного места для копирования модели"
            }
        }

        try {
            val input = resolver.openInputStream(uri) ?: error("Не удалось открыть выбранный файл")
            input.use { source ->
                FileOutputStream(temp).use { destination ->
                    source.copyTo(destination, bufferSize = 1024 * 1024)
                    destination.fd.sync()
                }
            }
            require(temp.length() >= 4L) { "Файл модели слишком маленький" }
            val magic = ByteArray(4)
            FileInputStream(temp).use { input ->
                require(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x47, 0x47, 0x55, 0x46))) {
                    "Это не GGUF-файл модели"
                }
            }

            if (backup.exists() && !backup.delete()) error("Не удалось очистить резервный файл модели")
            if (target.exists() && !target.renameTo(backup)) {
                error("Не удалось сохранить предыдущую модель")
            }
            if (!temp.renameTo(target)) {
                if (backup.exists()) backup.renameTo(target)
                error("Не удалось сохранить новую модель")
            }
            backup.delete()
            target
        } catch (error: Exception) {
            temp.delete()
            if (!target.exists() && backup.exists()) backup.renameTo(target)
            throw error
        }
    }
}
