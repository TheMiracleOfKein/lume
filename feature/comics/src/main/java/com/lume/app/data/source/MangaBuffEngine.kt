package com.lume.app.data.source

import com.lume.app.data.network.AppHttp
import com.lume.app.domain.Chapter
import com.lume.app.domain.ComicPage
import com.lume.app.domain.ComicSource
import com.lume.app.domain.HomeFeed
import com.lume.app.domain.PagedResult
import com.lume.app.domain.SourceFetchException
import com.lume.app.domain.SourceManifest
import com.lume.app.domain.TitleDetails
import com.lume.app.domain.TitleSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import java.net.URI
import com.lume.app.util.urlEncode

/**
 * MangaBuff.ru — HTML catalogue + CSRF-protected chapter list.
 */
class MangaBuffEngine(
    override val manifest: SourceManifest,
    private val http: AppHttp,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) : ComicSource {
    private val siteBase: String
        get() = manifest.baseUrl.trimEnd('/')

    private val headers: Map<String, String>
        get() = mapOf(
            "Referer" to "$siteBase/",
            "Accept" to "text/html,application/json",
        )

    override suspend fun getHome(): HomeFeed {
        val popular = getPopular()
        return HomeFeed(spotlight = popular.items.take(12), latest = popular.items)
    }

    override suspend fun getLatest(page: Int): PagedResult<TitleSummary> = catalogPage("/manga", page)

    override suspend fun getPopular(page: Int): PagedResult<TitleSummary> = catalogPage("/manga/top", page)

    private suspend fun catalogPage(path: String, page: Int): PagedResult<TitleSummary> {
        val suffix = if (page <= 1) path else "$path?page=$page"
        val response = http.get(URI("$siteBase$suffix"), source = manifest, headers = headers)
        return parseCatalog(response.body, page)
    }

    /**
     * Title cards of a catalogue page. Only links inside a card count: the menu and the "top"
     * tabs also link under `/manga/` (yearly and other collections such as "за 2026 год"),
     * and reading them as titles gave cover-less entries that opened to a 404.
     */
    internal fun parseCatalog(html: String, page: Int): PagedResult<TitleSummary> {
        val doc = Jsoup.parse(html, siteBase)
        doc.select("header, nav, footer, .header, .footer, .breadcrumbs, .pagination").remove()
        val items = LinkedHashMap<String, TitleSummary>()
        val cards = doc.select(CARD_SELECTOR).ifEmpty {
            // Unknown markup: a link counts only when it holds a poster image.
            doc.select("a[href*=/manga/]:has(img)")
        }
        for (card in cards) {
            val a = if (card.`is`("a[href]")) card else card.selectFirst("a[href*=/manga/]") ?: continue
            val slug = slugOf(a.attr("abs:href")) ?: continue
            if (items.containsKey(slug)) continue
            val title = card.selectFirst(".cards__name, .manga-card__name, .card__name, .name")?.text()
                .orEmpty()
                .ifBlank { a.attr("title") }
                .ifBlank { card.selectFirst("img[alt]")?.attr("alt").orEmpty() }
                .ifBlank { a.text() }
                .ifBlank { slug }
            items[slug] = TitleSummary(
                id = slug,
                title = title.trim(),
                coverUrl = coverOf(card),
                typeLabel = card.selectFirst(".cards__info, .manga-card__type")?.text()?.takeIf { it.isNotBlank() },
            )
        }
        return PagedResult(items = items.values.toList(), page = page, hasNext = items.size >= 20)
    }

    /** `https://mangabuff.ru/manga/<slug>` → slug; null for other pages and collections. */
    private fun slugOf(href: String): String? {
        if (!href.startsWith(siteBase)) return null
        val parts = href.removePrefix(siteBase).substringBefore('?').substringBefore('#').trim('/').split('/')
        if (parts.size != 2 || parts[0] != "manga") return null
        val slug = parts[1]
        return slug.takeIf { it.isNotBlank() && it !in RESERVED_PATHS }
    }

    /**
     * The poster URL: lazy images keep the real one in `data-src` (or `srcset`) and a
     * placeholder in `src`; some cards draw it as a CSS background instead.
     */
    private fun coverOf(card: org.jsoup.nodes.Element): String? {
        val img = card.selectFirst("img")
        val fromImg = img?.let { el ->
            sequenceOf("data-src", "data-original", "data-lazy-src", "srcset", "data-srcset", "src")
                .map { attr -> el.attr(attr).trim().substringBefore(' ') }
                .firstOrNull { isImageUrl(it) }
        }
        val fromStyle = (listOf(card) + card.select("[style*=url], [data-bg], [data-background]")).firstNotNullOfOrNull { el ->
            el.attr("data-bg").ifBlank { el.attr("data-background") }.takeIf { isImageUrl(it) }
                ?: CSS_URL.find(el.attr("style"))?.groupValues?.get(1)?.trim()?.takeIf { isImageUrl(it) }
        }
        val raw = fromImg ?: fromStyle ?: return null
        return when {
            raw.startsWith("http") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "$siteBase$raw"
            else -> "$siteBase/$raw"
        }
    }

    private fun isImageUrl(value: String): Boolean =
        value.isNotBlank() && !value.startsWith("data:") && !PLACEHOLDER.containsMatchIn(value)

    override suspend fun search(
        query: String,
        page: Int,
        filters: com.lume.app.domain.FilterList,
    ): PagedResult<TitleSummary> {
        if (page > 1) return PagedResult(emptyList(), page, hasNext = false)
        val q = urlEncode(query)
        val response = http.get(
            URI("$siteBase/search/suggestions?q=$q"),
            source = manifest,
            headers = headers + mapOf(
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json",
            ),
            checkCloudflare = false,
        )
        return parseSearch(response.body)
    }

    /** The JSON array of `/search/suggestions`. */
    internal fun parseSearch(body: String): PagedResult<TitleSummary> {
        val arr = runCatching { json.parseToJsonElement(body) as? JsonArray }.getOrNull()
            ?: JsonArray(emptyList())
        val items = arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val slug = obj["slug"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val title = obj["name"]?.jsonPrimitive?.contentOrNull ?: slug
            val image = obj["image"]?.jsonPrimitive?.contentOrNull
            val cover = image?.let { if (it.startsWith("http")) it else "$siteBase$it" }
            val type = (obj["type"] as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull
            TitleSummary(id = slug, title = title, coverUrl = cover, typeLabel = type)
        }
        return PagedResult(items = items, page = 1, hasNext = false)
    }

    override fun getFilters(): com.lume.app.domain.FilterList = com.lume.app.domain.FilterList()

    override fun webUrl(titleId: String): String = "$siteBase/manga/${titleId.trim('/')}"

    override fun titleIdFromUrl(url: String): String? {
        val parts = com.lume.app.domain.SourceLinks.segments(url, manifest.baseUrl) ?: return null
        val i = parts.indexOf("manga")
        return parts.getOrNull(i + 1)?.takeIf { i >= 0 && it !in RESERVED_PATHS }
    }

    private companion object {
        const val CARD_SELECTOR = ".cards__item, .manga-card, .cards .card"

        /** Pages under `/manga/` that are lists, not titles. */
        val RESERVED_PATHS = setOf("top", "new", "popular", "ongoing", "completed", "random")

        val CSS_URL = Regex("""url\(\s*['"]?([^'")]+)['"]?\s*\)""")

        /** Lazy-load stand-ins that are not the poster. */
        val PLACEHOLDER = Regex("""(?i)(placeholder|plug|blank|no[-_]?image|lazy|loading|spacer)[^/]*\.(png|gif|svg|jpe?g|webp)""")
    }

    override suspend fun getTitle(id: String): TitleDetails {
        val slug = id.trim('/')
        val response = http.get(URI("$siteBase/manga/$slug"), source = manifest, headers = headers)
        return parseDetails(response.body, slug)
    }

    internal fun parseDetails(body: String, slug: String): TitleDetails {
        val doc = Jsoup.parse(body, siteBase)
        val title = doc.selectFirst("h1, .manga__title, .manga-title, title")?.text()
            ?.substringBefore('/')?.trim()
            ?: slug
        val cover = doc.selectFirst(".manga__poster img, .poster img, meta[property=og:image]")
            ?.let { it.attr("abs:src").ifBlank { it.attr("content") } }
        val desc = doc.selectFirst(".manga__description, .description, .manga-desc")?.text()
        val type = doc.selectFirst(".manga__type, .type")?.text()
        val status = doc.selectFirst(".manga__status, .status")?.text()
        val genres = doc.select(".manga__genres a, .genres a, a[href*=/genres/]").map { it.text() }.filter { it.isNotBlank() }
        return TitleDetails(
            id = slug,
            title = title,
            coverUrl = cover?.takeIf { it.isNotBlank() },
            description = desc,
            typeLabel = type,
            status = status,
            genres = genres,
        )
    }

    override suspend fun getChapters(titleId: String): List<Chapter> {
        val slug = titleId.trim('/')
        val page = http.get(URI("$siteBase/manga/$slug"), source = manifest, headers = headers)
        val (mangaId, csrf) = chapterAjaxParams(page.body)
        // Load older chapters via AJAX (returns HTML fragment in JSON.content)
        var ajaxBody: String? = null
        if (csrf.isNotBlank()) {
            runCatching {
                ajaxBody = http.postForm(
                    URI("$siteBase/chapters/load"),
                    source = manifest,
                    headers = mapOf(
                        "Referer" to "$siteBase/manga/$slug",
                        "Origin" to siteBase,
                        "X-Requested-With" to "XMLHttpRequest",
                        "Accept" to "application/json",
                        "X-CSRF-TOKEN" to csrf,
                    ),
                    form = mapOf("manga_id" to mangaId),
                    checkCloudflare = false,
                ).body
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
        return parseChapters(slug, page.body, ajaxBody)
    }

    /** The title id and CSRF token the older-chapters request needs, read from the title page. */
    internal fun chapterAjaxParams(pageBody: String): Pair<String, String> {
        val doc = Jsoup.parse(pageBody, siteBase)
        val mangaId = doc.selectFirst(".manga[data-id], [data-id]")?.attr("data-id")
            ?: throw SourceFetchException("MangaBuff: нет id тайтла")
        val csrf = doc.selectFirst("meta[name=csrf-token]")?.attr("content").orEmpty()
        return mangaId to csrf
    }

    /** [pageBody] is the title page; [ajaxBody] the JSON of `/chapters/load` with the older chapters, if loaded. */
    internal fun parseChapters(slug: String, pageBody: String, ajaxBody: String?): List<Chapter> {
        val chapters = LinkedHashMap<String, Chapter>()
        fun ingest(html: String) {
            val frag = Jsoup.parseBodyFragment(html, siteBase)
            frag.select("a.chapters__item, a[href*=/manga/$slug/]").forEach { a ->
                val href = a.attr("abs:href")
                val path = href.substringAfter(siteBase)
                if (!path.contains("/manga/$slug/")) return@forEach
                val parts = path.trim('/').split('/')
                // manga / slug / volume / chapter
                if (parts.size < 4) return@forEach
                val volume = parts[2]
                val number = parts[3]
                val id = "$slug/$volume/$number"
                val volLabel = a.selectFirst(".chapters__volume span")?.text() ?: volume
                val chLabel = a.selectFirst(".chapters__value span")?.text() ?: number
                val name = a.selectFirst(".chapters__name")?.text().orEmpty()
                chapters.putIfAbsent(
                    id,
                    Chapter(
                        id = id,
                        title = buildString {
                            append("Том $volLabel Глава $chLabel")
                            if (name.isNotBlank()) append(" — $name")
                        },
                        url = path,
                        number = chLabel,
                        volume = volLabel,
                        dateLabel = a.selectFirst(".chapters__add-date")?.text()
                            ?: a.attr("data-chapter-date").ifBlank { null },
                    ),
                )
            }
        }
        ingest(pageBody)
        if (ajaxBody != null) {
            runCatching {
                val root = json.parseToJsonElement(ajaxBody) as? JsonObject
                val content = root?.get("content")?.jsonPrimitive?.contentOrNull
                if (!content.isNullOrBlank()) ingest(content)
            }
        }
        return chapters.values.toList()
    }

    override suspend fun getPages(chapter: Chapter): List<ComicPage> {
        val path = if (chapter.url.startsWith("http")) {
            chapter.url
        } else if (chapter.url.startsWith("/")) {
            "$siteBase${chapter.url}"
        } else {
            "$siteBase/manga/${chapter.id}"
        }
        val response = http.get(URI(path), source = manifest, headers = headers)
        return parsePages(response.body, path)
    }

    internal fun parsePages(body: String, pageUrl: String): List<ComicPage> {
        val doc = Jsoup.parse(body, pageUrl)
        val urls = LinkedHashSet<String>()
        doc.select("img[data-src], img[src]").forEach { img ->
            val u = img.attr("abs:data-src").ifBlank { img.attr("abs:src") }
            if (u.contains("chapters/") || u.contains("c1.mangabuff") || u.contains("c2.mangabuff") ||
                u.contains("c3.mangabuff") || u.contains("c4.mangabuff")
            ) {
                urls += u
            }
        }
        if (urls.isEmpty()) {
            // Regex fallback for lazy-loaded reader
            val regex = Regex("""https://c\d+\.mangabuff\.ru/chapters/[^"'\s]+""")
            regex.findAll(body).forEach { urls += it.value }
        }
        if (urls.isEmpty()) throw SourceFetchException("MangaBuff: нет страниц")
        return urls.mapIndexed { i, u -> ComicPage(index = i, imageUrl = u) }
    }
}
