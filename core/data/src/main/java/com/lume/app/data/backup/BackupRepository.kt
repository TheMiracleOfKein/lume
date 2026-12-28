package com.lume.app.data.backup

import androidx.room.withTransaction
import android.content.Context
import android.net.Uri
import com.lume.app.data.db.BookmarkEntity
import com.lume.app.data.db.CategoryEntity
import com.lume.app.data.db.ChapterProgressEntity
import com.lume.app.data.db.ChapterReadEntity
import com.lume.app.data.db.LibraryDao
import com.lume.app.data.db.PageBookmarkEntity
import com.lume.app.data.db.ChapterDigestEntity
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexFactEntity
import com.lume.app.data.db.CodexRelationEntity
import com.lume.app.data.db.CrossModeLinkEntity
import com.lume.app.data.db.SavedWordEntity
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.db.ReadingSessionEntity
import com.lume.app.data.db.ProgressEntity
import com.lume.app.data.db.SourcePackEntity
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.db.TitleSourceEntity
import com.lume.app.data.db.TrackerLinkEntity
import com.lume.app.data.source.SourceEngines
import com.lume.app.data.source.SourceRegistry
import com.lume.app.data.library.LibraryChapters
import com.lume.app.data.prefs.AppPreferences
import com.lume.app.data.title.TitleRepository
import com.lume.app.domain.chapterSortKey
import android.provider.DocumentsContract
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A Lume backup file. The format is documented in docs/BACKUP_FORMAT.md and pinned by
 * BackupFormatTest: only add fields, always with a default, and bump [CURRENT_VERSION] with a new
 * saved sample file.
 *
 * Version 2 adds per-chapter progress, page bookmarks and read marks; version 3 adds settings;
 * version 4 adds the other sources of each title; version 5 adds reading sessions;
 * version 6 adds the per-title translation language and glossary; version 7 adds the codex;
 * version 8 adds glossary term status and kind (AI suggestions) and the per-title style note;
 * version 9 adds AI story knowledge: codex entry origin, first chapter and summary, chapter
 * digests, facts per name and chapter, and relations; version 10 adds saved words.
 * Older files still load: the new lists default to empty.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class BackupPayload(
    // Written even though they are defaults, so a file always says what made it and when.
    @EncodeDefault val version: Int = CURRENT_VERSION,
    @EncodeDefault val createdAt: Long = System.currentTimeMillis(),
    val bookmarks: List<BookmarkEntityDto> = emptyList(),
    val progress: List<ProgressEntityDto> = emptyList(),
    val categories: List<CategoryEntityDto> = emptyList(),
    val sourcePacks: List<SourcePackDto> = emptyList(),
    val titlePrefs: List<TitlePrefsDto> = emptyList(),
    val trackerLinks: List<TrackerLinkDto> = emptyList(),
    val chapterProgress: List<ChapterProgressDto> = emptyList(),
    val pageBookmarks: List<PageBookmarkDto> = emptyList(),
    val chapterRead: List<ChapterReadDto> = emptyList(),
    val settings: List<SettingDto> = emptyList(),
    val titleSources: List<TitleSourceDto> = emptyList(),
    val readingSessions: List<ReadingSessionDto> = emptyList(),
    val glossaryTerms: List<GlossaryTermDto> = emptyList(),
    val codexEntries: List<CodexEntryDto> = emptyList(),
    val chapterDigests: List<ChapterDigestDto> = emptyList(),
    val codexFacts: List<CodexFactDto> = emptyList(),
    val codexRelations: List<CodexRelationDto> = emptyList(),
    val savedWords: List<SavedWordDto> = emptyList(),
    val crossModeLinks: List<CrossModeLinkDto> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 12

        val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

        fun parse(text: String): BackupPayload = json.decodeFromString(serializer(), text)
    }
}

/** One stored preference; [type] is bool / int / long / double / float / string / set. */
@Serializable
data class SettingDto(
    val key: String,
    val type: String,
    val value: String,
)

/** What a Mihon / Tachiyomi or Kotatsu import did (Kotatsu marks no chapters read). */
data class MihonImportResult(
    val added: Int,
    val alreadyInLibrary: Int,
    /** Titles whose source Lume doesn't have (or whose link it can't read). */
    val unmatched: List<String>,
    val chaptersMarkedRead: Int,
    /** Titles whose chapter list couldn't be loaded, so their read marks are missing. */
    val readMarksFailed: Int,
)

@Serializable
data class ChapterProgressDto(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val pageIndex: Int = 0,
    val pageOffset: Float = 0f,
    val pageCount: Int = 0,
    val completed: Boolean = false,
    val pageAspectsJson: String = "[]",
    val updatedAt: Long = 0L,
)

@Serializable
data class PageBookmarkDto(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val chapterName: String,
    val pageIndex: Int,
    val pageOffset: Float = 0f,
    val pageImageUrl: String? = null,
    val note: String? = null,
    val createdAt: Long = 0L,
)

@Serializable
data class ReadingSessionDto(
    val sourceId: String,
    val titleId: String,
    val titleName: String = "",
    val chapterId: String,
    val startedAt: Long,
    val durationMs: Long = 0L,
    val pagesRead: Int = 0,
)

@Serializable
data class ChapterReadDto(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val readAt: Long = 0L,
)

@Serializable
data class BookmarkEntityDto(
    val sourceId: String,
    val titleId: String,
    val titleName: String,
    val coverUrl: String? = null,
    val typeLabel: String? = null,
    val createdAt: Long = 0L,
    val categoryIdsJson: String = "[]",
    val genresJson: String = "[]",
    /** [com.lume.app.domain.MediaKind.id]; backups from before v16 have none and mean comics. */
    val mediaKind: String = "comics",
)

@Serializable
data class ProgressEntityDto(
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
    val updatedAt: Long = 0L,
    val pageOffset: Float = 0f,
    val mediaKind: String = "comics",
)

