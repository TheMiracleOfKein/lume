package com.lume.app.data.source

import com.lume.app.R
import com.lume.app.data.locale.appString
import com.lume.app.data.network.AppHttp
import com.lume.app.domain.Chapter
import com.lume.app.domain.ComicPage
import com.lume.app.domain.ComicSource
import com.lume.app.domain.FilterList
import com.lume.app.domain.HomeFeed
import com.lume.app.domain.PagedResult
import com.lume.app.domain.SourceFetchException
import com.lume.app.domain.SourceFilter
import com.lume.app.domain.SourceLinks
import com.lume.app.domain.SourceManifest
import com.lume.app.domain.SourceSetting
import com.lume.app.domain.TitleDetails
import com.lume.app.domain.TitleSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.util.TimeZone

/**
 * Com-X.life (DLE-based Russian manga, manhwa, manhua and comics catalogue).
 *
 * The site sits behind a custom `/_c` browser-fingerprint gate (HTTP 302 → 404), which
 * [com.lume.app.data.network.AntiBot] routes through the app's WebView challenge overlay so
 * clearance cookies are shared with OkHttp.
 *
 * Title ids are the root `.html` slugs (e.g. `34820-ja-soderzhanec-...html`).
 * Chapters and page lists are read from the `window.__DATA__` JSON embedded in the title and
 * `/reader/<newsId>/<chapterId>` pages; catalogue filters come from `window.__XFILTER__`.
 */
