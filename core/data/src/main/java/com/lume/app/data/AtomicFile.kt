package com.lume.app.data

import java.io.File

/**
 * Replaces [target] with [source] (file or directory) using a backup copy when a direct rename
 * fails (for example on file systems that refuse to overwrite an existing destination).
 *
 * Returns `true` when [target] holds the new content; on failure the previous [target] is restored
 * if it had been moved aside.
 */
fun atomicReplace(source: File, target: File, backupSuffix: String = ".bak"): Boolean {
    if (source.renameTo(target)) return true
    val backup = File(target.parentFile, target.name + backupSuffix)
    if (backup.isDirectory) backup.deleteRecursively() else backup.delete()
    val hadExisting = target.exists()
    val backedUp = hadExisting && target.renameTo(backup)
    try {
        if (source.renameTo(target)) {
            if (backedUp) {
                if (backup.isDirectory) backup.deleteRecursively() else backup.delete()
            }
            return true
        }
        if (hadExisting && !backedUp) {
            if (target.isDirectory) target.deleteRecursively() else target.delete()
        }
        if (source.isDirectory) {
            source.copyRecursively(target, overwrite = true)
            source.deleteRecursively()
        } else {
            source.copyTo(target, overwrite = true)
            source.delete()
        }
        if (backedUp) {
            if (backup.isDirectory) backup.deleteRecursively() else backup.delete()
        }
        return true
    } catch (e: Throwable) {
        if (backedUp) {
            if (target.exists()) {
                if (target.isDirectory) target.deleteRecursively() else target.delete()
            }
            backup.renameTo(target)
        }
        throw e
    }
}
