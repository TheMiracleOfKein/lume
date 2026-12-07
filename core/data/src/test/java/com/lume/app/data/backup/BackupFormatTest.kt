package com.lume.app.data.backup

import kotlinx.serialization.descriptors.SerialDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Keeps the Lume backup format stable (docs/BACKUP_FORMAT.md).
 *
 * - Every saved backup in `src/test/resources/backups` (one per format version) must keep loading
 *   with the values it holds. Never edit those files; add `lume-vN.json` for a new version.
 * - [FORMAT] pins every field name and whether it may be left out. A change here means old files
 *   or older Lume versions read backups differently: update BACKUP_FORMAT.md in the same change,
 *   and only ever add optional fields.
 */
class BackupFormatTest {
    private fun load(version: Int): BackupPayload {
        val text = javaClass.classLoader!!.getResource("backups/lume-v$version.json")!!.readText()
        return BackupPayload.parse(text)
    }

    @Test
    fun `every saved version keeps loading`() {
        for (v in 1..BackupPayload.CURRENT_VERSION) {
            val payload = load(v)
            assertEquals("version field of lume-v$v.json", v, payload.version)
            assertTrue("lume-v$v.json has its library", payload.bookmarks.isNotEmpty())
        }
    }

    @Test
    fun `version 1 keeps library, progress, categories, packs, title settings and tracker links`() {
        val p = load(1)
        val b = p.bookmarks.single()
        assertEquals("First Title", b.titleName)
        assertEquals("[1]", b.categoryIdsJson)
        assertEquals(4, p.progress.single().pageIndex)
        assertEquals(0f, p.progress.single().pageOffset, 0f)
        assertEquals("Reading", p.categories.single().name)
        assertEquals("pack.example", p.sourcePacks.single().id)
        val prefs = p.titlePrefs.single()
        assertEquals(2, prefs.readerMode)
        assertEquals(false, prefs.autoDownload)
        assertEquals(8.5f, p.trackerLinks.single().score!!, 0f)
        assertTrue(p.chapterProgress.isEmpty() && p.settings.isEmpty() && p.titleSources.isEmpty() && p.readingSessions.isEmpty())
    }

    @Test
    fun `version 2 adds chapter progress, page bookmarks and read marks`() {
        val p = load(2)
        assertEquals(2, p.chapterProgress.size)
        assertTrue(p.chapterProgress.first { it.chapterId == "c2" }.completed)
        assertEquals("[]", p.chapterProgress.first { it.chapterId == "c2" }.pageAspectsJson)
        assertEquals("the fight", p.pageBookmarks.single().note)
        assertNull(p.pageBookmarks.single().pageImageUrl)
        assertEquals(listOf("c1", "c2"), p.chapterRead.map { it.chapterId })
    }

    @Test
    fun `version 3 adds settings`() {
        val p = load(3)
        assertEquals(listOf("int", "bool", "set"), p.settings.map { it.type })
        assertTrue(p.progress.isEmpty())
    }

    @Test
    fun `version 4 adds other sources of a title`() {
        val p = load(4)
        val link = p.titleSources.single()
        assertEquals("mangakatana", link.linkSourceId)
        assertEquals("linked", link.state)
        assertEquals("team-a", p.titlePrefs.single().branch)
    }

    @Test
    fun `version 5 adds reading sessions`() {
        val p = load(5)
        val s = p.readingSessions.single()
        assertEquals(600_000L, s.durationMs)
        assertEquals(12, s.pagesRead)
        assertNotNull(p.pageBookmarks.single().pageImageUrl)
    }

    @Test
    fun `version 6 adds the translation language and glossary`() {
        val p = load(6)
        assertEquals("ru", p.titlePrefs.single().novelTranslateTo)
        val g = p.glossaryTerms.single()
        assertEquals("Kirito", g.source)
        assertEquals("Кирито", g.target)
        assertTrue(load(5).glossaryTerms.isEmpty())
    }

    @Test
    fun `version 7 adds the codex`() {
        val p = load(7)
        val c = p.codexEntries.single()
        assertEquals("Kirito", c.name)
        assertEquals("character", c.kind)
        assertEquals(listOf("Kirigaya", "Кирито"), c.aliases)
        assertTrue(load(6).codexEntries.isEmpty())
    }

    @Test
    fun `version 8 adds glossary status, kind and the style note`() {
        val p = load(8)
        assertEquals("Keep -san and -sama", p.titlePrefs.single().translateStyle)
        val suggested = p.glossaryTerms.single { it.source == "Aincrad" }
        assertEquals("suggested", suggested.status)
        assertEquals("place", suggested.kind)
        // Older files: every term is the user's own.
        val old = load(7).glossaryTerms.single()
        assertEquals("confirmed", old.status)
        assertNull(old.kind)
        assertNull(load(7).titlePrefs.single().translateStyle)
    }

