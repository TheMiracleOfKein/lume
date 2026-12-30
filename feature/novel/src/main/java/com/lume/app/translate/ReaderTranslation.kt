package com.lume.app.translate

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lume.app.AppContainer
import com.lume.app.data.db.GLOSSARY_CONFIRMED
import com.lume.app.data.db.GLOSSARY_SUGGESTED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.story.saveCodexEntry
import com.lume.app.llm.AiServices
import com.lume.app.llm.LlmConfig
import com.lume.app.llm.LlmPreset
import com.lume.app.llm.ServiceHttpException
import com.lume.app.llm.nameKey
import com.lume.app.data.novel.NovelBlock
import com.lume.app.ui.screens.LoadedNovelChapter
import com.lume.translate.ModelPair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How the current chapter's translation or AI polish is going. */
sealed interface TranslationProgress {
    data object Idle : TranslationProgress

    /** Sent, no answer yet (the first part of a chapter), since [since] (epoch ms). */
    data class Waiting(val service: TranslationService, val since: Long, val polish: Boolean = false) : TranslationProgress

    data class Working(val done: Int, val total: Int, val service: TranslationService, val polish: Boolean = false) : TranslationProgress

    /** [fixInSettings]: the key, the account or the model is the problem, so the settings can fix it. */
    data class Failed(val message: String, val service: TranslationService?, val fixInSettings: Boolean, val polish: Boolean = false) : TranslationProgress
}

/** Who translates: the engine and, for AI, the service and model; shown with the progress. */
data class TranslationService(val engine: TranslationEngine, val service: String? = null, val model: String? = null)

/** Why translation can't run right now with the chosen engine. */
enum class TranslationBlocker { NoEngine, AddonMissing, PackMissing, NoDeepLKey, NoLlmSetup }

/**
 * Translation for one open title in the text reader. The title's language comes from its source;
 * each reader opens in the original (see [TranslationSession]); the engine and AI service are app settings.
 * Loaded chapters are translated block for block, nearest the reading spot first, and handed
 * back through [replace]; the originals stay on each chapter for the long press and "off".
 */
