package com.lume.app.translate

import com.lume.app.AppContainer
import com.lume.app.R
import com.lume.app.data.ai.NovelAiBatchController
import com.lume.app.data.ai.NovelAiBatchPhase
import com.lume.app.data.ai.NovelAiBatchState
import com.lume.app.data.db.GLOSSARY_CONFIRMED
import com.lume.app.data.db.GLOSSARY_SUGGESTED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.locale.appString
import com.lume.app.data.novel.NovelBlock
import com.lume.app.data.novel.NovelBlocks
import com.lume.app.data.prefs.STORY_NOTES_OFF
import com.lume.app.data.story.AiRecap
import com.lume.app.data.story.StoryIndex
import com.lume.app.domain.Chapter
import com.lume.app.domain.MediaKind
import com.lume.app.domain.inReadingOrder
import com.lume.app.domain.requireNovel
import com.lume.app.llm.AiServices
import com.lume.app.llm.nameKey
import com.lume.app.ui.screens.LoadedNovelChapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Runs bulk AI translation and chapter indexing jobs in [AppContainer.appScope], persisting each
 * translated chapter to `ai_translations` and reporting live progress to the chapter list UI.
 */
class NovelAiBatchRunner(private val app: AppContainer) : NovelAiBatchController {
    private val dao = app.dao
    private val translator = ChapterTranslator(app.app)
    private val storyIndex = StoryIndex(app)

    private val _state = MutableStateFlow<NovelAiBatchState?>(null)
    override val state: StateFlow<NovelAiBatchState?> = _state.asStateFlow()

    private var activeJob: Job? = null

    override fun isNovelSource(sourceId: String): Boolean =
        app.titles.kindOf(sourceId) == MediaKind.Novel

    override fun isTranslationReady(): Boolean = llmConfig(app) != null

    override fun isIndexingReady(): Boolean = AiServices.utilityConfig(app) != null

    override fun cancel(sourceId: String, titleId: String) {
        val cur = _state.value
        if (cur == null || (cur.sourceId == sourceId && cur.titleId == titleId)) {
            activeJob?.cancel()
            activeJob = null
            _state.value = null
        }
    }

    override fun dismissError(sourceId: String, titleId: String) {
        val cur = _state.value
        if (cur != null && cur.sourceId == sourceId && cur.titleId == titleId && cur.error != null) {
            _state.value = null
        }
    }

