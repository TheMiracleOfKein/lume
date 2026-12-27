package com.lume.app.data.sync

import com.lume.app.data.backup.TitlePrefsDto
import com.lume.app.data.db.TitlePrefsEntity
import org.junit.Assert.assertEquals
import org.junit.Test

/** Guards against adding a column to [TitlePrefsEntity] without updating [TitlePrefsDto] and sync/backup mappers. */
class TitlePrefsSyncParityTest {
    @Test
    fun titlePrefsDtoCoversEveryEntityField() {
        val entityFields = TitlePrefsEntity::class.java.declaredFields
            .filterNot { it.isSynthetic || it.name == "Companion" }
            .map { it.name }
            .toSet()
        val dtoFields = TitlePrefsDto::class.java.declaredFields
            .filterNot { it.isSynthetic || it.name == "Companion" || it.name.startsWith("\$childSerializers") }
            .map { it.name }
            .toSet()
        val missing = entityFields - dtoFields
        assertEquals("TitlePrefsDto is missing fields from TitlePrefsEntity: $missing", emptySet<String>(), missing)
    }

    @Test
    fun syncPayloadDefaultsNewAiFieldsForOlderPeers() {
        val legacyJson = """{"sourceId":"s","titleId":"t","readerMode":1,"keepAhead":3}"""
        val decoded = SyncFile.json.decodeFromString(TitlePrefsDto.serializer(), legacyJson)
        assertEquals(1, decoded.readerMode)
        assertEquals(3, decoded.keepAhead)
        assertEquals(false, decoded.aiEnabled)
        assertEquals(null, decoded.aiIndexingMode)
        assertEquals(true, decoded.aiRecapEnabled)
        assertEquals(null, decoded.aiRecapChapters)
        assertEquals(true, decoded.aiGlossaryAuto)
        assertEquals(false, decoded.aiPretranslateNext)
    }
}