@Serializable
data class CategoryEntityDto(
    val id: Long = 0,
    val name: String,
    val sortOrder: Int = 0,
    /** Older backups have none: the category updates as before. */
    val skipUpdates: Boolean = false,
)

@Serializable
data class SourcePackDto(
    val id: String,
    val json: String,
    val installedAt: Long = 0L,
)

@Serializable
data class TitlePrefsDto(
    val sourceId: String,
    val titleId: String,
    val readerMode: Int? = null,
    val readerTheme: Int? = null,
    val gap: Float? = null,
    val chapterFilter: Int = 0,
    val chapterSortAsc: Boolean = false,
    val branch: String? = null,
    val showDuplicates: Boolean = false,
    val autoDownload: Boolean = false,
    val novelFontSize: Int? = null,
    val novelTheme: Int? = null,
    val novelPaged: Boolean? = null,
    val novelTranslateTo: String? = null,
    val translateStyle: String? = null,
    val skipUpdates: Boolean = false,
    /** "Keep chapters ahead" for this title; null = the global default. */
    val keepAhead: Int? = null,
    /** Per-title AI opt-in & customization (version 11). */
    val aiEnabled: Boolean = false,
    val aiIndexingMode: String? = null,
    val aiRecapEnabled: Boolean = true,
    val aiRecapChapters: Int? = null,
    val aiGlossaryAuto: Boolean = true,
    val aiPretranslateNext: Boolean = false,
)

@Serializable
data class GlossaryTermDto(
    val sourceId: String,
    val titleId: String,
    val source: String,
    val target: String,
    val updatedAt: Long = 0L,
    /** `confirmed`, `suggested` or `rejected`; files before version 8 have only confirmed terms. */
    val status: String = "confirmed",
    val kind: String? = null,
)

/** A saved story name of a title with its spellings; the searchable chapter text is not backed up. */
@Serializable
data class CodexEntryDto(
    val sourceId: String,
    val titleId: String,
    val name: String,
    val kind: String = "other",
    val note: String? = null,
    val aliases: List<String> = emptyList(),
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    /** `user`, `ai` (found by AI story notes) or `ignored` (removed by the reader); files before version 9 have only `user`. */
    val origin: String = "user",
    val firstChapterId: String? = null,
    val summary: String? = null,
    val summaryOrigin: String? = null,
    val summaryUpToChapterId: String? = null,
    val pinned: Boolean = false,
    val displayName: String? = null,
    val importanceScore: Double = 0.0,
    val mentionCount: Int = 0,
)

/** An AI digest of one chapter (version 9): it costs a request to write again. */
@Serializable
data class ChapterDigestDto(
    val sourceId: String,
    val titleId: String,
    val chapterId: String,
    val lang: String,
    val text: String,
    val model: String = "",
    val createdAt: Long = 0L,
    val structuredJson: String = "",
)

/** What one chapter showed about a name, from AI story notes (version 9). */
@Serializable
data class CodexFactDto(
    val sourceId: String,
    val titleId: String,
    val nameKey: String,
    val chapterId: String,
    val lang: String,
    val text: String,
    val origin: String = "",
    val createdAt: Long = 0L,
    val prominence: Int = 2,
    val chapterOrder: Int = 0,
)

/** A word saved from the novel reader's lookup (version 10). */
@Serializable
data class SavedWordDto(
    val sourceId: String,
    val titleId: String,
    val word: String,
    val lemma: String = "",
    val titleName: String = "",
    val chapterId: String = "",
    val sentence: String = "",
    val translation: String? = null,
    val lang: String? = null,
    val createdAt: Long = 0L,
)

/** A manga ↔ novel cross-mode link with chapter anchors (version 12). */
@Serializable
data class CrossModeLinkDto(
    val mangaSourceId: String,
    val mangaTitleId: String,
    val mangaTitleName: String = "",
    val mangaCoverUrl: String? = null,
    val novelSourceId: String,
    val novelTitleId: String,
    val novelTitleName: String = "",
    val novelCoverUrl: String? = null,
    val anchorsJson: String = "[]",
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
)

/** A relation between two codex names, as the AI saw it up to a chapter (version 9). */
@Serializable
data class CodexRelationDto(
    val sourceId: String,
    val titleId: String,
    val fromName: String,
    val toName: String,
    val label: String,
    val upToChapterId: String,
    val origin: String = "",
    val createdAt: Long = 0L,
)

@Serializable
data class TrackerLinkDto(
    val sourceId: String,
    val titleId: String,
    val tracker: String,
    val remoteId: String,
    val remoteUrl: String? = null,
    val status: String? = null,
    val score: Float? = null,
    val lastSync: Long = 0L,
)

@Serializable
data class TitleSourceDto(
    val sourceId: String,
    val titleId: String,
    val linkSourceId: String,
    val linkTitleId: String,
    val linkTitleName: String,
    val coverUrl: String? = null,
    val state: String = TitleSourceEntity.LINKED,
    val priority: Int = 0,
    val addedAt: Long = 0L,
)

