package com.lume.app.data.source

import com.lume.app.R
import com.lume.app.data.ArchiveCache
import com.lume.app.data.local.archive.ArchiveReaders
import com.lume.app.data.local.archive.ComicArchives
import com.lume.app.data.local.pdf.PdfPageUrl
import com.lume.app.data.local.pdf.PdfRendererPool
import com.lume.app.data.locale.appString
import com.lume.app.data.network.AppHttp
import com.lume.app.domain.ComicPage
import com.lume.app.domain.SourceFetchException
import com.lume.app.domain.SourceManifest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.net.URI

/** Builds reader page references for a local PDF, throwing [SourceFetchException] when unreadable. */
internal suspend fun pagesFromPdfFile(pdf: File): List<ComicPage> {
    val count = try {
        PdfRendererPool.pageCount(pdf)
    } catch (e: IOException) {
        throw SourceFetchException(appString(R.string.error_pdf_unreadable))
    } catch (e: SecurityException) {
        throw SourceFetchException(appString(R.string.error_pdf_unreadable))
    }
    return (0 until count).map { ComicPage(index = it, imageUrl = PdfPageUrl.build(pdf.absolutePath, it)) }
}

/** Extracts an archive's images into [outDir], updates cache LRU metadata, and returns reader pages. */
internal fun pagesFromArchiveFile(archive: File, outDir: File): List<ComicPage> {
    val files = ComicArchives.open(archive).use { reader ->
        ArchiveReaders.extractImages(reader, outDir) { i, name -> "%04d_%s".format(i, name.ifBlank { "page_$i" }) }
    }
    ArchiveCache.touch(outDir)
    ArchiveCache.trim(outDir.parentFile ?: outDir, keep = outDir)
    return files.mapIndexed { i, file -> ComicPage(index = i, imageUrl = file.absolutePath) }
}

/** Standard JSON API request headers for companion API hosts paired with [siteBase]. */
internal fun jsonApiHeaders(siteBase: String): Map<String, String> = mapOf(
    "Accept" to "application/json",
    "Origin" to siteBase,
    "Referer" to "$siteBase/",
)

/** Fetches a JSON API body using [jsonApiHeaders] without Cloudflare challenge handling. */
internal suspend fun fetchJsonApiBody(
    http: AppHttp,
    url: String,
    manifest: SourceManifest,
    siteBase: String,
): String = http.get(URI(url), source = manifest, headers = jsonApiHeaders(siteBase), checkCloudflare = false).body

/** Parses [body] into a root [JsonObject]. */
internal fun Json.parseObject(body: String): JsonObject = parseToJsonElement(body).jsonObject

/**
 * Resolves [pathOrUrl] against [baseUri] when it has no scheme.
 * When [queryPrefix] is set and [pathOrUrl] starts with `?`, it is appended to [queryPrefix].
 */
internal fun resolveAbsUri(
    baseUri: URI,
    pathOrUrl: String,
    trimLeadingSlash: Boolean = false,
    queryPrefix: String? = null,
    lenient: Boolean = false,
): URI {
    val parsed = if (lenient) runCatching { URI(pathOrUrl) }.getOrNull() else URI(pathOrUrl)
    return when {
        parsed?.scheme != null -> parsed
        queryPrefix != null && pathOrUrl.startsWith("?") -> baseUri.resolve("$queryPrefix$pathOrUrl")
        trimLeadingSlash -> baseUri.resolve(pathOrUrl.trimStart('/'))
        else -> baseUri.resolve(pathOrUrl)
    }
}