class ComXEngine(
    override val manifest: SourceManifest,
    private val http: AppHttp,
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
    private val timeZoneId: () -> String = { TimeZone.getDefault().id },
) : ComicSource {
    private val siteBase: String
        get() = manifest.baseUrl.trimEnd('/')

    private val headers: Map<String, String>
        get() = mapOf("Referer" to "$siteBase/")

    override val filtersWithQuery: Boolean = false

    override suspend fun getHome(): HomeFeed {
        val response = http.get(URI("$siteBase/"), source = manifest, headers = headers)
        return parseHome(response.body)
    }

    internal fun parseHome(html: String): HomeFeed {
        val doc = Jsoup.parse(html, siteBase)
        val spotlight = parseHeroCards(doc, "#hero-tab-watched a.poster.hero-card")
            .ifEmpty { parseHeroCards(doc, "#hero-tab-popular a.poster.hero-card") }
        val latest = parseLatestItems(doc)
        return HomeFeed(
            spotlight = spotlight.ifEmpty { latest }.take(12),
            latest = latest.ifEmpty { spotlight },
        )
    }

    private fun parseHeroCards(doc: Document, selector: String): List<TitleSummary> {
        val items = LinkedHashMap<String, TitleSummary>()
        for (card in doc.select(selector)) {
            val id = slugOf(card.attr("abs:href")) ?: continue
            if (items.containsKey(id)) continue
            val title = cleanTitle(
                card.selectFirst(".poster__title")?.text()
                    .orEmpty()
                    .ifBlank { card.selectFirst("img")?.attr("alt").orEmpty() }
                    .ifBlank { id },
            )
            items[id] = TitleSummary(
                id = id,
                title = title,
                coverUrl = coverOf(card),
            )
        }
        return items.values.toList()
    }

    override suspend fun getLatest(page: Int): PagedResult<TitleSummary> {
        val path = if (page <= 1) "/" else "/page/$page/"
        val response = http.get(URI("$siteBase$path"), source = manifest, headers = headers)
        return parseLatest(response.body, page)
    }

    internal fun parseLatest(html: String, page: Int): PagedResult<TitleSummary> {
        val doc = Jsoup.parse(html, siteBase)
        val items = parseLatestItems(doc)
        if (items.isEmpty()) return parseCatalog(html, page)
        return PagedResult(
            items = items,
            page = page,
            hasNext = hasNextPage(doc, page) || items.size >= 10,
        )
    }

    private fun parseLatestItems(doc: Document): List<TitleSummary> {
        val items = LinkedHashMap<String, TitleSummary>()
        for (row in doc.select("ul#content-load li.latest")) {
            val link = row.selectFirst("p.latest__title a, a.latest__title, a.latest__img") ?: continue
            val id = slugOf(link.attr("abs:href")) ?: continue
            if (items.containsKey(id)) continue
            val rawTitle = row.selectFirst("p.latest__title a, a.latest__title")?.text()
                .orEmpty()
                .ifBlank { row.selectFirst("img")?.attr("alt").orEmpty() }
                .ifBlank { id }
            val latestChapter = row.selectFirst(".latest__chapter a")?.text()
                ?.substringBefore(" от ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            items[id] = TitleSummary(
                id = id,
                title = cleanTitle(rawTitle),
                coverUrl = coverOf(row)?.replace("/uploads/mini/mini/", "/uploads/mini/mid/"),
                latestChapter = latestChapter,
            )
        }
        return items.values.toList()
    }

    override suspend fun getPopular(page: Int): PagedResult<TitleSummary> =
        catalogPage(page, sort = SORT_RATING, filters = FilterList())

    override suspend fun search(query: String, page: Int, filters: FilterList): PagedResult<TitleSummary> {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val pageSuffix = if (page > 1) "page/$page/" else ""
            val response = http.get(
                URI("$siteBase/search/${pathSegment(trimmed)}/$pageSuffix"),
                source = manifest,
                headers = headers,
            )
            return parseCatalog(response.body, page)
        }
        val sort = filters.selected("sort") ?: SORT_RATING
        return catalogPage(page, sort, filters)
    }

    private suspend fun catalogPage(
        page: Int,
        sort: String,
        filters: FilterList,
    ): PagedResult<TitleSummary> {
        val path = catalogPath(page, filters)
        val response = http.postForm(
            URI("$siteBase$path"),
            source = manifest,
            headers = headers,
            form = mapOf(
                "dlenewssortby" to sort,
                "dledirection" to "desc",
                "set_new_sort" to "dle_sort_xfilter",
                "set_direction_sort" to "dle_direction_xfilter",
            ),
        )
        return parseCatalog(response.body, page)
    }

    /** Builds `/ComicList/p.cat=.../g=.../st=.../t=.../adult=.../[page/N/]`. */
    internal fun catalogPath(page: Int, filters: FilterList): String {
        val segments = ArrayList<String>()
        fun addGroup(groupId: String, param: String) {
            val values = filters.checked(groupId)
                .map { it.substringAfter(':') }
                .filter { it.isNotBlank() }
            if (values.isNotEmpty()) segments += "$param=${values.joinToString(",")}"
        }
        addGroup(FILTER_SECTION, "p.cat")
        addGroup(FILTER_GENRES, "g")
        addGroup(FILTER_STATUS, "st")
        addGroup(FILTER_TYPE, "t")
        addGroup(FILTER_AGE, "adult")
        val base = if (segments.isEmpty()) "/ComicList/" else "/ComicList/${segments.joinToString("/")}/"
        return if (page > 1) "${base}page/$page/" else base
    }

    internal fun parseCatalog(html: String, page: Int): PagedResult<TitleSummary> {
        val doc = Jsoup.parse(html, siteBase)
        val items = LinkedHashMap<String, TitleSummary>()
        for (card in doc.select("div.short")) {
            val titleLink = card.selectFirst(".readed__title a, a.readed__img") ?: continue
            val id = slugOf(titleLink.attr("abs:href")) ?: continue
            if (items.containsKey(id)) continue
            val rawTitle = card.selectFirst(".readed__title a")?.text()
                .orEmpty()
                .ifBlank { card.selectFirst("img")?.attr("alt").orEmpty() }
                .ifBlank { id }
            val latestChapter = card.select(".readed__info li")
                .firstOrNull { it.text().contains("Последний выпуск", ignoreCase = true) }
                ?.text()
                ?.substringAfter(':')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
            val catHref = card.selectFirst(".readed__info a[href*=p.cat=]")?.attr("href").orEmpty()
            items[id] = TitleSummary(
                id = id,
                title = cleanTitle(rawTitle),
                coverUrl = coverOf(card),
                typeLabel = typeLabelFromCategoryHref(catHref),
                latestChapter = latestChapter,
            )
        }
        return PagedResult(
            items = items.values.toList(),
            page = page,
            hasNext = hasNextPage(doc, page),
        )
    }

    private fun hasNextPage(doc: Document, page: Int): Boolean {
        if (doc.selectFirst("link[rel=next]") != null) return true
        val nextMarker = "/page/${page + 1}"
        return doc.select(".pagination__pages a, .pagination a").any { it.attr("href").contains(nextMarker) }
    }

    private val siteFilters = SiteFilters(::fetchFilters)

    override suspend fun loadFilters(): FilterList = siteFilters.get(::getFilters)

    private suspend fun fetchFilters(): FilterList {
        val response = http.get(URI("$siteBase/comix-read/"), source = manifest, headers = headers)
        return parseFilters(response.body)
    }

    internal fun parseFilters(html: String): FilterList {
        val raw = extractAssignedJson(html, "window.__XFILTER__") ?: return getFilters()
        val root = runCatching { json.parseToJsonElement(raw).obj() }.getOrNull() ?: return getFilters()
        val items = root["filter_items"].obj() ?: return getFilters()

        fun parseList(field: String, groupId: String, title: String): SourceFilter.Group? {
            val values = items[field].obj()?.get("values").arr().orEmpty()
            val checks = values.mapNotNull { el ->
                val obj = el.obj() ?: return@mapNotNull null
                val id = obj.str("id") ?: return@mapNotNull null
                val label = obj.str("value")?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                SourceFilter.Check("$groupId:$id", label.replaceFirstChar { it.uppercase() })
            }
            return if (checks.isEmpty()) null else SourceFilter.Group(groupId, title, checks)
        }

        val groups = listOfNotNull(
            parseList("p.cat", FILTER_SECTION, appString(R.string.filter_type).ifBlank { "Раздел" }),
            parseList("g", FILTER_GENRES, appString(R.string.filter_genres).ifBlank { "Жанр" }),
            parseList("st", FILTER_STATUS, appString(R.string.filter_status).ifBlank { "Статус" }),
            parseList("t", FILTER_TYPE, appString(R.string.filter_format).ifBlank { "Тип выпуска" }),
            parseList("adult", FILTER_AGE, appString(R.string.filter_age).ifBlank { "Возрастное ограничение" }),
        )
        return if (groups.isEmpty()) getFilters() else FilterList(listOf(sortFilter()) + groups)
    }

    override fun getFilters(): FilterList = FilterList(
        listOf(
            sortFilter(),
            SourceFilter.Group(
                id = FILTER_SECTION,
                name = appString(R.string.filter_type).ifBlank { "Раздел" },
                filters = listOf(
                    SourceFilter.Check("$FILTER_SECTION:3", "Манга"),
                    SourceFilter.Check("$FILTER_SECTION:44", "Манхва"),
                    SourceFilter.Check("$FILTER_SECTION:45", "Маньхуа"),
                    SourceFilter.Check("$FILTER_SECTION:2", "Marvel"),
                    SourceFilter.Check("$FILTER_SECTION:14", "DC Comics"),
                    SourceFilter.Check("$FILTER_SECTION:7", "Dark Horse"),
                    SourceFilter.Check("$FILTER_SECTION:4", "Image"),
                    SourceFilter.Check("$FILTER_SECTION:18", "Разные комиксы"),
                ),
            ),
            SourceFilter.Group(
                id = FILTER_STATUS,
                name = appString(R.string.filter_status).ifBlank { "Статус" },
                filters = listOf(
                    SourceFilter.Check("$FILTER_STATUS:34", "Продолжается"),
                    SourceFilter.Check("$FILTER_STATUS:2", "Завершён"),
                    SourceFilter.Check("$FILTER_STATUS:1", "Завершен, перевод продолжается"),
                    SourceFilter.Check("$FILTER_STATUS:4", "Заморожен"),
                    SourceFilter.Check("$FILTER_STATUS:32", "Приостановлен"),
                ),
            ),
        ),
    )

    private fun sortFilter() = SourceFilter.Select(
        id = "sort",
        name = appString(R.string.filter_sort).ifBlank { "Сортировка" },
        options = listOf(SORT_RATING, "news_read", "editdate", "date", "year", "title"),
        labels = listOf(
            appString(R.string.filter_sort_rating).ifBlank { "Популярность" },
            appString(R.string.filter_sort_views).ifBlank { "Посещаемость" },
            appString(R.string.filter_sort_latest).ifBlank { "По обновлению" },
            appString(R.string.filter_sort_new).ifBlank { "По дате" },
            appString(R.string.filter_sort_year).ifBlank { "По году" },
            appString(R.string.filter_sort_title).ifBlank { "По алфавиту" },
        ),
    )

    override suspend fun getTitle(id: String): TitleDetails {
        val slug = slugOf(id) ?: id.trimStart('/')
        val response = http.get(URI("$siteBase/$slug"), source = manifest, headers = headers)
        return parseDetails(response.body, slug)
    }

    internal fun parseDetails(html: String, id: String): TitleDetails {
        val doc = Jsoup.parse(html, siteBase)
        val seriesJson = findComicSeriesJsonLd(doc)
        val title = doc.selectFirst(".page__header h1")?.text()?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: seriesJson.str("name")
            ?: id

        val altNames = (seriesJson.str("alternateName") ?: doc.selectFirst(".page__title-original")?.text())
            ?.split(" / ", " | ")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() && it != title }
            ?.distinct()
            .orEmpty()

        val cover = doc.selectFirst(".page__poster img, .img-wide img")
            ?.let { imgUrl(it) }
            ?: doc.selectFirst("meta[property=og:image]")?.attr("content")?.takeIf { it.isNotBlank() }
            ?: seriesJson.str("image")

        val description = htmlToText(doc.selectFirst(".page__text")?.html())
            ?: seriesJson.str("description")

        var author: String? = null
        var artist: String? = null
        var publisher: String? = null
        var year: Int? = null
        var rawStatus: String? = null
        for (li in doc.select(".page__list li")) {
            val label = li.selectFirst("div, span, b")?.text().orEmpty().trim().lowercase()
            val value = li.text().substringAfter(':').trim().takeIf { it.isNotBlank() } ?: continue
            when {
                label.startsWith("автор") -> author = value
                label.startsWith("художник") -> artist = value
                label.startsWith("издатель") -> publisher = value
                label.startsWith("год") -> year = Regex("""\d{4}""").find(value)?.value?.toIntOrNull()
                label.startsWith("статус") -> rawStatus = value
            }
        }
        if (year == null) year = seriesJson.str("startDate")?.toIntOrNull()

        val categoryText = doc.select(".speedbar a").lastOrNull()?.text()?.trim().orEmpty()
        val typeLabel = typeLabelFromText(categoryText)
        val genres = doc.select(".page__tags a").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()

        val score = doc.selectFirst(".page__activity-votes")?.textNodes()
            ?.map { it.text().trim() }
            ?.firstOrNull { it.isNotEmpty() }
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf { it > 0.0 }
            ?.let { if (it <= 5.0) it * 2.0 else it }

        return TitleDetails(
            id = id,
            title = title,
            altTitle = altNames.firstOrNull(),
            coverUrl = cover,
            description = description,
            authors = (author ?: publisher)?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            artists = artist?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            typeLabel = typeLabel,
            status = normalizeStatus(rawStatus),
            genres = genres,
            otherNames = altNames.take(MAX_OTHER_NAMES),
            year = year,
            score = score,
        )
    }

    private fun findComicSeriesJsonLd(doc: Document): JsonObject? {
        for (script in doc.select("script[type=application/ld+json]")) {
            val root = runCatching { json.parseToJsonElement(script.data()).obj() }.getOrNull() ?: continue
            val graph = root["@graph"].arr() ?: JsonArray(listOf(root))
            for (node in graph) {
                val obj = node.obj() ?: continue
                if (obj.str("@type") == "ComicSeries") return obj
            }
        }
        return null
    }

    override suspend fun getChapters(titleId: String): List<Chapter> {
        val slug = slugOf(titleId) ?: titleId.trimStart('/')
        val response = http.get(URI("$siteBase/$slug"), source = manifest, headers = headers)
        return parseChapters(response.body)
    }

    internal fun parseChapters(html: String): List<Chapter> {
        val raw = extractAssignedJson(html, "window.__DATA__")
        if (raw != null) {
            val data = runCatching { json.parseToJsonElement(raw).obj() }.getOrNull()
            val newsId = data.str("news_id")
            val list = data?.get("chapters").arr()
            if (newsId != null && list != null) {
                return list.mapNotNull { el ->
                    val item = el.obj() ?: return@mapNotNull null
                    val chId = item.str("id") ?: return@mapNotNull null
                    val volume = item.str("volume")?.takeIf { it != "0" }
                    val number = item.str("number") ?: item.str("posi")
                    val rawTitle = item.str("title").orEmpty().trim()
                    Chapter(
                        id = "$newsId/$chId",
                        title = formatChapterTitle(rawTitle, volume, number),
                        url = "/reader/$newsId/$chId",
                        number = number,
                        volume = volume,
                        dateLabel = item.str("date"),
                    )
                }
            }
        }
        // SSR fallback when window.__DATA__ is absent.
        val doc = Jsoup.parse(html, siteBase)
        return doc.select("nav.chapters-ssr a[href^=/reader/]").mapNotNull { a ->
            val path = a.attr("href").trim()
            val parts = path.trim('/').split('/')
            if (parts.size < 3) return@mapNotNull null
            val id = "${parts[1]}/${parts[2]}"
            val label = a.text().trim().ifBlank { parts[2] }
            Chapter(
                id = id,
                title = label,
                url = path,
                number = chapterNumberFrom(label),
            )
        }
    }

    override suspend fun getPages(chapter: Chapter): List<ComicPage> {
        val url = when {
            chapter.url.startsWith("http") -> chapter.url
            chapter.url.startsWith("/") -> "$siteBase${chapter.url}"
            else -> "$siteBase/reader/${chapter.id.trimStart('/')}"
        }
        val response = http.get(URI(url), source = manifest, headers = headers)
        return parsePages(response.body)
    }

    internal fun parsePages(html: String): List<ComicPage> {
        if ("adult__header" in html) {
            throw SourceFetchException(appString(R.string.error_pages_failed_named, manifest.name).ifBlank { "Com-X: 18+ age check" })
        }
        val raw = extractAssignedJson(html, "window.__DATA__")
            ?: throw SourceFetchException(appString(R.string.error_source_changed, manifest.name).ifBlank { "Com-X: reader data missing" })
        val data = runCatching { json.parseToJsonElement(raw).obj() }.getOrNull()
            ?: throw SourceFetchException(appString(R.string.error_source_changed, manifest.name).ifBlank { "Com-X: reader data invalid" })
        val images = data["images"].arr().orEmpty().mapNotNull { it.str() }
        if (images.isEmpty()) {
            throw SourceFetchException(appString(R.string.error_pages_failed_named, manifest.name).ifBlank { "Com-X: no pages" })
        }
        val defaultHost = data.str("host") ?: DEFAULT_IMG_HOST
        val ruHost = data.str("host_ru") ?: RU_IMG_HOST
        val configured = manifest.configString(SETTING_IMAGE_HOST)?.takeIf { it.isNotBlank() && it != IMAGE_HOST_AUTO }
        val host = configured ?: if (isRussianTimezone(timeZoneId())) ruHost else defaultHost
        return images.mapIndexed { index, path ->
            val url = if (path.startsWith("http://") || path.startsWith("https://")) {
                path
            } else {
                "https://$host/comix/${path.trimStart('/')}"
            }
            ComicPage(index = index, imageUrl = url)
        }
    }

    override fun settings(): List<SourceSetting> = listOf(
        SourceSetting.Choice(
            key = SETTING_IMAGE_HOST,
            title = appString(R.string.source_setting_image_server).ifBlank { "Image server" },
            options = listOf(
                IMAGE_HOST_AUTO to appString(R.string.source_setting_auto).ifBlank { "Auto" },
                DEFAULT_IMG_HOST to DEFAULT_IMG_HOST,
                RU_IMG_HOST to RU_IMG_HOST,
            ),
            default = IMAGE_HOST_AUTO,
        ),
    )

    override fun webUrl(titleId: String): String = "$siteBase/${titleId.trimStart('/')}"

    override fun titleIdFromUrl(url: String): String? {
        val parts = SourceLinks.segments(url, manifest.baseUrl) ?: return null
        val candidate = parts.lastOrNull() ?: return null
        return candidate.takeIf { TITLE_SLUG.matches(it) }
    }

    private fun slugOf(href: String): String? {
        val clean = href.substringBefore('?').substringBefore('#').trimEnd('/')
        val segment = clean.substringAfterLast('/')
        return segment.takeIf { TITLE_SLUG.matches(it) }
    }

    private fun coverOf(container: Element): String? =
        container.selectFirst("img")?.let(::imgUrl)

    private fun imgUrl(img: Element): String? {
        val raw = sequenceOf("data-src", "data-original", "src")
            .map { img.attr(it).trim() }
            .firstOrNull { it.isNotBlank() && !it.startsWith("data:") }
            ?: return null
        return when {
            raw.startsWith("http://") || raw.startsWith("https://") -> raw
            raw.startsWith("//") -> "https:$raw"
            raw.startsWith("/") -> "$siteBase$raw"
            else -> "$siteBase/$raw"
        }
    }

    private fun cleanTitle(raw: String): String {
        val trimmed = raw.trim()
        if (" / " in trimmed) {
            val after = trimmed.substringAfterLast(" / ").trim()
            if (after.isNotBlank()) return after
        }
        return trimmed
    }

    private fun formatChapterTitle(rawTitle: String, volume: String?, number: String?): String {
        if (volume != null && number != null) {
            val prefix = "$volume - $number"
            if (rawTitle == prefix) return "Том $volume Глава $number"
            if (rawTitle.startsWith("$prefix ")) {
                val rest = rawTitle.removePrefix(prefix).trim()
                if (rest.isNotBlank()) return "Том $volume Глава $number — $rest"
            }
        }
        return rawTitle.ifBlank {
            buildString {
                if (volume != null) append("Том $volume ")
                if (number != null) append("Глава $number")
            }.trim()
        }
    }

    private fun typeLabelFromCategoryHref(href: String): String? = when {
        "p.cat=3/" in href || href.endsWith("p.cat=3") -> appString(R.string.type_manga).ifBlank { "Манга" }
        "p.cat=44/" in href || href.endsWith("p.cat=44") -> appString(R.string.type_manhwa).ifBlank { "Манхва" }
        "p.cat=45/" in href || href.endsWith("p.cat=45") -> appString(R.string.type_manhua).ifBlank { "Маньхуа" }
        "p.cat=" in href -> appString(R.string.type_comic).ifBlank { "Комикс" }
        else -> null
    }

    private fun typeLabelFromText(raw: String): String? = when (raw.lowercase()) {
        "манга", "manga" -> appString(R.string.type_manga).ifBlank { "Манга" }
        "манхва", "manhwa" -> appString(R.string.type_manhwa).ifBlank { "Манхва" }
        "маньхуа", "manhua" -> appString(R.string.type_manhua).ifBlank { "Маньхуа" }
        "" -> null
        else -> appString(R.string.type_comic).ifBlank { "Комикс" }
    }

    private fun normalizeStatus(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val lower = raw.lowercase()
        return when {
            "продолжается" in lower || "онгоинг" in lower -> appString(R.string.filter_status_ongoing).ifBlank { raw }
            "заверш" in lower || "лимитка" in lower || "ван-шот" in lower || "ван шот" in lower ->
                appString(R.string.filter_status_completed).ifBlank { raw }
            "заморож" in lower || "приостанов" in lower -> appString(R.string.filter_status_hiatus).ifBlank { raw }
            else -> raw
        }
    }

    internal companion object {
        const val SORT_RATING = "rating"
        const val FILTER_SECTION = "section"
        const val FILTER_GENRES = "genres"
        const val FILTER_STATUS = "status"
        const val FILTER_TYPE = "type"
        const val FILTER_AGE = "age"
        const val SETTING_IMAGE_HOST = "imageHost"
        const val IMAGE_HOST_AUTO = "auto"
        const val DEFAULT_IMG_HOST = "img.com-x.life"
        const val RU_IMG_HOST = "rus.com-x.life"
        const val MAX_OTHER_NAMES = 15

        private val TITLE_SLUG = Regex("""^\d+-.+\.html$""")

        private val RU_TIMEZONES = Regex(
            """^Europe/(Moscow|Kaliningrad|Samara|Kirov|Volgograd|Astrakhan|Saratov|Ulyanovsk)$|^Asia/(Yekaterinburg|Omsk|Novosibirsk|Barnaul|Tomsk|Novokuznetsk|Krasnoyarsk|Irkutsk|Chita|Yakutsk|Khandyga|Vladivostok|Ust-Nera|Magadan|Sakhalin|Srednekolymsk|Kamchatka|Anadyr)$""",
        )

        fun isRussianTimezone(tz: String): Boolean = RU_TIMEZONES.matches(tz)

        /**
         * Extracts the balanced JSON object literal assigned to [variable] (e.g. `window.__DATA__`).
         * Safe when string values inside the JSON contain semicolons or closing braces.
         */
        fun extractAssignedJson(html: String, variable: String): String? {
            val anchor = html.indexOf(variable)
            if (anchor < 0) return null
            val eq = html.indexOf('=', anchor + variable.length)
            if (eq < 0) return null
            var i = eq + 1
            while (i < html.length && html[i].isWhitespace()) i++
            if (i >= html.length || html[i] != '{') return null
            val start = i
            var depth = 0
            var inString = false
            var escaped = false
            while (i < html.length) {
                val c = html[i]
                if (inString) {
                    if (escaped) {
                        escaped = false
                    } else if (c == '\\') {
                        escaped = true
                    } else if (c == '"') {
                        inString = false
                    }
                } else {
                    when (c) {
                        '"' -> inString = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) return html.substring(start, i + 1)
                        }
                    }
                }
                i++
            }
            return null
        }
    }
}
