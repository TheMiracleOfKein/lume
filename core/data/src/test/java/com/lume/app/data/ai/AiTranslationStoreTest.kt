package com.lume.app.data.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.lume.app.data.db.LumeDatabase
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AiTranslationStoreTest {
    private lateinit var context: Context
    private lateinit var db: LumeDatabase
    private lateinit var store: AiTranslationStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, LumeDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        store = AiTranslationStore(context, db.libraryDao())
    }

    @After
    fun tearDown() {
        db.close()
        context.filesDir.resolve("ai_translations").deleteRecursively()
    }

    @Test
    fun saveLoadAndDeleteRoundTripsGzippedPayload() = runBlocking {
        val payload = """["Первый абзац","Второй абзац"]"""
        store.save("royalroad", "t1", "c1", "en", "ru", "openrouter:gpt", "Глава 1", payload)

        val file = store.fileFor("royalroad", "t1", "c1")
        assertTrue(file.exists())

        val loaded = store.load("royalroad", "t1", "c1")
        assertNotNull(loaded)
        assertEquals("ru", loaded!!.meta.toLang)
        assertEquals("Глава 1", loaded.meta.translatedTitle)
        assertEquals(payload, loaded.blocksJson)

        store.delete("royalroad", "t1", "c1")
        assertFalse(file.exists())
        assertNull(store.load("royalroad", "t1", "c1"))
    }

    @Test
    fun missingFileCleansUpMetadataRow() = runBlocking {
        store.save("royalroad", "t1", "c2", "en", "ru", "openrouter:gpt", null, """["Hi"]""")
        store.fileFor("royalroad", "t1", "c2").delete()

        assertNull(store.load("royalroad", "t1", "c2"))
        assertNull(db.libraryDao().getAiTranslation("royalroad", "t1", "c2"))
    }
}
