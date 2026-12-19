package com.lume.app.data.storage

import android.content.Context
import coil3.ImageLoader
import com.lume.app.data.ai.AiTranslationStore
import com.lume.app.data.db.LibraryDao
import com.lume.app.data.db.LumeDatabase
import com.lume.app.data.downloads.DownloadStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/** Whether Android's App Info counts the bucket under User Data or Cache. */
enum class StorageScope {
    UserData,
    Cache,
}

enum class StorageBucketId {
    // User Data
    Downloads,
    LocalLibrary,
    Database,
    WebViewData,
    AiTranslations,
    Backups,
    SettingsAndLogs,
    OtherUserData,

    // Cache
    ImageCache,
    EnhancedPages,
    ArchiveCache,
    LocalThumbsAndMedia,
    TranslationCache,
    TempAndUpdates,
    WebViewAndSystemCache,
}

/** One subfolder, file, or database table shown when a storage bucket is expanded. */
data class StorageDetailItem(
    val label: String,
    val bytes: Long,
    val count: Int? = null,
    val pathHint: String? = null,
)

data class StorageBucket(
    val id: StorageBucketId,
    val scope: StorageScope,
    val bytes: Long,
    val fileCount: Int,
    val details: List<StorageDetailItem>,
    val clearable: Boolean,
)

/** SQLite file sizes, reclaimable free pages, and largest table estimates inside `lume.db`. */
data class DatabaseDiagnostics(
    val dbFileBytes: Long,
    val walBytes: Long,
    val freeBytes: Long,
    val offlineCacheRows: Int,
    val offlineCacheStaleRows: Int,
    val offlineCacheBytes: Long,
    val textIndexBlocks: Int,
    val textIndexBytes: Long,
    val tableDetails: List<StorageDetailItem>,
)

data class StorageReport(
    val userDataBytes: Long,
    val cacheBytes: Long,
    val buckets: List<StorageBucket>,
    val dbDiagnostics: DatabaseDiagnostics?,
    val hasDownloadStaging: Boolean,
    val backupFileCount: Int,
    val scannedAt: Long,
) {
    val totalBytes: Long get() = userDataBytes + cacheBytes
}

/** Filesystem roots belonging to the app; separated for unit testing without Android Context. */
internal data class StorageRoots(
    val dataDir: File,
    val filesDir: File,
    val cacheDir: File,
    val codeCacheDir: File?,
    val externalFilesDirs: List<File>,
    val externalCacheDirs: List<File>,
)

/**
 * Inspects every file and directory inside Lume's internal and external app storage, breaks down
 * SQLite database tables, and provides targeted cleanup and compaction actions.
 */