class BackupRepository(
    private val context: Context,
    private val dao: LibraryDao,
    private val sources: SourceRegistry,
    private val prefs: AppPreferences? = null,
    private val titles: TitleRepository? = null,
    private val libraryChapters: LibraryChapters? = null,
    private val json: Json = BackupPayload.json,
    private val database: androidx.room.RoomDatabase? = null,
) {
    fun backupsDir(): File {
        val dir = File(context.filesDir, "backups")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    /** A backup saved in the app's own folder (Settings → Create backup). */
    suspend fun createBackup(prefix: String = "LUME_backup_"): File = withContext(Dispatchers.IO) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = backupsDir()
        val file = File(dir, "$prefix$stamp.json")
        val tmp = File(dir, "$prefix$stamp.json.tmp")
        try {
            tmp.writeText(backupJson())
            if (!tmp.renameTo(file)) {
                val backup = File(dir, "${file.name}.bak")
                backup.delete()
                val backedUp = file.exists() && file.renameTo(backup)
                try {
                    if (!tmp.renameTo(file)) {
                        tmp.copyTo(file, overwrite = true)
                    }
                    if (backedUp) backup.delete()
                } catch (e: Throwable) {
                    if (backedUp && !file.exists()) backup.renameTo(file)
                    throw e
                }
            }
        } finally {
            tmp.delete()
        }
        file
    }

    /** Writes a backup to a file the user picked (any folder, cloud drives included). */
    suspend fun writeBackup(uri: Uri) = withContext(Dispatchers.IO) {
        val text = backupJson()
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) }
            ?: error(com.lume.app.data.locale.appString(com.lume.app.R.string.error_backup_write))
    }

    fun suggestedFileName(): String =
        "LUME_backup_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".json"

    /**
     * Automatic backup: saved in the app folder and, when one is set, copied to the picked
     * folder. Only the newest [keep] automatic backups stay in each place.
     */
    suspend fun autoBackup(keep: Int, folder: Uri?) = withContext(Dispatchers.IO) {
        val file = createBackup(prefix = AUTO_PREFIX)
        backupsDir().listFiles()
            ?.filter { it.isFile && it.name.startsWith(AUTO_PREFIX) }
            ?.sortedByDescending { it.name }
            ?.drop(keep)
            ?.forEach { it.delete() }
        if (folder != null) runCatching { copyToFolder(folder, file, keep) }
            .onFailure { android.util.Log.w("Backup", "Copy to folder failed: ${it.message}") }
        file
    }

    private fun copyToFolder(tree: Uri, file: File, keep: Int) {
        val resolver = context.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val created = DocumentsContract.createDocument(resolver, parent, "application/json", file.name)
            ?: error("createDocument")
        try {
            val out = resolver.openOutputStream(created, "wt") ?: error("openOutputStream")
            out.use { stream -> file.inputStream().use { it.copyTo(stream) } }
        } catch (e: Throwable) {
            runCatching { DocumentsContract.deleteDocument(resolver, created) }
            throw e
        }
        // Rotation in the folder too: the oldest automatic backups go.
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val found = mutableListOf<Pair<String, String>>()
        resolver.query(
            children,
            arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith(AUTO_PREFIX)) found += c.getString(0) to name
            }
        }
        found.sortedByDescending { it.second }.drop(keep).forEach { (id, _) ->
            runCatching { DocumentsContract.deleteDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, id)) }
        }
    }

    private suspend fun backupJson(): String {
        val payload = BackupPayload(
            bookmarks = dao.allBookmarks().map {
                BookmarkEntityDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    titleName = it.titleName,
                    coverUrl = it.coverUrl,
                    typeLabel = it.typeLabel,
                    createdAt = it.createdAt,
                    categoryIdsJson = it.categoryIdsJson,
                    genresJson = it.genresJson,
                    mediaKind = it.mediaKind,
                )
            },
            progress = dao.allProgress().map {
                ProgressEntityDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    titleName = it.titleName,
                    coverUrl = it.coverUrl,
                    typeLabel = it.typeLabel,
                    chapterId = it.chapterId,
                    chapterName = it.chapterName,
                    chapterUrl = it.chapterUrl,
                    pageIndex = it.pageIndex,
                    pageCount = it.pageCount,
                    updatedAt = it.updatedAt,
                    pageOffset = it.pageOffset,
                    mediaKind = it.mediaKind,
                )
            },
            categories = dao.allCategories().map {
                CategoryEntityDto(id = it.id, name = it.name, sortOrder = it.sortOrder, skipUpdates = it.skipUpdates)
            },
            sourcePacks = dao.allSourcePacks().map {
                SourcePackDto(id = it.id, json = it.json, installedAt = it.installedAt)
            },
            titlePrefs = dao.allTitlePrefs().map {
                TitlePrefsDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    readerMode = it.readerMode,
                    readerTheme = it.readerTheme,
                    gap = it.gap,
                    chapterFilter = it.chapterFilter,
                    chapterSortAsc = it.chapterSortAsc,
                    branch = it.branch,
                    showDuplicates = it.showDuplicates,
                    autoDownload = it.autoDownload,
                    novelFontSize = it.novelFontSize,
                    novelTheme = it.novelTheme,
                    novelPaged = it.novelPaged,
                    novelTranslateTo = it.novelTranslateTo,
                    translateStyle = it.translateStyle,
                    skipUpdates = it.skipUpdates,
                    keepAhead = it.keepAhead,
                    aiEnabled = it.aiEnabled,
                    aiIndexingMode = it.aiIndexingMode,
                    aiRecapEnabled = it.aiRecapEnabled,
                    aiRecapChapters = it.aiRecapChapters,
                    aiGlossaryAuto = it.aiGlossaryAuto,
                    aiPretranslateNext = it.aiPretranslateNext,
                )
            },
            trackerLinks = dao.allTrackerLinks().map {
                TrackerLinkDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    tracker = it.tracker,
                    remoteId = it.remoteId,
                    remoteUrl = it.remoteUrl,
                    status = it.status,
                    score = it.score,
                    lastSync = it.lastSync,
                )
            },
            chapterProgress = dao.allChapterProgress().map {
                ChapterProgressDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    chapterId = it.chapterId,
                    pageIndex = it.pageIndex,
                    pageOffset = it.pageOffset,
                    pageCount = it.pageCount,
                    completed = it.completed,
                    pageAspectsJson = it.pageAspectsJson,
                    updatedAt = it.updatedAt,
                )
            },
            pageBookmarks = dao.allPageBookmarks().map {
                PageBookmarkDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    chapterId = it.chapterId,
                    chapterName = it.chapterName,
                    pageIndex = it.pageIndex,
                    pageOffset = it.pageOffset,
                    pageImageUrl = it.pageImageUrl,
                    note = it.note,
                    createdAt = it.createdAt,
                )
            },
            chapterRead = dao.allChapterRead().map {
                ChapterReadDto(it.sourceId, it.titleId, it.chapterId, it.readAt)
            },
            settings = prefs?.exportSettings().orEmpty().map { (key, type, value) -> SettingDto(key, type, value) },
            titleSources = dao.allTitleSources().map {
                TitleSourceDto(
                    sourceId = it.sourceId,
                    titleId = it.titleId,
                    linkSourceId = it.linkSourceId,
                    linkTitleId = it.linkTitleId,
                    linkTitleName = it.linkTitleName,
                    coverUrl = it.coverUrl,
                    state = it.state,
                    priority = it.priority,
                    addedAt = it.addedAt,
                )
            },
            readingSessions = dao.allSessions().map {
                ReadingSessionDto(it.sourceId, it.titleId, it.titleName, it.chapterId, it.startedAt, it.durationMs, it.pagesRead)
            },
            glossaryTerms = dao.allGlossaryTerms().map {
                GlossaryTermDto(it.sourceId, it.titleId, it.source, it.target, it.updatedAt, it.status, it.kind)
            },
            codexEntries = dao.allCodexEntries().let { entries ->
                val aliases = dao.allCodexAliases().groupBy({ it.entryId }, { it.alias })
                entries.map {
                    CodexEntryDto(
                        it.sourceId, it.titleId, it.name, it.kind, it.note, aliases[it.id].orEmpty().sorted(), it.createdAt, it.updatedAt,
                        it.origin, it.firstChapterId, it.summary, it.summaryOrigin, it.summaryUpToChapterId,
                        it.pinned, it.displayName, it.importanceScore, it.mentionCount,
                    )
                }
            },
            chapterDigests = dao.allDigests().map {
                ChapterDigestDto(it.sourceId, it.titleId, it.chapterId, it.lang, it.text, it.model, it.createdAt, it.structuredJson)
            },
            codexFacts = dao.allFacts().map {
                CodexFactDto(it.sourceId, it.titleId, it.nameKey, it.chapterId, it.lang, it.text, it.origin, it.createdAt, it.prominence, it.chapterOrder)
            },
            codexRelations = dao.allRelations().map {
                CodexRelationDto(it.sourceId, it.titleId, it.fromName, it.toName, it.label, it.upToChapterId, it.origin, it.createdAt)
            },
            savedWords = dao.allSavedWords().map { it.toDto() },
            crossModeLinks = dao.allCrossModeLinks().map { it.toDto() },
        )
        return json.encodeToString(payload)
    }

    suspend fun restoreFromFile(file: File) = withContext(Dispatchers.IO) {
        val bytes = file.inputStream().use { it.readCapped(MAX_BACKUP_BYTES) }
        restorePayload(BackupPayload.parse(bytes.decodeToString()))
    }

    /** What [restoreFromUri] found in the file. */
    sealed interface RestoreResult {
        data object Lume : RestoreResult
        data class Mihon(val result: MihonImportResult) : RestoreResult
        data class Kotatsu(val result: MihonImportResult) : RestoreResult
    }

    /**
     * Restores a file the user picked: a Lume backup (JSON), a Mihon / Tachiyomi backup
     * (`.tachibk`, gzipped protobuf) or a Kotatsu backup (`.bk.zip`). [onProgress] reports titles done / total for Mihon imports.
     */
    suspend fun restoreFromUri(uri: Uri, onProgress: (Int, Int) -> Unit = { _, _ -> }): RestoreResult = withContext(Dispatchers.IO) {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readCapped(MAX_BACKUP_BYTES) }
            ?: error(com.lume.app.data.locale.appString(com.lume.app.R.string.error_backup_read))
        if (KotatsuBackupFormat.isZip(bytes)) {
            return@withContext RestoreResult.Kotatsu(importKotatsu(KotatsuBackupFormat.parse(bytes)))
        }
        val text = if (MihonBackupFormat.isGzip(bytes)) {
            java.util.zip.GZIPInputStream(bytes.inputStream()).use { it.readCapped(MAX_BACKUP_BYTES) }
        } else {
            bytes
        }
        val firstChar = text.firstOrNull { !it.toInt().toChar().isWhitespace() }?.toInt()?.toChar()
        if (firstChar == '{') {
            restorePayload(BackupPayload.parse(text.decodeToString()))
            RestoreResult.Lume
        } else {
            RestoreResult.Mihon(importMihon(MihonBackupFormat.parse(text), onProgress))
        }
    }

    /**
     * Adds a Mihon / Tachiyomi library: titles of sources Lume has, their categories, tracker
     * links and read chapters. Read marks need each title's chapter list, so they are loaded from
     * the sources (a few at a time); titles that fail keep their place in the library.
     */
    suspend fun importMihon(backup: MihonBackup, onProgress: (Int, Int) -> Unit = { _, _ -> }): MihonImportResult {
        sources.awaitLoaded()
        val sourceNames = backup.backupSources.associate { it.sourceId to it.name }
        val lumeSources = sources.sources.value.filter { !SourceEngines.isLocal(it.manifest.engine) }.map { it.manifest.id to it.manifest.name }

        // Categories by name; Mihon titles point at categories by their order value.
        val existing = dao.allCategories().toMutableList()
        val categoryByOrder = HashMap<Long, Long>()
        for (cat in backup.backupCategories.sortedBy { it.order }) {
            categoryByOrder[cat.order] = categoryIdByName(cat.name, existing)
        }

        data class Pending(val sourceId: String, val titleId: String, val manga: MihonManga)

        val pending = mutableListOf<Pending>()
        val unmatched = mutableListOf<String>()
        var added = 0
        var already = 0
        for (manga in backup.backupManga.filter { it.favorite }) {
            val sourceId = sourceNames[manga.source]?.let { MihonBackupFormat.matchSource(it, lumeSources) }
            val source = sourceId?.let(sources::sourceById)
            val link = source?.let {
                if (manga.url.startsWith("http")) manga.url else it.manifest.baseUrl.trimEnd('/') + "/" + manga.url.trimStart('/')
            }
            val titleId = link?.let { runCatching { source.titleIdFromUrl(it) }.getOrNull() }
            if (source == null || titleId == null) {
                unmatched += manga.title.ifBlank { manga.url }
                continue
            }
            val categories = manga.categories.mapNotNull { categoryByOrder[it] }.toSet()
            val current = dao.getBookmark(source.manifest.id, titleId)
            if (current != null) {
                already++
                val merged = com.lume.app.data.library.parseCategoryIds(current.categoryIdsJson) + categories
                dao.upsertBookmark(current.copy(categoryIdsJson = com.lume.app.data.library.encodeCategoryIds(merged)))
            } else {
                added++
                dao.upsertBookmark(
                    BookmarkEntity(
                        sourceId = source.manifest.id,
                        titleId = titleId,
                        titleName = manga.title.ifBlank { titleId },
                        coverUrl = manga.thumbnailUrl,
                        createdAt = manga.dateAdded.takeIf { it > 0 } ?: System.currentTimeMillis(),
                        categoryIdsJson = com.lume.app.data.library.encodeCategoryIds(categories),
                    ),
                )
            }
            for (track in manga.tracking) {
                val tracker = MihonBackupFormat.trackerId(track.syncId) ?: continue
                val remoteId = (track.mediaId.takeIf { it > 0 } ?: track.mediaIdInt.toLong().takeIf { it > 0 })?.toString() ?: continue
                if (dao.getTrackerLinks(source.manifest.id, titleId).any { it.tracker == tracker }) continue
                dao.upsertTrackerLink(
                    TrackerLinkEntity(
                        sourceId = source.manifest.id,
                        titleId = titleId,
                        tracker = tracker,
                        remoteId = remoteId,
                        remoteUrl = track.trackingUrl.ifBlank { null },
                        score = track.score.takeIf { it > 0f },
                    ),
                )
            }
            pending += Pending(source.manifest.id, titleId, manga)
        }

        // Read marks and "Continue" need the source's chapter ids.
        var marked = 0
        var failed = 0
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        onProgress(0, pending.size)
        val permits = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            pending.map { item ->
                async {
                    permits.withPermit {
                        val ok = runCatching { applyMihonChapters(item.sourceId, item.titleId, item.manga) }
                        ok.onSuccess { synchronized(this@BackupRepository) { marked += it } }
                            .onFailure { synchronized(this@BackupRepository) { failed++ } }
                        onProgress(done.incrementAndGet(), pending.size)
                    }
                }
            }.awaitAll()
        }
        return MihonImportResult(added, already, unmatched, marked, failed)
    }

    /** The id of the category called [name] (case-insensitive); creates it when it's new. */
    private suspend fun categoryIdByName(name: String, existing: MutableList<CategoryEntity>): Long {
        existing.firstOrNull { it.name.equals(name, ignoreCase = true) }?.let { return it.id }
        val sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val id = dao.upsertCategory(CategoryEntity(name = name, sortOrder = sortOrder))
        existing += CategoryEntity(id = id, name = name, sortOrder = sortOrder)
        return id
    }

    /**
     * Adds a Kotatsu library: favourites of sources Lume has, with their categories (merged by
     * name). History is not imported (Kotatsu stores chapter hashes, not numbers), so no chapter
     * lists are loaded and no chapters are marked read.
     */
    suspend fun importKotatsu(backup: KotatsuBackup): MihonImportResult {
        sources.awaitLoaded()
        val lumeSources = sources.sources.value.filter { !SourceEngines.isLocal(it.manifest.engine) }.map { it.manifest.id to it.manifest.name }
        val existing = dao.allCategories().toMutableList()
        val unmatched = mutableListOf<String>()
        var added = 0
        var already = 0
        for (title in backup.titles()) {
            val manga = title.manga
            val source = KotatsuBackupFormat.matchSource(manga.source, lumeSources)?.let(sources::sourceById)
            val titleId = source?.let { s ->
                KotatsuBackupFormat.linkCandidates(manga, s.manifest.baseUrl).firstNotNullOfOrNull { link ->
                    runCatching { s.titleIdFromUrl(link) }.getOrNull()
                }
            }
            if (source == null || titleId == null) {
                unmatched += manga.title.ifBlank { manga.url }
                continue
            }
            val categories = title.categoryNames.map { categoryIdByName(it, existing) }.toSet()
            val current = dao.getBookmark(source.manifest.id, titleId)
            if (current != null) {
                already++
                val merged = com.lume.app.data.library.parseCategoryIds(current.categoryIdsJson) + categories
                dao.upsertBookmark(current.copy(categoryIdsJson = com.lume.app.data.library.encodeCategoryIds(merged)))
            } else {
                added++
                dao.upsertBookmark(
                    BookmarkEntity(
                        sourceId = source.manifest.id,
                        titleId = titleId,
                        titleName = manga.title.ifBlank { titleId },
                        coverUrl = (manga.coverUrl ?: manga.largeCoverUrl)?.takeIf { it.isNotBlank() },
                        createdAt = title.createdAt.takeIf { it > 0 } ?: System.currentTimeMillis(),
                        categoryIdsJson = com.lume.app.data.library.encodeCategoryIds(categories),
                    ),
                )
            }
        }
        return MihonImportResult(added, already, unmatched, chaptersMarkedRead = 0, readMarksFailed = 0)
    }

    /** Marks chapters read by number and points "Continue" at the last chapter read in Mihon. */
    private suspend fun applyMihonChapters(sourceId: String, titleId: String, manga: MihonManga): Int {
        val source = sources.sourceById(sourceId) ?: return 0
        val chapters = kotlinx.coroutines.withTimeout(45_000) { source.getChapters(titleId) }
        titles?.updateChapters(sourceId, titleId, chapters)
        libraryChapters?.sync(sourceId, titleId, chapters)
        val readNumbers = MihonBackupFormat.readNumbers(manga)
        val read = chapters.filter { ch ->
            val n = chapterSortKey(ch)?.toFloat() ?: return@filter false
            readNumbers.any { kotlin.math.abs(it - n) < 0.001f }
        }
        val now = System.currentTimeMillis()
        if (read.isNotEmpty()) dao.markChaptersRead(read.map { ChapterReadEntity(sourceId, titleId, it.id, now) })

        val last = manga.history.maxByOrNull { it.lastRead }
        val lastNumber = last?.let { h -> manga.chapters.firstOrNull { it.url == h.url }?.chapterNumber }
        val target = lastNumber?.let { n -> chapters.firstOrNull { ch -> chapterSortKey(ch)?.let { kotlin.math.abs(it.toFloat() - n) < 0.001f } == true } }
        if (target != null && last != null && dao.getProgress(sourceId, titleId) == null) {
            dao.upsertProgress(
                ProgressEntity(
                    sourceId = sourceId,
                    titleId = titleId,
                    titleName = manga.title,
                    coverUrl = manga.thumbnailUrl,
                    chapterId = target.id,
                    chapterName = target.title,
                    chapterUrl = target.url,
                    updatedAt = last.lastRead,
                ),
            )
        }
        return read.size
    }

    suspend fun restoreLatest(): File? = withContext(Dispatchers.IO) {
        val latest = backupsDir().listFiles()
            ?.filter { it.isFile && it.name.endsWith(".json") }
            ?.maxByOrNull { it.lastModified() }
            ?: return@withContext null
        restoreFromFile(latest)
        latest
    }

    /**
     * Writes [payload]. The database part runs in one transaction, so a broken file leaves the
     * library as it was; settings are applied only after the database part succeeded.
     */
    private suspend fun restorePayload(payload: BackupPayload) {
        val db = database
        if (db != null) db.withTransaction { writeRows(payload) } else writeRows(payload)
        if (payload.settings.isNotEmpty()) {
            prefs?.importSettings(payload.settings.map { Triple(it.key, it.type, it.value) })
        }
        sources.load()
    }

    private suspend fun writeRows(payload: BackupPayload) {
        for (c in payload.categories) {
            dao.upsertCategory(CategoryEntity(id = c.id, name = c.name, sortOrder = c.sortOrder, skipUpdates = c.skipUpdates))
        }
        for (b in payload.bookmarks) {
            dao.upsertBookmark(
                BookmarkEntity(
                    sourceId = b.sourceId,
                    titleId = b.titleId,
                    titleName = b.titleName,
                    coverUrl = b.coverUrl,
                    typeLabel = b.typeLabel,
                    createdAt = b.createdAt,
                    categoryIdsJson = b.categoryIdsJson,
                    genresJson = b.genresJson,
                    mediaKind = b.mediaKind,
                ),
            )
        }
        if (payload.progress.isNotEmpty()) {
            val existingProgress = dao.allProgress().associateBy { it.sourceId to it.titleId }
            for (p in payload.progress) {
                // Keep whichever position is newer: a restore must not move you back.
                val current = existingProgress[p.sourceId to p.titleId]
                if (current != null && current.updatedAt >= p.updatedAt) continue
                dao.upsertProgress(
                    ProgressEntity(
                        sourceId = p.sourceId,
                        titleId = p.titleId,
                        titleName = p.titleName,
                        coverUrl = p.coverUrl,
                        typeLabel = p.typeLabel,
                        chapterId = p.chapterId,
                        chapterName = p.chapterName,
                        chapterUrl = p.chapterUrl,
                        pageIndex = p.pageIndex,
                        pageCount = p.pageCount,
                        updatedAt = p.updatedAt,
                        pageOffset = p.pageOffset,
                        mediaKind = p.mediaKind,
                    ),
                )
            }
        }
        if (payload.chapterProgress.isNotEmpty()) {
            val existingChapterProgress = dao.allChapterProgress().associateBy { Triple(it.sourceId, it.titleId, it.chapterId) }
            for (c in payload.chapterProgress) {
                val current = existingChapterProgress[Triple(c.sourceId, c.titleId, c.chapterId)]
                if (current != null && current.updatedAt >= c.updatedAt) continue
                dao.upsertChapterProgress(
                    ChapterProgressEntity(
                        sourceId = c.sourceId,
                        titleId = c.titleId,
                        chapterId = c.chapterId,
                        pageIndex = c.pageIndex,
                        pageOffset = c.pageOffset,
                        pageCount = c.pageCount,
                        completed = c.completed,
                        pageAspectsJson = c.pageAspectsJson,
                        updatedAt = c.updatedAt,
                    ),
                )
            }
        }
        if (payload.chapterRead.isNotEmpty()) {
            dao.markChaptersRead(payload.chapterRead.map { ChapterReadEntity(it.sourceId, it.titleId, it.chapterId, it.readAt) })
        }
        if (payload.pageBookmarks.isNotEmpty()) {
            // Restoring the same file twice must not duplicate bookmarks.
            val existing = dao.allPageBookmarks()
                .map { listOf(it.sourceId, it.titleId, it.chapterId, it.pageIndex, it.createdAt) }
                .toHashSet()
            for (b in payload.pageBookmarks) {
                if (listOf(b.sourceId, b.titleId, b.chapterId, b.pageIndex, b.createdAt) in existing) continue
                dao.insertPageBookmark(
                    PageBookmarkEntity(
                        sourceId = b.sourceId,
                        titleId = b.titleId,
                        chapterId = b.chapterId,
                        chapterName = b.chapterName,
                        pageIndex = b.pageIndex,
                        pageOffset = b.pageOffset,
                        pageImageUrl = b.pageImageUrl,
                        note = b.note,
                        createdAt = b.createdAt,
                    ),
                )
            }
        }
        if (payload.readingSessions.isNotEmpty()) {
            // Restoring the same file twice must not count the same reading twice.
            val existing = dao.allSessions()
                .map { listOf(it.sourceId, it.titleId, it.chapterId, it.startedAt) }
                .toHashSet()
            dao.insertSessions(
                payload.readingSessions
                    .filter { listOf(it.sourceId, it.titleId, it.chapterId, it.startedAt) !in existing }
                    .map {
                        ReadingSessionEntity(
                            sourceId = it.sourceId,
                            titleId = it.titleId,
                            titleName = it.titleName,
                            chapterId = it.chapterId,
                            startedAt = it.startedAt,
                            durationMs = it.durationMs,
                            pagesRead = it.pagesRead,
                        )
                    },
            )
        }
        for (s in payload.sourcePacks) {
            // A pack must never replace a built-in source.
            if (sources.isBundled(s.id) || !com.lume.app.data.source.isValidPackId(s.id)) continue
            dao.upsertSourcePack(
                SourcePackEntity(id = s.id, json = s.json, installedAt = s.installedAt),
            )
        }
        for (t in payload.titlePrefs) {
            dao.upsertTitlePrefs(
                TitlePrefsEntity(
                    sourceId = t.sourceId,
                    titleId = t.titleId,
                    readerMode = t.readerMode,
                    readerTheme = t.readerTheme,
                    gap = t.gap,
                    chapterFilter = t.chapterFilter,
                    chapterSortAsc = t.chapterSortAsc,
                    branch = t.branch,
                    showDuplicates = t.showDuplicates,
                    autoDownload = t.autoDownload,
                    novelFontSize = t.novelFontSize,
                    novelTheme = t.novelTheme,
                    novelPaged = t.novelPaged,
                    novelTranslateTo = t.novelTranslateTo,
                    translateStyle = t.translateStyle,
                    skipUpdates = t.skipUpdates,
                    keepAhead = t.keepAhead,
                    aiEnabled = t.aiEnabled,
                    aiIndexingMode = t.aiIndexingMode,
                    aiRecapEnabled = t.aiRecapEnabled,
                    aiRecapChapters = t.aiRecapChapters,
                    aiGlossaryAuto = t.aiGlossaryAuto,
                    aiPretranslateNext = t.aiPretranslateNext,
                ),
            )
        }
        for (g in payload.glossaryTerms) {
            dao.upsertGlossaryTerm(
                GlossaryTermEntity(
                    sourceId = g.sourceId,
                    titleId = g.titleId,
                    source = g.source,
                    target = g.target,
                    updatedAt = g.updatedAt,
                    status = g.status,
                    kind = g.kind,
                ),
            )
        }
        // Codex: an entry of the same name is overwritten unless the phone's copy is newer.
        val codexByTitle = HashMap<Pair<String, String>, MutableMap<String, CodexEntryEntity>>()
        for (c in payload.codexEntries) {
            val name = c.name.trim()
            if (name.isEmpty()) continue
            val titleEntries = codexByTitle.getOrPut(c.sourceId to c.titleId) {
                dao.codexWithIgnored(c.sourceId, c.titleId).associateTo(HashMap()) { it.entry.name to it.entry }
            }
            val existing = titleEntries[name]
            if (existing != null && existing.updatedAt > c.updatedAt) continue
            val entity = CodexEntryEntity(
                id = existing?.id ?: 0L,
                sourceId = c.sourceId,
                titleId = c.titleId,
                name = name,
                kind = c.kind,
                note = c.note,
                summary = c.summary ?: existing?.summary,
                summaryOrigin = if (c.summary != null) c.summaryOrigin else existing?.summaryOrigin,
                summaryUpToChapterId = if (c.summary != null) c.summaryUpToChapterId else existing?.summaryUpToChapterId,
                createdAt = existing?.createdAt ?: c.createdAt,
                updatedAt = c.updatedAt,
                origin = c.origin,
                firstChapterId = c.firstChapterId ?: existing?.firstChapterId,
                pinned = c.pinned || existing?.pinned == true,
                displayName = c.displayName ?: existing?.displayName,
                importanceScore = maxOf(c.importanceScore, existing?.importanceScore ?: 0.0),
                mentionCount = maxOf(c.mentionCount, existing?.mentionCount ?: 0),
            )
            val savedId = dao.saveCodexEntry(entity, c.aliases)
            titleEntries[name] = entity.copy(id = savedId)
        }
        // AI story knowledge: digests and facts replace the phone's for the same chapter; relations are added once.
        if (payload.chapterDigests.isNotEmpty()) {
            dao.upsertDigests(
                payload.chapterDigests.map {
                    ChapterDigestEntity(it.sourceId, it.titleId, it.chapterId, it.lang, it.text, it.model, it.createdAt, it.structuredJson)
                },
            )
        }
        if (payload.codexFacts.isNotEmpty()) {
            dao.upsertFacts(
                payload.codexFacts.map {
                    CodexFactEntity(it.sourceId, it.titleId, it.nameKey, it.chapterId, it.lang, it.text, it.origin, it.createdAt, it.prominence, it.chapterOrder)
                },
            )
        }
        for ((title, relations) in payload.codexRelations.groupBy { it.sourceId to it.titleId }) {
            val seen = dao.titleRelations(title.first, title.second)
                .mapTo(HashSet()) { Triple(it.fromName.lowercase(), it.toName.lowercase(), it.label.lowercase()) }
            val fresh = relations.filter { seen.add(Triple(it.fromName.lowercase(), it.toName.lowercase(), it.label.lowercase())) }
            if (fresh.isNotEmpty()) {
                dao.insertRelations(
                    fresh.map {
                        CodexRelationEntity(
                            sourceId = it.sourceId, titleId = it.titleId, fromName = it.fromName, toName = it.toName,
                            label = it.label, upToChapterId = it.upToChapterId, origin = it.origin, createdAt = it.createdAt,
                        )
                    },
                )
            }
        }
        // Saved words: the file's copy of a word replaces the phone's (case-insensitive per title).
        val incomingWords = payload.savedWords.filter { it.word.isNotBlank() }
        if (incomingWords.isNotEmpty()) {
            val existingWords = dao.allSavedWords()
                .groupBy { it.sourceId to it.titleId }
                .mapValues { (_, list) ->
                    list.groupBy { it.word.lowercase() }.mapValues { (_, g) -> g.map { it.word }.toMutableList() }.toMutableMap()
                }
                .toMutableMap()
            for (dto in incomingWords) {
                val entity = dto.toEntity()
                val titleKey = entity.sourceId to entity.titleId
                val key = entity.word.lowercase()
                val byLower = existingWords.getOrPut(titleKey) { HashMap() }
                val oldSpellings = byLower[key]
                if (oldSpellings != null) {
                    oldSpellings.filter { it != entity.word }.forEach { dao.deleteSavedWordExact(entity.sourceId, entity.titleId, it) }
                    oldSpellings.clear()
                    oldSpellings.add(entity.word)
                } else {
                    byLower[key] = mutableListOf(entity.word)
                }
                dao.insertSavedWord(entity)
            }
        }
        // Manga ↔ novel links: newer edit wins unless this phone doesn't have the link yet.
        if (payload.crossModeLinks.isNotEmpty()) {
            val existingLinks = dao.allCrossModeLinks().associateBy {
                listOf(it.mangaSourceId, it.mangaTitleId, it.novelSourceId, it.novelTitleId)
            }
            for (link in payload.crossModeLinks) {
                if (link.mangaSourceId.isBlank() || link.mangaTitleId.isBlank() || link.novelSourceId.isBlank() || link.novelTitleId.isBlank()) continue
                val existing = existingLinks[listOf(link.mangaSourceId, link.mangaTitleId, link.novelSourceId, link.novelTitleId)]
                if (existing != null && existing.updatedAt > link.updatedAt) continue
                dao.upsertCrossModeLink(link.toEntity())
            }
        }
        for (l in payload.trackerLinks) {
            dao.upsertTrackerLink(
                TrackerLinkEntity(
                    sourceId = l.sourceId,
                    titleId = l.titleId,
                    tracker = l.tracker,
                    remoteId = l.remoteId,
                    remoteUrl = l.remoteUrl,
                    status = l.status,
                    score = l.score,
                    lastSync = l.lastSync,
                ),
            )
        }
        if (payload.titleSources.isNotEmpty()) {
            dao.upsertTitleSources(
                payload.titleSources.map {
                    TitleSourceEntity(
                        sourceId = it.sourceId,
                        titleId = it.titleId,
                        linkSourceId = it.linkSourceId,
                        linkTitleId = it.linkTitleId,
                        linkTitleName = it.linkTitleName,
                        coverUrl = it.coverUrl,
                        state = it.state,
                        priority = it.priority,
                        addedAt = it.addedAt,
                    )
                },
            )
        }
    }

    private companion object {
        const val AUTO_PREFIX = "LUME_auto_"
    }
}

