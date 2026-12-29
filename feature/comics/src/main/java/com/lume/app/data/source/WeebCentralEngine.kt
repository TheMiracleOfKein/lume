package com.lume.app.data.source

import com.lume.app.R
import com.lume.app.data.locale.appString
import com.lume.app.data.network.AppHttp
import com.lume.app.domain.BrowseSection
import com.lume.app.domain.Chapter
import com.lume.app.domain.ComicPage
import com.lume.app.domain.ComicSource
import com.lume.app.domain.FilterList
import com.lume.app.domain.PagedResult
import com.lume.app.domain.SourceFetchException
import com.lume.app.domain.SourceFilter
import com.lume.app.domain.SourceManifest
import com.lume.app.domain.TitleDetails
import com.lume.app.domain.TitleSummary
import com.lume.app.domain.choose
import com.lume.app.domain.include
import org.jsoup.Jsoup
import java.net.URI
import com.lume.app.util.urlEncode

/** WeebCentral catalogue (search/data + full-chapter-list + /images). */
class WeebCentralEngine(
    override val manifest: SourceManifest,
    private val http: AppHttp,
) : ComicSource {
    private val limit = 32

    override suspend fun getPopular(page: Int) =
        searchData(page = page, text = "", sort = "Popularity", order = "Descending")

    override suspend fun getLatest(page: Int) =
        searchData(page = page, text = "", sort = "Latest Updates", order = "Descending")

    override suspend fun search(query: String, page: Int, filters: FilterList): PagedResult<TitleSummary> {
        val sort = filters.sort("sort")
        val extra = buildString {
            filters.included("tags").forEach { append("&included_tag=${urlEncode(it.substringAfter(':'))}") }
            filters.excluded("tags").forEach { append("&excluded_tag=${urlEncode(it.substringAfter(':'))}") }
            filters.checked("type").forEach { append("&included_type=${urlEncode(it.substringAfter(':'))}") }
            filters.checked("status").forEach { append("&included_status=${urlEncode(it.substringAfter(':'))}") }
        }
        return searchData(
            page = page,
            text = query,
            sort = sort?.selectedValue ?: if (query.isBlank()) "Popularity" else "Best Match",
            order = if (sort?.ascending == true) "Ascending" else "Descending",
            extra = extra,
        )
    }

    private val siteFilters = SiteFilters(::fetchFilters)

    override suspend fun loadFilters(): FilterList = siteFilters.get(::getFilters)

    /** Tags from the search page's form (`tag-<name>-value` inputs). */
    private suspend fun fetchFilters(): FilterList {
        val doc = Jsoup.parse(http.get(manifest.baseUri.resolve("/search"), source = manifest).body)
        val tags = doc.select("input[id^=tag-][id$=-value]").mapNotNull { it.attr("value").trim().ifEmpty { null } }.distinct()
        if (tags.isEmpty()) throw SourceFetchException("WeebCentral: no tags")
        return FilterList(
            getFilters().filters + SourceFilter.Group(
                id = "tags",
                name = appString(R.string.filter_genres),
                filters = tags.map { SourceFilter.TriState("tags:$it", it) },
            ),
        )
    }

    override fun browseSections(): List<BrowseSection> {
        val base = getFilters()
        return listOf(
            BrowseSection("new", appString(R.string.section_latest_titles), base.choose("sort", "Recently Added")),
            BrowseSection("completed", appString(R.string.section_completed), base.choose("sort", "Popularity").include("status:Complete")),
            BrowseSection("manhwa", appString(R.string.type_manhwa), base.choose("sort", "Popularity").include("type:Manhwa")),
        )
    }

    override fun getFilters(): FilterList = FilterList(
        listOf(
            com.lume.app.domain.SourceFilter.Sort(
                id = "sort",
                name = com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort),
                options = listOf("Best Match", "Popularity", "Latest Updates", "Recently Added", "Alphabet"),
                labels = listOf(
                    com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort_relevance),
                    com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort_popular),
                    com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort_latest),
                    com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort_new),
                    com.lume.app.data.locale.appString(com.lume.app.R.string.filter_sort_title),
                ),
            ),
            SourceFilter.Group(
                id = "type",
                name = appString(R.string.filter_type),
                filters = listOf(
                    SourceFilter.Check("type:Manga", appString(R.string.type_manga)),
                    SourceFilter.Check("type:Manhwa", appString(R.string.type_manhwa)),
                    SourceFilter.Check("type:Manhua", appString(R.string.type_manhua)),
                    SourceFilter.Check("type:OEL", "OEL"),
                ),
            ),
            SourceFilter.Group(
                id = "status",
                name = appString(R.string.filter_status),
                filters = listOf(
                    SourceFilter.Check("status:Ongoing", appString(R.string.filter_status_ongoing)),
                    SourceFilter.Check("status:Complete", appString(R.string.filter_status_completed)),
                    SourceFilter.Check("status:Hiatus", appString(R.string.filter_status_hiatus)),
                    SourceFilter.Check("status:Canceled", appString(R.string.filter_status_cancelled)),
                ),
            ),
        ),
    )

    private suspend fun searchData(
        page: Int,
        text: String,
        sort: String,
        order: String,
        extra: String = "",
    ): PagedResult<TitleSummary> {
        val offset = (page - 1) * limit
        val q = buildString {
            append("text=${urlEncode(text)}")
            append("&sort=${urlEncode(sort)}")
            append("&order=${urlEncode(order)}")
            append("&official=Any&anime=Any&adult=Any")
            append("&display_mode=${urlEncode("Full Display")}")
            append("&limit=$limit&offset=$offset")
            append(extra)
        }
        val response = http.get(
            URI("${manifest.baseUrl.trimEnd('/')}/search/data?$q"),
            source = manifest,
        )
        return parseTitleList(response.body, page)
    }

    internal fun parseTitleList(body: String, page: Int): PagedResult<TitleSummary> {
        val doc = Jsoup.parse(body, manifest.baseUrl)
        val items = doc.select("article > section > a").mapNotNull { a ->
            val href = a.attr("abs:href")
            if (!href.contains("/series/")) return@mapNotNull null
            val path = runCatching { URI(href).path }.getOrNull().orEmpty()
            if (path.isEmpty()) return@mapNotNull null
            val title = a.selectFirst("div:not([class]):last-child")?.text()?.trim()
                ?: a.text().trim()
            if (title.isEmpty()) return@mapNotNull null
            val cover = coverFromSrcset(a.selectFirst("source")?.attr("srcset"))
                ?: a.selectFirst("img")?.attr("abs:src")
            TitleSummary(id = path, title = title, coverUrl = cover)
        }
        val hasNext = items.isNotEmpty() && (doc.selectFirst("button[hx-get*=/search/data]") != null || items.size >= limit)
        return PagedResult(items = items, page = page, hasNext = hasNext)
    }

    override suspend fun getTitle(id: String): TitleDetails {
        val response = http.get(abs(id), source = manifest)
        return parseDetails(response.body, id)
    }

    internal fun parseDetails(body: String, id: String): TitleDetails {
        val doc = Jsoup.parse(body, manifest.baseUrl)
        val sections = doc.select("section[x-data] > section")
        val meta = sections.getOrNull(0)
        val details = sections.getOrNull(1)
        val title = details?.selectFirst("h1")?.text()?.trim()
            ?: doc.selectFirst("h1")?.text()?.trim().orEmpty()
        val cover = coverFromSrcset(meta?.selectFirst("source")?.attr("srcset"))
            ?: meta?.selectFirst("img")?.attr("abs:src")
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")
        val description = details?.selectFirst("li:has(strong:contains(Description)) > p")?.text()?.trim()
        val authors = meta?.select("ul > li:has(strong:contains(Author)) > span > a")
            ?.map { it.text().trim() }.orEmpty()
        val genres = meta?.select("ul > li:has(strong:contains(Tag),strong:contains(Type)) a")
            ?.map { it.text().trim() }.orEmpty()
        val status = meta?.selectFirst("ul > li:has(strong:contains(Status)) > a")?.text()?.trim()
        return TitleDetails(
            id = id,
            title = title.ifEmpty { id },
            coverUrl = cover,
            description = description,
            authors = authors,
            genres = genres,
            status = status,
        )
    }

    override suspend fun getChapters(titleId: String): List<Chapter> {
        val seriesId = titleId.trim('/').split('/').getOrNull(1)
            ?: throw SourceFetchException(appString(R.string.error_pages_failed_named, manifest.name))
        val response = http.get(
            manifest.baseUri.resolve("/series/$seriesId/full-chapter-list"),
            source = manifest,
        )
        return parseChapters(response.body)
    }

    internal fun parseChapters(body: String): List<Chapter> {
        val doc = Jsoup.parse(body, manifest.baseUrl)
        return doc.select("div[x-data] > a, a[href*=/chapters/]").mapNotNull { a ->
            val href = a.attr("abs:href").ifBlank {
                val rel = a.attr("href")
                if (rel.startsWith("/")) manifest.baseUri.resolve(rel).toString() else return@mapNotNull null
            }
            if (!href.contains("/chapters/")) return@mapNotNull null
            val path = runCatching { URI(href).path }.getOrNull().orEmpty()
            if (path.isEmpty()) return@mapNotNull null
            val name = a.selectFirst("span.flex > span")?.text()?.trim()
                ?: a.text().replace(Regex("\\s+"), " ").trim()
            Chapter(
                id = path,
                title = name.ifEmpty { path.substringAfterLast('/') },
                url = path,
                dateLabel = a.selectFirst("time[datetime]")?.attr("datetime")?.take(10),
            )
        }.distinctBy { it.id }
    }

    override suspend fun getPages(chapter: Chapter): List<ComicPage> {
        val chapterPath = chapter.url.ifBlank { chapter.id }.trimEnd('/')
        val uri = manifest.baseUri.resolve(
            "$chapterPath/images?is_prev=False&reading_style=long_strip",
        )
        val response = http.get(uri, source = manifest)
        return parsePages(response.body)
    }

    internal fun parsePages(body: String): List<ComicPage> {
        val doc = Jsoup.parse(body, manifest.baseUrl)
        val imgs = doc.select("section[x-data*=scroll] > img, section[x-data] img, img[src*=manga]")
        val pages = imgs.mapNotNull { img ->
            val url = img.attr("abs:src").ifBlank { img.attr("src") }
            url.takeIf { it.startsWith("http") }
        }.distinct().mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
        if (pages.isEmpty()) throw SourceFetchException(appString(R.string.error_pages_failed_named, manifest.name))
        return pages
    }

    private fun coverFromSrcset(srcset: String?): String? {
        if (srcset.isNullOrBlank()) return null
        val url = srcset.split(',').lastOrNull()?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotEmpty() }
            ?: return null
        // Upgrade WeebCentral thumbnail path segment only, without mutating domain/other segments.
        val resolved = runCatching {
            val u = URI(url)
            val path = u.path?.replace(Regex("/small(?=/|\\.)"), "/normal")
            if (path != null && path != u.path) URI(u.scheme, u.authority, path, u.query, u.fragment).toString() else url
        }.getOrElse { url }
        return resolved.takeIf { it.startsWith("http") } ?: manifest.baseUri.resolve(resolved).toString()
    }

    private fun abs(pathOrUrl: String): URI {
        val parsed = URI(pathOrUrl)
        return if (parsed.scheme != null) parsed else manifest.baseUri.resolve(pathOrUrl.trimStart('/'))
    }
}
