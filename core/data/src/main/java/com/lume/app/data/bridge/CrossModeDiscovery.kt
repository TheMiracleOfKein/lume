package com.lume.app.data.bridge

import com.lume.app.domain.MediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** A related title discovered via AniList or Shikimori (e.g. a manga's light novel source). */
data class RelatedTitleCandidate(
    val title: String,
    val allNames: List<String>,
    val coverUrl: String? = null,
    val remoteId: String,
    val relationType: String,
    val from: String,
    val url: String? = null,
    val adult: Boolean = false,
)

/** One AniList media node returned when searching for a title to inspect its relations. */
data class AniListRelationHost(
    val remoteId: String,
    val names: List<String>,
    val related: List<RelatedTitleCandidate>,
)

// ---- AniList relations -------------------------------------------------------------------------

private const val ANILIST_TITLE = "title{romaji english native}"
private const val ANILIST_RELATION_FIELDS =
    "id format $ANILIST_TITLE synonyms relations{edges{relationType node{id type format $ANILIST_TITLE synonyms coverImage{large} siteUrl isAdult}}}"

/** GraphQL body to fetch relations of a known AniList media ID. */
fun aniListRelationsByIdBody(mediaId: Long): String =
    """{"query":"query(${'$'}id:Int){Media(id:${'$'}id,type:MANGA){$ANILIST_RELATION_FIELDS}}","variables":{"id":$mediaId}}"""

/** GraphQL body to search AniList for a title of [kind] along with its relations. */
fun aniListRelationsSearchBody(json: Json, query: String, kind: MediaKind): String {
    val format = if (kind == MediaKind.Novel) "format_in:[NOVEL]" else "format_not_in:[NOVEL]"
    return """{"query":"query(${'$'}search:String){Page(perPage:5){media(search:${'$'}search,type:MANGA,$format){$ANILIST_RELATION_FIELDS}}}","variables":{"search":${json.encodeToString(query)}}}"""
}

/**
 * Parses an AniList `Media` or `Page.media` response, extracting each host entry together with its
 * cross-mode related titles matching [targetKind] (`ADAPTATION`, `SOURCE`, or `ALTERNATIVE`).
 */
fun parseAniListRelations(json: Json, text: String, targetKind: MediaKind): List<AniListRelationHost> {
    val data = runCatching { json.parseToJsonElement(text) }.getOrNull().obj()?.get("data").obj() ?: return emptyList()
    val media = data["Page"].obj()?.get("media") as? JsonArray
        ?: listOfNotNull(data["Media"].obj())
    return media.mapNotNull { el ->
        val obj = el.obj() ?: return@mapNotNull null
        val id = obj["id"].str() ?: return@mapNotNull null
        val names = aniListNames(obj["title"].obj()) +
            (obj["synonyms"] as? JsonArray).orEmpty().mapNotNull { it.str()?.trim()?.takeIf(String::isNotEmpty) }
        val edges = (obj["relations"].obj()?.get("edges") as? JsonArray).orEmpty()
        val related = edges.mapNotNull { edgeEl ->
            val edge = edgeEl.obj() ?: return@mapNotNull null
            val relType = edge["relationType"].str()?.uppercase() ?: return@mapNotNull null
            if (relType !in ANILIST_BRIDGE_RELATIONS) return@mapNotNull null
            val node = edge["node"].obj() ?: return@mapNotNull null
            if (node["type"].str()?.uppercase() != "MANGA") return@mapNotNull null
            val format = node["format"].str()?.uppercase() ?: return@mapNotNull null
            val isNovel = format == "NOVEL"
            val matchesTarget = when (targetKind) {
                MediaKind.Novel -> isNovel
                MediaKind.Comics -> !isNovel && format in ANILIST_COMICS_FORMATS
                else -> false
            }
            if (!matchesTarget) return@mapNotNull null
            val nodeId = node["id"].str() ?: return@mapNotNull null
            val nodeNames = (
                aniListNames(node["title"].obj()) +
                    (node["synonyms"] as? JsonArray).orEmpty().mapNotNull { it.str()?.trim()?.takeIf(String::isNotEmpty) }
                ).distinct()
            val primary = nodeNames.firstOrNull() ?: return@mapNotNull null
            RelatedTitleCandidate(
                title = primary,
                allNames = nodeNames,
                coverUrl = node["coverImage"].obj()?.get("large").str(),
                remoteId = nodeId,
                relationType = relType,
                from = "AniList",
                url = node["siteUrl"].str(),
                adult = node["isAdult"].str() == "true",
            )
        }.sortedBy { relationPriority(it.relationType) }
        AniListRelationHost(id, names.distinct(), related)
    }
}

private fun aniListNames(title: JsonObject?): List<String> =
    listOf("english", "romaji", "native").mapNotNull { title?.get(it).str()?.trim()?.takeIf(String::isNotEmpty) }

private fun relationPriority(type: String): Int = when (type.uppercase()) {
    "SOURCE", "ADAPTATION" -> 0
    else -> 1
}

private val ANILIST_BRIDGE_RELATIONS = setOf("ADAPTATION", "SOURCE", "ALTERNATIVE")
private val ANILIST_COMICS_FORMATS = setOf("MANGA", "ONE_SHOT")

// ---- Shikimori /related ------------------------------------------------------------------------

/** Public Shikimori related-entries URL for a manga or ranobe [remoteId]. */
fun shikimoriRelatedUrl(apiUrl: String, kind: MediaKind, remoteId: String): String =
    "$apiUrl/${if (kind == MediaKind.Novel) "ranobe" else "mangas"}/$remoteId/related"

/**
 * Parses Shikimori's `/api/mangas/{id}/related` or `/api/ranobe/{id}/related` response, keeping
 * entries whose kind matches [targetKind].
 */
fun parseShikimoriRelated(
    json: Json,
    text: String,
    targetKind: MediaKind,
    baseUrl: String = "https://shikimori.io",
): List<RelatedTitleCandidate> {
    val array = runCatching { json.parseToJsonElement(text) }.getOrNull() as? JsonArray ?: return emptyList()
    return array.mapNotNull { el ->
        val obj = el.obj() ?: return@mapNotNull null
        val relation = obj["relation"].str()?.trim().orEmpty()
        if (relation.lowercase() !in SHIKIMORI_BRIDGE_RELATIONS) return@mapNotNull null
        val manga = obj["manga"].obj() ?: return@mapNotNull null
        val kind = manga["kind"].str()?.lowercase() ?: return@mapNotNull null
        val isNovel = kind == "light_novel" || kind == "novel"
        val matchesTarget = when (targetKind) {
            MediaKind.Novel -> isNovel
            MediaKind.Comics -> !isNovel && kind in SHIKIMORI_COMICS_KINDS
            else -> false
        }
        if (!matchesTarget) return@mapNotNull null
        val id = manga["id"].str() ?: return@mapNotNull null
        val en = manga["name"].str()?.trim()?.takeIf(String::isNotEmpty)
        val ru = manga["russian"].str()?.trim()?.takeIf(String::isNotEmpty)
        val names = listOfNotNull(en, ru).distinct()
        val primary = names.firstOrNull() ?: return@mapNotNull null
        val rawImage = manga["image"].obj()?.get("original").str()
        val cover = rawImage?.let { if (it.startsWith("http")) it else "$baseUrl$it" }
        val rawUrl = manga["url"].str()
        val url = rawUrl?.let { if (it.startsWith("http")) it else "$baseUrl$it" }
        RelatedTitleCandidate(
            title = primary,
            allNames = names,
            coverUrl = cover,
            remoteId = id,
            relationType = relation.uppercase(),
            from = "Shikimori",
            url = url,
        )
    }.sortedBy { if (it.relationType == "ADAPTATION") 0 else 1 }
}

private val SHIKIMORI_BRIDGE_RELATIONS = setOf("adaptation", "alternative version", "source")
private val SHIKIMORI_COMICS_KINDS = setOf("manga", "manhwa", "manhua", "one_shot", "doujin")

private fun JsonElement?.obj(): JsonObject? = this as? JsonObject
private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.contentOrNull