class AppStorageAnalyzer(
    private val context: Context,
    private val database: LumeDatabase,
    private val dao: LibraryDao,
    private val aiTranslations: AiTranslationStore,
    private val imageLoader: () -> ImageLoader,
) {
    private fun roots(): StorageRoots = StorageRoots(
        dataDir = context.dataDir,
        filesDir = context.filesDir,
        cacheDir = context.cacheDir,
        codeCacheDir = runCatching { context.codeCacheDir }.getOrNull(),
        externalFilesDirs = context.getExternalFilesDirs(null).filterNotNull(),
        externalCacheDirs = context.externalCacheDirs.filterNotNull(),
    )

    suspend fun analyze(): StorageReport = withContext(Dispatchers.IO) {
        val r = roots()
        val dbDiag = runCatching { inspectDatabase(r) }.getOrNull()
        scanStorageRoots(r, dbDiag)
    }

    /** Clears all rebuildable caches (Coil, cacheDir, external cache, and safe WebView caches). */
    suspend fun clearAllCache(): Long = withContext(Dispatchers.IO) {
        val r = roots()
        val before = measureClearableCacheBytes(r)
        runCatching { imageLoader().memoryCache?.clear() }
        runCatching { imageLoader().diskCache?.clear() }
        deleteChildren(r.cacheDir)
        r.externalCacheDirs.forEach { deleteChildren(it) }
        clearWebViewCacheDirs(r.dataDir)
        val after = measureClearableCacheBytes(r)
        (before - after).coerceAtLeast(0L)
    }

    /** Clears one clearable storage bucket and returns the bytes freed. */
    suspend fun clearBucket(id: StorageBucketId): Long = withContext(Dispatchers.IO) {
        val r = roots()
        val before = scanStorageRoots(r, null).totalBytes
        when (id) {
            StorageBucketId.ImageCache -> {
                runCatching { imageLoader().memoryCache?.clear() }
                runCatching { imageLoader().diskCache?.clear() }
                File(r.cacheDir, "image_cache_v3").deleteRecursively()
                File(r.cacheDir, "image_cache").deleteRecursively()
            }
            StorageBucketId.EnhancedPages -> {
                File(r.cacheDir, "enhanced").deleteRecursively()
            }
            StorageBucketId.ArchiveCache -> {
                for (name in ARCHIVE_CACHE_DIRS) {
                    File(r.cacheDir, name).deleteRecursively()
                }
            }
            StorageBucketId.LocalThumbsAndMedia -> {
                File(r.cacheDir, "local_covers").deleteRecursively()
                File(r.cacheDir, "novel_img").deleteRecursively()
            }
            StorageBucketId.TranslationCache -> {
                File(r.cacheDir, "translate").deleteRecursively()
                File(r.cacheDir, "ai-recap").deleteRecursively()
            }
            StorageBucketId.TempAndUpdates -> {
                File(r.cacheDir, "shared").deleteRecursively()
                File(r.cacheDir, "nearby").deleteRecursively()
            }
            StorageBucketId.WebViewAndSystemCache -> {
                r.cacheDir.listFiles()?.forEach { child ->
                    if (child.name !in KNOWN_CACHE_SUBDIRS) child.deleteRecursively()
                }
                File(r.cacheDir, "WebView").deleteRecursively()
                r.externalCacheDirs.forEach { deleteChildren(it) }
            }
            StorageBucketId.WebViewData -> {
                // Only clear rebuildable Chromium caches; keep Cookies and Local Storage intact.
                clearWebViewCacheDirs(r.dataDir)
            }
            StorageBucketId.AiTranslations -> {
                aiTranslations.deleteAll()
            }
            StorageBucketId.Backups -> {
                File(r.filesDir, "backups").listFiles()?.forEach { it.deleteRecursively() }
            }
            StorageBucketId.Downloads,
            StorageBucketId.LocalLibrary,
            StorageBucketId.Database,
            StorageBucketId.SettingsAndLogs,
            StorageBucketId.OtherUserData,
            -> Unit
        }
        val after = scanStorageRoots(r, null).totalBytes
        (before - after).coerceAtLeast(0L)
    }

    /** Deletes leftover staging files from aborted downloads. */
    suspend fun clearDownloadStaging(): Long = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, DownloadStore.STAGING_DIR)
        val before = dirSizeAndCount(dir).first
        dir.deleteRecursively()
        (before - dirSizeAndCount(dir).first).coerceAtLeast(0L)
    }

    /** Deletes all local backup files except the most recent one. */
    suspend fun keepOnlyLatestBackup(): Long = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "backups")
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        var freed = 0L
        files.drop(1).forEach { f ->
            val len = f.length()
            if (f.delete()) freed += len
        }
        freed
    }

    /** Removes offline title cache entries for titles not in library, downloads, or reading history. */
    suspend fun pruneStaleOfflineTitleCache(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val before = databaseFilesBytes(roots())
        val removed = dao.pruneStaleOfflineTitleCache()
        compactDatabaseInternal()
        val after = databaseFilesBytes(roots())
        removed to (before - after).coerceAtLeast(0L)
    }

    /** Clears all offline title cache rows (automatically rebuilt on open) and compacts the DB. */
    suspend fun clearAllOfflineTitleCache(): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val before = databaseFilesBytes(roots())
        val removed = dao.deleteAllOfflineTitleCache()
        compactDatabaseInternal()
        val after = databaseFilesBytes(roots())
        removed to (before - after).coerceAtLeast(0L)
    }

    /** Clears the novel full-text index & AI digests and compacts the database file. */
    suspend fun clearNovelTextIndex(): Long = withContext(Dispatchers.IO) {
        val before = databaseFilesBytes(roots())
        dao.deleteAllText()
        dao.deleteAllDigests()
        compactDatabaseInternal()
        val after = databaseFilesBytes(roots())
        (before - after).coerceAtLeast(0L)
    }

    /** Runs WAL checkpoint + VACUUM to reclaim unused space in `lume.db`. Returns bytes freed. */
    suspend fun compactDatabase(): Long = withContext(Dispatchers.IO) {
        val before = databaseFilesBytes(roots())
        compactDatabaseInternal()
        val after = databaseFilesBytes(roots())
        (before - after).coerceAtLeast(0L)
    }

    private fun compactDatabaseInternal() {
        runCatching {
            val db = database.openHelper.writableDatabase
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { while (it.moveToNext()) Unit }
            db.execSQL("VACUUM")
            db.query("PRAGMA wal_checkpoint(TRUNCATE)").use { while (it.moveToNext()) Unit }
        }
    }

    private fun inspectDatabase(r: StorageRoots): DatabaseDiagnostics {
        val dbDir = File(r.dataDir, "databases")
        val dbFile = File(dbDir, "lume.db").takeIf { it.isFile }?.length() ?: 0L
        val walFile = File(dbDir, "lume.db-wal").takeIf { it.isFile }?.length() ?: 0L
        val sql = database.openHelper.readableDatabase

        fun singleLong(query: String): Long = runCatching {
            sql.query(query).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 0L }
        }.getOrDefault(0L)

        val pageSize = singleLong("PRAGMA page_size")
        val freelistCount = singleLong("PRAGMA freelist_count")
        val freeBytes = pageSize * freelistCount

        val offlineRows = singleLong("SELECT COUNT(*) FROM offline_title_cache").toInt()
        val offlineStaleRows = singleLong(
            """
            SELECT COUNT(*) FROM offline_title_cache o
            WHERE NOT EXISTS (SELECT 1 FROM bookmarks b WHERE b.sourceId = o.sourceId AND b.titleId = o.titleId)
            AND NOT EXISTS (SELECT 1 FROM downloads d WHERE d.sourceId = o.sourceId AND d.titleId = o.titleId)
            AND NOT EXISTS (SELECT 1 FROM reading_progress p WHERE p.sourceId = o.sourceId AND p.titleId = o.titleId)
            """,
        ).toInt()
        val offlineBytes = singleLong(
            "SELECT COALESCE(SUM(LENGTH(CAST(titleJson AS BLOB)) + LENGTH(CAST(chaptersJson AS BLOB))), 0) FROM offline_title_cache",
        )

        val textBlocks = singleLong("SELECT COUNT(*) FROM chapter_text").toInt()
        val textContentBytes = singleLong("SELECT COALESCE(SUM(LENGTH(CAST(text AS BLOB))), 0) FROM chapter_text")
        // FTS4 shadow tables store tokenized inverted index; approximate total text index footprint.
        val ftsBytes = singleLong("SELECT COALESCE(SUM(LENGTH(block)), 0) FROM chapter_text_fts_segments") +
            singleLong("SELECT COALESCE(SUM(LENGTH(root)), 0) FROM chapter_text_fts_segdir")
        val textIndexBytes = textContentBytes + ftsBytes

        val libraryChaptersRows = singleLong("SELECT COUNT(*) FROM library_chapters").toInt()
        val libraryChaptersBytes = singleLong(
            "SELECT COALESCE(SUM(LENGTH(CAST(name AS BLOB)) + LENGTH(CAST(chapterId AS BLOB)) + LENGTH(CAST(dedupeKey AS BLOB))), 0) FROM library_chapters",
        )

        val progressRows = singleLong("SELECT COUNT(*) FROM chapter_progress").toInt()
        val progressBytes = singleLong(
            "SELECT COALESCE(SUM(LENGTH(CAST(pageAspectsJson AS BLOB)) + 48), 0) FROM chapter_progress",
        )

        val digestsRows = singleLong("SELECT COUNT(*) FROM chapter_digests").toInt()
        val digestsBytes = singleLong(
            "SELECT COALESCE(SUM(LENGTH(CAST(text AS BLOB)) + LENGTH(CAST(structuredJson AS BLOB))), 0) FROM chapter_digests",
        )

        val codexRows = singleLong("SELECT COUNT(*) FROM codex_entries").toInt() +
            singleLong("SELECT COUNT(*) FROM codex_facts").toInt() +
            singleLong("SELECT COUNT(*) FROM codex_relations").toInt()
        val codexBytes = singleLong("SELECT COALESCE(SUM(LENGTH(CAST(name AS BLOB)) + COALESCE(LENGTH(CAST(note AS BLOB)), 0) + COALESCE(LENGTH(CAST(summary AS BLOB)), 0)), 0) FROM codex_entries") +
            singleLong("SELECT COALESCE(SUM(LENGTH(CAST(text AS BLOB))), 0) FROM codex_facts") +
            singleLong("SELECT COALESCE(SUM(LENGTH(CAST(label AS BLOB)) + LENGTH(CAST(fromName AS BLOB)) + LENGTH(CAST(toName AS BLOB))), 0) FROM codex_relations")

        val details = buildList {
            if (dbFile > 0) add(StorageDetailItem("lume.db", dbFile, pathHint = "databases/lume.db"))
            if (walFile > 0) add(StorageDetailItem("lume.db-wal", walFile, pathHint = "databases/lume.db-wal"))
            if (freeBytes > 0) add(StorageDetailItem(DETAIL_KEY_DB_FREE, freeBytes))
            if (offlineRows > 0) add(StorageDetailItem(DETAIL_KEY_OFFLINE_CACHE, offlineBytes, count = offlineRows))
            if (textBlocks > 0) add(StorageDetailItem(DETAIL_KEY_TEXT_INDEX, textIndexBytes, count = textBlocks))
            if (libraryChaptersRows > 0 && libraryChaptersBytes > 0) {
                add(StorageDetailItem(DETAIL_KEY_LIBRARY_CHAPTERS, libraryChaptersBytes, count = libraryChaptersRows))
            }
            if (progressRows > 0 && progressBytes > 0) {
                add(StorageDetailItem(DETAIL_KEY_CHAPTER_PROGRESS, progressBytes, count = progressRows))
            }
            if (digestsRows > 0 && digestsBytes > 0) {
                add(StorageDetailItem(DETAIL_KEY_DIGESTS, digestsBytes, count = digestsRows))
            }
            if (codexRows > 0 && codexBytes > 0) {
                add(StorageDetailItem(DETAIL_KEY_CODEX, codexBytes, count = codexRows))
            }
        }

        return DatabaseDiagnostics(
            dbFileBytes = dbFile,
            walBytes = walFile,
            freeBytes = freeBytes,
            offlineCacheRows = offlineRows,
            offlineCacheStaleRows = offlineStaleRows,
            offlineCacheBytes = offlineBytes,
            textIndexBlocks = textBlocks,
            textIndexBytes = textIndexBytes,
            tableDetails = details,
        )
    }

    private fun measureClearableCacheBytes(r: StorageRoots): Long {
        var total = dirSizeAndCount(r.cacheDir).first
        r.externalCacheDirs.forEach { total += dirSizeAndCount(it).first }
        for (rel in WEBVIEW_CACHE_REL_PATHS) {
            total += dirSizeAndCount(File(r.dataDir, rel)).first
        }
        return total
    }

    private fun databaseFilesBytes(r: StorageRoots): Long =
        dirSizeAndCount(File(r.dataDir, "databases")).first

    companion object {
        // Special keys recognized by the UI layer for localized database table labels.
        const val DETAIL_KEY_DB_FREE = "@db_free"
        const val DETAIL_KEY_OFFLINE_CACHE = "@db_offline_cache"
        const val DETAIL_KEY_TEXT_INDEX = "@db_text_index"
        const val DETAIL_KEY_LIBRARY_CHAPTERS = "@db_library_chapters"
        const val DETAIL_KEY_CHAPTER_PROGRESS = "@db_chapter_progress"
        const val DETAIL_KEY_DIGESTS = "@db_digests"
        const val DETAIL_KEY_CODEX = "@db_codex"
    }
}

