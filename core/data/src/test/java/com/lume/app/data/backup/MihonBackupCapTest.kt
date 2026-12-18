package com.lume.app.data.backup

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

class MihonBackupCapTest {
    @Test(expected = IOException::class)
    fun rejectsGzipBombAboveMaxBackupBytes() {
        val oversized = ByteArrayOutputStream().use { raw ->
            GZIPOutputStream(raw).use { gz ->
                val chunk = ByteArray(1024 * 1024)
                repeat(65) { gz.write(chunk) }
            }
            raw.toByteArray()
        }
        assertTrue(MihonBackupFormat.isGzip(oversized))
        MihonBackupFormat.parse(oversized)
    }
}