    @Test
    fun `version 9 adds AI story knowledge`() {
        val p = load(9)
        val kirito = p.codexEntries.single { it.name == "Kirito" }
        assertEquals("user", kirito.origin)
        assertEquals("c2", kirito.summaryUpToChapterId)
        val asuna = p.codexEntries.single { it.name == "Asuna" }
        assertEquals("ai", asuna.origin)
        assertEquals("c2", asuna.firstChapterId)
        assertEquals("ignored", p.codexEntries.single { it.name == "Klein" }.origin)
        assertEquals("c1", p.chapterDigests.single().chapterId)
        assertEquals(setOf("kirito", "asuna"), p.codexFacts.map { it.nameKey }.toSet())
        assertEquals("напарник", p.codexRelations.single().label)
        // Older files: every entry is the reader's own, with no AI knowledge.
        val old = load(8)
        assertEquals("user", old.codexEntries.single().origin)
        assertNull(old.codexEntries.single().summary)
        assertTrue(old.chapterDigests.isEmpty() && old.codexFacts.isEmpty() && old.codexRelations.isEmpty())
    }

    @Test
    fun `version 10 adds saved words`() {
        val words = load(10).savedWords
        assertEquals(listOf("swords", "dungeon"), words.map { it.word })
        assertEquals("sword", words.first().lemma)
        assertEquals("мечи", words.first().translation)
        assertNull(words.last().translation)
        assertTrue(load(9).savedWords.isEmpty())
    }

    @Test
    fun `version 11 adds per-title AI settings, structured chapter indexes and importance`() {
        val p = load(11)
        val prefs = p.titlePrefs.single()
        assertTrue(prefs.aiEnabled)
        assertEquals("finished", prefs.aiIndexingMode)
        assertTrue(prefs.aiRecapEnabled)
        assertEquals(5, prefs.aiRecapChapters)
        assertTrue(prefs.aiGlossaryAuto)
        assertFalse(prefs.aiPretranslateNext)
        assertEquals("{\"key_points\":[\"Entered.\"]}", p.chapterDigests.single().structuredJson)
        assertEquals(3, p.codexFacts.single { it.nameKey == "kirito" }.prominence)
        assertEquals(0, p.codexFacts.single { it.nameKey == "kirito" }.chapterOrder)
        val kirito = p.codexEntries.single { it.name == "Kirito" }
        assertTrue(kirito.pinned)
        assertEquals("Кирито", kirito.displayName)
        assertEquals(12.5, kirito.importanceScore, 0.0)
        assertEquals(4, kirito.mentionCount)
        // Older files default per-title AI to off.
        val old = load(10)
        assertFalse(old.titlePrefs.single().aiEnabled)
        assertEquals("", old.chapterDigests.single().structuredJson)
        assertEquals(2, old.codexFacts.first().prominence)
        assertFalse(old.codexEntries.first().pinned)
    }

    @Test
    fun `version 12 adds manga-novel cross-mode links`() {
        val link = load(12).crossModeLinks.single()
        assertEquals("mangadex", link.mangaSourceId)
        assertEquals("t1", link.mangaTitleId)
        assertEquals("ranobelib", link.novelSourceId)
        assertEquals("n1", link.novelTitleId)
        assertEquals("First Title (Novel)", link.novelTitleName)
        assertTrue(link.anchorsJson.contains("120"))
        assertTrue(load(11).crossModeLinks.isEmpty())
    }

    @Test
    fun `the newest saved file round-trips unchanged`() {
        val p = load(BackupPayload.CURRENT_VERSION)
        val again = BackupPayload.parse(BackupPayload.json.encodeToString(BackupPayload.serializer(), p))
        assertEquals(p, again)
    }

    @Test
    fun `a written file always names its version and date`() {
        val text = BackupPayload.json.encodeToString(BackupPayload.serializer(), BackupPayload(createdAt = 1234))
        assertTrue(text, text.contains("\"version\": ${BackupPayload.CURRENT_VERSION}"))
        assertTrue(text, text.contains("\"createdAt\": 1234"))
    }

