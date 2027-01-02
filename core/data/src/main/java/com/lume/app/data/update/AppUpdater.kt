package com.lume.app.data.update

import android.app.Application
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.core.net.toUri
import com.lume.app.BuildConfig
import com.lume.app.data.network.AppHttp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.File
import java.io.IOException

/** A release on GitHub that is newer than the installed app. */
data class AppRelease(
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String?,
    val apkSize: Long,
    /** The asset's SHA-256 in hex as GitHub reports it, or null for older releases. */
    val apkSha256: String? = null,
    /** GitHub release tag (e.g. `v1.34.0`), used to look up localized in-app notes. */
    val tag: String = "",
    /** Short, user-facing localized notes keyed by lowercase BCP-47 tag (e.g. `"en"`, `"ru"`). */
    val localizedNotes: Map<String, String> = emptyMap(),
) {
    /** Notes for [localeTag]: exact match, base language, `"en"`, then GitHub [notes]. */
    fun notesForLocale(localeTag: String?): String = resolveReleaseNotes(localizedNotes, notes, localeTag)
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    /** [manual]: the user asked, so a skipped version is shown too. */
    data class Available(val release: AppRelease, val manual: Boolean = true) : UpdateState

    /** [fraction] is null while the size is unknown. */
    data class Downloading(val release: AppRelease, val fraction: Float?) : UpdateState
    data class ReadyToInstall(val release: AppRelease, val apk: File) : UpdateState
    data class Failed(val message: String, val release: AppRelease? = null) : UpdateState
}

/**
 * Checks the GitHub releases of Lume for a newer version, downloads its APK and hands it to the
 * system installer. Android shows its own confirmation; nothing is installed silently.
 */
