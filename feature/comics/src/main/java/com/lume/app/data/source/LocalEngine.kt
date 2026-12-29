package com.lume.app.data.source

import android.content.Context
import android.graphics.Bitmap
import com.lume.app.data.ArchiveCache
import com.lume.app.data.local.archive.ArchiveReaders
import com.lume.app.data.local.archive.ComicArchives
import com.lume.app.data.local.pdf.PdfPageUrl
import com.lume.app.data.local.pdf.PdfRendererPool
import com.lume.app.domain.Chapter
import com.lume.app.domain.ComicPage
import com.lume.app.domain.ComicSource
import com.lume.app.domain.FilterList
import com.lume.app.domain.HomeFeed
import com.lume.app.domain.PagedResult
import com.lume.app.domain.SourceManifest
import com.lume.app.domain.TitleDetails
import com.lume.app.domain.TitleSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lume.app.domain.ComicInfo
import com.lume.app.domain.ImageBytes
import com.lume.app.domain.NaturalOrder
import com.lume.app.domain.parseComicInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.ByteArrayOutputStream

/**
 * Local catalogue under filesDir/local/{Series}/{Chapter}/ with jpg, png, webp pages,
 * or a .cbz / .zip archive per chapter.
 */
class LocalEngine(
    private val context: Context,
) : ComicSource {

    override val manifest: SourceManifest = SourceEngines.localManifest

    override val supportsLatest: Boolean = true
    override val supportsPopular: Boolean = true

    private fun rootDir(): File {
        val dir = File(context.filesDir, "local")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun seriesDirs(): List<File> =
        rootDir().listFiles()?.filter { it.isDirectory }?.sortedWith(compareBy(NaturalOrder) { it.name }).orEmpty()

    private fun chapterEntries(series: File): List<File> {
        val children = series.listFiles()?.sortedWith(compareBy(NaturalOrder) { it.name }).orEmpty()
        return children.filter { child ->
            when {
                child.isDirectory -> true
                child.isFile && ArchiveReaders.isChapterFile(child.name) -> true
                else -> false
            }
        }
    }

    private fun isArchive(file: File): Boolean = ArchiveReaders.isArchive(file.name)

    private fun isPdf(file: File): Boolean = ArchiveReaders.isPdf(file.name)

    private fun imageFiles(dir: File): List<File> =
        dir.listFiles()
            ?.filter { it.isFile && isImage(it.name) }
            ?.sortedWith(compareBy(NaturalOrder) { it.name })
            .orEmpty()

    private fun isImage(name: String): Boolean = ImageBytes.isImageName(name)

    /** `cover.*` in the series folder, else the first page of the first chapter (folder or archive). */
    private suspend fun coverFor(series: File): String? {
        series.listFiles()
            ?.firstOrNull { it.isFile && it.nameWithoutExtension.equals("cover", ignoreCase = true) && isImage(it.name) }
            ?.let { return it.absolutePath }
        for (ch in chapterEntries(series)) {
            if (ch.isDirectory) {
                imageFiles(ch).firstOrNull()?.let { return it.absolutePath }
            } else if (isArchive(ch) || isPdf(ch)) {
                firstImageOf(ch)?.let { return it.absolutePath }
            }
        }
        return null
    }

    /** The first page of an archive or PDF, unpacked into the cache once. */
    private suspend fun firstImageOf(archive: File): File? = runCatching {
        val out = File(context.cacheDir, "local_covers/${archive.absolutePath.hashCode().toUInt()}_${archive.lastModified()}")
        out.listFiles()?.firstOrNull { !it.name.endsWith(".part") }?.let { return@runCatching it }
        if (isPdf(archive)) {
            out.mkdirs()
            val dest = File(out, "cover.jpg")
            val part = File(out, "cover.jpg.part")
            val bitmap = PdfRendererPool.render(archive.absolutePath, 0, COVER_PDF_WIDTH)
            try {
                part.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
            } catch (e: Throwable) {
                part.delete()
                throw e
            } finally {
                bitmap.recycle()
            }
            return@runCatching dest
        }
        ComicArchives.open(archive).use { reader ->
            val entry = ArchiveReaders.imageEntries(reader).firstOrNull() ?: return@runCatching null
            out.mkdirs()
            val ext = entry.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "img" }
            val dest = File(out, "cover.$ext")
            val part = File(out, dest.name + ".part")
            try {
                reader.open(entry).use { input -> part.outputStream().use { ArchiveReaders.copyLimited(input, it) } }
                if (!part.renameTo(dest)) {
                    part.copyTo(dest, overwrite = true)
                    part.delete()
                }
            } catch (e: Throwable) {
                part.delete()
                throw e
            }
            dest
        }
    }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    /**
     * Series details from `ComicInfo.xml` (next to the chapters or inside the first archive) or
     * Mihon's `details.json`.
     */
    private fun metadataFor(series: File): ComicInfo? {
        File(series, "details.json").takeIf { it.isFile }?.let { file ->
            runCatching {
                val obj = Json.parseToJsonElement(file.readText()).jsonObject
                fun str(key: String) = (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
                val genres = (obj["genre"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?: str("genre")?.split(',')?.map { it.trim() }.orEmpty()
                return ComicInfo(
                    series = str("title") ?: series.name,
                    summary = str("description"),
                    writer = listOfNotNull(str("author")),
                    penciller = listOfNotNull(str("artist")),
                    genre = genres,
                    status = when (str("status")) {
                        "1" -> "Ongoing"
                        "2", "4" -> "Completed"
                        "5" -> "Cancelled"
                        "6" -> "On hiatus"
                        else -> null
                    },
                )
            }
        }
        File(series, "ComicInfo.xml").takeIf { it.isFile }?.let { file ->
            runCatching {
                file.inputStream().use { input ->
                    ByteArrayOutputStream().also { ArchiveReaders.copyLimited(input, it, MAX_COMIC_INFO_BYTES) }.toString(Charsets.UTF_8.name())
                }
            }.getOrNull()?.let { parseComicInfo(it) }?.let { return it }
        }
        val archive = chapterEntries(series).firstOrNull { it.isFile && isArchive(it) } ?: return null
        return runCatching {
            ComicArchives.open(archive).use { reader ->
                val entry = reader.entries().firstOrNull {
                    ArchiveReaders.isSafeEntryName(it) && it.substringAfterLast('/').equals("ComicInfo.xml", ignoreCase = true)
                } ?: return@use null
                parseComicInfo(
                    reader.open(entry).use { input ->
                        ByteArrayOutputStream().also { ArchiveReaders.copyLimited(input, it, MAX_COMIC_INFO_BYTES) }.toString(Charsets.UTF_8.name())
                    },
                )
            }
        }.getOrNull()
    }

    private suspend fun toSummary(series: File): TitleSummary {
        val chapters = chapterEntries(series)
        return TitleSummary(
            id = series.name,
            title = series.name,
            coverUrl = coverFor(series),
            typeLabel = "Local",
            latestChapter = chapters.lastOrNull()?.nameWithoutExtension,
        )
    }

    override suspend fun getHome(): HomeFeed = withContext(Dispatchers.IO) {
        val items = seriesDirs().map { toSummary(it) }
        HomeFeed(spotlight = items.take(6), latest = items)
    }

    override suspend fun getLatest(page: Int): PagedResult<TitleSummary> = pageSeries(page)

    override suspend fun getPopular(page: Int): PagedResult<TitleSummary> = pageSeries(page)

    private suspend fun pageSeries(page: Int): PagedResult<TitleSummary> = withContext(Dispatchers.IO) {
        val all = seriesDirs().map { toSummary(it) }
        val pageSize = 50
        val from = ((page - 1) * pageSize).coerceAtLeast(0)
        val slice = if (from >= all.size) emptyList() else all.drop(from).take(pageSize)
        PagedResult(items = slice, page = page, hasNext = from + pageSize < all.size)
    }

    override fun getFilters(): FilterList = FilterList()

    override suspend fun search(
        query: String,
        page: Int,
        filters: FilterList,
    ): PagedResult<TitleSummary> = withContext(Dispatchers.IO) {
        val q = query.trim().lowercase()
        val all = seriesDirs()
            .filter { q.isEmpty() || it.name.lowercase().contains(q) }
            .map { toSummary(it) }
        PagedResult(items = all, page = 1, hasNext = false)
    }

    private fun seriesDir(id: String): File? {
        val root = rootDir().canonicalFile
        val series = File(root, id).canonicalFile
        return series.takeIf { it.parentFile == root && it.isDirectory }
    }

    override suspend fun getTitle(id: String): TitleDetails = withContext(Dispatchers.IO) {
        val series = seriesDir(id)
            ?: error(com.lume.app.data.locale.appString(com.lume.app.R.string.error_local_title_missing, id))
        val meta = metadataFor(series)
        TitleDetails(
            id = id,
            title = meta?.series ?: series.name,
            coverUrl = coverFor(series),
            typeLabel = "Local",
            description = meta?.summary ?: com.lume.app.data.locale.appString(
                com.lume.app.R.string.local_files_description,
                series.absolutePath,
            ),
            status = meta?.status,
            authors = meta?.writer.orEmpty(),
            artists = meta?.penciller.orEmpty(),
            genres = meta?.genre.orEmpty(),
        )
    }

    override suspend fun getChapters(titleId: String): List<Chapter> = withContext(Dispatchers.IO) {
        val series = seriesDir(titleId) ?: return@withContext emptyList()
        chapterEntries(series).map { file ->
            val name = if (file.isDirectory) file.name else file.nameWithoutExtension
            Chapter(
                id = file.name,
                title = name,
                url = file.absolutePath,
                number = chapterNumberFrom(name) ?: Regex("""^\D*(\d+(?:[.,]\d+)?)""").find(name)?.groupValues?.get(1)?.replace(',', '.'),
            )
        }.reversed()
    }

    override suspend fun getPages(chapter: Chapter): List<ComicPage> = withContext(Dispatchers.IO) {
        val path = chapter.url
        val file = File(path)
        when {
            file.isDirectory -> imageFiles(file).mapIndexed { i, img ->
                ComicPage(index = i, imageUrl = img.absolutePath)
            }
            file.isFile && isArchive(file) -> pagesFromArchive(file)
            file.isFile && isPdf(file) -> pagesFromPdf(file)
            else -> {
                // Fallback: resolve via title folder + chapter id
                emptyList()
            }
        }
    }

    private suspend fun pagesFromPdf(pdf: File): List<ComicPage> {
        val count = try {
            PdfRendererPool.pageCount(pdf)
        } catch (e: SecurityException) {
            error(com.lume.app.data.locale.appString(com.lume.app.R.string.error_pdf_unreadable))
        } catch (e: java.io.IOException) {
            error(com.lume.app.data.locale.appString(com.lume.app.R.string.error_pdf_unreadable))
        }
        return (0 until count).map { ComicPage(index = it, imageUrl = PdfPageUrl.build(pdf.absolutePath, it)) }
    }

    private fun pagesFromArchive(archive: File): List<ComicPage> {
        val outDir = File(context.cacheDir, "local_zip/${ArchiveCache.dirKey(archive)}")
        val files = ComicArchives.open(archive).use { reader ->
            ArchiveReaders.extractImages(reader, outDir) { i, name -> "%04d_%s".format(i, name.ifBlank { "page_$i" }) }
        }
        ArchiveCache.touch(outDir)
        ArchiveCache.trim(outDir.parentFile ?: outDir, keep = outDir)
        return files.mapIndexed { i, file -> ComicPage(index = i, imageUrl = file.absolutePath) }
    }

    private companion object {
        const val COVER_PDF_WIDTH = 800
        const val MAX_COMIC_INFO_BYTES = 1024L * 1024
    }
}
