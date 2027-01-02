package com.lume.app.data.export

import com.lume.app.domain.Chapter
import com.lume.app.domain.TitleDetails
import java.io.File

/** Options controlling how downloaded or local novel chapters are packed into an EPUB file. */
data class EpubExportOptions(
    val useSavedTranslations: Boolean = true,
    val includeImages: Boolean = true,
    val includeCover: Boolean = true,
)

/** Result of a completed EPUB export written to a temporary shareable file. */
data class EpubExportResult(
    val file: File,
    val suggestedFileName: String,
    val chapterCount: Int,
    val translatedCount: Int,
    val imageCount: Int,
)

/**
 * Exports downloaded or local novel chapters into an EPUB 3 file, provided by the novel module
 * when installed (null in comics-only builds).
 */
interface NovelEpubExporter {
    suspend fun export(
        sourceId: String,
        titleId: String,
        details: TitleDetails?,
        chapters: List<Chapter>,
        options: EpubExportOptions = EpubExportOptions(),
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): EpubExportResult
}