@OptIn(FlowPreview::class)
class ReaderTranslation(
    private val app: AppContainer,
    private val scope: CoroutineScope,
    val sourceId: String,
    val titleId: String,
    /** Puts a chapter's new blocks into the reader (same count as the original), and optional translated title. */
    private val replace: (chapterId: String, blocks: List<NovelBlock>, original: List<NovelBlock>?, translatedTitle: String?) -> Unit,
) {
    private val dao = app.dao
    private val translator = ChapterTranslator(app.app)
    private val queue = Mutex()
    private val jobs = HashMap<String, Job>()
    private var rollingPrevious: List<String> = emptyList()
    private var titlePrefs = TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
    private var prioritizedGlossary: List<GlossaryTermEntity> = emptyList()
    private var codexCharacterContext: List<String> = emptyList()

    private val manifestLanguage: String? = app.sources.sourceById(sourceId)?.manifest?.language
    private val needsLanguageDetection: Boolean = manifestLanguage == null || manifestLanguage == "local"
    private var detectedLanguage by mutableStateOf<String?>(null)

    /** The title's language (from its source, or detected from the loaded text for local books). */
    val sourceLanguage: String?
        get() = if (needsLanguageDetection) detectedLanguage ?: "en" else manifestLanguage

    /** Languages this title can be translated into (excluding its own language). */
    val targets: List<String>
        get() = when (sourceLanguage) {
            "en" -> listOf("ru")
            "ru" -> listOf("en")
            null -> emptyList()
            else -> if (java.util.Locale.getDefault().language.equals("ru", ignoreCase = true)) {
                listOf("ru", "en")
            } else {
                listOf("en", "ru")
            }
        }

    /** The language chosen for this title, or null when it reads in the original. Same as [sourceLanguage] for AI polish. */
    var target by mutableStateOf<String?>(null)
        private set

    /** True when the reader is polishing/fixing the chapter text in its original language with AI. */
    val isPolish: Boolean
        get() = target != null && target.equals(sourceLanguage, ignoreCase = true)

    /** True when the active mode runs through an LLM (AI polishing or AI translation). */
    val usesLlm: Boolean
        get() = isPolish || engine == TranslationEngine.Llm

    /** The app's translation engine; null until the user picks one. */
    val engine: TranslationEngine? get() = TranslationEngine.fromId(app.prefs.translationEngine.value)

    var progress by mutableStateOf<TranslationProgress>(TranslationProgress.Idle)
        private set

    var glossary by mutableStateOf<List<GlossaryTermEntity>>(emptyList())
        private set

    private val entries: List<GlossaryEntry> get() = glossary.map { GlossaryEntry(it.source, it.target) }

    /** Terms AI translation proposed that the user hasn't accepted or rejected yet. */
    val suggestedCount: Int get() = glossary.count { it.status == GLOSSARY_SUGGESTED }

    /** Every glossary source of the title, rejected ones included: AI translation doesn't propose these again. */
    private var knownSources: List<String> = emptyList()

    /** The title's style note for AI translation. */
    var style by mutableStateOf<String?>(null)
        private set

    /** The chapter the reader is in, translated first; its progress is the one shown. */
    var currentChapterId: String? = null

    /** Chapters of this title that have a persistently saved AI translation. */
    var savedAiChapterIds by mutableStateOf<Set<String>>(emptySet())
        private set

    /** True when the currently open chapter has a saved AI translation. */
    val hasCurrentSavedAiTranslation: Boolean
        get() = currentChapterId != null && currentChapterId in savedAiChapterIds

    /** Language of the saved AI translation currently shown on [currentChapterId] when live translation is off. */
    var shownSavedLang by mutableStateOf<String?>(null)
        private set

    /** Language currently shown to the reader: live [target] or a saved AI translation on the current chapter. */
    val activeDisplayLang: String?
        get() = target ?: shownSavedLang

    private val shownSavedLangByChapter = HashMap<String, String>()
    private val shownSavedIsPolishByChapter = HashMap<String, Boolean>()

    private data class StashedProcessed(
        val blocks: List<NovelBlock>,
        val original: List<NovelBlock>,
        val translatedTitle: String?,
    )

    private val peekOriginalChapterIds = HashSet<String>()
    private val stashedProcessed = HashMap<String, StashedProcessed>()

    /** True when the user temporarily switched the current chapter to the original without turning off the active mode. */
    var peekingOriginal by mutableStateOf(false)
        private set

    /** True when the current chapter has a processed (translated/fixed) version displayed or stashed for instant toggle. */
    var hasCurrentProcessed by mutableStateOf(false)
        private set

    /** True when the saved AI version shown/stashed for the current chapter is a polish (same language). */
    var currentSavedIsPolish by mutableStateOf(false)
        private set

    private fun refreshCurrentDisplayState() {
        val id = currentChapterId
        if (id == null) {
            peekingOriginal = false
            hasCurrentProcessed = false
            shownSavedLang = null
            currentSavedIsPolish = false
            return
        }
        val lc = loaded().firstOrNull { it.chapter.id == id }
        peekingOriginal = id in peekOriginalChapterIds
        hasCurrentProcessed = lc?.original != null || id in stashedProcessed
        shownSavedLang = if (peekingOriginal) null else shownSavedLangByChapter[id]
        currentSavedIsPolish = shownSavedIsPolishByChapter[id] == true
    }

    private fun applyProcessed(
        chapterId: String,
        blocks: List<NovelBlock>,
        original: List<NovelBlock>,
        translatedTitle: String?,
    ) {
        if (chapterId in peekOriginalChapterIds) {
            stashedProcessed[chapterId] = StashedProcessed(blocks, original, translatedTitle)
            if (chapterId == currentChapterId) refreshCurrentDisplayState()
            return
        }
        replace(chapterId, blocks, original, translatedTitle)
        if (chapterId == currentChapterId) refreshCurrentDisplayState()
    }

    private fun clearOriginalPeek(chapterId: String? = null) {
        if (chapterId == null) {
            peekOriginalChapterIds.clear()
            stashedProcessed.clear()
        } else {
            peekOriginalChapterIds.remove(chapterId)
            stashedProcessed.remove(chapterId)
        }
        refreshCurrentDisplayState()
    }

    /** Set when the user explicitly turns translation off in this reader session. */
    private var userDisabledInSession = false

    private var loaded: () -> List<LoadedNovelChapter> = { emptyList() }
    private var anchorBlock: () -> Int = { 0 }

    /** The offline model for [to], if Mozilla has one. */
    fun offlinePair(to: String): ModelPair? = sourceLanguage?.let { AddonProvider.pairFor(it, to) }

    /** What stops [engine] from translating into [to], or null when it can. */
    fun blocker(engine: TranslationEngine?, to: String): TranslationBlocker? = when (engine) {
        null -> TranslationBlocker.NoEngine
        TranslationEngine.Offline -> {
            val pair = offlinePair(to)
            when {
                pair == null -> TranslationBlocker.PackMissing
                TranslateAddon.state.value !is AddonState.Ready -> TranslationBlocker.AddonMissing
                !TranslateAddon.isReady(pair) -> TranslationBlocker.PackMissing
                else -> null
            }
        }
        TranslationEngine.Google -> null
        TranslationEngine.DeepL -> if (app.prefs.deeplKey.value.isNullOrBlank()) TranslationBlocker.NoDeepLKey else null
        TranslationEngine.Llm -> if (llmConfig(app) == null) TranslationBlocker.NoLlmSetup else null
    }

    /** What stops AI text polishing from running right now, or null when an AI service is ready. */
    fun polishBlocker(): TranslationBlocker? =
        if (llmConfig(app) == null) TranslationBlocker.NoLlmSetup else null

    /** Who translates or polishes now, for the progress line; null when nothing can. */
    fun service(): TranslationService? = when {
        isPolish -> llmConfig(app)?.let { c ->
            TranslationService(TranslationEngine.Llm, c.preset.label.ifEmpty { c.baseUrl.substringAfter("://").substringBefore('/') }, c.model)
        }
        else -> when (val e = engine) {
            null -> null
            TranslationEngine.Llm -> llmConfig(app)?.let { c ->
                TranslationService(e, c.preset.label.ifEmpty { c.baseUrl.substringAfter("://").substringBefore('/') }, c.model)
            }
            else -> TranslationService(e)
        }
    }

    private fun route(): TranslationRoute? {
        val from = sourceLanguage ?: return null
        val to = target ?: return null
        val polish = from.equals(to, ignoreCase = true)
        val provider = if (polish) {
            llmConfig(app)?.let { config ->
                val sortedGlossary = prioritizedGlossary.ifEmpty { glossary }
                LlmProvider(
                    client = AiServices.client(app, config),
                    glossary = sortedGlossary,
                    knownSources = knownSources,
                    style = style,
                    extractTerms = false,
                    initialPrevious = rollingPrevious,
                    chunkParagraphs = app.prefs.llmChunkParagraphs.value,
                    mode = LlmTaskMode.Polish,
                    codexCharacters = codexCharacterContext,
                )
            }
        } else {
            when (engine) {
                TranslationEngine.Offline -> offlinePair(to)?.takeIf { TranslateAddon.isReady(it) }?.let { AddonProvider(app.app, it) }
                TranslationEngine.Google -> GoogleProvider(app.http.okHttp)
                TranslationEngine.DeepL -> app.prefs.deeplKey.value?.takeIf { it.isNotBlank() }?.let { DeepLProvider(app.http.okHttp, it) }
                TranslationEngine.Llm -> llmConfig(app)?.let { config ->
                    val extract = !app.prefs.incognito.value && titlePrefs.aiGlossaryAuto
                    val sortedGlossary = prioritizedGlossary.ifEmpty { glossary }
                    LlmProvider(
                        AiServices.client(app, config),
                        sortedGlossary,
                        knownSources,
                        style,
                        extractTerms = extract,
                        initialPrevious = rollingPrevious,
                        chunkParagraphs = app.prefs.llmChunkParagraphs.value,
                        onTerms = ::saveSuggestions,
                    )
                }
                null -> null
            }
        } ?: return null
        return TranslationRoute(provider, from, to)
    }

    /**
     * A short translation of [text] (a looked-up word) with the app's engine: into the title's
     * target language, or back into the original when [shownTranslated]. Null when no engine can
     * do it here (none picked, AI chat models, a missing pack) or the request failed. AI models
     * are left out: one word isn't worth a paid request.
     */
    suspend fun translateWord(text: String, shownTranslated: Boolean): String? {
        if (isPolish) return null
        val original = sourceLanguage ?: return null
        val other = target ?: targets.firstOrNull() ?: return null
        if (original.equals(other, ignoreCase = true)) return null
        val (from, to) = if (shownTranslated) other to original else original to other
        val provider = when (engine) {
            TranslationEngine.Offline -> AddonProvider.pairFor(from, to)?.takeIf { TranslateAddon.isReady(it) }?.let { AddonProvider(app.app, it) }
            TranslationEngine.Google -> GoogleProvider(app.http.okHttp)
            TranslationEngine.DeepL -> app.prefs.deeplKey.value?.takeIf { it.isNotBlank() }?.let { DeepLProvider(app.http.okHttp, it) }
            TranslationEngine.Llm, null -> null
        } ?: return null
        val escaped = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val out = runCatching { provider.translate(from, to, listOf(escaped)).firstOrNull() }
            .getOrElse { if (it is kotlinx.coroutines.CancellationException) throw it else null }
            ?: return null
        return org.jsoup.parser.Parser.unescapeEntities(out.replace(Regex("<[^>]+>"), ""), false).trim().takeIf { it.isNotEmpty() }
    }

    /** The reading order of the title's chapters (id to place), for story notes; set by the reader. */
    var chapterOrder: () -> Map<String, Int> = { emptyMap() }

    /** New terms from AI translation go to the glossary as suggestions, used from the next chapter part on. */
    private suspend fun saveSuggestions(terms: List<SuggestedTerm>) {
        if (!titlePrefs.aiGlossaryAuto) return
        saveGlossarySuggestions(dao, sourceId, titleId, terms)
    }

    /** Refreshes [prioritizedGlossary] and [codexCharacterContext] for the cached system prompt. */
    private suspend fun refreshPrioritizedGlossary(list: List<GlossaryTermEntity>) {
        val codex = runCatching { dao.codexOnce(sourceId, titleId) }.getOrNull().orEmpty()
        codexCharacterContext = codexCharacterLines(codex)
        prioritizedGlossary = sortGlossaryByPriority(list, codex)
    }

    /**
     * Follows the glossary, title AI prefs and the engine setting. Call once. The reader opens in the original;
     * only a reader back within [TranslationSession.RESUME_MS] of leaving this title translated reads on translated.
     */
    fun start(loaded: () -> List<LoadedNovelChapter>, anchorBlock: () -> Int) {
        this.loaded = loaded
        this.anchorBlock = anchorBlock
        scope.launch {
            app.aiTranslations.observeChapterIds(sourceId, titleId).collect { ids ->
                savedAiChapterIds = ids.toSet()
            }
        }
        scope.launch {
            dao.observeTitlePrefs(sourceId, titleId).collect { prefs ->
                if (prefs != null) {
                    titlePrefs = prefs
                    style = prefs.translateStyle
                }
            }
        }
        scope.launch {
            val prefs = dao.getTitlePrefs(sourceId, titleId)
            if (prefs != null) titlePrefs = prefs
            style = prefs?.translateStyle
            runCatching { tidyGlossary(dao, sourceId, titleId) }
            knownSources = dao.glossarySources(sourceId, titleId)
            val resume = TranslationSession.resume(sourceId, titleId, System.currentTimeMillis())
            val canResume = resume != null && (resume in targets || resume.equals(sourceLanguage, ignoreCase = true) || needsLanguageDetection)
            if (canResume && target == null) {
                val awaitingDetection = needsLanguageDetection && detectedLanguage == null
                val resumeIsPolish = !awaitingDetection && resume!!.equals(sourceLanguage, ignoreCase = true)
                if (!resumeIsPolish && !awaitingDetection && engine == TranslationEngine.Offline) TranslateAddon.refresh(app.app)
                target = resume
                translateAll()
            }
        }
        scope.launch {
            var firstGlossary = true
            // Several quick edits (a pasted list, a few adds) translate again once.
            dao.glossary(sourceId, titleId).debounce(GLOSSARY_SETTLE_MS).collect { list ->
                val old = glossary
                glossary = list
                refreshPrioritizedGlossary(list)
                knownSources = dao.glossarySources(sourceId, titleId)
                if (firstGlossary) {
                    firstGlossary = false
                } else if (target != null && needsRetranslate(old, list)) {
                    retranslate()
                }
            }
        }
        // Another engine (or DeepL key, AI service or model) picked while reading: translate again with it.
        scope.launch { app.prefs.translationEngine.drop(1).collect { if (target != null && !isPolish) retranslate() } }
        scope.launch {
            combine(app.prefs.llmPreset, app.prefs.llmBaseUrl, app.prefs.llmModels, app.prefs.llmKeys, app.prefs.aiChecks) { _, _, _, _, _ ->
                llmConfig(app)
            }
                .distinctUntilChanged().drop(1)
                .collect { if (target != null && usesLlm) retranslate() }
        }
        scope.launch {
            app.prefs.deeplKey.drop(1).distinctUntilChanged()
                .collect { if (target != null && !isPolish && engine == TranslationEngine.DeepL) retranslate() }
        }
    }

    /** The reader is closing: a translated title remembers it for a short return. */
    fun close() {
        TranslationSession.leave(sourceId, titleId, target, System.currentTimeMillis())
    }

    /**
     * Whether a glossary change means translating again. Suggestions that AI translation itself
     * just added don't: the running translation already uses them, and restarting would throw its
     * work away. Any other change (an edit, a removal, a term of the user's) does.
     */
    private fun needsRetranslate(old: List<GlossaryTermEntity>, new: List<GlossaryTermEntity>): Boolean {
        val before = old.associate { it.source to it.target }
        val after = new.associate { it.source to it.target }
        if (before == after) return false
        val removedOrChanged = before.any { (s, t) -> after[s] != t }
        val addedByUser = new.any { it.source !in before && it.status != GLOSSARY_SUGGESTED }
        return removedOrChanged || addedByUser
    }

    /** Turns translation on into [to] with the current engine (which must be ready). */
    fun enable(to: String) {
        userDisabledInSession = false
        shownSavedLangByChapter.clear()
        shownSavedIsPolishByChapter.clear()
        shownSavedLang = null
        clearOriginalPeek()
        target = to
        val willUseLlm = to.equals(sourceLanguage, ignoreCase = true) || engine == TranslationEngine.Llm
        save(to, enableAiIfLlm = willUseLlm)
        retranslate()
    }

    /** Turns AI text polishing on for the title's current language (always uses the active AI service). */
    fun enablePolish() {
        val lang = sourceLanguage ?: "en"
        enable(lang)
    }

    /** Back to the original text. */
    fun disable() {
        userDisabledInSession = true
        target = null
        shownSavedLangByChapter.clear()
        shownSavedIsPolishByChapter.clear()
        shownSavedLang = null
        clearOriginalPeek()
        rollingPrevious = emptyList()
        cancelAll()
        progress = TranslationProgress.Idle
        save(null)
        for (lc in loaded()) lc.original?.let { replace(lc.chapter.id, it, null, null) }
        refreshCurrentDisplayState()
    }

    /**
     * Switches the current chapter between the processed (translated/fixed) version and the
     * original text without cancelling jobs or changing the active reading mode.
     */
    fun toggleOriginalForCurrent() {
        val id = currentChapterId ?: return
        val lc = loaded().firstOrNull { it.chapter.id == id } ?: return
        if (id in peekOriginalChapterIds) {
            val stashed = stashedProcessed.remove(id)
            peekOriginalChapterIds.remove(id)
            if (stashed != null) {
                replace(id, stashed.blocks, stashed.original, stashed.translatedTitle)
            } else if (target == null && id in savedAiChapterIds) {
                showSavedForCurrent()
            }
            refreshCurrentDisplayState()
            return
        }
        val orig = lc.original
        if (orig != null) {
            stashedProcessed[id] = StashedProcessed(lc.blocks, orig, lc.translatedTitle)
            peekOriginalChapterIds.add(id)
            replace(id, orig, null, null)
            refreshCurrentDisplayState()
        }
    }

    /** Displays the saved AI translation for the current chapter without turning on live translation. */
    fun showSavedForCurrent() {
        userDisabledInSession = false
        val id = currentChapterId ?: return
        val stashed = stashedProcessed.remove(id)
        peekOriginalChapterIds.remove(id)
        if (stashed != null) {
            replace(id, stashed.blocks, stashed.original, stashed.translatedTitle)
            refreshCurrentDisplayState()
            return
        }
        val lc = loaded().firstOrNull { it.chapter.id == id } ?: return
        applySavedAiIfPresent(lc)
    }

    fun setEngine(engine: TranslationEngine) {
        scope.launch { app.prefs.setTranslationEngine(engine.id) }
    }

    /** Makes [preset] the active AI service (for the recap and codex too); a running translation starts again with it. */
    fun setLlmPreset(preset: LlmPreset) {
        scope.launch { app.prefs.setLlmPreset(preset.id) }
    }

    /** The model of the active AI service; null goes back to automatic. */
    fun setLlmModel(model: String?) {
        val preset = AiServices.activePreset(app)
        scope.launch { app.prefs.setLlmModel(preset.id, model) }
    }

    /** Saves the title's style note for AI translation or polishing; chapters are processed again with it. */
    fun setStyleNote(text: String) {
        val clean = text.trim().ifEmpty { null }
        if (clean == style) return
        style = clean
        scope.launch {
            val row = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            dao.upsertTitlePrefs(row.copy(translateStyle = clean))
            if (target != null && usesLlm) retranslate()
        }
    }

    /** Asks the engine again for the chapter being read, skipping its cached and saved translation. */
    fun translateCurrentAgain() {
        val lc = loaded().firstOrNull { it.chapter.id == currentChapterId } ?: return
        val route = route() ?: return
        val original = lc.original ?: lc.blocks
        val glossaryNow = entries
        jobs.remove(lc.chapter.id)?.cancel()
        clearOriginalPeek(lc.chapter.id)
        val id = lc.chapter.id
        jobs[id] = scope.launch {
            app.aiTranslations.delete(sourceId, titleId, id)
            translator.forget(original, route, glossaryNow)
            jobs.remove(id)
            if (target != null && loaded().any { it.chapter.id == id }) {
                translate(lc)
            }
        }
    }

    /** Deletes the persistently saved AI translation for the current chapter and restores the original if shown. */
    fun deleteCurrentSavedTranslation() {
        val id = currentChapterId ?: return
        jobs.remove(id)?.cancel()
        shownSavedLangByChapter.remove(id)
        shownSavedIsPolishByChapter.remove(id)
        clearOriginalPeek(id)
        if (id == currentChapterId) shownSavedLang = null
        scope.launch {
            val saved = app.aiTranslations.load(sourceId, titleId, id)
            app.aiTranslations.delete(sourceId, titleId, id)
            val lc = loaded().firstOrNull { it.chapter.id == id }
            if (lc != null) {
                val original = lc.original ?: lc.blocks
                val forgot = route()?.let { translator.forget(original, it, entries); true } ?: false
                if (!forgot && saved != null) {
                    val isSameLang = saved.meta.fromLang.equals(saved.meta.toLang, ignoreCase = true)
                    llmConfig(app)?.let { config ->
                        val provider = LlmProvider(
                            client = AiServices.client(app, config),
                            glossary = prioritizedGlossary.ifEmpty { glossary },
                            knownSources = knownSources,
                            style = style,
                            extractTerms = false,
                            mode = if (isSameLang) LlmTaskMode.Polish else LlmTaskMode.Translate,
                        )
                        translator.forget(original, TranslationRoute(provider, saved.meta.fromLang, saved.meta.toLang), entries)
                    }
                }
                if (lc.original != null) replace(id, original, null, null)
            }
            if (id == currentChapterId) refreshCurrentDisplayState()
        }
    }

    /** A chapter joined the list (first load, next chapter): translate or polish it if on and allowed, or apply its saved AI version. */
    fun onChapterLoaded(lc: LoadedNovelChapter) {
        if (needsLanguageDetection && detectedLanguage == null) {
            detectChapterLanguage(lc.original ?: lc.blocks)?.let { detectedLanguage = it }
        }
        if (target == null) {
            if (!userDisabledInSession) applySavedAiIfPresent(lc)
            return
        }
        if (usesLlm && lc.chapter.id != currentChapterId && !titlePrefs.aiPretranslateNext) {
            applySavedAiIfPresent(lc)
            return
        }
        translate(lc)
    }

    /** If [lc] has a persistently saved AI translation, displays it immediately without calling the API or enabling live translation. */
    private fun applySavedAiIfPresent(lc: LoadedNovelChapter) {
        val id = lc.chapter.id
        if (jobs[id]?.isActive == true) return
        val original = lc.original ?: lc.blocks
        jobs[id] = scope.launch {
            val saved = app.aiTranslations.load(sourceId, titleId, id) ?: return@launch
            val rendered = translator.renderSaved(original, saved.blocksJson) ?: return@launch
            shownSavedLangByChapter[id] = saved.meta.toLang
            shownSavedIsPolishByChapter[id] = saved.meta.fromLang.equals(saved.meta.toLang, ignoreCase = true)
            applyProcessed(id, rendered, original, saved.meta.translatedTitle)
        }
    }

    /** Called when the reader enters [chapterId]: ensures it starts translating if deferred earlier. */
    fun onCurrentChapterChanged(chapterId: String) {
        currentChapterId = chapterId
        refreshCurrentDisplayState()
        if (target == null) return
        loaded().firstOrNull { it.chapter.id == chapterId }?.let { translate(it) }
    }

    /** The list was rebuilt (another chapter opened): old work is dropped. */
    fun onListReset() {
        cancelAll()
        shownSavedLangByChapter.clear()
        shownSavedIsPolishByChapter.clear()
        clearOriginalPeek()
        shownSavedLang = null
        rollingPrevious = emptyList()
        progress = TranslationProgress.Idle
    }

    fun retry() = translateAll()

    fun addTerm(source: String, target: String) = saveTerm(app, sourceId, titleId, source, target)

    private fun translateAll() {
        val list = loaded()
        val current = list.indexOfFirst { it.chapter.id == currentChapterId }.coerceAtLeast(0)
        // Only process the current chapter immediately when using LLM without pretranslate-next.
        val targetsList = if (usesLlm && !titlePrefs.aiPretranslateNext) {
            listOfNotNull(list.getOrNull(current))
        } else {
            list.drop(current) + list.take(current)
        }
        targetsList.forEach(::translate)
    }

    private fun retranslate() {
        cancelAll()
        clearOriginalPeek()
        rollingPrevious = emptyList()
        progress = TranslationProgress.Idle
        for (lc in loaded()) lc.original?.let { replace(lc.chapter.id, it, null, null) }
        refreshCurrentDisplayState()
        translateAll()
    }

    private fun translate(lc: LoadedNovelChapter) {
        val id = lc.chapter.id
        if (jobs[id]?.isActive == true) return
        val route = route()
        if (route == null) {
            if (id == currentChapterId) progress = TranslationProgress.Idle
            return
        }
        val polish = route.from.equals(route.to, ignoreCase = true)
        val original = lc.original ?: lc.blocks
        val glossaryNow = entries
        val service = service()
        jobs[id] = scope.launch {
            // Persistently saved AI translation/polish shows at once without touching the network or model check.
            if (route.provider is LlmProvider) {
                val saved = app.aiTranslations.load(sourceId, titleId, id)
                if (saved != null &&
                    saved.meta.fromLang.equals(route.from, ignoreCase = true) &&
                    saved.meta.toLang.equals(route.to, ignoreCase = true)
                ) {
                    val rendered = translator.renderSaved(original, saved.blocksJson)
                    if (rendered != null) {
                        applyProcessed(id, rendered, original, saved.meta.translatedTitle)
                        if (id == currentChapterId) progress = TranslationProgress.Idle
                        return@launch
                    }
                }
            }
            // A chapter in the cache shows at once; others wait their turn.
            translator.cached(original, route, glossaryNow)?.let { cachedBlocks ->
                val cachedTitle = translator.cachedTitle(lc.chapter.title, route)
                applyProcessed(id, cachedBlocks, original, cachedTitle)
                if (id == currentChapterId) progress = TranslationProgress.Idle
                return@launch
            }
            if (id == currentChapterId && service != null) {
                progress = TranslationProgress.Waiting(service, System.currentTimeMillis(), polish = polish)
            }
            queue.withLock {
                try {
                    val start = if (id == currentChapterId) anchorBlock() else 0
                    val result = translator.translateWithRaw(original, route, glossaryNow, start) { partial, done, total ->
                        val currentTitle = loaded().firstOrNull { it.chapter.id == id }?.translatedTitle ?: lc.translatedTitle
                        applyProcessed(id, partial, original, currentTitle)
                        if (id == currentChapterId && service != null) {
                            progress = TranslationProgress.Working(done, total, service, polish = polish)
                        }
                    }
                    val translatedTitle = runCatching { translator.translateTitle(lc.chapter.title, route) }
                        .onFailure { if (it is CancellationException) throw it }
                        .getOrNull()
                    applyProcessed(id, result.blocks, original, translatedTitle)
                    (route.provider as? LlmProvider)?.let { llm ->
                        val tail = llm.lastTranslated()
                        if (tail.isNotEmpty()) rollingPrevious = tail
                        if (app.prefs.saveAiTranslations.value && !app.prefs.incognito.value) {
                            runCatching {
                                app.aiTranslations.save(
                                    sourceId = sourceId,
                                    titleId = titleId,
                                    chapterId = id,
                                    fromLang = route.from,
                                    toLang = route.to,
                                    model = llm.model,
                                    translatedTitle = translatedTitle,
                                    blocksJson = result.rawBlocksJson,
                                )
                            }
                        }
                    }
                    if (id == currentChapterId) progress = TranslationProgress.Idle
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (id == currentChapterId) {
                        progress = TranslationProgress.Failed(
                            e.message ?: e.toString(),
                            service,
                            (e as? ServiceHttpException)?.needsSettings == true,
                            polish = polish,
                        )
                    }
                }
            }
        }
    }

    private fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
    }

    private fun save(target: String?, enableAiIfLlm: Boolean = false) {
        scope.launch {
            val row = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
            val next = row.copy(
                novelTranslateTo = target,
                aiEnabled = if (enableAiIfLlm) true else row.aiEnabled,
            )
            titlePrefs = next
            dao.upsertTitlePrefs(next)
        }
    }

    /**
     * [lc] translated whole (for read aloud), or as it is when translation is off or the engine
     * isn't ready. Doesn't touch the reader's list.
     */
    suspend fun forListening(lc: LoadedNovelChapter): LoadedNovelChapter {
        val route = route() ?: return lc
        val original = lc.original ?: lc.blocks
        return LoadedNovelChapter(lc.chapter, translator.translate(original, route, entries), original)
    }

    /** The translation cache, for "Clear cache" style actions. */
    fun clearCache() = translator.clearCache()

    private companion object {
        const val GLOSSARY_SETTLE_MS = 800L
    }
}

