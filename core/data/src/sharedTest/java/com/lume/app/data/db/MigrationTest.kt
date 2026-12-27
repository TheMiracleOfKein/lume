package com.lume.app.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Checks every migration from v7 (the first exported schema, `app/schemas`) against the schema
 * Room expects. 6→7 can't be checked here: no v6 schema was ever exported.
 *
 * Shared between JVM tests (Robolectric, run by CI on Linux) and instrumented tests
 * (`connectedDebugAndroidTest`).
 *
 * Why [FullPathNameFactory]: Room's `SupportSQLiteDriver` accepts the requested file only when it
 * equals the helper's database name or ends with `"/" + name`. On Windows the test helper asks
 * for a path with backslashes, so every `createDatabase` call failed. The factory reports the
 * full path as the name, which matches on every platform.
 */
/** Opens the same framework helper, but names it by its full file path (see [MigrationTest]). */
private class FullPathNameFactory : SupportSQLiteOpenHelper.Factory {
    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val inner = FrameworkSQLiteOpenHelperFactory().create(configuration)
        val name = configuration.name ?: return inner
        val path = configuration.context.getDatabasePath(name).absolutePath
        return object : SupportSQLiteOpenHelper by inner {
            override val databaseName: String? get() = path
        }
    }
}

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val dbName = "migration-test"

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        LumeDatabase::class.java,
        emptyList(),
        FullPathNameFactory(),
    )

    @Test
    fun migrate7To8KeepsDataAndAddsLibraryChapters() {
        helper.createDatabase(dbName, 7).apply {
            execSQL("INSERT INTO bookmarks (sourceId, titleId, titleName, createdAt, categoryIdsJson) VALUES ('s', 't', 'Title', 1, '[1]')")
            execSQL("INSERT INTO chapter_read (sourceId, titleId, chapterId, readAt) VALUES ('s', 't', 'c1', 2)")
            execSQL("INSERT INTO title_prefs (sourceId, titleId, readerMode) VALUES ('s', 't', 1)")
            execSQL(
                "INSERT INTO chapter_progress (sourceId, titleId, chapterId, pageIndex, pageOffset, pageCount, completed, pageAspectsJson, updatedAt) " +
                    "VALUES ('s', 't', 'c2', 4, 0.5, 10, 0, '[]', 3)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 8, true, LumeDatabase.MIGRATION_7_8)

        db.query("SELECT titleName, categoryIdsJson FROM bookmarks").use {
            it.moveToFirst()
            assertEquals("Title", it.getString(0))
            assertEquals("[1]", it.getString(1))
        }
        db.query("SELECT COUNT(*) FROM chapter_read").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        db.query("SELECT pageIndex, pageOffset FROM chapter_progress").use {
            it.moveToFirst()
            assertEquals(4, it.getInt(0))
            assertEquals(0.5f, it.getFloat(1), 0f)
        }
        // Old per-title prefs keep their values; the new chapter-list settings start at defaults.
        db.query("SELECT readerMode, chapterFilter, chapterSortAsc, branch, showDuplicates FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            assertEquals(0, it.getInt(1))
            assertEquals(0, it.getInt(2))
            assertNull(it.getString(3))
            assertEquals(0, it.getInt(4))
        }
        db.execSQL(
            "INSERT INTO library_chapters (sourceId, titleId, chapterId, dedupeKey, name, sourceOrder, discoveredAt) " +
                "VALUES ('s', 't', 'c3', 'v1#c3', 'Ch 3', 0, 9)",
        )
        db.query("SELECT discoveredAt FROM library_chapters WHERE chapterId = 'c3'").use {
            it.moveToFirst()
            assertEquals(9L, it.getLong(0))
        }
    }

    @Test
    fun migrate8To9KeepsDataAndAddsTitleSources() {
        helper.createDatabase(dbName, 8).apply {
            execSQL("INSERT INTO bookmarks (sourceId, titleId, titleName, createdAt, categoryIdsJson) VALUES ('s', 't', 'Title', 1, '[]')")
            execSQL(
                "INSERT INTO library_chapters (sourceId, titleId, chapterId, dedupeKey, name, sourceOrder, discoveredAt) " +
                    "VALUES ('s', 't', 'c1', 'v#c1', 'Ch 1', 0, NULL)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 9, true, LumeDatabase.MIGRATION_8_9)

        db.query("SELECT COUNT(*) FROM library_chapters").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
        }
        db.execSQL(
            "INSERT INTO title_sources (sourceId, titleId, linkSourceId, linkTitleId, linkTitleName, state, priority, addedAt) " +
                "VALUES ('s', 't', 'dex', 'x', 'Title', 'linked', 0, 5)",
        )
        db.query("SELECT linkSourceId, state FROM title_sources").use {
            it.moveToFirst()
            assertEquals("dex", it.getString(0))
            assertEquals("linked", it.getString(1))
        }
    }

    @Test
    fun migrate9To10KeepsTitlePrefsAndAddsSubscription() {
        helper.createDatabase(dbName, 9).apply {
            execSQL("INSERT INTO title_prefs (sourceId, titleId, readerMode, branch) VALUES ('s', 't', 1, 'team')")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 10, true, LumeDatabase.MIGRATION_9_10)

        db.query("SELECT readerMode, branch, autoDownload FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            assertEquals("team", it.getString(1))
            assertEquals(0, it.getInt(2))
        }
    }

    @Test
    fun migrate10To11DropsDuplicateQueueRowsAndAddsUniqueIndex() {
        helper.createDatabase(dbName, 10).apply {
            val cols = "(id, sourceId, titleId, chapterId, titleName, chapterName, status, progress, createdAt)"
            execSQL("INSERT INTO download_queue $cols VALUES (1, 's', 't', 'c1', 'T', 'Ch 1', 'pending', 0, 1)")
            execSQL("INSERT INTO download_queue $cols VALUES (2, 's', 't', 'c1', 'T', 'Ch 1', 'error', 0, 2)")
            execSQL("INSERT INTO download_queue $cols VALUES (3, 's', 't', 'c2', 'T', 'Ch 2', 'pending', 0, 3)")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 11, true, LumeDatabase.MIGRATION_10_11)

        db.query("SELECT id FROM download_queue ORDER BY id").use {
            assertEquals(2, it.count)
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            it.moveToNext()
            assertEquals(3, it.getInt(0))
        }
        db.execSQL(
            "INSERT OR IGNORE INTO download_queue (sourceId, titleId, chapterId, titleName, chapterName, status, progress, createdAt) " +
                "VALUES ('s', 't', 'c1', 'T', 'Ch 1', 'pending', 0, 9)",
        )
        db.query("SELECT COUNT(*) FROM download_queue").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
        }
    }

    @Test
    fun migrate11To12KeepsProgressAndAddsPageImage() {
        helper.createDatabase(dbName, 11).apply {
            execSQL(
                "INSERT INTO reading_progress (sourceId, titleId, titleName, chapterId, chapterName, chapterUrl, pageIndex, pageCount, updatedAt, pageOffset) " +
                    "VALUES ('s', 't', 'Title', 'c1', 'Ch 1', 'u', 3, 20, 5, 0.25)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 12, true, LumeDatabase.MIGRATION_11_12)

        db.query("SELECT pageIndex, pageOffset, pageImageUrl FROM reading_progress").use {
            it.moveToFirst()
            assertEquals(3, it.getInt(0))
            assertEquals(0.25f, it.getFloat(1))
            assertTrue(it.isNull(2))
        }
    }

    @Test
    fun migrate12To13AddsWatchedFoldersAndLedger() {
        helper.createDatabase(dbName, 12).apply {
            execSQL(
                "INSERT INTO reading_progress (sourceId, titleId, titleName, chapterId, chapterName, chapterUrl, pageIndex, pageCount, updatedAt, pageOffset) " +
                    "VALUES ('s', 't', 'Title', 'c1', 'Ch 1', 'u', 3, 20, 5, 0.25)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 13, true, LumeDatabase.MIGRATION_12_13)

        db.query("SELECT pageIndex FROM reading_progress").use {
            it.moveToFirst()
            assertEquals(3, it.getInt(0))
        }
        db.execSQL("INSERT INTO watched_folders (treeUri, label, addedAt, lastScanAt, available) VALUES ('content://t', 'Manga', 1, 0, 1)")
        db.execSQL("INSERT INTO imported_files (treeUri, documentId, size, lastModified, destPath) VALUES ('content://t', 'd1', 10, 20, '/x/y.cbz')")
        db.query("SELECT label, available FROM watched_folders").use {
            it.moveToFirst()
            assertEquals("Manga", it.getString(0))
            assertEquals(1, it.getInt(1))
        }
        db.query("SELECT destPath FROM imported_files WHERE treeUri = 'content://t' AND documentId = 'd1'").use {
            it.moveToFirst()
            assertEquals("/x/y.cbz", it.getString(0))
        }
    }

    @Test
    fun migrate13To14AddsReadingSessions() {
        helper.createDatabase(dbName, 13).apply {
            execSQL(
                "INSERT INTO reading_progress (sourceId, titleId, titleName, chapterId, chapterName, chapterUrl, pageIndex, pageCount, updatedAt, pageOffset) " +
                    "VALUES ('s', 't', 'Title', 'c1', 'Ch 1', 'u', 3, 20, 5, 0.25)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 14, true, LumeDatabase.MIGRATION_13_14)

        db.query("SELECT pageIndex FROM reading_progress").use {
            it.moveToFirst()
            assertEquals(3, it.getInt(0))
        }
        db.execSQL(
            "INSERT INTO reading_sessions (sourceId, titleId, titleName, chapterId, startedAt, durationMs, pagesRead) " +
                "VALUES ('s', 't', 'Title', 'c1', 100, 60000, 12)",
        )
        db.query("SELECT durationMs, pagesRead FROM reading_sessions").use {
            it.moveToFirst()
            assertEquals(60000L, it.getLong(0))
            assertEquals(12, it.getInt(1))
        }
    }

    @Test
    fun migrate14To15AddsEmptyGenresToBookmarks() {
        helper.createDatabase(dbName, 14).apply {
            execSQL("INSERT INTO bookmarks (sourceId, titleId, titleName, createdAt, categoryIdsJson) VALUES ('s', 't', 'Title', 1, '[2]')")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 15, true, LumeDatabase.MIGRATION_14_15)

        db.query("SELECT titleName, categoryIdsJson, genresJson FROM bookmarks").use {
            it.moveToFirst()
            assertEquals("Title", it.getString(0))
            assertEquals("[2]", it.getString(1))
            assertEquals("[]", it.getString(2))
        }
    }

    @Test
    fun migrate15To16AddsMediaKindDefaultingToComics() {
        helper.createDatabase(dbName, 15).apply {
            execSQL("INSERT INTO bookmarks (sourceId, titleId, titleName, createdAt, categoryIdsJson, genresJson) VALUES ('s', 't', 'Title', 1, '[]', '[]')")
            execSQL(
                "INSERT INTO reading_progress (sourceId, titleId, titleName, chapterId, chapterName, chapterUrl, pageIndex, pageCount, updatedAt, pageOffset) " +
                    "VALUES ('s', 't', 'Title', 'c1', 'Ch 1', 'u', 3, 20, 5, 0.25)",
            )
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 16, true, LumeDatabase.MIGRATION_15_16)

        db.query("SELECT titleName, mediaKind FROM bookmarks").use {
            it.moveToFirst()
            assertEquals("Title", it.getString(0))
            assertEquals("comics", it.getString(1))
        }
        db.query("SELECT pageIndex, mediaKind FROM reading_progress").use {
            it.moveToFirst()
            assertEquals(3, it.getInt(0))
            assertEquals("comics", it.getString(1))
        }
    }

    @Test
    fun migrate16To17AddsNullableNovelTitlePrefs() {
        helper.createDatabase(dbName, 16).apply {
            execSQL("INSERT INTO title_prefs (sourceId, titleId, readerMode, chapterFilter, chapterSortAsc, showDuplicates, autoDownload) VALUES ('s', 't', 2, 0, 0, 0, 0)")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 17, true, LumeDatabase.MIGRATION_16_17)

        db.query("SELECT readerMode, novelFontSize, novelTheme, novelPaged FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
            assertTrue(it.isNull(1))
            assertTrue(it.isNull(2))
            assertTrue(it.isNull(3))
        }
    }

    @Test
    fun migrate17To18AddsTranslateColumnAndGlossary() {
        helper.createDatabase(dbName, 17).apply {
            execSQL("INSERT INTO title_prefs (sourceId, titleId, readerMode, chapterFilter, chapterSortAsc, showDuplicates, autoDownload) VALUES ('s', 't', 2, 0, 0, 0, 0)")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 18, true, LumeDatabase.MIGRATION_17_18)

        db.query("SELECT readerMode, novelTranslateTo FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
            assertTrue(it.isNull(1))
        }
        db.execSQL("INSERT INTO glossary_terms (sourceId, titleId, source, target, updatedAt) VALUES ('s', 't', 'Kirito', 'Кирито', 5)")
        db.query("SELECT source, target, updatedAt FROM glossary_terms").use {
            it.moveToFirst()
            assertEquals("Kirito", it.getString(0))
            assertEquals("Кирито", it.getString(1))
            assertEquals(5L, it.getLong(2))
        }
    }

    @Test
    fun migrate18To19AddsTextIndexAndCodex() {
        helper.createDatabase(dbName, 18).close()

        val db = helper.runMigrationsAndValidate(dbName, 19, true, LumeDatabase.MIGRATION_18_19)

        db.execSQL("INSERT INTO chapter_text (sourceId, titleId, chapterId, block, text) VALUES ('s', 't', 'c1', 0, 'Лин Фэн вошёл в зал')")
        db.execSQL("INSERT INTO chapter_text (sourceId, titleId, chapterId, block, text) VALUES ('s', 't', 'c1', 1, 'Nothing here')")
        db.query("SELECT t.block FROM chapter_text t JOIN chapter_text_fts f ON f.rowid = t.id WHERE f.text MATCH 'фэн'").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
        db.execSQL("DELETE FROM chapter_text WHERE chapterId = 'c1'")
        db.query("SELECT COUNT(*) FROM chapter_text_fts WHERE chapter_text_fts MATCH 'фэн'").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }

        db.execSQL("PRAGMA foreign_keys = ON")
        db.execSQL("INSERT INTO codex_entries (id, sourceId, titleId, name, kind, createdAt, updatedAt) VALUES (1, 's', 't', 'Lin Feng', 'character', 1, 1)")
        db.execSQL("INSERT INTO codex_aliases (entryId, alias) VALUES (1, 'Feng')")
        db.execSQL("DELETE FROM codex_entries WHERE id = 1")
        db.query("SELECT COUNT(*) FROM codex_aliases").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
        }
    }

    @Test
    fun migrate19To20AddsGlossaryStatusAndStyleNote() {
        helper.createDatabase(dbName, 19).apply {
            execSQL("INSERT INTO glossary_terms (sourceId, titleId, source, target, updatedAt) VALUES ('s', 't', 'Kirito', 'Кирито', 5)")
            execSQL("INSERT INTO title_prefs (sourceId, titleId, chapterFilter, chapterSortAsc, showDuplicates, autoDownload, novelTranslateTo) VALUES ('s', 't', 0, 0, 0, 0, 'ru')")
            close()
        }

        val db = helper.runMigrationsAndValidate(dbName, 20, true, LumeDatabase.MIGRATION_19_20)

        db.query("SELECT target, status, kind FROM glossary_terms").use {
            it.moveToFirst()
            assertEquals("Кирито", it.getString(0))
            assertEquals("confirmed", it.getString(1))
            assertTrue(it.isNull(2))
        }
        db.query("SELECT novelTranslateTo, translateStyle FROM title_prefs").use {
            it.moveToFirst()
            assertEquals("ru", it.getString(0))
            assertTrue(it.isNull(1))
        }
    }

    @Test
    fun migrate20To21AddsChapterDigests() {
        helper.createDatabase(dbName, 20).close()

        val db = helper.runMigrationsAndValidate(dbName, 21, true, LumeDatabase.MIGRATION_20_21)

        db.execSQL("INSERT INTO chapter_digests (sourceId, titleId, chapterId, lang, text, model, createdAt) VALUES ('s', 't', 'c1', 'ru', 'Кирито вошёл в лабиринт.', 'openrouter:auto', 7)")
        db.execSQL("INSERT OR REPLACE INTO chapter_digests (sourceId, titleId, chapterId, lang, text, model, createdAt) VALUES ('s', 't', 'c1', 'ru', 'Новый текст.', 'openrouter:auto', 8)")
        db.query("SELECT text, createdAt FROM chapter_digests").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("Новый текст.", it.getString(0))
            assertEquals(8L, it.getLong(1))
        }
    }

    @Test
    fun migrate21To22AddsCodexRelations() {
        helper.createDatabase(dbName, 21).close()

        val db = helper.runMigrationsAndValidate(dbName, 22, true, LumeDatabase.MIGRATION_21_22)

        db.execSQL(
            "INSERT INTO codex_relations (sourceId, titleId, fromName, toName, label, upToChapterId, origin, createdAt) " +
                "VALUES ('s', 't', 'Kirito', 'Asuna', 'partner', 'c9', 'llm:openrouter:auto', 1)",
        )
        db.query("SELECT fromName, toName, label, upToChapterId FROM codex_relations WHERE toName = 'Asuna'").use {
            it.moveToFirst()
            assertEquals("Kirito", it.getString(0))
            assertEquals("partner", it.getString(2))
            assertEquals("c9", it.getString(3))
        }
    }

    @Test
    fun migrate22To23AddsStoryNotes() {
        helper.createDatabase(dbName, 22).use { db ->
            db.execSQL(
                "INSERT INTO codex_entries (sourceId, titleId, name, kind, note, createdAt, updatedAt) " +
                    "VALUES ('s', 't', 'Kirito', 'character', 'hero', 1, 2)",
            )
        }

        val db = helper.runMigrationsAndValidate(dbName, 23, true, LumeDatabase.MIGRATION_22_23)

        // Entries saved before are the reader's own.
        db.query("SELECT origin, firstChapterId FROM codex_entries WHERE name = 'Kirito'").use {
            it.moveToFirst()
            assertEquals("user", it.getString(0))
            assertTrue(it.isNull(1))
        }
        db.execSQL(
            "INSERT INTO codex_facts (sourceId, titleId, nameKey, chapterId, lang, text, origin, createdAt) " +
                "VALUES ('s', 't', 'kirito', 'c1', 'ru', 'Входит в Айнкрад.', 'openrouter:x', 3)",
        )
        db.execSQL(
            "INSERT OR REPLACE INTO codex_facts (sourceId, titleId, nameKey, chapterId, lang, text, origin, createdAt) " +
                "VALUES ('s', 't', 'kirito', 'c1', 'ru', 'Новый факт.', 'openrouter:x', 4)",
        )
        db.query("SELECT text FROM codex_facts").use {
            assertEquals(1, it.count)
            it.moveToFirst()
            assertEquals("Новый факт.", it.getString(0))
        }
    }

    @Test
    fun migrate23To24AddsSkipUpdatesSwitches() {
        helper.createDatabase(dbName, 23).use { db ->
            db.execSQL("INSERT INTO categories (id, name, sortOrder) VALUES (1, 'Reading', 0)")
            db.execSQL("INSERT INTO title_prefs (sourceId, titleId, readerMode) VALUES ('s', 't', 1)")
        }

        val db = helper.runMigrationsAndValidate(dbName, 24, true, LumeDatabase.MIGRATION_23_24)

        // Everything keeps updating as before.
        db.query("SELECT name, skipUpdates FROM categories").use {
            it.moveToFirst()
            assertEquals("Reading", it.getString(0))
            assertEquals(0, it.getInt(1))
        }
        db.query("SELECT readerMode, skipUpdates FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            assertEquals(0, it.getInt(1))
        }
    }

    @Test
    fun migrate24To25AddsSavedWords() {
        helper.createDatabase(dbName, 24).use { db ->
            db.execSQL("INSERT INTO categories (id, name, sortOrder) VALUES (1, 'Reading', 0)")
        }

        val db = helper.runMigrationsAndValidate(dbName, 25, true, LumeDatabase.MIGRATION_24_25)

        db.query("SELECT name FROM categories").use {
            it.moveToFirst()
            assertEquals("Reading", it.getString(0))
        }
        db.execSQL(
            "INSERT INTO saved_words (sourceId, titleId, word, lemma, titleName, chapterId, sentence, createdAt) " +
                "VALUES ('s', 't', 'swords', 'sword', 'Title', 'c1', 'He drew two swords.', 1)",
        )
        db.query("SELECT lemma, translation FROM saved_words").use {
            it.moveToFirst()
            assertEquals("sword", it.getString(0))
            assertTrue(it.isNull(1))
        }
    }

    @Test
    fun migrate25To26AddsKeepAhead() {
        helper.createDatabase(dbName, 25).use { db ->
            db.execSQL("INSERT INTO title_prefs (sourceId, titleId, chapterFilter, chapterSortAsc, showDuplicates, autoDownload, skipUpdates) VALUES ('s', 't', 0, 0, 0, 1, 0)")
        }

        val db = helper.runMigrationsAndValidate(dbName, 26, true, LumeDatabase.MIGRATION_25_26)

        db.query("SELECT autoDownload, keepAhead FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(1, it.getInt(0))
            assertTrue(it.isNull(1))
        }
        db.execSQL("UPDATE title_prefs SET keepAhead = 3")
        db.query("SELECT keepAhead FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(3, it.getInt(0))
        }
    }

    @Test
    fun migrate26To27AddsPerTitleAiStructuredDigestsAndImportance() {
        helper.createDatabase(dbName, 26).use { db ->
            db.execSQL("INSERT INTO title_prefs (sourceId, titleId, chapterFilter, chapterSortAsc, showDuplicates, autoDownload, skipUpdates) VALUES ('s', 't', 0, 0, 0, 0, 0)")
            db.execSQL("INSERT INTO chapter_digests (sourceId, titleId, chapterId, lang, text, model, createdAt) VALUES ('s', 't', 'c1', 'ru', 'Summary', 'm', 1)")
            db.execSQL("INSERT INTO codex_facts (sourceId, titleId, nameKey, chapterId, lang, text, origin, createdAt) VALUES ('s', 't', 'hero', 'c1', 'ru', 'Fact', 'm', 1)")
            db.execSQL("INSERT INTO codex_entries (sourceId, titleId, name, kind, createdAt, updatedAt, origin) VALUES ('s', 't', 'Hero', 'character', 1, 1, 'ai')")
        }

        val db = helper.runMigrationsAndValidate(dbName, 27, true, LumeDatabase.MIGRATION_26_27)

        db.query("SELECT aiEnabled, aiIndexingMode, aiRecapEnabled, aiRecapChapters, aiGlossaryAuto, aiPretranslateNext FROM title_prefs").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
            assertTrue(it.isNull(1))
            assertEquals(1, it.getInt(2))
            assertTrue(it.isNull(3))
            assertEquals(1, it.getInt(4))
            assertEquals(0, it.getInt(5))
        }
        db.query("SELECT structuredJson FROM chapter_digests").use {
            it.moveToFirst()
            assertEquals("", it.getString(0))
        }
        db.query("SELECT prominence, chapterOrder FROM codex_facts").use {
            it.moveToFirst()
            assertEquals(2, it.getInt(0))
            assertEquals(0, it.getInt(1))
        }
        db.query("SELECT pinned, displayName, importanceScore, mentionCount FROM codex_entries").use {
            it.moveToFirst()
            assertEquals(0, it.getInt(0))
            assertTrue(it.isNull(1))
            assertEquals(0.0, it.getDouble(2), 0.0)
            assertEquals(0, it.getInt(3))
        }
    }

    @Test
    fun migrate27To28AddsCrossModeLinks() {
        helper.createDatabase(dbName, 27).use { db ->
            db.execSQL("INSERT INTO categories (id, name, sortOrder) VALUES (1, 'Reading', 0)")
        }

        val db = helper.runMigrationsAndValidate(dbName, 28, true, LumeDatabase.MIGRATION_27_28)

        db.query("SELECT name FROM categories").use {
            it.moveToFirst()
            assertEquals("Reading", it.getString(0))
        }
        db.execSQL(
            "INSERT INTO cross_mode_links (mangaSourceId, mangaTitleId, mangaTitleName, novelSourceId, novelTitleId, novelTitleName, anchorsJson, createdAt, updatedAt) " +
                "VALUES ('mangadex', 'm1', 'Solo Leveling', 'ranobelib', 'n1', 'Solo Leveling (Novel)', '[{\"mangaChapter\":120,\"novelVolume\":9,\"novelChapter\":3}]', 10, 20)",
        )
        db.query("SELECT mangaTitleName, novelTitleName, anchorsJson, updatedAt FROM cross_mode_links WHERE novelSourceId = 'ranobelib' AND novelTitleId = 'n1'").use {
            it.moveToFirst()
            assertEquals("Solo Leveling", it.getString(0))
            assertEquals("Solo Leveling (Novel)", it.getString(1))
            assertTrue(it.getString(2).contains("120"))
            assertEquals(20L, it.getLong(3))
        }
    }

    @Test
    fun migrate28To29AddsAiTranslations() {
        helper.createDatabase(dbName, 28).use { db ->
            db.execSQL("INSERT INTO categories (id, name, sortOrder) VALUES (1, 'Reading', 0)")
        }

        val db = helper.runMigrationsAndValidate(dbName, 29, true, LumeDatabase.MIGRATION_28_29)

        db.query("SELECT name FROM categories").use {
            it.moveToFirst()
            assertEquals("Reading", it.getString(0))
        }
        db.execSQL(
            "INSERT INTO ai_translations (sourceId, titleId, chapterId, fromLang, toLang, model, translatedTitle, updatedAt) " +
                "VALUES ('royalroad', 't1', 'c1', 'en', 'ru', 'openrouter:gpt', 'Глава 1', 100)",
        )
        db.query("SELECT toLang, translatedTitle, updatedAt FROM ai_translations WHERE sourceId = 'royalroad' AND titleId = 't1' AND chapterId = 'c1'").use {
            it.moveToFirst()
            assertEquals("ru", it.getString(0))
            assertEquals("Глава 1", it.getString(1))
            assertEquals(100L, it.getLong(2))
        }
    }

    @Test
    fun migrate29To30AddsLibraryChapterDedupeIndex() {
        helper.createDatabase(dbName, 29).use { db ->
            db.execSQL(
                "INSERT INTO library_chapters (sourceId, titleId, chapterId, dedupeKey, name, sourceOrder, discoveredAt) " +
                    "VALUES ('s', 't', 'c1', 'v1#c1', 'Ch 1', 0, 100)",
            )
        }

        val db = helper.runMigrationsAndValidate(dbName, 30, true, LumeDatabase.MIGRATION_29_30)

        db.query("SELECT dedupeKey FROM library_chapters WHERE sourceId = 's' AND titleId = 't' AND chapterId = 'c1'").use {
            it.moveToFirst()
            assertEquals("v1#c1", it.getString(0))
        }
        val indices = mutableListOf<String>()
        db.query("PRAGMA index_list('library_chapters')").use { c ->
            while (c.moveToNext()) indices += c.getString(1)
        }
        assertTrue(indices.contains("index_library_chapters_sourceId_titleId_dedupeKey"))
    }

    @Test
    fun freshDatabaseOpensWithAllMigrations() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        helper.createDatabase(dbName, 7).close()
        val db = androidx.room.Room.databaseBuilder(context, LumeDatabase::class.java, dbName)
            .addMigrations(*LumeDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        // Opening runs the migrations and Room's own schema check.
        db.openHelper.writableDatabase
        db.close()
    }
}