private val ARCHIVE_CACHE_DIRS = setOf("cbz", "cbz_src", "local_zip", "opds_dl", "opds_zip")
private val KNOWN_CACHE_SUBDIRS = setOf(
    "image_cache_v3",
    "image_cache",
    "enhanced",
    "cbz",
    "cbz_src",
    "local_zip",
    "opds_dl",
    "opds_zip",
    "local_covers",
    "novel_img",
    "translate",
    "ai-recap",
    "shared",
    "nearby",
    "WebView",
)

private val SETTINGS_AND_LOG_FILES = setOf(
    "datastore",
    "novel_fonts",
    "error_log.json",
    "crash_log.json",
    "hosts.json",
    "text_cleanup_rules.json",
)

/** Safe-to-delete Chromium cache subdirectories inside `dataDir` (cookies & logins stay untouched). */
internal val WEBVIEW_CACHE_REL_PATHS = listOf(
    "app_webview/Default/Cache",
    "app_webview/Default/Code Cache",
    "app_webview/Default/GPUCache",
    "app_webview/Default/DawnCache",
    "app_webview/Default/DawnGraphiteCache",
    "app_webview/Default/DawnWebGPUCache",
    "app_webview/Default/GraphiteDawnCache",
    "app_webview/Default/ShaderCache",
    "app_webview/Default/Service Worker/CacheStorage",
    "app_webview/Default/Service Worker/ScriptCache",
    "app_webview/Cache",
    "app_webview/GPUCache",
    "app_webview/ShaderCache",
    "app_textures",
)

