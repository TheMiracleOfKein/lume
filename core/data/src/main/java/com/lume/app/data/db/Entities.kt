package com.lume.app.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.Relation
import androidx.room.PrimaryKey

// Room entities and query rows of the library database.

@Entity(tableName = "bookmarks", primaryKeys = ["sourceId", "titleId"])
data class BookmarkEntity(
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val coverUrl: String? = null,
    val typeLabel: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** JSON array of category ids, e.g. `[1,2]` */
    val categoryIdsJson: String = "[]",
    /** JSON array of the title's genre names as the source spells them; filled from title details. */
    @ColumnInfo(defaultValue = "'[]'")
    val genresJson: String = "[]",
    /** [com.lume.app.domain.MediaKind.id] of the title, so a mode shows only its own titles. */
    @ColumnInfo(defaultValue = "'comics'")
    val mediaKind: String = "comics",
)

@Entity(tableName = "reading_progress", primaryKeys = ["sourceId", "titleId"])
data class ProgressEntity(
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val coverUrl: String? = null,
    val typeLabel: String? = null,
    val chapterId: String,
    val chapterName: String,
    val chapterUrl: String,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    /** Fraction (0..1) of page [pageIndex]'s height scrolled past; see `ReaderAnchor`. */
    @ColumnInfo(defaultValue = "0")
    val pageOffset: Float = 0f,
    /**
     * The image of page [pageIndex] when it was last read here, so "Continue" can show the panel
     * you stopped at. Not backed up or synced: page links change, and the card falls back to the cover.
     */
    val pageImageUrl: String? = null,
    /** [com.lume.app.domain.MediaKind.id] of the title. */
    @ColumnInfo(defaultValue = "'comics'")
    val mediaKind: String = "comics",
)

/**
 * Where you are inside one chapter. Each chapter keeps its own spot, so peeking at another
 * chapter no longer erases the one you were reading. [ProgressEntity] stays the title-level
 * "Continue" pointer.
 */
@Entity(tableName = "chapter_progress", primaryKeys = ["sourceId", "titleId", "chapterId"])
data class ChapterProgressEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val pageIndex: Int = 0,
    /** Fraction (0..1) of the page's height scrolled past. */
    val pageOffset: Float = 0f,
    val pageCount: Int = 0,
    /** The position is at the end of the chapter (opening it again starts from the top). */
    val completed: Boolean = false,
    /** JSON array of width/height per page (0 = not measured yet), so placeholders get real sizes. */
    val pageAspectsJson: String = "[]",
    val updatedAt: Long = System.currentTimeMillis(),
)

/** A spot the reader pinned by hand, with an optional note. */
@Entity(tableName = "page_bookmarks", indices = [Index("sourceId", "titleId")])
data class PageBookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val chapterName: String,
    val pageIndex: Int,
    val pageOffset: Float = 0f,
    val pageImageUrl: String? = null,
    val note: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "chapter_read", primaryKeys = ["sourceId", "titleId", "chapterId"])
data class ChapterReadEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val readAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "downloads", primaryKeys = ["sourceId", "titleId", "chapterId"])
data class DownloadEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val titleName: String,
    val coverUrl: String? = null,
    val chapterName: String,
    val pageCount: Int,
    val pagePathsJson: String,
    val downloadedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "source_packs")
data class SourcePackEntity(
    @PrimaryKey val id: String,
    val json: String,
    val installedAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    /** Automatic library updates leave this category's titles out (see `skipsAutoUpdate`). */
    @ColumnInfo(defaultValue = "0")
    val skipUpdates: Boolean = false,
)

@Entity(tableName = "title_meta", primaryKeys = ["sourceId", "titleId"])
data class TitleMetaEntity(
    val sourceId: String,
    val titleId: String,
    val lastChapterId: String? = null,
    val lastChapterName: String? = null,
    val lastCheckedAt: Long = 0L,
    val knownChapterCount: Int = 0,
    /** Chapters found since last open; drives library «новое» badge. */
    val unreadNewCount: Int = 0,
)