    override fun translateChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    ) = runLlmChapters(sourceId, titleId, chapters, allChapters, polish = false)

    override fun polishChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    ) = runLlmChapters(sourceId, titleId, chapters, allChapters, polish = true)

    private fun runLlmChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
        polish: Boolean,
    ) {
        if (chapters.isEmpty()) return
        val phase = if (polish) NovelAiBatchPhase.Polishing else NovelAiBatchPhase.Translating
        val config = llmConfig(app)
        if (config == null) {
            _state.value = NovelAiBatchState(
                sourceId = sourceId,
                titleId = titleId,
                phase = phase,
                done = 0,
                total = chapters.size,
                error = appString(R.string.translate_needs_llm),
            )
            return
        }
        activeJob?.cancel()
        val ordered = chapters.inReadingOrder()
        val allOrdered = allChapters.inReadingOrder()
        val chapterOrder = allOrdered.withIndex().associate { (i, c) -> c.id to i }
        activeJob = app.appScope.launch {
            val myJob = coroutineContext[Job]
            try {
                val prefs = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                val manifestLang = app.sources.sourceById(sourceId)?.manifest?.language
                val needsDetect = manifestLang == null || manifestLang == "local"
                var detectedLang: String? = null
                val effectiveIndexing = if (!prefs.aiEnabled) STORY_NOTES_OFF else (prefs.aiIndexingMode ?: app.prefs.storyNotes.value)
                val utilityConfig = AiServices.utilityConfig(app)
                val shouldIndex = prefs.aiEnabled && effectiveIndexing != STORY_NOTES_OFF && utilityConfig != null && !app.prefs.incognito.value
                val recapper = if (shouldIndex) AiRecap(app, sourceId, titleId) else null

                var rollingPrevious: List<String> = emptyList()
                val total = ordered.size
                _state.value = NovelAiBatchState(sourceId, titleId, phase, 0, total, ordered.firstOrNull()?.title)

                for ((idx, ch) in ordered.withIndex()) {
                    _state.value = NovelAiBatchState(sourceId, titleId, phase, idx, total, ch.title)
                    var loadedBlocks: List<NovelBlock>? = null
                    val existing = app.aiTranslations.load(sourceId, titleId, ch.id)

                    var fromLang = if (needsDetect) detectedLang else manifestLang
                    if (fromLang == null) {
                        val blocks = loadChapterBlocks(sourceId, titleId, ch)
                        loadedBlocks = blocks
                        detectedLang = detectChapterLanguage(blocks) ?: "en"
                        fromLang = detectedLang
                    }
                    val toLang = if (polish) {
                        fromLang
                    } else {
                        prefs.novelTranslateTo?.takeIf { !it.equals(fromLang, ignoreCase = true) }
                            ?: defaultTargetLang(fromLang)
                    }
                    val alreadyDone = existing != null &&
                        existing.meta.fromLang.equals(fromLang, ignoreCase = true) &&
                        existing.meta.toLang.equals(toLang, ignoreCase = true)

                    if (!alreadyDone) {
                        val blocks = loadedBlocks ?: loadChapterBlocks(sourceId, titleId, ch)
                        loadedBlocks = blocks
                        if (blocks.isNotEmpty()) {
                            runCatching { storyIndex.index(sourceId, titleId, LoadedNovelChapter(ch, blocks)) }
                                .onFailure { if (it is CancellationException) throw it }
                            val codex = runCatching { dao.codexOnce(sourceId, titleId) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull().orEmpty()
                            val glossaryList = prioritizedGlossary(sourceId, titleId, codex)
                            val knownSources = dao.glossarySources(sourceId, titleId)
                            val extract = !polish && !app.prefs.incognito.value && prefs.aiGlossaryAuto
                            val llm = LlmProvider(
                                client = AiServices.client(app, config),
                                glossary = glossaryList,
                                knownSources = knownSources,
                                style = prefs.translateStyle,
                                extractTerms = extract,
                                initialPrevious = rollingPrevious,
                                chunkParagraphs = app.prefs.llmChunkParagraphs.value,
                                mode = if (polish) LlmTaskMode.Polish else LlmTaskMode.Translate,
                                codexCharacters = if (polish) codexCharacterLines(codex) else emptyList(),
                                onTerms = { suggested ->
                                    if (!polish && prefs.aiGlossaryAuto) {
                                        val now = System.currentTimeMillis()
                                        dao.insertGlossaryTermsIfNew(
                                            suggested.map {
                                                GlossaryTermEntity(sourceId, titleId, it.source, it.target, now, GLOSSARY_SUGGESTED, it.kind)
                                            },
                                        )
                                    }
                                },
                            )
                            val route = TranslationRoute(llm, fromLang, toLang)
                            val entries = glossaryList.map { GlossaryEntry(it.source, it.target) }
                            val translated = translator.translateWithRaw(blocks, route, entries, skipCache = true)
                            val translatedTitle = runCatching { translator.translateTitle(ch.title, route, skipCache = true) }
                                .onFailure { if (it is CancellationException) throw it }
                                .getOrNull()
                            app.aiTranslations.save(
                                sourceId = sourceId,
                                titleId = titleId,
                                chapterId = ch.id,
                                fromLang = fromLang,
                                toLang = toLang,
                                model = llm.model,
                                translatedTitle = translatedTitle,
                                blocksJson = translated.rawBlocksJson,
                            )
                            val tail = llm.lastTranslated()
                            if (tail.isNotEmpty()) rollingPrevious = tail
                        }
                    }

                    if (shouldIndex && recapper != null && utilityConfig != null) {
                        val recapLang = prefs.novelTranslateTo ?: toLang.ifBlank { Locale.getDefault().language.ifBlank { "en" } }
                        val alreadyIndexed = dao.digestsAnyLang(sourceId, titleId, listOf(ch.id)).any { it.lang == recapLang }
                        if (!alreadyIndexed) {
                            _state.value = NovelAiBatchState(sourceId, titleId, NovelAiBatchPhase.Indexing, idx, total, ch.title)
                            runCatching {
                                recapper.digest(
                                    client = AiServices.client(app, utilityConfig),
                                    chapter = ch,
                                    lang = recapLang,
                                    order = chapterOrder,
                                    saveCodex = prefs.aiGlossaryAuto,
                                    syncGlossary = prefs.aiGlossaryAuto,
                                ) {
                                    val b = loadedBlocks ?: loadChapterBlocks(sourceId, titleId, ch)
                                    b.mapNotNull { it.originalText() }
                                }
                            }.onFailure { if (it is CancellationException) throw it }
                        }
                    }
                    _state.value = NovelAiBatchState(sourceId, titleId, phase, idx + 1, total, ch.title)
                }
                if (activeJob === myJob) _state.value = null
            } catch (e: CancellationException) {
                if (activeJob === myJob) _state.value = null
                throw e
            } catch (e: Exception) {
                if (activeJob === myJob) {
                    val cur = _state.value
                    _state.value = NovelAiBatchState(
                        sourceId = sourceId,
                        titleId = titleId,
                        phase = cur?.phase ?: phase,
                        done = cur?.done ?: 0,
                        total = ordered.size,
                        currentChapterTitle = cur?.currentChapterTitle,
                        error = e.message ?: e.toString(),
                    )
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
    }

    override fun indexChapters(
        sourceId: String,
        titleId: String,
        chapters: List<Chapter>,
        allChapters: List<Chapter>,
    ) {
        if (chapters.isEmpty() || app.prefs.incognito.value) return
        val utilityConfig = AiServices.utilityConfig(app)
        if (utilityConfig == null) {
            _state.value = NovelAiBatchState(
                sourceId = sourceId,
                titleId = titleId,
                phase = NovelAiBatchPhase.Indexing,
                done = 0,
                total = chapters.size,
                error = appString(R.string.translate_needs_llm),
            )
            return
        }
        activeJob?.cancel()
        val ordered = chapters.inReadingOrder()
        val allOrdered = allChapters.inReadingOrder()
        val chapterOrder = allOrdered.withIndex().associate { (i, c) -> c.id to i }
        activeJob = app.appScope.launch {
            val myJob = coroutineContext[Job]
            try {
                val prefs = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                val recapLang = prefs.novelTranslateTo ?: Locale.getDefault().language.ifBlank { "en" }
                val alreadyIndexed = dao.digestsAnyLang(sourceId, titleId, ordered.map { it.id })
                    .filter { it.lang == recapLang }
                    .mapTo(HashSet()) { it.chapterId }
                val todo = ordered.filter { it.id !in alreadyIndexed }
                if (todo.isEmpty()) {
                    if (activeJob === myJob) _state.value = null
                    return@launch
                }
                val recapper = AiRecap(app, sourceId, titleId)
                _state.value = NovelAiBatchState(sourceId, titleId, NovelAiBatchPhase.Indexing, 0, todo.size, todo.firstOrNull()?.title)
                recapper.digests(
                    client = AiServices.client(app, utilityConfig),
                    chapters = todo,
                    lang = recapLang,
                    order = chapterOrder,
                    saveCodex = prefs.aiGlossaryAuto,
                    syncGlossary = prefs.aiGlossaryAuto,
                    onProgress = { done, total ->
                        if (activeJob === myJob) {
                            val nextTitle = todo.getOrNull(done)?.title
                            _state.value = NovelAiBatchState(sourceId, titleId, NovelAiBatchPhase.Indexing, done, total, nextTitle)
                        }
                    },
                ) { ch ->
                    val stored = dao.chapterBlocks(sourceId, titleId, ch.id).map { it.text }
                    if (stored.isNotEmpty()) {
                        stored
                    } else {
                        val blocks = loadChapterBlocks(sourceId, titleId, ch)
                        runCatching { storyIndex.index(sourceId, titleId, LoadedNovelChapter(ch, blocks)) }
                                .onFailure { if (it is CancellationException) throw it }
                        blocks.mapNotNull { it.originalText() }
                    }
                }
                if (activeJob === myJob) _state.value = null
            } catch (e: CancellationException) {
                if (activeJob === myJob) _state.value = null
                throw e
            } catch (e: Exception) {
                if (activeJob === myJob) {
                    val cur = _state.value
                    _state.value = NovelAiBatchState(
                        sourceId = sourceId,
                        titleId = titleId,
                        phase = NovelAiBatchPhase.Indexing,
                        done = cur?.done ?: 0,
                        total = cur?.total ?: ordered.size,
                        currentChapterTitle = cur?.currentChapterTitle,
                        error = e.message ?: e.toString(),
                    )
                }
            } finally {
                if (activeJob === myJob) activeJob = null
            }
        }
    }

    private suspend fun loadChapterBlocks(sourceId: String, titleId: String, ch: Chapter): List<NovelBlock> {
        val text = app.downloads.localText(sourceId, titleId, ch.id) ?: withContext(Dispatchers.IO) {
            val source = app.sources.sourceById(sourceId) ?: error(appString(R.string.error_source_not_found))
            source.requireNovel().getChapterText(ch)
        }
        return withContext(Dispatchers.Default) { NovelBlocks.parse(text.html, null) }
    }

    private suspend fun prioritizedGlossary(
        sourceId: String,
        titleId: String,
        codex: List<com.lume.app.data.db.CodexEntryWithAliases>,
    ): List<GlossaryTermEntity> {
        val list = dao.glossaryOnce(sourceId, titleId)
        val scores = codex.associate { nameKey(it.entry.name) to it.entry.importanceScore }
        return list.sortedWith(
            compareByDescending<GlossaryTermEntity> { it.status == GLOSSARY_CONFIRMED }
                .thenByDescending { scores[nameKey(it.source)] ?: 0.0 }
                .thenBy { it.source.lowercase() },
        )
    }

    private fun defaultTargetLang(from: String): String = when (from.lowercase()) {
        "en" -> "ru"
        "ru" -> "en"
        else -> Locale.getDefault().language.takeIf { it.isNotBlank() && !it.equals(from, true) } ?: "ru"
    }
}
