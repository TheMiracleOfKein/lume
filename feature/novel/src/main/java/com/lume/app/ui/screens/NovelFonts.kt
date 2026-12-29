package com.lume.app.ui.screens

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import com.lume.app.data.prefs.NovelReaderSettings
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Manages user-imported `.ttf` / `.otf` fonts stored in `filesDir/novel_fonts/` and resolves
 * the active [FontFamily] for [NovelReaderSettings].
 */
internal object NovelFonts {
    private const val DIR_NAME = "novel_fonts"
    private val cache = ConcurrentHashMap<String, FontFamily>()

    fun fontsDir(context: Context): File = File(context.filesDir, DIR_NAME)

    fun listCustomFonts(context: Context): List<String> {
        val dir = fontsDir(context)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && isFontFileName(it.name) }
            ?.map { it.name }
            ?.sortedBy { it.lowercase() }
            .orEmpty()
    }

    fun displayName(fileName: String): String =
        fileName.substringBeforeLast('.').replace('_', ' ').replace('-', ' ').trim().ifEmpty { fileName }

    fun isFontFileName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".ttf") || lower.endsWith(".otf")
    }

    /** Copies a picked `.ttf`/`.otf` into app storage and validates it; returns the saved filename or null. */
    fun importFont(context: Context, uri: Uri): String? {
        val rawName = queryDisplayName(context, uri) ?: "custom_font.ttf"
        val ext = when {
            rawName.lowercase().endsWith(".otf") -> ".otf"
            rawName.lowercase().endsWith(".ttf") -> ".ttf"
            else -> ".ttf"
        }
        val base = rawName.substringBeforeLast('.')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_")
            .trim()
            .ifEmpty { "custom_font" }
            .take(48)
        val dir = fontsDir(context).apply { mkdirs() }
        val fileName = "$base$ext"
        val dest = File(dir, fileName)
        val tmp = File.createTempFile("font_", ext, dir)
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            } ?: return null
            if (tmp.length() == 0L) return null
            val tf = Typeface.createFromFile(tmp)
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
            }
            cache[fileName] = FontFamily(tf)
            fileName
        } catch (_: Exception) {
            null
        } finally {
            if (tmp.exists()) tmp.delete()
        }
    }

    fun deleteFont(context: Context, fileName: String) {
        cache.remove(fileName)
        File(fontsDir(context), fileName).delete()
    }

    fun resolve(context: Context, settings: NovelReaderSettings): FontFamily {
        val custom = settings.customFont?.takeIf { it.isNotBlank() } ?: return settings.font.family()
        cache[custom]?.let { return it }
        val file = File(fontsDir(context), custom)
        if (!file.isFile) return settings.font.family()
        return try {
            val family = FontFamily(Typeface.createFromFile(file))
            cache[custom] = family
            family
        } catch (_: Exception) {
            settings.font.family()
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun novelFontFamily(settings: NovelReaderSettings): FontFamily {
    val context = LocalContext.current
    return remember(settings.font, settings.customFont) {
        NovelFonts.resolve(context, settings)
    }
}