/** The active AI service from the settings, or null when its key, URL or model is missing. */
fun llmConfig(app: AppContainer): LlmConfig? = AiServices.config(app)

/** Confirmed glossary entries first, then by codex importance score, then alphabetically. */
internal fun sortGlossaryByPriority(
    list: List<GlossaryTermEntity>,
    codex: List<com.lume.app.data.db.CodexEntryWithAliases>,
): List<GlossaryTermEntity> {
    val scores = codex.associate { nameKey(it.entry.name) to it.entry.importanceScore }
    return list.sortedWith(
        compareByDescending<GlossaryTermEntity> { it.status == GLOSSARY_CONFIRMED }
            .thenByDescending { scores[nameKey(it.source)] ?: 0.0 }
            .thenBy { it.source.lowercase() },
    )
}

/** Inserts AI-suggested glossary terms if they are not already known for the title. */
internal suspend fun saveGlossarySuggestions(
    dao: com.lume.app.data.db.LibraryDao,
    sourceId: String,
    titleId: String,
    terms: List<SuggestedTerm>,
) {
    val now = System.currentTimeMillis()
    dao.insertGlossaryTermsIfNew(
        terms.map { GlossaryTermEntity(sourceId, titleId, it.source, it.target, now, GLOSSARY_SUGGESTED, it.kind) },
    )
}

