package com.lume.app.data.story

import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.CodexEntryWithAliases
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiRecapTest {
    @Test
    fun shortChapterIsSentWhole() {
        assertEquals("One.\nTwo.", digestInput(listOf(" One. ", "", "Two.")))
    }

    @Test
    fun longChapterKeepsStartAndEnd() {
        val paragraphs = (1..100).map { "Paragraph $it with some words in it." }
        val input = digestInput(paragraphs, maxChars = 600)
        assertTrue(input.startsWith("Paragraph 1 "))
        assertTrue(input.endsWith("Paragraph 100 with some words in it."))
        assertTrue(input.contains("\n…\n"))
        assertTrue(input.length <= 600 + 3)
    }

    @Test
    fun promptsNameTheLanguage() {
        assertTrue(digestSystemPrompt("ru").contains("Russian"))
        assertTrue(recapSystemPrompt("en").contains("English"))
        assertTrue(recapSystemPrompt("en").contains("never guess"))
    }

    @Test
    fun digestBatchesStayUnderTheLimit() {
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), digestBatches(listOf(15_000, 20_000, 30_000, 10_000, 9_000), 40_000))
        // A chapter longer than the limit goes alone.
        assertEquals(listOf(listOf(0), listOf(1)), digestBatches(listOf(50_000, 100), 40_000))
        assertEquals(emptyList<List<Int>>(), digestBatches(emptyList(), 40_000))
    }

    @Test
    fun structuredNotesAreReadByChapter() {
        val answer = "```json\n{\"chapters\":[" +
            "{\"id\":\"1\",\"key_points\":[\"Entered the sect.\"],\"character_actions\":[{\"name\":\"Lin Feng\",\"action\":\"Passed trial\"}],\"open_threads\":[\"Who betrayed him?\"]," +
            "\"entities\":[{\"name\":\"Lin Feng\",\"display_name\":\"Лин Фэн\",\"aliases\":[\"Lin-san\"],\"kind\":\"character\",\"prominence\":3,\"fact\":\"Входит в секту.\"}]," +
            "\"relations\":[{\"a\":\"Lin Feng\",\"b\":\"Iron Sect\",\"label\":\"секта\"},{\"a\":\"x\"}]}," +
            "{\"id\":2,\"digest\":\"Вторая.\"},{\"id\":\"3\"}]}\n```"
        val notes = parseChapterNotes(answer)
        val n1 = notes.getValue("1")
        assertNotNull(n1.structured)
        assertEquals(listOf("Entered the sect."), n1.structured!!.keyPoints)
        assertEquals(listOf(CharacterAction("Lin Feng", "Passed trial")), n1.structured!!.characterActions)
        assertEquals(listOf(NoteName("Lin Feng", listOf("Lin-san"), "Лин Фэн", "character", "Входит в секту.", prominence = 3)), n1.names)
        assertEquals(listOf(NoteRelation("Lin Feng", "Iron Sect", "секта")), n1.relations)
        // Legacy "digest" field still reads; an empty chapter stays empty.
        assertEquals("Вторая.", notes.getValue("2").summary)
        assertTrue(notes.getValue("3").isEmpty)
        val p = Json.parseToJsonElement(digestUserPrompt(listOf("1" to "Text one", "2" to "Text two"))).jsonObject
        assertEquals(listOf("1", "2"), p["chapters"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content })
    }

    @Test
    fun recapPromptUsesIndexedChaptersAndMainEntities() {
        val chapters = listOf(
            "Ch 1" to IndexedChapterInput("c1", "Summary 1", StructuredChapterIndex(keyPoints = listOf("Point A"), characterActions = listOf(CharacterAction("Hero", "Left town")))),
            "Ch 2" to IndexedChapterInput("c2", "Legacy summary 2", null),
        )
        val main = listOf(
            ScoredEntity(
                CodexEntryWithAliases(CodexEntryEntity(id = 1, sourceId = "s", titleId = "t", name = "Hero", kind = "character", displayName = "Герой"), emptyList()),
                score = 20.0,
                mentionCount = 5,
                tier = ImportanceTier.Major,
                lastSeenOrder = 1,
            ),
        )
        val p = Json.parseToJsonElement(recapUserPrompt(chapters, main, "Ch 3")).jsonObject
        assertEquals("Герой", p["main_entities"]!!.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        val recent = p["recent_chapters"]!!.jsonArray
        assertEquals(listOf("Ch 1", "Ch 2"), recent.map { it.jsonObject["chapter"]!!.jsonPrimitive.content })
        assertEquals("Ch 3", p["next_chapter"]!!.jsonPrimitive.content)
    }

    @Test
    fun parsesStructuredAndFallbackRecapResults() {
        val jsonReply = """{"key_points":["Battle won."],"character_actions":[{"name":"Kirito","action":"Defeated boss"}],"current_situation":"Heading to floor 2."}"""
        val structured = parseRecapResult(jsonReply, 5)!!
        assertEquals(listOf("Battle won."), structured.keyPoints)
        assertEquals(listOf(CharacterAction("Kirito", "Defeated boss")), structured.characterActions)
        assertEquals("Heading to floor 2.", structured.currentSituation)
        assertEquals(5, structured.chaptersCovered)

        val plain = parseRecapResult("Plain recap text.", 3)!!
        assertEquals("Plain recap text.", plain.rawText)
        assertEquals(3, plain.chaptersCovered)
    }

    @Test
    fun serializesStructuredIndexAndRecapResult() {
        val index = StructuredChapterIndex(
            keyPoints = listOf("Entered the dungeon."),
            characterActions = listOf(CharacterAction("Kim Dokja", "Read the scenario")),
            openThreads = listOf("Who is the sponsor?"),
        )
        assertEquals(index, StructuredChapterIndex.decode(index.encode()))

        val recap = RecapResult(
            keyPoints = listOf("Battle won."),
            characterActions = listOf(CharacterAction("Kirito", "Defeated boss")),
            currentSituation = "Heading to floor 2.",
            chaptersCovered = 5,
        )
        assertEquals(recap, RecapResult.decode(recap.encode()))
    }
}