@Entity(tableName = "title_prefs", primaryKeys = ["sourceId", "titleId"])
data class TitlePrefsEntity(
    val sourceId: String,
    val titleId: String,
    val readerMode: Int? = null,
    val readerTheme: Int? = null,
    val gap: Float? = null,
    /** Chapter list filters, a [com.lume.app.domain.ChapterFilter] bitmask. */
    @ColumnInfo(defaultValue = "0")
    val chapterFilter: Int = 0,
    @ColumnInfo(defaultValue = "0")
    val chapterSortAsc: Boolean = false,
    /** Preferred translation team (branch id); null = the team with the most chapters. */
    val branch: String? = null,
    /** Show every team's copy of a chapter instead of one row per chapter. */
    @ColumnInfo(defaultValue = "0")
    val showDuplicates: Boolean = false,
    /**
     * The bell: library update checks look at this title (at most [WATCHED_TITLES_LIMIT] titles
     * have it), and its new chapters download when downloads are set to subscribed titles.
     */
    @ColumnInfo(defaultValue = "0")
    val autoDownload: Boolean = false,
    /** Text reader overrides for this title; null = the global text reader setting. */
    val novelFontSize: Int? = null,
    /** A [com.lume.app.data.prefs.NovelTheme] ordinal. */
    val novelTheme: Int? = null,
    val novelPaged: Boolean? = null,
    /**
     * Text reader: translate this title's chapters on the phone into this language (ISO 639-1,
     * e.g. "ru") with the Lume Translate add-on; null = off.
     */
    val novelTranslateTo: String? = null,
    /** Text reader: a short style note for AI translation of this title (tone, honorifics); null = none. */
    val translateStyle: String? = null,
    /** Automatic library updates leave this title out; "update this title" still works. */
    @ColumnInfo(defaultValue = "0")
    val skipUpdates: Boolean = false,
    /**
     * "Keep chapters ahead": this many next unread chapters stay downloaded (0 = off for this
     * title); null = the global default, which covers the recently read titles.
     */
    val keepAhead: Int? = null,
    /** Master per-title AI opt-in: all AI features (recap, indexing, glossary auto, pre-translation) stay off until enabled. */
    @ColumnInfo(defaultValue = "0")
    val aiEnabled: Boolean = false,
    /** Per-title chapter indexing mode (`off`, `finished`, `manual`), or null to inherit the global default when AI is on. */
    val aiIndexingMode: String? = null,
    /** Whether the AI recap is enabled for this title (only effective when [aiEnabled] is true). */
    @ColumnInfo(defaultValue = "1")
    val aiRecapEnabled: Boolean = true,
    /** How many recent chapters the AI recap covers for this title; null = inherit the global default. */
    val aiRecapChapters: Int? = null,
    /** Whether AI indexing/translation automatically updates the codex & glossary for this title. */
    @ColumnInfo(defaultValue = "1")
    val aiGlossaryAuto: Boolean = true,
    /** Whether to automatically translate the next preloaded chapter before the reader enters it. */
    @ColumnInfo(defaultValue = "0")
    val aiPretranslateNext: Boolean = false,
)

/**
 * A name or term that a title's machine translation must always render the same way:
 * [source] as written in the original, [target] as it must read in the translation.
 */
@Entity(tableName = "glossary_terms", primaryKeys = ["sourceId", "titleId", "source"])
data class GlossaryTermEntity(
    val sourceId: String,
    val titleId: String,
    val source: String,
    val target: String,
    val updatedAt: Long = 0L,
    /**
     * [GLOSSARY_CONFIRMED] (the user's own or accepted), [GLOSSARY_SUGGESTED] (proposed by AI
     * translation and already used) or [GLOSSARY_REJECTED] (not used and never proposed again).
     */
    @ColumnInfo(defaultValue = "confirmed") val status: String = GLOSSARY_CONFIRMED,
    /** A codex kind (`character`, `place`, `group`, `item`, `term`) when AI translation named one. */
    val kind: String? = null,
)

const val GLOSSARY_CONFIRMED = "confirmed"
const val GLOSSARY_SUGGESTED = "suggested"
const val GLOSSARY_REJECTED = "rejected"

/**
 * Every known chapter of a library title. New chapters are found by comparing ids with these
 * rows; rows found that way get [discoveredAt] and make up the Updates screen.
 */
