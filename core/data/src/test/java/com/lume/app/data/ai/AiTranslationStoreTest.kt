package com.lume.app.data.ai

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lume.app.data.db.LumeDatabase
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class AiTranslationStoreTest {
    private lateinit var context: Context
    private lateinit var db: LumeDatabase
    private lateinit var store: AiTranslationStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "ai_translations").deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(context, LumeDatabase::class.java).allowMainThreadQueries().build()
        store = AiTranslationStore(context, db.libraryDao())
    }

    @After
    fun tearDown() {
        db.close()
        File(context.filesDir, "ai_translations").deleteRecursively()
    }

    @Test
    fun concurrentSavesDoNotCorruptOrLeakTempFiles() = runBlocking {
        (1..12).map { i ->
            async {
                store.save(
                    sourceId = "src",
                    titleId = "title",
                    chapterId = "ch1",
                    fromLang = "en",
                    toLang = "ru",
                    model = "m",
                    translatedTitle = "Title $i",
                    blocksJson = """["block-$i"]""",
                )
            }
        }.awaitAll()

        val loaded = store.load("src", "title", "ch1")
        assertNotNull(loaded)
        assertTrue(loaded!!.blocksJson.startsWith("""["block-"""))

        val dir = File(context.filesDir, "ai_translations")
        val leftovers = dir.listFiles()?.filter { it.name.endsWith(".part") }.orEmpty()
        assertEquals(emptyList<File>(), leftovers)
    }

    @Test
    fun observeStatusesDistinguishesPolishFromTranslation() = runBlocking {
        store.save("src", "title", "ch-trans", "en", "ru", "m", null, """["t"]""")
        store.save("src", "title", "ch-polish", "ru", "RU", "m", null, """["p"]""")

        val statuses = store.observeStatuses("src", "title").first()
        assertEquals(2, statuses.size)
        assertFalse(statuses.getValue("ch-trans").isPolish)
        assertTrue(statuses.getValue("ch-polish").isPolish)
    }
}
