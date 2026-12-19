package com.lume.app.domain

/** Optional WebP re-encoding applied to heavy comic pages during download. */
enum class DownloadCompression(val quality: Int) {
    /** Save original bytes from the source without re-encoding. */
    OFF(0),

    /** Re-encode heavy pages to lossy WebP at 85% quality (sharp lines and text). */
    HIGH(85),

    /** Re-encode heavy pages to lossy WebP at 75% quality (smallest footprint). */
    COMPACT(75),
    ;

    companion object {
        fun fromStored(stored: Int?): DownloadCompression =
            stored?.let { entries.getOrNull(it) } ?: OFF
    }
}