/** Largest backup Lume reads (packed or unpacked); a 600-title library is a few MB. */
internal const val MAX_BACKUP_BYTES = 64L * 1024 * 1024

/** Reads the whole stream, but throws once it passes [max] bytes (a huge or zip-bomb file). */
fun java.io.InputStream.readCapped(max: Long): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    var total = 0L
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        total += n
        if (total > max) throw java.io.IOException("File is larger than ${max / (1024 * 1024)} MB")
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

fun SavedWordEntity.toDto() = SavedWordDto(sourceId, titleId, word, lemma, titleName, chapterId, sentence, translation, lang, createdAt)

fun SavedWordDto.toEntity() = SavedWordEntity(
    sourceId = sourceId,
    titleId = titleId,
    word = word,
    lemma = lemma.ifBlank { word },
    titleName = titleName,
    chapterId = chapterId,
    sentence = sentence,
    translation = translation,
    lang = lang,
    createdAt = createdAt,
)

fun CrossModeLinkEntity.toDto() = CrossModeLinkDto(
    mangaSourceId = mangaSourceId,
    mangaTitleId = mangaTitleId,
    mangaTitleName = mangaTitleName,
    mangaCoverUrl = mangaCoverUrl,
    novelSourceId = novelSourceId,
    novelTitleId = novelTitleId,
    novelTitleName = novelTitleName,
    novelCoverUrl = novelCoverUrl,
    anchorsJson = anchorsJson,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

fun CrossModeLinkDto.toEntity() = CrossModeLinkEntity(
    mangaSourceId = mangaSourceId,
    mangaTitleId = mangaTitleId,
    mangaTitleName = mangaTitleName.ifBlank { mangaTitleId },
    mangaCoverUrl = mangaCoverUrl,
    novelSourceId = novelSourceId,
    novelTitleId = novelTitleId,
    novelTitleName = novelTitleName.ifBlank { novelTitleId },
    novelCoverUrl = novelCoverUrl,
    anchorsJson = anchorsJson.ifBlank { "[]" },
    createdAt = createdAt,
    updatedAt = if (updatedAt > 0L) updatedAt else createdAt,
)
