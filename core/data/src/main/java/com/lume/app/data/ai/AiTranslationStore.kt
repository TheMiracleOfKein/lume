package com.lume.app.data.ai

import android.content.Context
import com.lume.app.data.db.AiTranslationEntity
import com.lume.app.data.db.AiTranslationStatus
import com.lume.app.data.db.LibraryDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Metadata and decompressed block JSON of a persistently saved AI chapter translation. */
data class SavedAiTranslation(
    val meta: AiTranslationEntity,
    val blocksJson: String,
)

/**
 * Hybrid storage for saved AI chapter translations:
 * - Room (`ai_translations`) keeps only lightweight metadata for instant chapter-list badges.
 * - Chapter payload (`blocksJson`) is stored gzip-compressed in `filesDir/ai_translations/`,
 *   keeping `lume.db` small and reclaiming disk space immediately on delete.
 */
class AiTranslationStore(context: Context, private val dao: LibraryDao) {
    private val dir = File(context.filesDir, "ai_translations")
    private val translateCacheDir = File(context.cacheDir, "translate")
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun observeChapterIds(sourceId: String, titleId: String): Flow<List<String>> =
        dao.observeAiTranslatedChapterIds(sourceId, titleId)

    fun observeStatuses(sourceId: String, titleId: String): Flow<Map<String, AiTranslationStatus>> =
        dao.observeAiTranslationStatuses(sourceId, titleId).map { list -> list.associateBy { it.chapterId } }

    suspend fun save(
        sourceId: String,
        titleId: String,
        chapterId: String,
        fromLang: String,
        toLang: String,
        model: String,
        translatedTitle: String?,
        blocksJson: String,
    ) = withContext(Dispatchers.IO) {
        val target = fileFor(sourceId, titleId, chapterId)
        locks.getOrPut(target.name) { Mutex() }.withLock {
            dir.mkdirs()
            val tmp = File(dir, "${target.name}.part")
            try {
                GZIPOutputStream(tmp.outputStream().buffered()).use { gz ->
                    gz.write(blocksJson.toByteArray(Charsets.UTF_8))
                }
                if (!tmp.renameTo(target)) {
                    val backup = File(dir, "${target.name}.bak")
                    backup.delete()
                    val backedUp = target.exists() && target.renameTo(backup)
                    try {
                        if (!tmp.renameTo(target)) {
                            tmp.copyTo(target, overwrite = true)
                        }
                        if (backedUp) backup.delete()
                    } catch (e: Throwable) {
                        if (backedUp && !target.exists()) backup.renameTo(target)
                        throw e
                    }
                }
            } finally {
                tmp.delete()
            }
            dao.upsertAiTranslation(
                AiTranslationEntity(
                    sourceId = sourceId,
                    titleId = titleId,
                    chapterId = chapterId,
                    fromLang = fromLang,
                    toLang = toLang,
                    model = model,
                    translatedTitle = translatedTitle,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }
    }

    suspend fun load(sourceId: String, titleId: String, chapterId: String): SavedAiTranslation? =
        withContext(Dispatchers.IO) {
            val meta = dao.getAiTranslation(sourceId, titleId, chapterId) ?: return@withContext null
            val file = fileFor(sourceId, titleId, chapterId)
            if (!file.exists()) {
                dao.deleteAiTranslation(sourceId, titleId, chapterId)
                return@withContext null
            }
            val json = try {
                GZIPInputStream(file.inputStream().buffered()).use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (_: java.util.zip.ZipException) {
                dao.deleteAiTranslation(sourceId, titleId, chapterId)
                file.delete()
                return@withContext null
            } catch (_: java.io.EOFException) {
                dao.deleteAiTranslation(sourceId, titleId, chapterId)
                file.delete()
                return@withContext null
            } catch (_: java.io.IOException) {
                return@withContext null
            }
            SavedAiTranslation(meta, json)
        }

    suspend fun delete(sourceId: String, titleId: String, chapterId: String) = withContext(Dispatchers.IO) {
        fileFor(sourceId, titleId, chapterId).delete()
        dao.deleteAiTranslation(sourceId, titleId, chapterId)
        clearTranslateCache()
    }

    suspend fun deleteMany(sourceId: String, titleId: String, chapterIds: List<String>) = withContext(Dispatchers.IO) {
        if (chapterIds.isEmpty()) return@withContext
        chapterIds.forEach { fileFor(sourceId, titleId, it).delete() }
        chapterIds.chunked(500).forEach { dao.deleteAiTranslations(sourceId, titleId, it) }
        clearTranslateCache()
    }

    suspend fun deleteTitle(sourceId: String, titleId: String) = withContext(Dispatchers.IO) {
        val ids = dao.aiTranslatedChapterIds(sourceId, titleId)
        ids.forEach { fileFor(sourceId, titleId, it).delete() }
        dao.deleteTitleAiTranslations(sourceId, titleId)
        clearTranslateCache()
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        runCatching { dir.deleteRecursively() }
        dao.deleteAllAiTranslations()
        clearTranslateCache()
    }

    /** Clears ChapterTranslator's ephemeral disk cache so deleted AI translations cannot be resurrected. */
    private fun clearTranslateCache() {
        runCatching { translateCacheDir.listFiles()?.forEach { it.delete() } }
    }

    internal fun fileFor(sourceId: String, titleId: String, chapterId: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("$sourceId\u0000$titleId\u0000$chapterId".toByteArray(Charsets.UTF_8))
        val name = digest.digest().joinToString("") { "%02x".format(it) }
        return File(dir, "$name.json.gz")
    }
}