/**
 * The last title left while translated, kept in memory: coming back to it within [RESUME_MS]
 * (a call, a look at the chapter list) reads on translated; otherwise the reader opens in the original.
 */
internal object TranslationSession {
    const val RESUME_MS = 15 * 60_000L

    private var left: Triple<String, String, String>? = null
    private var leftAt = 0L

    fun leave(sourceId: String, titleId: String, target: String?, now: Long) {
        left = target?.let { Triple(sourceId, titleId, it) }
        leftAt = now
    }

    /** The language to read on in, or null to open in the original. Used once. */
    fun resume(sourceId: String, titleId: String, now: Long): String? {
        val l = left?.takeIf { it.first == sourceId && it.second == titleId } ?: return null
        left = null
        return l.third.takeIf { now - leftAt in 0..RESUME_MS }
    }
}

/** Adds or replaces a glossary term of a title (blank parts are ignored). */
fun saveTerm(app: AppContainer, sourceId: String, titleId: String, source: String, target: String) {
    val s = source.trim()
    val t = target.trim()
    if (s.isEmpty() || t.isEmpty()) return
    app.appScope.launch {
        app.dao.upsertGlossaryTerm(GlossaryTermEntity(sourceId, titleId, s, t, System.currentTimeMillis()))
    }
}