class AppUpdater(
    private val app: Application,
    private val http: AppHttp,
    private val scope: CoroutineScope,
    /** This build's flavor (`full`, `manga`, …): only that flavor's APK is offered. */
    private val flavor: String = "full",
    /**
     * The installed version to compare with, or null when the app isn't installed (then any
     * release is offered). Lume's own version by default; the translation add-on passes its own.
     */
    private val currentVersion: () -> String? = { BuildConfig.VERSION_NAME },
    prefsName: String = "app_updates",
    /** Folder under `cache/shared` for the downloaded APK; each updater has its own. */
    private val downloadDir: String = "update",
    /**
     * Null: Lume's own releases (`releases/latest`, tags `v1.2.3`). Set (like `translate-v`): the
     * newest release whose tag starts with it, published apart from Lume and never marked latest.
     */
    private val tagPrefix: String? = null,
) {
    private val prefs = app.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private var job: Job? = null

    /** Whether Lume checks for a new version by itself (at most once every few hours). */
    private val _autoCheck = MutableStateFlow(prefs.getBoolean(KEY_AUTO, true))
    val autoCheck: StateFlow<Boolean> = _autoCheck.asStateFlow()

    fun setAutoCheck(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTO, enabled) }
        _autoCheck.value = enabled
    }

    /** The version the user chose to skip; its prompt isn't shown again. */
    fun isSkipped(release: AppRelease): Boolean = prefs.getString(KEY_SKIPPED, null) == release.version

    fun skip(release: AppRelease) {
        prefs.edit { putString(KEY_SKIPPED, release.version) }
    }

    /** Called on start: cleans already-installed update APKs and checks when automatic checks are on. */
    fun checkOnStart() {
        scope.launch(Dispatchers.IO) { cleanInstalledApks() }
        if (!_autoCheck.value) return
        val last = prefs.getLong(KEY_LAST_CHECK, 0L)
        if (System.currentTimeMillis() - last < AUTO_INTERVAL_MS) return
        check(manual = false)
    }

    /** Removes leftover `.part` files and downloaded APKs whose version is already installed. */
    internal fun cleanInstalledApks() {
        runCatching {
            val dir = File(app.cacheDir, "shared/$downloadDir")
            if (!dir.isDirectory) return
            val installed = currentVersion() ?: return
            dir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                if (file.name.endsWith(".part")) {
                    file.delete()
                    return@forEach
                }
                val version = apkVersionFromFileName(file.name)
                if (version != null && !isNewer(version, installed)) {
                    file.delete()
                }
            }
        }
    }

    fun check(manual: Boolean = true) {
        if (job?.isActive == true) return
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = try {
                val release = withContext(Dispatchers.IO) { fetchLatest() }
                prefs.edit { putLong(KEY_LAST_CHECK, System.currentTimeMillis()) }
                val current = currentVersion()
                if (release != null && (current == null || isNewer(release.version, current))) {
                    val localized = withContext(Dispatchers.IO) { fetchLocalizedNotes(release.tag) }
                    UpdateState.Available(release.copy(localizedNotes = localized), manual)
                } else {
                    UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun download(release: AppRelease) {
        val url = release.apkUrl ?: return
        if (job?.isActive == true) return
        _state.value = UpdateState.Downloading(release, null)
        job = scope.launch {
            _state.value = try {
                val apk = withContext(Dispatchers.IO) { downloadApk(url, release) }
                UpdateState.ReadyToInstall(release, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateState.Failed(e.message ?: e.toString(), release)
            }
        }
    }

    /** Back to the found release after a prompt was dismissed, or idle. */
    fun dismiss() {
        if (job?.isActive == true) return
        _state.value = UpdateState.Idle
    }

    /**
     * Opens the system installer for [apk]. When Lume may not install apps yet, opens the
     * setting that allows it instead and returns false; the user comes back and taps again.
     */
    fun install(context: Context, apk: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }

    private fun fetchLatest(): AppRelease? {
        val prefix = tagPrefix ?: return getJson(LATEST_URL)?.let { parseRelease(it.jsonObject, flavor) }
        // The tags, not the release list: Lume releases after the last add-on one can't page it out.
        val refs = getJson("$API_URL/git/matching-refs/tags/$prefix") as? JsonArray ?: return null
        val tag = newestTag(refs.mapNotNull { (it as? JsonObject)?.get("ref")?.let { r -> (r as? JsonPrimitive)?.contentOrNull } }, prefix)
            ?: return null
        return getJson("$API_URL/releases/tags/$tag")?.let { parseRelease(it.jsonObject, flavor, prefix) }
    }

    /** A GitHub API answer, or null for 404 (no release yet). */
    private fun getJson(url: String): JsonElement? {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Lume/${BuildConfig.VERSION_NAME}")
            .build()
        http.okHttp.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("GitHub: HTTP ${response.code}")
            return json.parseToJsonElement(response.body.string())
        }
    }

    /**
     * Fetches short, user-facing localized notes for [tag] from the repository
     * (`docs/releases/notes/<tag>.json`). Returns empty on 404, network error, or invalid JSON so
     * callers fall back cleanly to the GitHub release body.
     */
    private fun fetchLocalizedNotes(tag: String): Map<String, String> {
        val url = localizedNotesUrl(tag) ?: return emptyMap()
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("User-Agent", "Lume/${BuildConfig.VERSION_NAME}")
                .build()
            http.okHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return emptyMap()
                parseLocalizedNotes(json.parseToJsonElement(response.body.string()))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private suspend fun downloadApk(url: String, release: AppRelease): File {
        if (!isTrustedApkUrl(url)) throw IOException("Unexpected download address")
        val dir = File(app.cacheDir, "shared/$downloadDir").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "lume-${release.version}-$flavor.apk")
        val part = File(dir, "${target.name}.part")
        val request = Request.Builder().url(url).header("User-Agent", "Lume/${BuildConfig.VERSION_NAME}").build()
        val ctx = kotlin.coroutines.coroutineContext
        try {
            http.okHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body
                val total = body.contentLength().takeIf { it > 0 } ?: release.apkSize.takeIf { it > 0 }
                var read = 0L
                var lastReported = -1
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            ctx.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            digest.update(buffer, 0, n)
                            read += n
                            if (total != null) {
                                val percent = (read * 100 / total).toInt()
                                if (percent != lastReported) {
                                    lastReported = percent
                                    _state.value = UpdateState.Downloading(release, (read.toFloat() / total).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
                // A cut-off or altered file must never reach the installer.
                if (release.apkSize > 0 && read != release.apkSize) {
                    throw IOException("The download is incomplete ($read of ${release.apkSize} bytes)")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (release.apkSha256 != null && !release.apkSha256.equals(sha, ignoreCase = true)) {
                    throw IOException("The download doesn't match the release checksum")
                }
            }
            if (!part.renameTo(target)) throw IOException("Can't save the update")
            return target
        } finally {
            part.delete()
        }
    }

    private companion object {
        const val API_URL = "https://api.github.com/repos/TheMiracleOfKein/lume"
        const val LATEST_URL = "$API_URL/releases/latest"
        const val APK_MIME = "application/vnd.android.package-archive"
        const val KEY_AUTO = "auto_check"
        const val KEY_LAST_CHECK = "last_check"
        const val KEY_SKIPPED = "skipped_version"
        const val AUTO_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}

/**
 * Builds Lume is published as; each release asset is `lume-v<version>-<flavor>.apk`. `translate`
 * is the optional translation add-on: on Lume releases up to 1.10.0, then on its own
 * `translate-v*` releases as `lume-translate-v<version>.apk`. It stays here so a Lume build never
 * picks an add-on APK.
 */
internal val APP_FLAVORS = setOf("full", "manga", "ranobe", "translate")

/** The flavor an asset name is for, or null for a plain `lume-v<version>.apk` (releases before 1.0). */
internal fun apkFlavor(name: String): String? =
    name.substringBeforeLast('.').substringAfterLast('-').lowercase().takeIf { it in APP_FLAVORS }

/**
 * The APK for [flavor] among the asset [names]: the one named for that flavor. A release from
 * before the flavors (no flavored APK at all) offers its first APK. Never an APK of another
 * flavor, so a manga build can't update itself into a full one or the other way round.
 */
internal fun pickApk(names: List<String>, flavor: String): Int? {
    val apks = names.withIndex().filter { it.value.endsWith(".apk", ignoreCase = true) }
    apks.firstOrNull { apkFlavor(it.value) == flavor.lowercase() }?.let { return it.index }
    return apks.takeIf { list -> list.none { apkFlavor(it.value) != null } }?.firstOrNull()?.index
}

/**
 * The newest tag among GitHub [refs] (`refs/tags/translate-v2.0.0`) that starts with [prefix],
 * by version number; null when there is none.
 */
internal fun newestTag(refs: List<String>, prefix: String): String? =
    refs.map { it.removePrefix("refs/tags/") }
        .filter { it.startsWith(prefix) && it.length > prefix.length && it[prefix.length].isDigit() }
        .reduceOrNull { best, tag -> if (isNewer(tag.removePrefix(prefix), best.removePrefix(prefix))) tag else best }

/**
 * Reads a GitHub release answer for this build's [flavor]. Null for drafts and pre-releases.
 * [tagPrefix] is cut off the tag for the version (`translate-v2.0.0` → `2.0.0`); without it a
 * leading `v` is.
 */
internal fun parseRelease(obj: JsonObject, flavor: String = "full", tagPrefix: String? = null): AppRelease? {
    fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
    if ((obj["draft"] as? JsonPrimitive)?.booleanOrNull == true) return null
    if ((obj["prerelease"] as? JsonPrimitive)?.booleanOrNull == true) return null
    val tag = obj.str("tag_name") ?: return null
    if (tagPrefix != null && !tag.startsWith(tagPrefix)) return null
    val assets = (obj["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
    val apk = pickApk(assets.map { it.str("name").orEmpty() }, flavor)?.let(assets::get)
    return AppRelease(
        version = if (tagPrefix != null) tag.removePrefix(tagPrefix) else tag.removePrefix("v").removePrefix("V"),
        notes = obj.str("body").orEmpty(),
        pageUrl = obj.str("html_url").orEmpty(),
        apkUrl = apk?.str("browser_download_url"),
        apkSize = (apk?.get("size") as? JsonPrimitive)?.longOrNull ?: 0L,
        // GitHub reports "sha256:<hex>" for assets uploaded since mid-2025.
        apkSha256 = apk?.str("digest")?.takeIf { it.startsWith("sha256:", ignoreCase = true) }
            ?.substringAfter(':')?.takeIf { it.length == 64 },
        tag = tag,
    )
}

/** Only release assets of Lume's own GitHub repository are downloaded, over HTTPS. */
internal fun isTrustedApkUrl(url: String): Boolean {
    val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.host == "github.com" &&
        uri.path.orEmpty().startsWith("/TheMiracleOfKein/lume/releases/download/")
}

/**
 * True when [candidate] (like "0.7.5") is a later version than [current]. With equal numbers a
 * final version is later than a pre-release of it ("1.0.0" after "1.0.0-rc1").
 */
internal fun isNewer(candidate: String, current: String): Boolean {
    fun clean(v: String) = v.trim().removePrefix("v")
    fun parts(v: String) = clean(v).substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return !clean(candidate).contains('-') && clean(current).contains('-')
}

/** Extracts version from a downloaded update APK name like `lume-1.30.1-full.apk`. */
internal fun apkVersionFromFileName(name: String): String? {
    if (!name.startsWith("lume-") || !name.endsWith(".apk", ignoreCase = true)) return null
    val core = name.removePrefix("lume-").substringBeforeLast('.')
    val flavor = core.substringAfterLast('-', "")
    val raw = if (flavor.lowercase() in APP_FLAVORS) core.substringBeforeLast('-') else core
    val clean = raw.removePrefix("v").removePrefix("V")
    return clean.takeIf { it.isNotEmpty() && it[0].isDigit() }
}

internal const val RAW_NOTES_BASE_URL = "https://raw.githubusercontent.com/TheMiracleOfKein/lume/main/docs/releases/notes"

/** URL of the localized in-app notes file for [tag], or null if [tag] is not a safe tag name. */
internal fun localizedNotesUrl(tag: String): String? {
    val clean = tag.trim()
    if (clean.isEmpty() || clean.contains("..")) return null
    if (!clean.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) return null
    return "$RAW_NOTES_BASE_URL/$clean.json"
}

/**
 * Parses a localized release-notes JSON object (`{"en": "...", "ru": "..."}`) into a map keyed by
 * lowercase BCP-47 language tags. Blank values and non-string entries are ignored.
 */
internal fun parseLocalizedNotes(element: JsonElement): Map<String, String> {
    val obj = element as? JsonObject ?: return emptyMap()
    val result = LinkedHashMap<String, String>(obj.size)
    for ((key, value) in obj) {
        val tag = normalizeLocaleTag(key)
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
        if (tag.isNotEmpty() && !text.isNullOrEmpty()) {
            result[tag] = text
        }
    }
    return result
}

/**
 * Picks the release notes text for the active app [localeTag] (e.g. `"ru-RU"`, `"en"`, `"uk"`):
 * exact lowercase BCP-47 match, then base language (`"ru"`), then English (`"en"`), then
 * [fallbackNotes] (the GitHub release body).
 */
fun resolveReleaseNotes(
    localizedNotes: Map<String, String>,
    fallbackNotes: String,
    localeTag: String?,
): String {
    if (localizedNotes.isEmpty()) return fallbackNotes
    val normalized = localeTag?.let(::normalizeLocaleTag).orEmpty()
    if (normalized.isNotEmpty()) {
        localizedNotes[normalized]?.let { return it }
        val base = normalized.substringBefore('-')
        if (base != normalized) {
            localizedNotes[base]?.let { return it }
        }
    }
    return localizedNotes["en"] ?: fallbackNotes
}

internal fun normalizeLocaleTag(tag: String): String =
    tag.trim().replace('_', '-').lowercase()
