package com.lume.app.data.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        BookmarkEntity::class,
        ProgressEntity::class,
        ChapterReadEntity::class,
        DownloadEntity::class,
        SourcePackEntity::class,
        CategoryEntity::class,
        TitleMetaEntity::class,
        TitlePrefsEntity::class,
        TrackerLinkEntity::class,
        DownloadQueueEntity::class,
        OfflineTitleCacheEntity::class,
        ChapterProgressEntity::class,
        PageBookmarkEntity::class,
        LibraryChapterEntity::class,
        TitleSourceEntity::class,
        WatchedFolderEntity::class,
        ImportedFileEntity::class,
        ReadingSessionEntity::class,
        GlossaryTermEntity::class,
        ChapterTextEntity::class,
        ChapterTextFts::class,
        CodexEntryEntity::class,
        CodexAliasEntity::class,
        ChapterDigestEntity::class,
        CodexRelationEntity::class,
        CodexFactEntity::class,
        SavedWordEntity::class,
        CrossModeLinkEntity::class,
        AiTranslationEntity::class,
    ],
    version = 30,
    exportSchema = true,
)
abstract class LumeDatabase : RoomDatabase() {
    abstract fun libraryDao(): LibraryDao

    companion object {
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS offline_title_cache (
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        titleJson TEXT NOT NULL,
                        chaptersJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(sourceId, titleId)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Exact in-chapter resume and page bookmarks. Additive; existing progress is kept. */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reading_progress ADD COLUMN pageOffset REAL NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS chapter_progress (
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        pageIndex INTEGER NOT NULL,
                        pageOffset REAL NOT NULL,
                        pageCount INTEGER NOT NULL,
                        completed INTEGER NOT NULL,
                        pageAspectsJson TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(sourceId, titleId, chapterId)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS page_bookmarks (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        chapterName TEXT NOT NULL,
                        pageIndex INTEGER NOT NULL,
                        pageOffset REAL NOT NULL,
                        pageImageUrl TEXT,
                        note TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_page_bookmarks_sourceId_titleId ON page_bookmarks (sourceId, titleId)",
                )
                // The chapter each title was last read in keeps its page.
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO chapter_progress
                        (sourceId, titleId, chapterId, pageIndex, pageOffset, pageCount, completed, pageAspectsJson, updatedAt)
                    SELECT sourceId, titleId, chapterId, pageIndex, 0, pageCount, 0, '[]', updatedAt FROM reading_progress
                    """.trimIndent(),
                )
            }
        }
        /** Library chapters (updates, unread counts) and per-title chapter list settings. Additive. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS library_chapters (
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        dedupeKey TEXT NOT NULL,
                        name TEXT NOT NULL,
                        branchId TEXT,
                        branchName TEXT,
                        sourceOrder INTEGER NOT NULL,
                        discoveredAt INTEGER,
                        PRIMARY KEY(sourceId, titleId, chapterId)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_library_chapters_discoveredAt ON library_chapters (discoveredAt)",
                )
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN chapterFilter INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN chapterSortAsc INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN branch TEXT")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN showDuplicates INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Other sources of a title (linked, suggested, dismissed). Additive. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS title_sources (
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        linkSourceId TEXT NOT NULL,
                        linkTitleId TEXT NOT NULL,
                        linkTitleName TEXT NOT NULL,
                        coverUrl TEXT,
                        state TEXT NOT NULL,
                        priority INTEGER NOT NULL,
                        addedAt INTEGER NOT NULL,
                        PRIMARY KEY(sourceId, titleId, linkSourceId, linkTitleId)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_title_sources_linkSourceId_linkTitleId ON title_sources (linkSourceId, linkTitleId)",
                )
            }
        }

        /** Per-title subscription to new-chapter downloads. Additive. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN autoDownload INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** One queue row per chapter: duplicates are dropped (lowest id kept), then the index keeps them out. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "DELETE FROM download_queue WHERE id NOT IN " +
                        "(SELECT MIN(id) FROM download_queue GROUP BY sourceId, titleId, chapterId)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_download_queue_sourceId_titleId_chapterId " +
                        "ON download_queue (sourceId, titleId, chapterId)",
                )
            }
        }

        /** The page image of the "Continue" spot, for showing its panel. Additive. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE reading_progress ADD COLUMN pageImageUrl TEXT")
            }
        }

        /** Watched folders and the ledger of files copied from them. Additive. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS watched_folders (
                        treeUri TEXT NOT NULL,
                        label TEXT NOT NULL,
                        addedAt INTEGER NOT NULL,
                        lastScanAt INTEGER NOT NULL,
                        available INTEGER NOT NULL,
                        PRIMARY KEY(treeUri)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS imported_files (
                        treeUri TEXT NOT NULL,
                        documentId TEXT NOT NULL,
                        size INTEGER NOT NULL,
                        lastModified INTEGER NOT NULL,
                        destPath TEXT NOT NULL,
                        PRIMARY KEY(treeUri, documentId)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Reading sessions for the statistics screen. Additive. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reading_sessions (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        titleName TEXT NOT NULL,
                        chapterId TEXT NOT NULL,
                        startedAt INTEGER NOT NULL,
                        durationMs INTEGER NOT NULL,
                        pagesRead INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_reading_sessions_startedAt ON reading_sessions (startedAt)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_reading_sessions_sourceId_titleId ON reading_sessions (sourceId, titleId)",
                )
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN genresJson TEXT NOT NULL DEFAULT '[]'")
            }
        }

        /** Media kind (comics, novel, video) of library and history rows. Additive. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bookmarks ADD COLUMN mediaKind TEXT NOT NULL DEFAULT 'comics'")
                db.execSQL("ALTER TABLE reading_progress ADD COLUMN mediaKind TEXT NOT NULL DEFAULT 'comics'")
            }
        }

        /** Per-title text reader size, theme and page mode. Additive, all nullable. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN novelFontSize INTEGER")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN novelTheme INTEGER")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN novelPaged INTEGER")
            }
        }

        /** Per-title translation language and glossary of the Lume Translate add-on. Additive. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN novelTranslateTo TEXT")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS glossary_terms (
                        sourceId TEXT NOT NULL,
                        titleId TEXT NOT NULL,
                        source TEXT NOT NULL,
                        target TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        PRIMARY KEY(sourceId, titleId, source)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Chapter text index (FTS4 over a content table) and the codex of saved names. Additive. */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chapter_text` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, `chapterId` TEXT NOT NULL, " +
                        "`block` INTEGER NOT NULL, `text` TEXT NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_chapter_text_sourceId_titleId_chapterId` " +
                        "ON `chapter_text` (`sourceId`, `titleId`, `chapterId`)",
                )
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS `chapter_text_fts` USING FTS4(`text` TEXT NOT NULL, " +
                        "tokenize=unicode61, content=`chapter_text`)",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_chapter_text_fts_BEFORE_UPDATE BEFORE UPDATE ON " +
                        "`chapter_text` BEGIN DELETE FROM `chapter_text_fts` WHERE `docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_chapter_text_fts_BEFORE_DELETE BEFORE DELETE ON " +
                        "`chapter_text` BEGIN DELETE FROM `chapter_text_fts` WHERE `docid`=OLD.`rowid`; END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_chapter_text_fts_AFTER_UPDATE AFTER UPDATE ON " +
                        "`chapter_text` BEGIN INSERT INTO `chapter_text_fts`(`docid`, `text`) " +
                        "VALUES (NEW.`rowid`, NEW.`text`); END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS room_fts_content_sync_chapter_text_fts_AFTER_INSERT AFTER INSERT ON " +
                        "`chapter_text` BEGIN INSERT INTO `chapter_text_fts`(`docid`, `text`) " +
                        "VALUES (NEW.`rowid`, NEW.`text`); END",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `codex_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL DEFAULT 'other', `note` TEXT, `summary` TEXT, `summaryOrigin` TEXT, " +
                        "`summaryUpToChapterId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_codex_entries_sourceId_titleId_name` " +
                        "ON `codex_entries` (`sourceId`, `titleId`, `name`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `codex_aliases` (`entryId` INTEGER NOT NULL, `alias` TEXT NOT NULL, " +
                        "PRIMARY KEY(`entryId`, `alias`), FOREIGN KEY(`entryId`) REFERENCES `codex_entries`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
            }
        }

        /** Suggested and rejected glossary terms from AI translation, and a per-title style note. Additive. */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE glossary_terms ADD COLUMN status TEXT NOT NULL DEFAULT 'confirmed'")
                db.execSQL("ALTER TABLE glossary_terms ADD COLUMN kind TEXT")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN translateStyle TEXT")
            }
        }

        /** AI digests of read chapters, for the AI recap. Additive. */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chapter_digests` (`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, " +
                        "`chapterId` TEXT NOT NULL, `lang` TEXT NOT NULL, `text` TEXT NOT NULL, `model` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`sourceId`, `titleId`, `chapterId`, `lang`))",
                )
            }
        }

        /** Relations between codex names, proposed by the AI with an entry's summary. Additive. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `codex_relations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, `fromName` TEXT NOT NULL, `toName` TEXT NOT NULL, " +
                        "`label` TEXT NOT NULL, `upToChapterId` TEXT NOT NULL, `origin` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_codex_relations_sourceId_titleId` ON `codex_relations` (`sourceId`, `titleId`)")
            }
        }

        /** AI story notes: codex entries found by AI (and where), and facts per name and chapter. Additive. */
        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN origin TEXT NOT NULL DEFAULT 'user'")
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN firstChapterId TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `codex_facts` (`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, " +
                        "`nameKey` TEXT NOT NULL, `chapterId` TEXT NOT NULL, `lang` TEXT NOT NULL, `text` TEXT NOT NULL, " +
                        "`origin` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`sourceId`, `titleId`, `nameKey`, `chapterId`))",
                )
            }
        }

        /** Per-category and per-title "skip automatic updates" switches. Additive. */
        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE categories ADD COLUMN skipUpdates INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN skipUpdates INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Words saved from the novel reader's lookup. Additive. */
        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_words` (`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, " +
                        "`word` TEXT NOT NULL, `lemma` TEXT NOT NULL, `titleName` TEXT NOT NULL, `chapterId` TEXT NOT NULL, " +
                        "`sentence` TEXT NOT NULL, `translation` TEXT, `lang` TEXT, `createdAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sourceId`, `titleId`, `word`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_saved_words_createdAt` ON `saved_words` (`createdAt`)")
            }
        }

        /** "Keep chapters ahead": the title's own count (null = the global default). Additive. */
        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN keepAhead INTEGER")
            }
        }

        /** Per-title AI opt-in, structured chapter indexes, and hidden entity importance scoring. Additive. */
        val MIGRATION_26_27 = object : Migration(26, 27) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiIndexingMode TEXT")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiRecapEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiRecapChapters INTEGER")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiGlossaryAuto INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE title_prefs ADD COLUMN aiPretranslateNext INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chapter_digests ADD COLUMN structuredJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE codex_facts ADD COLUMN prominence INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE codex_facts ADD COLUMN chapterOrder INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN displayName TEXT")
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN importanceScore REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE codex_entries ADD COLUMN mentionCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Manga ↔ novel cross-mode links with chapter anchor mapping. Additive. */
        val MIGRATION_27_28 = object : Migration(27, 28) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `cross_mode_links` (`mangaSourceId` TEXT NOT NULL, `mangaTitleId` TEXT NOT NULL, " +
                        "`mangaTitleName` TEXT NOT NULL, `mangaCoverUrl` TEXT, `novelSourceId` TEXT NOT NULL, `novelTitleId` TEXT NOT NULL, " +
                        "`novelTitleName` TEXT NOT NULL, `novelCoverUrl` TEXT, `anchorsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`mangaSourceId`, `mangaTitleId`, `novelSourceId`, `novelTitleId`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cross_mode_links_novelSourceId_novelTitleId` " +
                        "ON `cross_mode_links` (`novelSourceId`, `novelTitleId`)",
                )
            }
        }

        /** Saved AI chapter translations metadata per (source, title, chapter). Additive. */
        val MIGRATION_28_29 = object : Migration(28, 29) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `ai_translations` (`sourceId` TEXT NOT NULL, `titleId` TEXT NOT NULL, " +
                        "`chapterId` TEXT NOT NULL, `fromLang` TEXT NOT NULL, `toLang` TEXT NOT NULL, `model` TEXT NOT NULL, " +
                        "`translatedTitle` TEXT, `updatedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`sourceId`, `titleId`, `chapterId`))",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_ai_translations_sourceId_titleId` " +
                        "ON `ai_translations` (`sourceId`, `titleId`)",
                )
            }
        }

        /** Composite index for library stats grouping and update read checks. Additive. */
        val MIGRATION_29_30 = object : Migration(29, 30) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_library_chapters_sourceId_titleId_dedupeKey` " +
                        "ON `library_chapters` (`sourceId`, `titleId`, `dedupeKey`)",
                )
            }
        }

        val MIGRATIONS: Array<Migration> get() = arrayOf(
            MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11,
            MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
            MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20,
            MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24,
            MIGRATION_24_25, MIGRATION_25_26, MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29,
            MIGRATION_29_30,
        )
    }
}

/** How many library titles can have the bell; update checks look only at these. */
const val WATCHED_TITLES_LIMIT = 20
