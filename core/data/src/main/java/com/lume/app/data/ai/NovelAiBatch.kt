package com.lume.app.data.ai

import com.lume.app.domain.Chapter
import kotlinx.coroutines.flow.StateFlow

/** Phase of a background bulk AI job over novel chapters. */
enum class NovelAiBatchPhase { Translating, Polishing, Indexing }

/** Live progress of a bulk AI translate/index job for one title. */
data class NovelAiBatchState(
    val sourceId: String,
    val titleId: String,
    val phase: NovelAiBatchPhase,
    val done: Int,
    val total: Int,
    val currentChapterTitle: String? = null,
    val error: String? = null,
)

/**
 * Bulk AI translation and indexing controller for novel chapters, provided by the novel module
 * when installed (null in comics-only builds).
 */
interface NovelAiBatchController {
    /** Active bulk job progress (null when idle). */
    val state: StateFlow<NovelAiBatchState?>

    /** True when [sourceId] is a novel source that supports AI chapter actions. */
    fun isNovelSource(sourceId: String): Boolean

    /** True when an AI service is configured for translation. */
    fun isTranslationReady(): Boolean

    /** True when an AI service is configured for indexing. */
    fun isIndexingReady(): Boolean

    /**
     * Translates [chapters] with AI and saves each to `ai_translations`. When title AI indexing
     * is enabled, also indexes any of those chapters that have no digest yet.
     */
    fun translateChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    )

    /**
     * Polishes/fixes the existing translation of [chapters] in their own language with AI and
     * saves each to `ai_translations`. When title AI indexing is enabled, also indexes any of
     * those chapters that have no digest yet.
     */
    fun polishChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    )

    /** Indexes [chapters] for codex/recap if not already indexed. */
    fun indexChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    )

    /** Cancels any running batch job for `(sourceId, titleId)`. */
    fun cancel(sourceId: String, titleId: String)

    /** Dismisses a finished error banner. */
    fun dismissError(sourceId: String, titleId: String)
}
