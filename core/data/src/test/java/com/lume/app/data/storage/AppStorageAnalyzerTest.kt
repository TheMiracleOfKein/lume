package com.lume.app.data.storage

import com.lume.app.data.downloads.DownloadStore
import com.lume.app.data.update.apkVersionFromFileName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppStorageAnalyzerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun writeBytes(root: File, relPath: String, size: Int): File {
        val f = File(root, relPath)
        f.parentFile?.mkdirs()
        f.writeBytes(ByteArray(size) { 1 })
        return f
    }

    private fun makeRoots(): StorageRoots {
        val dataDir = tmp.newFolder("data")
        val filesDir = File(dataDir, "files").apply { mkdirs() }
        val cacheDir = File(dataDir, "cache").apply { mkdirs() }
        val codeCacheDir = File(dataDir, "code_cache").apply { mkdirs() }
        val extFiles = tmp.newFolder("ext_files")
        val extCache = tmp.newFolder("ext_cache")
        return StorageRoots(
            dataDir = dataDir,
            filesDir = filesDir,
            cacheDir = cacheDir,
            codeCacheDir = codeCacheDir,
            externalFilesDirs = listOf(extFiles),
            externalCacheDirs = listOf(extCache),
        )
    }

    @Test
    fun `classifies user data and cache without double counting or blind spots`() {
        val roots = makeRoots()
        // User data
        writeBytes(roots.filesDir, "downloads/src1/title1/ch1.jpg", 1000)
        writeBytes(roots.filesDir, "${DownloadStore.STAGING_DIR}/partial.bin", 250)
        writeBytes(roots.externalFilesDirs.first(), "downloads/src2/ch2.jpg", 500)
        writeBytes(roots.filesDir, "local/SeriesA/page1.png", 700)
        writeBytes(roots.filesDir, "local-novel/Book1/book.epub", 800)
        writeBytes(roots.dataDir, "databases/lume.db", 4000)
        writeBytes(roots.dataDir, "databases/lume.db-wal", 1200)
        writeBytes(roots.dataDir, "no_backup/androidx.work.workdb", 300)
        writeBytes(roots.dataDir, "app_webview/Default/Cache/data_0", 2500)
        writeBytes(roots.dataDir, "app_webview/Default/Cookies", 400)
        writeBytes(roots.filesDir, "ai_translations/abc.json.gz", 600)
        writeBytes(roots.filesDir, "backups/LUME_backup_1.json", 900)
        writeBytes(roots.filesDir, "backups/LUME_backup_2.json", 300)
        writeBytes(roots.filesDir, "datastore/prefs.preferences_pb", 200)
        writeBytes(roots.dataDir, "shared_prefs/app_updates.xml", 100)
        writeBytes(roots.filesDir, "mystery_folder/huge.bin", 3333)
        writeBytes(roots.dataDir, "app_custom_vendor/blob.dat", 777)

        // Cache
        writeBytes(roots.cacheDir, "image_cache_v3/img1", 1500)
        writeBytes(roots.cacheDir, "enhanced/up1.jpg", 2000)
        writeBytes(roots.cacheDir, "cbz/ch1/0001.jpg", 1100)
        writeBytes(roots.cacheDir, "novel_img/pic.png", 450)
        writeBytes(roots.cacheDir, "translate/ch1.json", 350)
        writeBytes(roots.cacheDir, "shared/update/lume-1.30.0-full.apk", 5000)
        writeBytes(roots.codeCacheDir!!, "jit.bin", 220)
        writeBytes(roots.externalCacheDirs.first(), "ext_temp.tmp", 180)

        val report = scanStorageRoots(roots, dbDiag = null, now = 1234L)

        fun bytesOf(id: StorageBucketId) = report.buckets.first { it.id == id }.bytes

        assertEquals(1750L, bytesOf(StorageBucketId.Downloads))
        assertTrue(report.hasDownloadStaging)
        assertEquals(1500L, bytesOf(StorageBucketId.LocalLibrary))
        assertEquals(5500L, bytesOf(StorageBucketId.Database))
        assertEquals(2900L, bytesOf(StorageBucketId.WebViewData))
        assertEquals(600L, bytesOf(StorageBucketId.AiTranslations))
        assertEquals(1200L, bytesOf(StorageBucketId.Backups))
        assertEquals(2, report.backupFileCount)
        assertEquals(300L, bytesOf(StorageBucketId.SettingsAndLogs))
        assertEquals(4110L, bytesOf(StorageBucketId.OtherUserData))

        assertEquals(1500L, bytesOf(StorageBucketId.ImageCache))
        assertEquals(2000L, bytesOf(StorageBucketId.EnhancedPages))
        assertEquals(1100L, bytesOf(StorageBucketId.ArchiveCache))
        assertEquals(450L, bytesOf(StorageBucketId.LocalThumbsAndMedia))
        assertEquals(350L, bytesOf(StorageBucketId.TranslationCache))
        assertEquals(5000L, bytesOf(StorageBucketId.TempAndUpdates))
        assertEquals(400L, bytesOf(StorageBucketId.WebViewAndSystemCache))

        val expectedUserData = 1750L + 1500L + 5500L + 2900L + 600L + 1200L + 300L + 4110L
        val expectedCache = 1500L + 2000L + 1100L + 450L + 350L + 5000L + 400L
        assertEquals(expectedUserData, report.userDataBytes)
        assertEquals(expectedCache, report.cacheBytes)
        assertEquals(expectedUserData + expectedCache, report.totalBytes)

        // WebView details drill into Default/* so users can see Cache vs Cookies.
        val wvDetails = report.buckets.first { it.id == StorageBucketId.WebViewData }.details
        assertEquals("Default/Cache", wvDetails.first().label)
        assertEquals(2500L, wvDetails.first().bytes)
        assertTrue(wvDetails.any { it.label == "Default/Cookies" && it.bytes == 400L })

        // Unclassified folders appear explicitly in OtherUserData details.
        val otherDetails = report.buckets.first { it.id == StorageBucketId.OtherUserData }.details
        assertTrue(otherDetails.any { it.label == "mystery_folder" && it.bytes == 3333L })
        assertTrue(otherDetails.any { it.label == "blob.dat" && it.bytes == 777L })
    }

    @Test
    fun `clearWebViewCacheDirs removes caches while preserving cookies and local storage`() {
        val dataDir = tmp.newFolder("wv_data")
        val cache = writeBytes(dataDir, "app_webview/Default/Cache/entry", 1000)
        val swCache = writeBytes(dataDir, "app_webview/Default/Service Worker/CacheStorage/v1", 2000)
        val gpu = writeBytes(dataDir, "app_webview/Default/GPUCache/shader", 500)
        val cookies = writeBytes(dataDir, "app_webview/Default/Cookies", 300)
        val localStorage = writeBytes(dataDir, "app_webview/Default/Local Storage/leveldb/0001.ldb", 400)

        clearWebViewCacheDirs(dataDir)

        assertFalse(cache.exists())
        assertFalse(swCache.exists())
        assertFalse(gpu.exists())
        assertTrue(cookies.exists())
        assertTrue(localStorage.exists())
    }

    @Test
    fun `apkVersionFromFileName parses flavored and plain release apks`() {
        assertEquals("1.30.1", apkVersionFromFileName("lume-1.30.1-full.apk"))
        assertEquals("1.30.1", apkVersionFromFileName("lume-v1.30.1-ranobe.apk"))
        assertEquals("0.9.5", apkVersionFromFileName("lume-0.9.5.apk"))
        assertNull(apkVersionFromFileName("lume-1.30.1-full.apk.part"))
        assertNull(apkVersionFromFileName("other.apk"))
    }
}
