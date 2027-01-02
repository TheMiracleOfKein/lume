package com.lume.app.data.local

import java.io.File

/**
 * Which picked files are books and where they are stored. A book is a single file (`.epub`,
 * `.fb2`, `.fb2.zip`, `.txt`): it is copied to `local-novel/<file name without extension>/<file name>`,
 * whatever folder it was found in.
 */
object BookFiles {
    const val FOLDER = "local-novel"
    const val PLAIN_TEXT = "txt"
    private val COMPOUND_EXTENSIONS = listOf("fb2.zip")

    /** How deep below the picked folder books are looked for (the folder itself is 0). */
    const val MAX_DEPTH = 3

    fun isBook(fileName: String, extensions: Set<String>): Boolean {
        if (extensions.isEmpty()) return false
        val lower = fileName.lowercase()
        return extensions.any { ext ->
            val suffix = ".${ext.lowercase()}"
            lower.endsWith(suffix) && lower.length > suffix.length
        }
    }

    fun isFb2Zip(fileName: String): Boolean = fileName.endsWith(".fb2.zip", ignoreCase = true)

    fun isFb2(fileName: String): Boolean =
        fileName.endsWith(".fb2", ignoreCase = true) || isFb2Zip(fileName)

    /** The book folder name: the file name without its extension (stripping `.fb2.zip` as one). */
    fun folderName(fileName: String): String {
        val lower = fileName.lowercase()
        val compound = COMPOUND_EXTENSIONS.firstOrNull { lower.endsWith(".$it") }
        val base = if (compound != null) {
            fileName.dropLast(compound.length + 1)
        } else {
            fileName.substringBeforeLast('.', fileName)
        }
        return safeName(base)
    }

    /** Where a picked book file is stored under [root] (`filesDir/local-novel`). */
    fun destination(root: File, fileName: String): File = File(File(root, folderName(fileName)), safeName(fileName))

    fun safeName(name: String): String {
        val cleaned = name.replace(Regex("""[<>:"/\\|?*\u0000-\u001f]"""), "_").trim()
        return if (cleaned.isEmpty() || cleaned.all { it == '.' }) "_$cleaned" else cleaned
    }

    /** A single picked file is copied when it is not there yet or its size differs. */
    fun needsCopy(destExists: Boolean, destSize: Long, pickedSize: Long): Boolean =
        !destExists || destSize <= 0 || (pickedSize > 0 && destSize != pickedSize)
}
