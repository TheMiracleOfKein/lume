package com.lume.app.data.novel

import androidx.core.net.toUri
import com.lume.app.AppContainer
import com.lume.app.data.backup.readCapped
import com.lume.app.data.export.EpubExportOptions
import com.lume.app.data.export.EpubExportResult
import com.lume.app.data.export.NovelEpubExporter
import com.lume.app.data.library.ReadingLists
import com.lume.app.data.source.SourceEngines
import com.lume.app.domain.Chapter
import com.lume.app.domain.ImageBytes
import com.lume.app.domain.TitleDetails
import com.lume.app.translate.ChapterTranslator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.net.URI
import kotlin.coroutines.coroutineContext

/**
 * Exports downloaded (or local) novel chapters into an EPUB 3 file stored in `cacheDir/shared/`.
 *
 * When [EpubExportOptions.useSavedTranslations] is enabled, any chapter with a persistently saved
 * AI translation in `AiTranslationStore` uses its translated blocks and translated title.
 */
class NovelEpubExportRunner(private val app: AppContainer) : NovelEpubExporter {
    override suspend fun export(
        sourceId: String,
        titleId: String,
        details: TitleDetails?,
        chapters: List<Chapter>,
        options: EpubExportOptions,
        onProgress: (done: Int, total: Int) -> Unit,
    ): EpubExportResult = withContext(Dispatchers.IO) {
        val translator = ChapterTranslator(app.app)
        val isLocal = sourceId == SourceEngines.LOCAL_NOVEL
        val exported = ArrayList<EpubExportChapter>(chapters.size)
        var translatedCount = 0
        val targetLangCounts = LinkedHashMap<String, Int>()
        val total = chapters.size

        chapters.forEachIndexed { index, chapter ->
            coroutineContext.ensureActive()
            val text = if (isLocal) {
                runCatching { app.titles.loadText(sourceId, titleId, chapter, emptyList()).text }.getOrNull()
            } else {
                app.downloads.localText(sourceId, titleId, chapter.id)
            }
            if (text != null) {
                val originalBlocks = NovelBlocks.parse(text.html)
                var finalTitle = chapter.title
                var finalBlocks = originalBlocks
                if (options.useSavedTranslations) {
                    val saved = app.aiTranslations.load(sourceId, titleId, chapter.id)
                    if (saved != null) {
                        val rendered = translator.renderSaved(originalBlocks, saved.blocksJson)
                        if (rendered != null) {
                            finalBlocks = rendered
                            saved.meta.translatedTitle?.takeIf { it.isNotBlank() }?.let { finalTitle = it }
                            translatedCount++
                            val lang = saved.meta.toLang.trim().lowercase()
                            if (lang.isNotEmpty()) targetLangCounts[lang] = (targetLangCounts[lang] ?: 0) + 1
                        }
                    }
                }
                val images = if (options.includeImages) loadChapterImages(finalBlocks) else emptyMap()
                exported += EpubExportChapter(
                    title = finalTitle,
                    blocks = finalBlocks,
                    images = images,
                )
            }
            onProgress(index + 1, total)
        }

        check(exported.isNotEmpty()) { "No chapters available for export" }

        val bookTitle = details?.title?.takeIf { it.isNotBlank() } ?: titleId
        val cover = if (options.includeCover) loadCover(details?.coverUrl, sourceId) else null
        val sourceLang = app.sources.sourceById(sourceId)?.manifest?.language?.trim()?.lowercase()
            ?.takeIf { it.length in 2..5 && it != "multi" }
        val dominantTranslatedLang = targetLangCounts.maxByOrNull { it.value }?.key
        val bookLang = when {
            dominantTranslatedLang != null && translatedCount * 2 >= exported.size -> dominantTranslatedLang
            sourceLang != null -> sourceLang
            else -> "en"
        }

        val fileName = EpubWriter.suggestedFileName(bookTitle)
        val dir = File(app.app.cacheDir, ReadingLists.SHARED_DIR).apply { mkdirs() }
        val outFile = File(dir, fileName)
        val imageCount = EpubWriter.write(
            targetFile = outFile,
            spec = EpubBookSpec(
                identifier = "urn:lume:$sourceId:$titleId",
                title = bookTitle,
                authors = details?.authors.orEmpty(),
                description = details?.description,
                language = bookLang,
                cover = cover,
                chapters = exported,
            ),
        )
        EpubExportResult(
            file = outFile,
            suggestedFileName = fileName,
            chapterCount = exported.size,
            translatedCount = translatedCount,
            imageCount = imageCount,
        )
    }

    private fun loadChapterImages(blocks: List<NovelBlock>): Map<String, EpubImage> {
        val out = LinkedHashMap<String, EpubImage>()
        for (block in blocks) {
            if (block !is NovelBlock.Image) continue
            val src = block.src.trim()
            if (src.isEmpty() || src in out) continue
            // Keep export 100% offline for chapter images; skip un-downloaded remote URLs.
            if (src.startsWith("http://", ignoreCase = true) || src.startsWith("https://", ignoreCase = true)) continue
            val bytes = readLocalBytes(src) ?: continue
            toEpubImage(bytes)?.let { out[src] = it }
        }
        return out
    }

    private fun loadCover(coverUrl: String?, sourceId: String): EpubImage? {
        val url = coverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = when {
            url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) ->
                fetchRemoteImage(url, sourceId)
            else -> readLocalBytes(url)
        } ?: return null
        return toEpubImage(bytes)
    }

    private fun readLocalBytes(src: String): ByteArray? = runCatching {
        when {
            src.startsWith("content://", ignoreCase = true) ->
                app.app.contentResolver.openInputStream(src.toUri())?.use { it.readCapped(MAX_IMAGE_BYTES) }
            src.startsWith("file://", ignoreCase = true) ->
                File(URI(src)).takeIf { it.isFile }?.inputStream()?.use { it.readCapped(MAX_IMAGE_BYTES) }
            else ->
                File(src).takeIf { it.isFile }?.inputStream()?.use { it.readCapped(MAX_IMAGE_BYTES) }
        }
    }.getOrNull()

    private fun fetchRemoteImage(url: String, sourceId: String): ByteArray? = runCatching {
        val referer = app.sources.sourceById(sourceId)?.manifest?.baseUrl
        val req = Request.Builder().url(url).apply {
            if (!referer.isNullOrBlank()) header("Referer", referer)
        }.build()
        app.http.okHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            resp.body?.byteStream()?.use { it.readCapped(MAX_IMAGE_BYTES) }
        }
    }.getOrNull()

    private fun toEpubImage(bytes: ByteArray): EpubImage? {
        if (bytes.isEmpty()) return null
        val ext = ImageBytes.extension(bytes) ?: return null
        val mime = when (ext) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "avif" -> "image/avif"
            else -> "image/jpeg"
        }
        return EpubImage(bytes, mime, ext)
    }

    private companion object {
        const val MAX_IMAGE_BYTES = 16L * 1024 * 1024
    }
}
