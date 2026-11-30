package com.lume.app.data.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Saved words keep their case; the same word in another case is one word. */
@RunWith(AndroidJUnit4::class)
class SavedWordDaoTest {
    private lateinit var db: LumeDatabase
    private val dao get() = db.libraryDao()

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LumeDatabase::class.java).allowMainThreadQueries().build()
    }

    @After
    fun close() = db.close()

    private fun word(text: String, titleId: String = "t") = SavedWordEntity(
        sourceId = "s", titleId = titleId, word = text, lemma = text.lowercase(),
        titleName = "T", chapterId = "c", sentence = "", createdAt = 1L,
    )

    private suspend fun words(titleId: String = "t") = dao.observeSavedWordKeys("s", titleId).first()

    @Test
    fun keepsTheCaseItWasSavedIn() = runBlocking {
        dao.upsertSavedWord(word("Shi Feng"))
        assertEquals(listOf("Shi Feng"), words())
    }

    @Test
    fun savingAnotherCaseReplacesTheFirst() = runBlocking {
        dao.upsertSavedWord(word("night"))
        dao.upsertSavedWord(word("Night"))
        assertEquals(listOf("Night"), words())
    }

    @Test
    fun cyrillicCaseIsOneWordToo() = runBlocking {
        dao.upsertSavedWord(word("привет"))
        dao.upsertSavedWord(word("Привет"))
        assertEquals(listOf("Привет"), words())
        dao.deleteSavedWord("s", "t", "ПРИВЕТ")
        assertTrue(words().isEmpty())
    }

    @Test
    fun deleteIgnoresCaseAndLeavesOtherTitles() = runBlocking {
        dao.upsertSavedWord(word("Shi Feng"))
        dao.upsertSavedWord(word("old lowercase"))
        dao.upsertSavedWord(word("Shi Feng", titleId = "other"))
        dao.deleteSavedWord("s", "t", "shi feng")
        dao.deleteSavedWord("s", "t", "Old Lowercase")
        assertTrue(words().isEmpty())
        assertEquals(listOf("Shi Feng"), words("other"))
    }
}