@Entity(
    tableName = "library_chapters",
    primaryKeys = ["sourceId", "titleId", "chapterId"],
    indices = [
        Index("discoveredAt"),
        Index("sourceId", "titleId", "dedupeKey"),
    ],
)
data class LibraryChapterEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    /** Same value for every team's copy of one chapter; see `domain/ChapterDedupe.kt`. */
    val dedupeKey: String,
    val name: String,
    val branchId: String? = null,
    val branchName: String? = null,
    /** Position in the source's list (0 = first, usually the newest). */
    val sourceOrder: Int = 0,
    /** When a library check found it; null for chapters known from the start. */
    val discoveredAt: Long? = null,
)

/** One row of the Updates screen. */
data class UpdateRow(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val chapterName: String,
    val discoveredAt: Long,
    val titleName: String,
    val coverUrl: String?,
    val read: Boolean,
)

/** Per-title numbers for the library badges, filters and sorting. */
data class LibraryTitleStats(
    val sourceId: String,
    val titleId: String,
    val total: Int,
    val unread: Int,
    val downloaded: Int,
    val lastReadAt: Long?,
    val latestFoundAt: Long?,
)

@Entity(tableName = "tracker_links", primaryKeys = ["sourceId", "titleId", "tracker"])
data class TrackerLinkEntity(
    val sourceId: String,
    val titleId: String,
    val tracker: String,
    val remoteId: String,
    val remoteUrl: String? = null,
    val status: String? = null,
    val score: Float? = null,
    val lastSync: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "download_queue",
    indices = [Index(value = ["sourceId", "titleId", "chapterId"], unique = true)],
)
data class DownloadQueueEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val titleName: String,
    val chapterName: String,
    val coverUrl: String? = null,
    /** pending / running / done / error */
    val status: String = STATUS_PENDING,
    val progress: Float = 0f,
    val createdAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val STATUS_PENDING = "pending"
        const val STATUS_RUNNING = "running"
        const val STATUS_ERROR = "error"
    }
}

@Entity(tableName = "offline_title_cache", primaryKeys = ["sourceId", "titleId"])
data class OfflineTitleCacheEntity(
    val sourceId: String,
    val titleId: String,
    val titleJson: String,
    val chaptersJson: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * Another source's copy of a title ([sourceId], [titleId] is the main source). [state] is
 * [LINKED] (its chapters are part of the title), [SUGGESTED] (found by Lume, waiting for the
 * reader) or [DISMISSED] (not suggested again). Linked sources fill in chapters in [priority]
 * order, lowest first.
 */
@Entity(
    tableName = "title_sources",
    primaryKeys = ["sourceId", "titleId", "linkSourceId", "linkTitleId"],
    indices = [Index("linkSourceId", "linkTitleId")],
)
data class TitleSourceEntity(
    val sourceId: String,
    val titleId: String,
    val linkSourceId: String,
    val linkTitleId: String,
    val linkTitleName: String,
    val coverUrl: String? = null,
    val state: String = LINKED,
    val priority: Int = 0,
    val addedAt: Long = System.currentTimeMillis(),
) {
    companion object {
        const val LINKED = "linked"
        const val SUGGESTED = "suggested"
        const val DISMISSED = "dismissed"
    }
}

/** A device folder Lume re-scans for new chapters (Settings → Library → Watched folders). */
@Entity(tableName = "watched_folders")
data class WatchedFolderEntity(
    @PrimaryKey val treeUri: String,
    val label: String,
    val addedAt: Long = System.currentTimeMillis(),
    /** 0 = never scanned. */
    val lastScanAt: Long = 0,
    /** False when the read permission was lost; "Reconnect" picks the folder again. */
    val available: Boolean = true,
)

/** One file copied from a picked folder: what it looked like then and where the copy is. */
@Entity(tableName = "imported_files", primaryKeys = ["treeUri", "documentId"])
data class ImportedFileEntity(
    val treeUri: String,
    val documentId: String,
    val size: Long,
    val lastModified: Long,
    val destPath: String,
)

/**
 * One stretch of reading in one chapter, for the statistics screen. [titleName] is kept so titles
 * that left the library still have a name.
 */
@Entity(
    tableName = "reading_sessions",
    indices = [Index("startedAt"), Index("sourceId", "titleId")],
)
data class ReadingSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val chapterId: String,
    val startedAt: Long,
    val durationMs: Long,
    val pagesRead: Int,
)

