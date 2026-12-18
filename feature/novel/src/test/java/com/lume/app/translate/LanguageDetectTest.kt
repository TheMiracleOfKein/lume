package com.lume.app.translate

import com.lume.app.data.novel.NovelBlock
import com.lume.app.data.novel.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LanguageDetectTest {
    private fun p(text: String) = NovelBlock.Paragraph(listOf(Span(text)))

    @Test
    fun detectsRussianAndEnglish() {
        assertEquals("ru", detectChapterLanguage(listOf(p("Он вошёл в таверну и заказал кружку эля."))))
        assertEquals("en", detectChapterLanguage(listOf(p("He walked into the tavern and ordered an ale."))))
    }

    @Test
    fun detectsRussianWithEnglishSkillNames() {
        assertEquals(
            "ru",
            detectChapterLanguage(
                listOf(
                    NovelBlock.Heading(1, listOf(Span("Глава 12"))),
                    p("Кирито активировал навык Sword Skill и шагнул вперёд."),
                ),
            ),
        )
    }

    @Test
    fun detectsJapaneseKoreanAndChinese() {
        assertEquals("ja", detectChapterLanguage(listOf(p("彼は酒場に入り、エールを注文した。"))))
        assertEquals("ko", detectChapterLanguage(listOf(p("그는 선술집에 들어가 에일을 주문했다."))))
        assertEquals("zh", detectChapterLanguage(listOf(p("林风走进了大厅，环顾四周。"))))
    }

    @Test
    fun returnsNullWhenChapterHasNoLetters() {
        assertNull(detectChapterLanguage(listOf(NovelBlock.Divider, p("12345 ... — !"))))
        assertNull(detectChapterLanguage(emptyList()))
    }
}
