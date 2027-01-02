package ru.letspav.jarvis

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalModelStoreCleanupTest {
    @Test
    fun removesOnlyStagedFilesOlderThanOneDay() {
        val directory = createTempDir(prefix = "jarvis-model-cleanup-")
        try {
            val now = System.currentTimeMillis()
            val stale = File(directory, "old.pending.gguf").apply {
                writeText("stale")
                setLastModified(now - 25L * 60L * 60L * 1000L)
            }
            val recent = File(directory, "active.pending.gguf").apply {
                writeText("active")
                setLastModified(now - 60L * 60L * 1000L)
            }
            val unrelated = File(directory, "notes.txt").apply { writeText("keep") }

            LocalModelStore.cleanupStaleStagedModels(directory, now)

            assertFalse(stale.exists())
            assertTrue(recent.exists())
            assertTrue(unrelated.exists())
        } finally {
            directory.deleteRecursively()
        }
    }
}