/** When a chapter was marked read, for the per-month and per-title chapter counts. */
data class ChapterReadTime(val sourceId: String, val titleId: String, val readAt: Long)

/**
 * One block of a chapter's plain text in the original language, for finding where a name
 * appears. [block] is the block's index in the reader, so a hit maps back to its place.
 */
@Entity(tableName = "chapter_text", indices = [Index("sourceId", "titleId", "chapterId")])
data class ChapterTextEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val block: Int,
    val text: String,
)

/** Full-text index over [ChapterTextEntity.text]; Room keeps it in sync with triggers. */
@Entity(tableName = "chapter_text_fts")
@Fts4(contentEntity = ChapterTextEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
data class ChapterTextFts(val text: String)

/**
 * A short AI-written digest of one chapter in [lang], for the AI recap and later story summaries.
 * Made from the chapter's text only, so it never tells more than that chapter. [model] is the
 * service and model that wrote it. In backups (since format 9), as it costs a request to write
 * again; not in sync.
 */
@Entity(tableName = "chapter_digests", primaryKeys = ["sourceId", "titleId", "chapterId", "lang"])
data class ChapterDigestEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val lang: String,
    val text: String,
    val model: String,
    val createdAt: Long,
    /** Structured chapter index JSON (key points, character actions, open threads); empty for legacy digests. */
    @ColumnInfo(defaultValue = "")
    val structuredJson: String = "",
)

/**
 * How [fromName] relates to [toName] in a title ("sister", "member of", "rival"), as the AI saw
 * it reading up to [upToChapterId]. By name rather than entry id, so it survives an entry being
 * renamed or saved again, and [toName] may be a name the codex doesn't have yet. Shown only to a
 * reader at or after [upToChapterId]. Story notes add one per chapter they see it in; a summary
 * replaces those it wrote itself. In backups (since format 9), as it costs requests to write again.
 */
@Entity(tableName = "codex_relations", indices = [Index("sourceId", "titleId")])
data class CodexRelationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val fromName: String,
    val toName: String,
    val label: String,
    val upToChapterId: String,
    /** `llm:<service>:<model>`. */
    val origin: String,
    val createdAt: Long,
)

/** A saved name of a title (character, place, ...) with the user's note. */
@Entity(
    tableName = "codex_entries",
    indices = [Index("sourceId", "titleId", "name", unique = true)],
)
data class CodexEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: String,
    val titleId: String,
    val name: String,
    /** `character`, `place`, `group`, `item`, `term` or `other`. */
    @ColumnInfo(defaultValue = "other") val kind: String = "other",
    val note: String? = null,
    /** The AI summary, written from what was read up to [summaryUpToChapterId]; [summaryOrigin] is `llm:<service>:<model>`. */
    val summary: String? = null,
    val summaryOrigin: String? = null,
    val summaryUpToChapterId: String? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /**
     * [CODEX_USER] (saved by the reader), [CODEX_AI] (found by AI story notes) or [CODEX_IGNORED]
     * (an AI entry the reader removed: hidden, and its name isn't added again).
     */
    @ColumnInfo(defaultValue = "user") val origin: String = CODEX_USER,
    /** For an AI entry, the chapter the name was first seen in; a reader before it doesn't see the entry. */
    val firstChapterId: String? = null,
    /** User-pinned (starred) entry; pinned entries get an importance boost and stay visible. */
    @ColumnInfo(defaultValue = "0")
    val pinned: Boolean = false,
    /** Display name in the reader's language (synced with glossary when available). */
    val displayName: String? = null,
    /** Cached hidden importance rating for sorting and prioritizing main characters/items/orgs. */
    @ColumnInfo(defaultValue = "0.0")
    val importanceScore: Double = 0.0,
    /** Number of indexed chapters / mentions contributing to [importanceScore]. */
    @ColumnInfo(defaultValue = "0")
    val mentionCount: Int = 0,
)

