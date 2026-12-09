package com.lume.app.data.db

import androidx.room.Dao
import androidx.room.Transaction

/**
 * The library database access. The queries live in per-area interfaces (bookmarks, progress,
 * downloads, codex ...); Room reads the inherited methods, so callers keep using this one type.
 */
@Dao
interface LibraryDao :
    BookmarkQueries,
    LibraryChapterQueries,
    ProgressQueries,
    PageBookmarkQueries,
    SessionQueries,
    DownloadQueries,
    SourceQueries,
    WatchedFolderQueries,
    CategoryQueries,
    TitleMetaQueries,
    TrackerQueries,
    GlossaryQueries,
    StoryTextQueries,
    DigestQueries,
    CodexFactQueries,
    CodexRelationQueries,
    SavedWordQueries,
    CrossModeLinkQueries,
    CodexQueries,
    AiTranslationQueries {

    /**
     * Clears all AI indexing data for a title: chapter digests, codex facts, codex relations,
     * AI-extracted codex entries (with their aliases via cascade), and AI summaries/scores on
     * user-saved entries. User-created codex entries and notes are kept.
     */
    @Transaction
    suspend fun clearTitleIndexing(sourceId: String, titleId: String) {
        deleteTitleDigests(sourceId, titleId)
        deleteTitleFacts(sourceId, titleId)
        deleteTitleRelations(sourceId, titleId)
        deleteTitleAiCodexEntries(sourceId, titleId)
        clearTitleCodexSummaries(sourceId, titleId)
    }
}

data class TitleKey(val sourceId: String, val titleId: String)

data class LinkedSourceCount(val sourceId: String, val titleId: String, val linked: Int)

data class TitleJsonRow(val sourceId: String, val titleId: String, val titleJson: String)