    @Test
    fun `field names and optional fields are pinned`() {
        val actual = listOf(
            BackupPayload.serializer().descriptor,
            BookmarkEntityDto.serializer().descriptor,
            ProgressEntityDto.serializer().descriptor,
            CategoryEntityDto.serializer().descriptor,
            SourcePackDto.serializer().descriptor,
            TitlePrefsDto.serializer().descriptor,
            TrackerLinkDto.serializer().descriptor,
            ChapterProgressDto.serializer().descriptor,
            PageBookmarkDto.serializer().descriptor,
            ChapterReadDto.serializer().descriptor,
            SettingDto.serializer().descriptor,
            TitleSourceDto.serializer().descriptor,
            ReadingSessionDto.serializer().descriptor,
            GlossaryTermDto.serializer().descriptor,
            CodexEntryDto.serializer().descriptor,
            ChapterDigestDto.serializer().descriptor,
            CodexFactDto.serializer().descriptor,
            CodexRelationDto.serializer().descriptor,
            SavedWordDto.serializer().descriptor,
            CrossModeLinkDto.serializer().descriptor,
        ).joinToString("\n") { describe(it) }
        assertEquals(FORMAT, actual)
    }

    /** `Name: required, optional?` with the class name only, so a package move doesn't count. */
    private fun describe(d: SerialDescriptor): String {
        val fields = (0 until d.elementsCount).joinToString(", ") { i ->
            d.getElementName(i) + if (d.isElementOptional(i)) "?" else ""
        }
        return d.serialName.substringAfterLast('.') + ": " + fields
    }

    private companion object {
        val FORMAT = """
            BackupPayload: version?, createdAt?, bookmarks?, progress?, categories?, sourcePacks?, titlePrefs?, trackerLinks?, chapterProgress?, pageBookmarks?, chapterRead?, settings?, titleSources?, readingSessions?, glossaryTerms?, codexEntries?, chapterDigests?, codexFacts?, codexRelations?, savedWords?, crossModeLinks?
            BookmarkEntityDto: sourceId, titleId, titleName, coverUrl?, typeLabel?, createdAt?, categoryIdsJson?, genresJson?, mediaKind?
            ProgressEntityDto: sourceId, titleId, titleName, coverUrl?, typeLabel?, chapterId, chapterName, chapterUrl, pageIndex?, pageCount?, updatedAt?, pageOffset?, mediaKind?
            CategoryEntityDto: id?, name, sortOrder?, skipUpdates?
            SourcePackDto: id, json, installedAt?
            TitlePrefsDto: sourceId, titleId, readerMode?, readerTheme?, gap?, chapterFilter?, chapterSortAsc?, branch?, showDuplicates?, autoDownload?, novelFontSize?, novelTheme?, novelPaged?, novelTranslateTo?, translateStyle?, skipUpdates?, keepAhead?, aiEnabled?, aiIndexingMode?, aiRecapEnabled?, aiRecapChapters?, aiGlossaryAuto?, aiPretranslateNext?
            TrackerLinkDto: sourceId, titleId, tracker, remoteId, remoteUrl?, status?, score?, lastSync?
            ChapterProgressDto: sourceId, titleId, chapterId, pageIndex?, pageOffset?, pageCount?, completed?, pageAspectsJson?, updatedAt?
            PageBookmarkDto: sourceId, titleId, chapterId, chapterName, pageIndex, pageOffset?, pageImageUrl?, note?, createdAt?
            ChapterReadDto: sourceId, titleId, chapterId, readAt?
            SettingDto: key, type, value
            TitleSourceDto: sourceId, titleId, linkSourceId, linkTitleId, linkTitleName, coverUrl?, state?, priority?, addedAt?
            ReadingSessionDto: sourceId, titleId, titleName?, chapterId, startedAt, durationMs?, pagesRead?
            GlossaryTermDto: sourceId, titleId, source, target, updatedAt?, status?, kind?
            CodexEntryDto: sourceId, titleId, name, kind?, note?, aliases?, createdAt?, updatedAt?, origin?, firstChapterId?, summary?, summaryOrigin?, summaryUpToChapterId?, pinned?, displayName?, importanceScore?, mentionCount?
            ChapterDigestDto: sourceId, titleId, chapterId, lang, text, model?, createdAt?, structuredJson?
            CodexFactDto: sourceId, titleId, nameKey, chapterId, lang, text, origin?, createdAt?, prominence?, chapterOrder?
            CodexRelationDto: sourceId, titleId, fromName, toName, label, upToChapterId, origin?, createdAt?
            SavedWordDto: sourceId, titleId, word, lemma?, titleName?, chapterId?, sentence?, translation?, lang?, createdAt?
            CrossModeLinkDto: mangaSourceId, mangaTitleId, mangaTitleName?, mangaCoverUrl?, novelSourceId, novelTitleId, novelTitleName?, novelCoverUrl?, anchorsJson?, createdAt?, updatedAt?
        """.trimIndent()
    }
}