const val CODEX_USER = "user"
const val CODEX_AI = "ai"
const val CODEX_IGNORED = "ignored"

/**
 * What one chapter shows about a name, in one or two sentences, from AI story notes. Keyed by the
 * name's normalized form (`nameKey`), so facts stay with a name when its entry is renamed or
 * merged. Shown only to a reader at or after [chapterId]. [origin] is `llm:<service>:<model>`.
 */
@Entity(tableName = "codex_facts", primaryKeys = ["sourceId", "titleId", "nameKey", "chapterId"])
data class CodexFactEntity(
    val sourceId: String,
    val titleId: String,
    val nameKey: String,
    val chapterId: String,
    val lang: String,
    val text: String,
    val origin: String,
    val createdAt: Long,
    /** How central the entity was in this chapter: 1 = mentioned, 2 = supporting, 3 = central/active. */
    @ColumnInfo(defaultValue = "2")
    val prominence: Int = 2,
    /** Position of [chapterId] in reading order, for recency and spoiler-safe importance scoring. */
    @ColumnInfo(defaultValue = "0")
    val chapterOrder: Int = 0,
)

/** Another spelling of a [CodexEntryEntity]; removed with its entry. */
@Entity(
    tableName = "codex_aliases",
    primaryKeys = ["entryId", "alias"],
    foreignKeys = [
        ForeignKey(
            entity = CodexEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CodexAliasEntity(
    val entryId: Long,
    val alias: String,
)

/** A codex entry with its aliases. */
data class CodexEntryWithAliases(
    @Embedded val entry: CodexEntryEntity,
    @Relation(parentColumn = "id", entityColumn = "entryId")
    val aliases: List<CodexAliasEntity>,
)

/** A chapter's matches for a search: first and last matching block, and how many blocks match. */
data class ChapterMention(
    val chapterId: String,
    val firstBlock: Int,
    val lastBlock: Int,
    val hits: Int,
)

/** A block of a chapter with its plain text. */
data class BlockText(val block: Int, val text: String)

/** How much the text index holds. */
data class TextIndexSize(val blocks: Int, val chars: Long)

/**
 * A word saved from the novel reader's lookup, for learning: one row per word and title, saved
 * again it is updated. [word] is the key (lower case), [lemma] its plain form for grouping,
 * [sentence] where it was met, [translation] what the translation engine gave, if any, and
 * [lang] the title's language; [titleName] keeps the title findable after it leaves the library.
 */
@Entity(
    tableName = "saved_words",
    primaryKeys = ["sourceId", "titleId", "word"],
    indices = [Index("createdAt")],
)
data class SavedWordEntity(
    val sourceId: String,
    val titleId: String,
    val word: String,
    val lemma: String,
    val titleName: String,
    val chapterId: String,
    val sentence: String,
    val translation: String? = null,
    val lang: String? = null,
    val createdAt: Long,
)

/**
 * A link between a manga/comic title and its novel in Ranobe mode (full build).
 * [anchorsJson] holds a JSON array of [com.lume.app.domain.BridgeAnchor] pairs used to map chapter
 * positions between the two modes.
 */
@Entity(
    tableName = "cross_mode_links",
    primaryKeys = ["mangaSourceId", "mangaTitleId", "novelSourceId", "novelTitleId"],
    indices = [Index("novelSourceId", "novelTitleId")],
)
data class CrossModeLinkEntity(
    val mangaSourceId: String,
    val mangaTitleId: String,
    val mangaTitleName: String,
    val mangaCoverUrl: String? = null,
    val novelSourceId: String,
    val novelTitleId: String,
    val novelTitleName: String,
    val novelCoverUrl: String? = null,
    val anchorsJson: String = "[]",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
)

/**
 * Lightweight metadata for a persistently saved AI translation of a novel chapter.
 * The compressed block payload lives in `filesDir/ai_translations/` (see `AiTranslationStore`).
 */
@Entity(
    tableName = "ai_translations",
    primaryKeys = ["sourceId", "titleId", "chapterId"],
    indices = [Index("sourceId", "titleId")],
)
data class AiTranslationEntity(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val fromLang: String,
    val toLang: String,
    val model: String,
    val translatedTitle: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)