internal fun clearWebViewCacheDirs(dataDir: File) {
    for (rel in WEBVIEW_CACHE_REL_PATHS) {
        val target = File(dataDir, rel)
        if (target.exists() && !isSymlink(target)) {
            target.deleteRecursively()
        }
    }
}

internal fun scanStorageRoots(
    roots: StorageRoots,
    dbDiag: DatabaseDiagnostics?,
    now: Long = System.currentTimeMillis(),
): StorageReport {
    val visited = HashSet<String>()
    fun claim(file: File): Boolean {
        if (!file.exists() || isSymlink(file)) return false
        val key = runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)
        return visited.add(key)
    }

    class Acc(val id: StorageBucketId, val scope: StorageScope, val clearable: Boolean) {
        var bytes = 0L
        var files = 0
        val details = mutableListOf<StorageDetailItem>()

        fun addFileOrDir(target: File, label: String, pathHint: String? = null, drillIntoChildren: Boolean = false) {
            if (!claim(target)) return
            val (sz, cnt) = dirSizeAndCount(target)
            if (sz == 0L && cnt == 0) return
            bytes += sz
            files += cnt
            if (drillIntoChildren && target.isDirectory) {
                val children = target.listFiles().orEmpty()
                if (children.isEmpty()) {
                    details += StorageDetailItem(label, sz, cnt, pathHint)
                } else {
                    children.forEach { child ->
                        if (isSymlink(child)) return@forEach
                        val (cSz, cCnt) = dirSizeAndCount(child)
                        if (cSz > 0L) {
                            val childPath = if (pathHint != null) "$pathHint/${child.name}" else child.name
                            details += StorageDetailItem(child.name, cSz, cCnt.takeIf { child.isDirectory }, childPath)
                        }
                    }
                }
            } else {
                details += StorageDetailItem(label, sz, cnt.takeIf { target.isDirectory }, pathHint)
            }
        }
    }

    val acc = mapOf(
        StorageBucketId.Downloads to Acc(StorageBucketId.Downloads, StorageScope.UserData, clearable = false),
        StorageBucketId.LocalLibrary to Acc(StorageBucketId.LocalLibrary, StorageScope.UserData, clearable = false),
        StorageBucketId.Database to Acc(StorageBucketId.Database, StorageScope.UserData, clearable = false),
        StorageBucketId.WebViewData to Acc(StorageBucketId.WebViewData, StorageScope.UserData, clearable = true),
        StorageBucketId.AiTranslations to Acc(StorageBucketId.AiTranslations, StorageScope.UserData, clearable = true),
        StorageBucketId.Backups to Acc(StorageBucketId.Backups, StorageScope.UserData, clearable = true),
        StorageBucketId.SettingsAndLogs to Acc(StorageBucketId.SettingsAndLogs, StorageScope.UserData, clearable = false),
        StorageBucketId.OtherUserData to Acc(StorageBucketId.OtherUserData, StorageScope.UserData, clearable = false),
        StorageBucketId.ImageCache to Acc(StorageBucketId.ImageCache, StorageScope.Cache, clearable = true),
        StorageBucketId.EnhancedPages to Acc(StorageBucketId.EnhancedPages, StorageScope.Cache, clearable = true),
        StorageBucketId.ArchiveCache to Acc(StorageBucketId.ArchiveCache, StorageScope.Cache, clearable = true),
        StorageBucketId.LocalThumbsAndMedia to Acc(StorageBucketId.LocalThumbsAndMedia, StorageScope.Cache, clearable = true),
        StorageBucketId.TranslationCache to Acc(StorageBucketId.TranslationCache, StorageScope.Cache, clearable = true),
        StorageBucketId.TempAndUpdates to Acc(StorageBucketId.TempAndUpdates, StorageScope.Cache, clearable = true),
        StorageBucketId.WebViewAndSystemCache to Acc(StorageBucketId.WebViewAndSystemCache, StorageScope.Cache, clearable = true),
    )

    // 1. Scan filesDir children
    var hasStaging = false
    var backupFileCount = 0
    if (roots.filesDir.isDirectory) {
        // Mark filesDir itself claimed so dataDir walk won't double-count it.
        claim(roots.filesDir)
        roots.filesDir.listFiles().orEmpty().forEach { child ->
            if (isSymlink(child)) return@forEach
            when (child.name) {
                "downloads" -> acc.getValue(StorageBucketId.Downloads).addFileOrDir(child, "downloads", "files/downloads", drillIntoChildren = true)
                DownloadStore.STAGING_DIR -> {
                    val (sz, cnt) = dirSizeAndCount(child)
                    if (sz > 0L || cnt > 0) hasStaging = true
                    acc.getValue(StorageBucketId.Downloads).addFileOrDir(child, DownloadStore.STAGING_DIR, "files/${DownloadStore.STAGING_DIR}")
                }
                "local" -> acc.getValue(StorageBucketId.LocalLibrary).addFileOrDir(child, "local", "files/local", drillIntoChildren = true)
                "local-novel" -> acc.getValue(StorageBucketId.LocalLibrary).addFileOrDir(child, "local-novel", "files/local-novel", drillIntoChildren = true)
                "ai_translations" -> acc.getValue(StorageBucketId.AiTranslations).addFileOrDir(child, "ai_translations", "files/ai_translations")
                "backups" -> {
                    backupFileCount = child.listFiles()?.count { it.isFile } ?: 0
                    acc.getValue(StorageBucketId.Backups).addFileOrDir(child, "backups", "files/backups", drillIntoChildren = true)
                }
                in SETTINGS_AND_LOG_FILES -> acc.getValue(StorageBucketId.SettingsAndLogs).addFileOrDir(child, child.name, "files/${child.name}")
                else -> acc.getValue(StorageBucketId.OtherUserData).addFileOrDir(child, child.name, "files/${child.name}")
            }
        }
    }

    // 2. Scan cacheDir children
    if (roots.cacheDir.isDirectory) {
        claim(roots.cacheDir)
        roots.cacheDir.listFiles().orEmpty().forEach { child ->
            if (isSymlink(child)) return@forEach
            when (child.name) {
                "image_cache_v3", "image_cache" -> acc.getValue(StorageBucketId.ImageCache).addFileOrDir(child, child.name, "cache/${child.name}")
                "enhanced" -> acc.getValue(StorageBucketId.EnhancedPages).addFileOrDir(child, child.name, "cache/${child.name}")
                in ARCHIVE_CACHE_DIRS -> acc.getValue(StorageBucketId.ArchiveCache).addFileOrDir(child, child.name, "cache/${child.name}")
                "local_covers", "novel_img" -> acc.getValue(StorageBucketId.LocalThumbsAndMedia).addFileOrDir(child, child.name, "cache/${child.name}")
                "translate", "ai-recap" -> acc.getValue(StorageBucketId.TranslationCache).addFileOrDir(child, child.name, "cache/${child.name}")
                "shared" -> acc.getValue(StorageBucketId.TempAndUpdates).addFileOrDir(child, child.name, "cache/shared", drillIntoChildren = true)
                "nearby" -> acc.getValue(StorageBucketId.TempAndUpdates).addFileOrDir(child, child.name, "cache/nearby")
                else -> acc.getValue(StorageBucketId.WebViewAndSystemCache).addFileOrDir(child, child.name, "cache/${child.name}")
            }
        }
    }

    // 3. Scan codeCacheDir
    roots.codeCacheDir?.let { codeCache ->
        if (codeCache.isDirectory) {
            acc.getValue(StorageBucketId.WebViewAndSystemCache).addFileOrDir(codeCache, codeCache.name, codeCache.name)
        }
    }

    // 4. Scan remaining top-level entries inside dataDir
    if (roots.dataDir.isDirectory) {
        roots.dataDir.listFiles().orEmpty().forEach { child ->
            if (isSymlink(child) || child.name == "lib") return@forEach
            when (child.name) {
                "databases" -> {
                    val dbAcc = acc.getValue(StorageBucketId.Database)
                    if (claim(child)) {
                        val (sz, cnt) = dirSizeAndCount(child)
                        dbAcc.bytes += sz
                        dbAcc.files += cnt
                        if (dbDiag != null && dbDiag.tableDetails.isNotEmpty()) {
                            dbAcc.details += dbDiag.tableDetails
                        } else {
                            child.listFiles().orEmpty().forEach { f ->
                                if (!isSymlink(f)) {
                                    val (fSz, _) = dirSizeAndCount(f)
                                    if (fSz > 0L) dbAcc.details += StorageDetailItem(f.name, fSz, pathHint = "databases/${f.name}")
                                }
                            }
                        }
                    }
                }
                "app_webview" -> {
                    val wvAcc = acc.getValue(StorageBucketId.WebViewData)
                    if (claim(child)) {
                        val (sz, cnt) = dirSizeAndCount(child)
                        wvAcc.bytes += sz
                        wvAcc.files += cnt
                        child.listFiles().orEmpty().forEach { sub ->
                            if (isSymlink(sub)) return@forEach
                            if (sub.name == "Default" && sub.isDirectory) {
                                sub.listFiles().orEmpty().forEach { defChild ->
                                    if (!isSymlink(defChild)) {
                                        val (dSz, dCnt) = dirSizeAndCount(defChild)
                                        if (dSz > 0L) {
                                            wvAcc.details += StorageDetailItem(
                                                label = "Default/${defChild.name}",
                                                bytes = dSz,
                                                count = dCnt.takeIf { defChild.isDirectory },
                                                pathHint = "app_webview/Default/${defChild.name}",
                                            )
                                        }
                                    }
                                }
                            } else {
                                val (sSz, sCnt) = dirSizeAndCount(sub)
                                if (sSz > 0L) {
                                    wvAcc.details += StorageDetailItem(
                                        label = sub.name,
                                        bytes = sSz,
                                        count = sCnt.takeIf { sub.isDirectory },
                                        pathHint = "app_webview/${sub.name}",
                                    )
                                }
                            }
                        }
                    }
                }
                "app_textures" -> acc.getValue(StorageBucketId.WebViewData).addFileOrDir(child, "app_textures", "app_textures")
                "shared_prefs" -> acc.getValue(StorageBucketId.SettingsAndLogs).addFileOrDir(child, "shared_prefs", "shared_prefs")
                "no_backup" -> {
                    if (claim(child)) {
                        child.listFiles().orEmpty().forEach { sub ->
                            if (isSymlink(sub)) return@forEach
                            if (sub.name.startsWith("androidx.work.workdb")) {
                                acc.getValue(StorageBucketId.Database).addFileOrDir(sub, sub.name, "no_backup/${sub.name}")
                            } else {
                                acc.getValue(StorageBucketId.SettingsAndLogs).addFileOrDir(sub, sub.name, "no_backup/${sub.name}")
                            }
                        }
                    }
                }
                "cache", "code_cache", "files" -> Unit // already claimed above
                else -> acc.getValue(StorageBucketId.OtherUserData).addFileOrDir(child, child.name, child.name, drillIntoChildren = true)
            }
        }
    }

    // 5. Scan externalFilesDirs (e.g. Android/data/com.lume.app/files)
    roots.externalFilesDirs.forEachIndexed { idx, extDir ->
        if (!extDir.isDirectory || !claim(extDir)) return@forEachIndexed
        val prefix = if (idx == 0) "ext/files" else "ext$idx/files"
        extDir.listFiles().orEmpty().forEach { child ->
            if (isSymlink(child)) return@forEach
            if (child.name == "downloads") {
                acc.getValue(StorageBucketId.Downloads).addFileOrDir(child, "$prefix/downloads", "$prefix/downloads", drillIntoChildren = true)
            } else {
                acc.getValue(StorageBucketId.OtherUserData).addFileOrDir(child, "$prefix/${child.name}", "$prefix/${child.name}")
            }
        }
    }

    // 6. Scan externalCacheDirs (e.g. Android/data/com.lume.app/cache)
    roots.externalCacheDirs.forEachIndexed { idx, extCache ->
        if (!extCache.isDirectory) return@forEachIndexed
        val prefix = if (idx == 0) "ext/cache" else "ext$idx/cache"
        acc.getValue(StorageBucketId.WebViewAndSystemCache).addFileOrDir(extCache, prefix, prefix, drillIntoChildren = true)
    }

    val buckets = acc.values.map { a ->
        StorageBucket(
            id = a.id,
            scope = a.scope,
            bytes = a.bytes,
            fileCount = a.files,
            details = a.details
                .filter { it.bytes > 0L }
                .sortedByDescending { it.bytes }
                .take(MAX_DETAILS_PER_BUCKET),
            clearable = a.clearable,
        )
    }.sortedWith(compareBy<StorageBucket> { it.scope.ordinal }.thenByDescending { it.bytes })

    val userDataBytes = buckets.filter { it.scope == StorageScope.UserData }.sumOf { it.bytes }
    val cacheBytes = buckets.filter { it.scope == StorageScope.Cache }.sumOf { it.bytes }

    return StorageReport(
        userDataBytes = userDataBytes,
        cacheBytes = cacheBytes,
        buckets = buckets,
        dbDiagnostics = dbDiag,
        hasDownloadStaging = hasStaging,
        backupFileCount = backupFileCount,
        scannedAt = now,
    )
}

private const val MAX_DETAILS_PER_BUCKET = 15

private fun deleteChildren(dir: File) {
    if (!dir.isDirectory || isSymlink(dir)) return
    dir.listFiles()?.forEach { child ->
        if (!isSymlink(child)) child.deleteRecursively()
    }
}

internal fun isSymlink(file: File): Boolean =
    runCatching { Files.isSymbolicLink(file.toPath()) }.getOrDefault(false)

/** Total bytes and file count under [file], never following symbolic links. */
internal fun dirSizeAndCount(file: File): Pair<Long, Int> {
    if (!file.exists() || isSymlink(file)) return 0L to 0
    if (file.isFile) return file.length() to 1
    var bytes = 0L
    var count = 0
    val stack = ArrayDeque<File>()
    stack.add(file)
    while (stack.isNotEmpty()) {
        val current = stack.removeLast()
        val children = current.listFiles() ?: continue
        for (child in children) {
            if (isSymlink(child)) continue
            if (child.isFile) {
                bytes += child.length()
                count++
            } else if (child.isDirectory) {
                stack.add(child)
            }
        }
    }
    return bytes to count
}
