package com.lume.app.ui.screens

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lume.app.AppContainer
import com.lume.app.R
import com.lume.app.data.db.CodexEntryEntity
import com.lume.app.data.db.TitlePrefsEntity
import com.lume.app.data.story.AiRecap
import com.lume.app.data.story.AiRecapState
import com.lume.app.data.story.CodexMatcher
import com.lume.app.data.story.StoryKnowledge
import com.lume.app.data.story.chapterOrderMap
import com.lume.app.data.story.entryKeys
import com.lume.app.data.story.entryVisible
import com.lume.app.data.story.factsBefore
import com.lume.app.data.story.relationVisible
import com.lume.app.data.story.summaryVisible
import com.lume.app.data.db.CODEX_AI
import com.lume.app.data.prefs.STORY_NOTES_FINISHED
import com.lume.app.data.prefs.STORY_NOTES_OFF
import com.lume.app.data.story.removeCodexEntry
import com.lume.app.data.db.CodexEntryWithAliases
import com.lume.app.data.db.CodexRelationEntity
import com.lume.app.llm.AiServices
import com.lume.app.translate.llmConfig
import java.util.Locale
import com.lume.app.data.story.StoryLookup
import com.lume.app.data.story.StoryMention
import com.lume.app.data.story.knownTerms
import com.lume.app.data.story.saveCodexEntry
import com.lume.app.data.story.termAt
import com.lume.app.translate.originalText
import com.lume.app.data.locale.appString
import com.lume.app.data.userMessage
import com.lume.app.data.prefs.NovelReaderSettings
import com.lume.app.data.prefs.NovelTheme
import com.lume.app.domain.Chapter
import com.lume.app.domain.ChapterNeighbours
import com.lume.app.domain.CloudflareException
import com.lume.app.domain.chapterBranches
import com.lume.app.domain.chapterNeighbours
import com.lume.app.domain.chapterCopies
import com.lume.app.domain.inReadingOrder
import com.lume.app.readaloud.ReadAloud
import com.lume.app.readaloud.ReadAloudState
import com.lume.app.readaloud.ReadAloudStatus
import com.lume.app.data.novel.NovelBlock
import com.lume.app.data.novel.TextCleanup
import com.lume.app.data.novel.TextCleanupPreset
import com.lume.app.data.novel.TextCleanupRule
import com.lume.app.data.novel.TextCleanupStore
import com.lume.app.translate.ReaderTranslation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import com.lume.app.data.db.GLOSSARY_CONFIRMED
import com.lume.app.data.db.GlossaryTermEntity
import com.lume.app.data.db.SavedWordEntity
import com.lume.app.domain.WordStudy
import com.lume.app.translate.TranslationEngine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Everything the text reader knows lives here; `NovelReaderScreen` only draws it.
 *
 * Position is a [NovelAnchor] (chapter, block, fraction of the block). It is kept in
 * [SavedStateHandle] (so after process death the reader reopens where you were, not at the route's
 * chapter), saved to Room 400 ms after scrolling stops, and flushed on stop and when the reader
 * closes, in a scope that outlives the screen. Same shape as the comics reader.
 */
@OptIn(FlowPreview::class)
class NovelReaderViewModel(
    private val app: AppContainer,
    val sourceId: String,
    val titleId: String,
    routeChapterId: String,
    /** Explicit target block (Continue, bookmark); null = resume this chapter's own progress. */
    routeBlock: Int?,
    routeOffset: Float?,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val dao = app.dao

    /** Chapters, text and saved progress, shared with read aloud. */
    private val book = NovelBook(app, sourceId, titleId)

    // ---- Title ----------------------------------------------------------------------------
    var titleName by mutableStateOf("")
        private set

    /** Reading order (oldest to newest). */
    var chapters by mutableStateOf<List<Chapter>>(emptyList())
        private set

    /** Every copy of every chapter (all teams), for switching translation. */
    private val allCopies: List<Chapter> get() = book.allCopies

    /** The current chapter's copies across teams and linked sources (empty when there is only one). */
    var translations by mutableStateOf<List<Chapter>>(emptyList())
        private set

    /** True when the main source has multiple real translation teams. */
    val hasMultipleTeams: Boolean
        get() = chapterBranches(allCopies).isNotEmpty()

    /** Set when a chapter loaded from a fallback source after its own failed. */
    var fallbackNotice by mutableStateOf<String?>(null)
        private set

    fun clearFallbackNotice() {
        fallbackNotice = null
    }

    // ---- Load state -----------------------------------------------------------------------
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var loaded: List<LoadedNovelChapter> = emptyList()
    private var displayLoaded: List<LoadedNovelChapter> = emptyList()

    /** Illustrations across the currently loaded chapters, in reading order. */
    internal var illustrations by mutableStateOf<List<NovelIllustration>>(emptyList())
        private set

    val cleanupTitleKey: String = "$sourceId:$titleId"
    val cleanupStore: TextCleanupStore = TextCleanupStore(
        app.app.filesDir.resolve("text_cleanup_rules.json"),
        initialRules = emptyList(),
    )

    init {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { cleanupStore.reload() }
            if (loaded.isNotEmpty() && cleanupStore.rules.value.any { it.enabled }) {
                items = buildItems()
                textVersion++
            }
        }
    }

    /** The rows of the list: every loaded chapter's title and blocks. */
    var items by mutableStateOf<List<NovelItem>>(emptyList())
        private set

    private fun buildItems(): List<NovelItem> {
        illustrations = collectIllustrations(loaded)
        val rules = cleanupStore.rules.value
        displayLoaded = if (rules.none { it.enabled }) loaded else loaded.map { lc ->
            val aligned = TextCleanup.applyAligned(lc.blocks, rules, cleanupTitleKey)
            val cleaned = aligned.map { it ?: NovelBlock.Paragraph(emptyList()) }
            LoadedNovelChapter(lc.chapter, cleaned, lc.original, lc.translatedTitle)
        }
        return buildNovelItems(displayLoaded, settings.showChapterTitle)
    }

    private fun updateCleanup(action: () -> Unit) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { action() }
            items = buildItems()
            textVersion++
        }
    }

    fun addCleanupRule(rule: TextCleanupRule) = updateCleanup { cleanupStore.add(rule) }

    fun addCleanupPreset(preset: TextCleanupPreset) = updateCleanup { cleanupStore.addAll(TextCleanup.presetRules(preset)) }

    fun toggleCleanupRule(id: String) = updateCleanup { cleanupStore.toggle(id) }

    fun deleteCleanupRule(id: String) = updateCleanup { cleanupStore.delete(id) }

    /**
     * Changes whenever the list is rebuilt from scratch (first load, retry, another chapter). The
     * screen keys its list state on it and restores to [anchor] once per session. Appending the
     * next chapter keeps the session.
     */
    var session by mutableIntStateOf(0)
        private set

    // ---- Position -------------------------------------------------------------------------
    /** Latest position. Not snapshot state on purpose: it changes every scroll frame. */
    var anchor: NovelAnchor = NovelAnchor(routeChapterId, routeBlock ?: 0, routeOffset ?: 0f)
        private set
    var currentChapterId by mutableStateOf(routeChapterId)
        private set
    var currentBlock by mutableIntStateOf(0)
        private set

    /** The end of the current chapter is on screen. */
    var atChapterEnd by mutableStateOf(false)
        private set

    val currentChapter: Chapter?
        get() = chapters.firstOrNull { it.id == currentChapterId }
    val currentChapterTitle: String
        get() = loaded.firstOrNull { it.chapter.id == currentChapterId }?.let { it.translatedTitle ?: it.chapter.title }
            ?: currentChapter?.title.orEmpty()
    val currentBlockCount: Int
        get() = displayLoaded.firstOrNull { it.chapter.id == currentChapterId }?.blocks?.size ?: 0
    val neighbours: ChapterNeighbours
        get() = chapterNeighbours(chapters, currentChapterId)

    /** Progress through the current chapter, 0..100. */
    val percent: Int
        get() = if (atChapterEnd) 100 else chapterPercent(currentBlock, anchor.fraction, currentBlockCount)

    /** Estimated reading minutes left in the current chapter, or null when unknown. */
    val remainingMinutes: Int?
        get() {
            val blocks = displayLoaded.firstOrNull { it.chapter.id == currentChapterId }?.blocks ?: return null
            return remainingReadingMinutes(blocks, currentBlock, anchor.fraction, atChapterEnd)
        }

    /** Overall book position as (1-based chapter index, total chapters), or null for a single chapter. */
    val bookChapterPosition: Pair<Int, Int>?
        get() {
            if (chapters.size <= 1) return null
            val idx = chapters.indexOfFirst { it.id == currentChapterId }
            return if (idx < 0) null else (idx + 1) to chapters.size
        }

    /** Overall book progress 0..100, or null for a single chapter. */
    val bookPercent: Int?
        get() {
            val idx = chapters.indexOfFirst { it.id == currentChapterId }
            return bookProgressPercent(idx, chapters.size, percent)
        }

    // ---- Settings -------------------------------------------------------------------------
    /** Read once; after that only the sheet changes it, so a DataStore round trip can't snap a slider back. */
    private var globalSettings = app.prefs.novelReaderSettings.value.let { saved ->
        val fresh = saved.withFreshBrightness(app.prefs.novelBrightnessUsedAt.value, System.currentTimeMillis())
        if (fresh.brightness != saved.brightness) {
            viewModelScope.launch { app.prefs.setNovelReaderSettings(fresh) }
        }
        fresh
    }

    /** The global settings with this title's text size, theme and page mode overrides applied. */
    var settings by mutableStateOf(globalSettings)
        private set

    /** When the reader last went to the background, used to reset stale custom brightness on return. */
    private var pausedAt = 0L

    /** "Save for this title" is on: size, theme and page mode edits go to this title, not the defaults. */
    var saveForTitle by mutableStateOf(false)
        private set

    /** The sheet changed something; the title's saved overrides, read late, must not undo it. */
    private var settingsTouched = false

    /** Title override writes, one at a time in the order they were made. */
    private val titleWrites = Mutex()

    private suspend fun initSettings() {
        val prefs = dao.getTitlePrefs(sourceId, titleId) ?: return
        if (settingsTouched) return
        if (prefs.novelFontSize == null && prefs.novelTheme == null && prefs.novelPaged == null) return
        saveForTitle = true
        settings = settings.withTitleOverrides(prefs).clamped()
    }

    private fun NovelReaderSettings.withTitleOverrides(prefs: TitlePrefsEntity) = copy(
        fontSize = prefs.novelFontSize ?: fontSize,
        theme = prefs.novelTheme?.let { NovelTheme.entries.getOrNull(it) } ?: theme,
        paged = prefs.novelPaged ?: paged,
    )

    /** These settings with the global size, theme and page mode back in: what a title override leaves untouched globally. */
    private fun NovelReaderSettings.keepingGlobalTitleFields() = copy(
        fontSize = globalSettings.fontSize,
        theme = globalSettings.theme,
        paged = globalSettings.paged,
    )

    private fun saveTitleOverrides(s: NovelReaderSettings?) {
        viewModelScope.launch {
            titleWrites.withLock {
                val base = dao.getTitlePrefs(sourceId, titleId)
                if (base == null && s == null) return@withLock
                val row = base ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                dao.upsertTitlePrefs(
                    row.copy(novelFontSize = s?.fontSize, novelTheme = s?.theme?.ordinal, novelPaged = s?.paged),
                )
            }
        }
    }

    /** Live edit from the sheet (slider drag); [commit] also writes it as the new default (or title override). */
    fun updateSettings(next: NovelReaderSettings, commit: Boolean) {
        val clean = next.clamped()
        settingsTouched = true
        applySettings(clean)
        if (!commit) return
        if (saveForTitle) {
            globalSettings = clean.keepingGlobalTitleFields()
            saveTitleOverrides(clean)
        } else {
            globalSettings = clean
        }
        val global = globalSettings
        viewModelScope.launch { app.prefs.setNovelReaderSettings(global) }
    }

    /** Switch "Save for this title": keeps the current size, theme and page mode for it, or drops them. */
    fun changeSaveForTitle(on: Boolean) {
        if (on == saveForTitle) return
        settingsTouched = true
        saveForTitle = on
        if (on) {
            saveTitleOverrides(settings)
        } else {
            settings = settings.keepingGlobalTitleFields()
            saveTitleOverrides(null)
        }
    }

    /** Every text reader setting back to its default, saved; this title's overrides are dropped too. */
    fun resetSettings() {
        settingsTouched = true
        saveForTitle = false
        saveTitleOverrides(null)
        globalSettings = NovelReaderSettings()
        applySettings(globalSettings)
        viewModelScope.launch { app.prefs.setNovelReaderSettings(NovelReaderSettings()) }
    }

    /** Shows [next]; the title rows come or go with it, and the paged reader finds its page again. */
    private fun applySettings(next: NovelReaderSettings) {
        val titlesChanged = next.showChapterTitle != settings.showChapterTitle
        val preloadChanged = next.preloadChapters != settings.preloadChapters
        settings = next
        if (titlesChanged && loaded.isNotEmpty()) {
            items = buildItems()
            textVersion++
        }
        if (preloadChanged && loaded.isNotEmpty()) preloadChaptersAhead(force = true)
    }

    // ---- Read aloud state (declared before init, whose collector sets it at once) --------

    /** Read aloud of this title, or null when it is off or reading another title. */
    var readAloud by mutableStateOf<ReadAloudState?>(null)
        private set

    /** The list keeps the spoken sentence in view; off once the reader scrolls away by hand. */
    var followVoice by mutableStateOf(true)
        private set

    // ---- Translation (declared before init, which starts it) -----------------------------

    /** Translation for this title; inert when off. */
    val translation = ReaderTranslation(app, viewModelScope, sourceId, titleId) { chapterId, blocks, original, translatedTitle ->
        replaceBlocks(chapterId, blocks, original, translatedTitle)
    }.also { t -> t.chapterOrder = { chapterOrder() } }

    private var cachedOrderChapters: List<Chapter> = emptyList()
    private var cachedOrderMap: Map<String, Int> = emptyMap()

    /** The title's chapters by id, to their place in reading order (cached per chapter list). */
    private fun chapterOrder(): Map<String, Int> {
        val current = chapters
        if (current !== cachedOrderChapters) {
            cachedOrderChapters = current
            cachedOrderMap = chapterOrderMap(current)
        }
        return cachedOrderMap
    }

    /** A chapter's text changed in place (translated, or back to the original): same blocks, new words. */
    private fun replaceBlocks(chapterId: String, blocks: List<NovelBlock>, original: List<NovelBlock>?, translatedTitle: String?) {
        val i = loaded.indexOfFirst { it.chapter.id == chapterId }
        if (i < 0 || loaded[i].let { (it.original ?: it.blocks).size } != blocks.size) return
        loaded = loaded.toMutableList().also { it[i] = LoadedNovelChapter(it[i].chapter, blocks, original, translatedTitle) }
        items = buildItems()
        textVersion++
    }

    /** Bumped when text changes in place (a translation batch): the paged reader re-finds its page. */
    var textVersion by mutableIntStateOf(0)
        private set

    // ---- Saving ---------------------------------------------------------------------------
    private val pendingSave = MutableStateFlow<NovelAnchor?>(null)
    private var dirty = false
    private val markedRead = HashSet<String>()
    private val appendMutex = Mutex()
    private var appendFailedFor: String? = null
    private var appendFailedAt = 0L
    private var loadJob: Job? = null
    private val routeHasTarget = routeBlock != null

    init {
        // Back from process death: the chapter and spot you were really in.
        val savedChapter = savedState.get<String>(KEY_CHAPTER)
        if (savedChapter != null) {
            anchor = NovelAnchor(
                savedChapter,
                savedState.get<Int>(KEY_BLOCK) ?: 0,
                savedState.get<Float>(KEY_FRACTION) ?: 0f,
            )
        }
        currentChapterId = anchor.chapterId
        viewModelScope.launch { initSettings() }
        viewModelScope.launch {
            pendingSave.filterNotNull().debounce(SAVE_DEBOUNCE_MS).collect { persist(it) }
        }
        // A solved Cloudflare check / reconnect while the error screen is up: try again.
        viewModelScope.launch {
            app.http.networkEpoch.drop(1).collect { if (error != null) reload() }
        }
        // Read aloud of this title: its state for the screen, and its chapter in the list.
        viewModelScope.launch {
            ReadAloud.state.collect { s ->
                val mine = s?.takeIf { it.isFor(sourceId, titleId) }
                readAloud = mine
                if (mine != null && followVoice) followChapter(mine)
            }
        }
        translation.currentChapterId = anchor.chapterId
        translation.start(loaded = { loaded }, anchorBlock = { anchor.block })
        book.listeningTransform = translation::forListening
        load(anchor, explicit = savedChapter != null || routeHasTarget, opening = true)
    }

    // ---- Read aloud -----------------------------------------------------------------------

    /** The sentence being read, for the highlight; null on the chapter title or a pause. */
    internal val spoken: SpokenRange?
        get() = readAloud?.takeIf { it.block >= 0 && it.end > it.start }?.let { SpokenRange(it.chapterId, it.block, it.start, it.end) }

    /** Starts reading aloud from the text at the top of the screen. */
    fun startReadAloud(context: Context) {
        val lc = loaded.firstOrNull { it.chapter.id == anchor.chapterId } ?: return
        flush()
        followVoice = true
        ReadAloud.start(context, app, book, chapters, lc, anchor)
    }

    fun changeFollowVoice(on: Boolean) {
        if (on == followVoice) return
        followVoice = on
        readAloud?.let { if (on) followChapter(it) }
    }

    /** The voice went on into a chapter the list doesn't have: open it there. */
    private fun followChapter(s: ReadAloudState) {
        if (loading || loadJob?.isActive == true) return
        if (loaded.any { it.chapter.id == s.chapterId }) return
        if (chapters.none { it.id == s.chapterId }) return
        load(NovelAnchor(s.chapterId, s.block.coerceAtLeast(0), 0f), explicit = true)
    }

    /** Read aloud is playing this title, so it keeps the progress, not the scrolling. */
    private fun readAloudKeepsProgress(): Boolean =
        ReadAloud.state.value?.let { it.isFor(sourceId, titleId) && it.status != ReadAloudStatus.Paused } == true

    // ---- Loading --------------------------------------------------------------------------

    fun retry() = reload()

    private fun reload() = load(anchor, explicit = true)

    /**
     * Opens [target]'s chapter as a fresh list. When [explicit] is false the chapter's own saved
     * position is used, unless that chapter was finished (then it starts from the top). [opening] is
     * the reader's first load (from Continue reading, the title or the chapter list): only then can
     * a "Previously…" recap show.
     */
    private fun load(target: NovelAnchor, explicit: Boolean, opening: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loading = loaded.isEmpty()
            error = null
            runCatching {
                // Before anything is saved for this visit: when the title was last read, for the recap.
                val lastRead = if (opening) dao.getProgress(sourceId, titleId)?.updatedAt else null
                if (chapters.isEmpty()) loadTitle()
                val ch = chapters.firstOrNull { it.id == target.chapterId }
                    ?: error(appString(R.string.error_chapter_not_found))
                val chapter = book.loadChapter(ch) { fallbackSourceName ->
                    fallbackNotice = appString(R.string.reader_loaded_from, fallbackSourceName)
                }
                if (chapter.blocks.isEmpty()) error(appString(R.string.novel_no_text))
                val saved = book.chapterProgress(ch.id)
                val start = when {
                    explicit -> target.copy(chapterId = ch.id)
                    saved != null && !saved.completed -> NovelAnchor(ch.id, saved.pageIndex, saved.pageOffset)
                    else -> NovelAnchor(ch.id, 0, 0f)
                }
                Triple(chapter, start.copy(block = start.block.coerceIn(0, chapter.blocks.size - 1)), lastRead)
            }.onSuccess { (first, start, lastRead) ->
                dismissRecap()
                translation.onListReset()
                loaded = listOf(first)
                items = buildItems()
                anchor = start
                currentChapterId = start.chapterId
                refreshCodexMatcher()
                translation.currentChapterId = start.chapterId
                translation.onChapterLoaded(first)
                translations = chapterCopies(allCopies, first.chapter)
                currentBlock = start.block
                atChapterEnd = false
                appendFailedFor = null
                session++
                loading = false
                if (items.size - 1 - novelItemIndex(items, start) <= APPEND_WHEN_REMAINING) appendNextChapter()
                preloadChaptersAhead(force = true)
                if (lastRead != null) viewModelScope.launch { runCatching { buildRecap(first, start, lastRead) } }
            }.onFailure { e ->
                if (e is CancellationException) throw e
                loading = false
                if (e is CloudflareException) {
                    app.http.requestChallenge(e.uri)
                    error = appString(R.string.error_cloudflare_needed)
                } else {
                    app.errorLog.record(sourceId, e)
                    error = e.userMessage()
                }
            }
        }
    }

    private suspend fun loadTitle() {
        val list = book.loadTitle(currentChapterId)
        titleName = book.titleName
        chapters = list
    }

    /** The title's cover, for read aloud's notification. */
    val coverUrl: String? get() = book.coverUrl

    /** Appends [next] after [lastId] inside [appendMutex]; returns false if loading failed. */
    private suspend fun appendLocked(forSession: Int, lastId: String, next: Chapter): Boolean =
        appendMutex.withLock {
            if (forSession != session || loaded.lastOrNull()?.chapter?.id != lastId) return@withLock true
            runCatching { book.loadChapter(next) }
                .onSuccess { chapter ->
                    if (forSession != session) return@onSuccess
                    loaded = loaded + chapter
                    items = buildItems()
                    translation.onChapterLoaded(chapter)
                }
                .onFailure { e ->
                    if (e is CancellationException) throw e
                    // Not shown: the reader asks again after the next scroll step; the chapter
                    // buttons still work.
                    appendFailedFor = next.id
                    appendFailedAt = System.currentTimeMillis()
                }
                .isSuccess
        }

    /** Adds the chapter after the last loaded one to the list (no-op at the end or while one loads). */
    private fun appendNextChapter() {
        val last = loaded.lastOrNull()?.chapter ?: return
        val next = chapterNeighbours(chapters, last.id).next ?: return
        if (appendFailedFor == next.id && System.currentTimeMillis() - appendFailedAt < APPEND_RETRY_MS) return
        val forSession = session
        viewModelScope.launch { appendLocked(forSession, last.id, next) }
    }

    private var preloadJob: Job? = null

    /**
     * Loads up to [NovelReaderSettings.preloadChapters] chapters after the current one into
     * [loaded] in reading order, paced gently so sites aren't hammered.
     */
    private fun preloadChaptersAhead(force: Boolean = false) {
        val count = settings.preloadChapters
        if (count <= 0) {
            preloadJob?.cancel()
            preloadJob = null
            return
        }
        if (!force && preloadJob?.isActive == true) return
        val forSession = session
        preloadJob?.cancel()
        preloadJob = viewModelScope.launch {
            while (forSession == session) {
                val curIdx = chapters.indexOfFirst { it.id == currentChapterId }
                if (curIdx < 0) return@launch
                val last = loaded.lastOrNull()?.chapter ?: return@launch
                val lastIdx = chapters.indexOfFirst { it.id == last.id }
                if (lastIdx < 0 || lastIdx >= curIdx + count) return@launch
                val next = chapterNeighbours(chapters, last.id).next ?: return@launch
                if (appendFailedFor == next.id && System.currentTimeMillis() - appendFailedAt < APPEND_RETRY_MS) return@launch
                kotlinx.coroutines.delay(PRELOAD_DELAY_MS)
                if (!appendLocked(forSession, last.id, next)) return@launch
            }
        }
    }

    // ---- Position -------------------------------------------------------------------------

    /**
     * Called by the screen when the visible position changes (never while it is restoring), tagged
     * with the [session] its list was built for. [lastVisibleIndex] is the last row on screen: it
     * says which chapter ends are in view and when the next chapter is due.
     */
    fun onPosition(forSession: Int, next: NovelAnchor, lastVisibleIndex: Int) {
        // A list from a previous session (being torn down) must not move the new position.
        if (forSession != session) return
        val chapterChanged = next.chapterId != anchor.chapterId
        anchor = next
        dirty = true
        if (chapterChanged) {
            currentChapterId = next.chapterId
            refreshCodexMatcher()
            translation.onCurrentChapterChanged(next.chapterId)
            translations = currentChapter?.let { chapterCopies(allCopies, it) }.orEmpty()
            preloadChaptersAhead()
        }
        if (currentBlock != next.block) currentBlock = next.block
        pendingSave.value = next
        book.recorder.track(next.chapterId, next.block)

        // A chapter counts as read once its last row is on screen; every chapter before the one
        // you are in has been scrolled through.
        val order = loaded.indexOfFirst { it.chapter.id == next.chapterId }
        val done = buildSet {
            loaded.forEachIndexed { i, lc ->
                if (i < order || chapterEndIndex(items, lc.chapter.id) <= lastVisibleIndex) add(lc.chapter.id)
            }
        }
        atChapterEnd = next.chapterId in done && chapterEndIndex(items, next.chapterId) <= lastVisibleIndex
        done.forEach(::markFinished)

        if (items.size - 1 - lastVisibleIndex <= APPEND_WHEN_REMAINING) appendNextChapter()
    }

    // ---- Story lookup and recap -----------------------------------------------------------

    private val storyLookup = StoryLookup(app, book.storyIndex)

    /** The lookup sheet: null while closed. */
    var lookupState by mutableStateOf<LookupState?>(null)
        private set

    /** Matcher for visible codex entries (names, aliases, glossary links) used to subtly highlight text. */
    var codexMatcher by mutableStateOf<CodexMatcher?>(null)
        private set

    private var allCodexEntries: List<CodexEntryWithAliases> = emptyList()
    private var allGlossaryTerms: List<com.lume.app.data.db.GlossaryTermEntity> = emptyList()
    private var codexMatcherJob: Job? = null

    private fun refreshCodexMatcher() {
        val entries = allCodexEntries
        val glossary = allGlossaryTerms
        val chId = currentChapterId
        val chList = chapters
        codexMatcherJob?.cancel()
        if (entries.isEmpty()) {
            codexMatcher = null
            return
        }
        codexMatcherJob = viewModelScope.launch {
            val built = withContext(Dispatchers.Default) {
                val visible = if (chList.isEmpty()) {
                    entries
                } else {
                    val order = chapterOrderMap(chList)
                    val cur = order[chId]
                    if (cur == null) entries else entries.filter { entryVisible(it.entry, order, cur) }
                }
                if (visible.isEmpty()) null else CodexMatcher(visible, glossary)
            }
            codexMatcher = built
        }
    }

    init {
        viewModelScope.launch {
            combine(
                dao.codexFor(sourceId, titleId),
                dao.glossary(sourceId, titleId),
            ) { codex, glossary -> codex to glossary }
                .collect { (codex, glossary) ->
                    allCodexEntries = codex
                    allGlossaryTerms = glossary
                    refreshCodexMatcher()
                }
        }
    }

    /**
     * Short-tap on a highlighted codex term: opens the lookup sheet for that codex entry and
     * returns true. Returns false when the tap didn't land on a codex term so normal tap zones run.
     */
    fun tapCodexTerm(chapterId: String, block: Int, offset: Int?): Boolean {
        if (!settings.codexHighlights || offset == null) return false
        val matcher = codexMatcher ?: return false
        val lc = displayLoaded.firstOrNull { it.chapter.id == chapterId }
            ?: loaded.firstOrNull { it.chapter.id == chapterId }
            ?: return false
        val shown = lc.blocks.getOrNull(block)?.originalText() ?: return false
        val hit = matcher.matchAt(shown, offset) ?: return false
        val original = lc.original?.getOrNull(block)?.originalText()
        lookupJob?.cancel()
        lookupAnchor = NovelAnchor(chapterId, block, 0f)
        lookupShownTranslated = original != null
        startWord(hit.name, WordStudy.sentenceAt(shown, offset))
        lookupJob = viewModelScope.launch { search(hit.name, original) }
        return true
    }

    /** Where the pressed paragraph is: mentions after it are left out of the lookup. */
    private var lookupAnchor: NovelAnchor = anchor
    private var lookupJob: Job? = null

    /**
     * Opens the lookup for the word at [offset] of the pressed block's shown text. When no word
     * can be made out, [onNoTerm] gets the paragraph's original (only for a translated block), so
     * the long press still shows what it used to.
     */
    fun lookup(chapterId: String, block: Int, offset: Int?, onNoTerm: (String) -> Unit) {
        val lc = displayLoaded.firstOrNull { it.chapter.id == chapterId }
            ?: loaded.firstOrNull { it.chapter.id == chapterId }
        val shown = lc?.blocks?.getOrNull(block)?.originalText()
        val original = lc?.original?.getOrNull(block)?.originalText()
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            val term = if (shown != null && offset != null) {
                val known = knownTerms(dao.glossaryOnce(sourceId, titleId), visibleCodex(chapterId))
                termAt(shown, offset, known)?.let { shown.substring(it.first, it.last + 1) }
            } else {
                null
            }
            if (term == null) {
                original?.let(onNoTerm)
                return@launch
            }
            lookupAnchor = NovelAnchor(chapterId, block, 0f)
            lookupShownTranslated = original != null
            startWord(term, WordStudy.sentenceAt(shown!!, offset!!))
            search(term, original)
        }
    }

    /** Searches [term] typed into the sheet's field. */
    fun lookupTerm(term: String) {
        val t = term.trim()
        if (t.isEmpty()) return
        lookupJob?.cancel()
        // A typed word keeps the pressed sentence only when it is in it.
        startWord(t, wordPart.sentence.takeIf { it.contains(t, ignoreCase = true) }.orEmpty())
        lookupJob = viewModelScope.launch { search(t, lookupState?.original) }
    }

    // ---- Saved words ---------------------------------------------------------------------

    /** The looked-up word's translation, sentence and saved state, shown in the lookup sheet. */
    var wordPart by mutableStateOf(WordPart())
        private set

    private var wordTerm = ""
    private var lookupShownTranslated = false
    private var wordJob: Job? = null

    /** This title's saved words by lower-case key, each with the spelling it was saved in. */
    private val savedWords: StateFlow<Map<String, String>> = dao.observeSavedWordKeys(sourceId, titleId)
        .map { words -> words.associateBy { it.lowercase() } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    init {
        viewModelScope.launch {
            savedWords.collect { keys -> wordPart = wordPart.copy(saved = wordTerm.lowercase() in keys) }
        }
    }

    private fun startWord(term: String, sentence: String) {
        wordTerm = term
        wordJob?.cancel()
        wordPart = WordPart(translating = true, sentence = sentence, saved = term.lowercase() in savedWords.value)
        wordJob = viewModelScope.launch {
            val engineUsable = translation.engine.let { it != null && it != TranslationEngine.Llm }
            val result = if (engineUsable) translation.translateWord(term, lookupShownTranslated) else null
            wordPart = wordPart.copy(translation = result, translating = false, noEngine = !engineUsable)
        }
    }

    /** Saves the looked-up word to the title's list, or takes it off when it is there. */
    fun toggleSaveWord() {
        val term = wordTerm.trim().takeIf { it.isNotEmpty() } ?: return
        val part = wordPart
        val chapterId = lookupAnchor.chapterId
        viewModelScope.launch {
            val key = term.lowercase()
            if (part.saved) {
                dao.deleteSavedWord(sourceId, titleId, savedWords.value[key] ?: term)
            } else {
                val lang = if (lookupShownTranslated) translation.activeDisplayLang else translation.sourceLanguage
                dao.upsertSavedWord(
                    SavedWordEntity(
                        sourceId = sourceId,
                        titleId = titleId,
                        word = term,
                        lemma = WordStudy.lemma(term, lang),
                        titleName = titleName,
                        chapterId = chapterId,
                        sentence = part.sentence,
                        translation = part.translation,
                        lang = lang,
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }

    private suspend fun search(term: String, original: String?) {
        lookupState = LookupState(term, busy = true, context = null, original = original)
        val result = runCatching {
            // Downloaded chapters that were never opened are indexed first.
            storyLookup.backfill(sourceId, titleId, chapters, lookupAnchor)
            storyLookup.lookup(
                sourceId, titleId, term, chapters, lookupAnchor,
                dao.glossaryOnce(sourceId, titleId), visibleCodex(lookupAnchor.chapterId),
            )
        }.getOrElse { if (it is CancellationException) throw it else null }
        val knowledge = result?.codexEntry?.let { codexKnowledge(it) }
        lookupState = LookupState(term, busy = false, context = result, original = original, knowledge = knowledge)
    }

    private val storyKnowledge = StoryKnowledge(app, sourceId, titleId)

    /** The codex a reader in [chapterId] may see: entries the AI found further on stay hidden. */
    private suspend fun visibleCodex(chapterId: String): List<CodexEntryWithAliases> {
        val order = chapterOrder()
        val cur = order[chapterId] ?: return dao.codexOnce(sourceId, titleId)
        return dao.codexOnce(sourceId, titleId).filter { entryVisible(it.entry, order, cur) }
    }

    /** The AI summary, facts and relations of [entry] that a reader at the lookup spot may see. */
    private suspend fun codexKnowledge(entry: CodexEntryWithAliases): CodexKnowledge {
        val at = lookupAnchor.chapterId
        val e = entry.entry
        val order = chapterOrder()
        val cur = order[at] ?: -1
        val visible = if (cur >= 0) summaryVisible(e, order, cur) else false
        val relations = dao.relationsOf(sourceId, titleId, e.name).filter { cur >= 0 && relationVisible(it, order, cur) }
        val titles = chapters.associate { it.id to it.title.ifBlank { it.number?.let { n -> "#$n" } ?: it.id } }
        val facts = factsBefore(dao.factsFor(sourceId, titleId, entryKeys(entry)), order, at)
        return CodexKnowledge(
            summary = e.summary.takeIf { visible },
            summaryChapter = chapters.firstOrNull { it.id == e.summaryUpToChapterId }?.title?.takeIf { visible },
            summaryHidden = e.summary != null && !visible,
            relations = relations,
            canSummarize = titleAi.aiEnabled && !app.prefs.incognito.value && aiUtilityConfigured,
            facts = facts.map { (titles[it.chapterId] ?: it.chapterId) to it.text },
            foundByAi = e.origin == CODEX_AI,
        )
    }

    /** Writes the looked-up codex entry's AI summary and relations from what was read up to the lookup spot. */
    fun summarizeEntry() {
        val state = lookupState ?: return
        val context = state.context ?: return
        val entry = context.codexEntry ?: return
        if (!titleAi.aiEnabled) return
        val config = AiServices.utilityConfig(app) ?: return
        val current = chapters.firstOrNull { it.id == lookupAnchor.chapterId } ?: return
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            lookupState = state.copy(knowledge = state.knowledge?.copy(busy = true, error = null))
            val error = try {
                storyKnowledge.summarize(
                    AiServices.client(app, config), entry, dao.codexOnce(sourceId, titleId), chapters, current,
                    listOfNotNull(context.firstMention) + context.recentMentions, recapLanguage(), fill = StoryKnowledge.MAX_ON_DEMAND_FILL, ::chapterText,
                )
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
            search(state.term, state.original)
            if (error != null) lookupState = lookupState?.let { it.copy(knowledge = it.knowledge?.copy(error = error)) }
        }
    }

    fun deleteRelation(relation: CodexRelationEntity) {
        val term = lookupState?.term ?: return
        viewModelScope.launch {
            dao.deleteRelation(relation.id)
            lookupTerm(term)
        }
    }

    /** The paragraphs around a mention, for expanding its snippet. */
    suspend fun mentionContext(mention: StoryMention) = storyLookup.context(sourceId, titleId, mention)

    /** Saves (or changes) a codex entry of this title, then looks the term up again so the sheet shows it. */
    fun saveCodex(existing: CodexEntryEntity?, name: String, kind: String, note: String, aliases: List<String>, translation: String = "") {
        val term = lookupState?.term
        viewModelScope.launch {
            saveCodexEntry(dao, sourceId, titleId, existing, name, kind, note, aliases, displayName = translation)
            if (translation.isNotBlank()) {
                dao.upsertGlossaryTerm(
                    GlossaryTermEntity(sourceId, titleId, name, translation.trim(), System.currentTimeMillis(), GLOSSARY_CONFIRMED, kind),
                )
            }
            if (term != null) lookupTerm(name.takeIf { term.equals(existing?.name, true) || existing == null } ?: term)
        }
    }

    fun deleteCodex(entry: CodexEntryEntity) {
        val term = lookupState?.term
        viewModelScope.launch {
            removeCodexEntry(dao, entry)
            if (term != null) lookupTerm(term)
        }
    }

    /** Drops this title's stored text and indexes the chapters on screen again; the rest comes back on the next lookup. */
    fun rebuildIndexForTitle() {
        val state = lookupState ?: return
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            lookupState = state.copy(busy = true)
            runCatching {
                book.storyIndex.clearTitle(sourceId, titleId)
                loaded.forEach { book.storyIndex.index(sourceId, titleId, it) }
            }.onFailure { if (it is CancellationException) throw it }
            search(state.term, state.original)
        }
    }

    fun dismissLookup() {
        lookupJob?.cancel()
        lookupState = null
    }

    // ---- Per-title AI & AI-only recap ------------------------------------------------------

    /** Per-title AI settings (`aiEnabled = false` by default until user opts in). */
    var titleAi by mutableStateOf(TitlePrefsEntity(sourceId = sourceId, titleId = titleId))
        private set

    init {
        viewModelScope.launch {
            dao.observeTitlePrefs(sourceId, titleId).collect { prefs ->
                if (prefs != null) titleAi = prefs
            }
        }
    }

    val aiEnabled: Boolean get() = titleAi.aiEnabled
    val effectiveIndexingMode: String
        get() = if (!titleAi.aiEnabled) STORY_NOTES_OFF else (titleAi.aiIndexingMode ?: app.prefs.storyNotes.value)
    val effectiveRecapChapters: Int
        get() = (titleAi.aiRecapChapters ?: app.prefs.recapChapters.value).coerceIn(1, 20)
    val canShowRecap: Boolean
        get() = titleAi.aiEnabled && titleAi.aiRecapEnabled && !app.prefs.incognito.value
    val aiUtilityConfigured: Boolean
        get() = AiServices.utilityConfig(app) != null

    val indexedChapterCount: StateFlow<Int> = dao.observeDigestedChapterCount(sourceId, titleId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    var indexingProgress by mutableStateOf<Pair<Int, Int>?>(null)
        private set
    var indexingError by mutableStateOf<String?>(null)
        private set
    private var indexingJob: Job? = null

    private fun updateTitleAi(transform: (TitlePrefsEntity) -> TitlePrefsEntity) {
        viewModelScope.launch {
            titleWrites.withLock {
                val base = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                val next = transform(base)
                titleAi = next
                dao.upsertTitlePrefs(next)
            }
        }
    }

    fun setTitleAiEnabled(enabled: Boolean) {
        updateTitleAi { it.copy(aiEnabled = enabled) }
        if (!enabled) dismissRecap()
    }

    fun setTitleIndexingMode(mode: String?) = updateTitleAi { it.copy(aiIndexingMode = mode) }

    fun setTitleRecapEnabled(enabled: Boolean) {
        updateTitleAi { it.copy(aiRecapEnabled = enabled) }
        if (!enabled) dismissRecap()
    }

    fun setTitleRecapChapters(count: Int?) = updateTitleAi { it.copy(aiRecapChapters = count?.coerceIn(1, 20)) }

    fun setTitleGlossaryAuto(enabled: Boolean) = updateTitleAi { it.copy(aiGlossaryAuto = enabled) }

    fun setTitlePretranslateNext(enabled: Boolean) = updateTitleAi { it.copy(aiPretranslateNext = enabled) }

    /** Indexes up to [count] un-indexed chapters before the current reading spot. */
    fun indexRecentChapters(count: Int = effectiveRecapChapters) {
        if (!titleAi.aiEnabled || app.prefs.incognito.value) return
        val config = AiServices.utilityConfig(app) ?: return
        val current = currentChapter ?: return
        val ordered = chapters.inReadingOrder()
        val at = ordered.indexOfFirst { it.id == current.id }
        if (at <= 0) return
        val targets = ordered.subList((at - count.coerceIn(1, 20)).coerceAtLeast(0), at)
        if (targets.isEmpty()) return
        val order = ordered.withIndex().associate { (i, c) -> c.id to i }
        indexingJob?.cancel()
        indexingError = null
        indexingProgress = 0 to targets.size
        indexingJob = viewModelScope.launch {
            try {
                aiRecapper.digests(
                    client = AiServices.client(app, config),
                    chapters = targets,
                    lang = recapLanguage(),
                    order = order,
                    saveCodex = titleAi.aiGlossaryAuto,
                    syncGlossary = titleAi.aiGlossaryAuto,
                    onProgress = { done, total -> indexingProgress = done to total },
                    text = ::chapterText,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                indexingError = e.message ?: e.toString()
            } finally {
                indexingProgress = null
            }
        }
    }

    /** True while the AI recap sheet is open. */
    var recapOpen by mutableStateOf(false)
        private set

    /** Days away when the recap opened by itself after a long break; null otherwise. */
    var recapAwayDays by mutableStateOf<Int?>(null)
        private set

    /** Titles whose recap is neither offered nor opened by itself ("Don't show for this title"). */
    val recapMutedTitles = app.prefs.recapMutedTitles
    val recapTitleKey: String = app.prefs.recapTitleKey(sourceId, titleId)

    fun setRecapMuted(muted: Boolean) {
        viewModelScope.launch { app.prefs.setRecapMuted(sourceId, titleId, muted) }
    }

    fun dismissRecap() {
        recapOpen = false
        recapAwayDays = null
        aiRecapJob?.cancel()
        aiRecap = null
        dismissRecapOffer()
    }

    /** A recap offer ready for a reader back after a break (only when AI recap is enabled for this title). */
    private var offeredRecap: LoadedNovelChapter? = null

    /** True while the "recap?" prompt shows. */
    var recapOffered by mutableStateOf(false)
        private set

    fun dismissRecapOffer() {
        offeredRecap = null
        recapOffered = false
    }

    /** Opens the offered recap and starts its AI summary (only now, so a reader who skips it costs nothing). */
    fun showOfferedRecap() {
        val first = offeredRecap ?: return
        dismissRecapOffer()
        recapOpen = true
        startAiRecap(first, forceRefresh = false)
    }

    /** A recap of the story up to where the reader is now (requires AI enabled for this title). */
    fun recapNow() {
        if (!canShowRecap) return
        val lc = loaded.firstOrNull { it.chapter.id == anchor.chapterId } ?: return
        dismissRecapOffer()
        recapAwayDays = null
        recapOpen = true
        startAiRecap(lc, forceRefresh = false)
    }

    /** Regenerates the AI recap skipping cache. */
    fun refreshRecap() {
        if (!canShowRecap) return
        val lc = loaded.firstOrNull { it.chapter.id == anchor.chapterId } ?: return
        recapOpen = true
        startAiRecap(lc, forceRefresh = true)
    }

    /** Whether the AI recap is on for this title, but no AI service is set up. */
    val aiRecapNeedsSetup: Boolean get() = canShowRecap && !aiUtilityConfigured

    private val aiRecapper = AiRecap(app, sourceId, titleId)

    /** The AI summary shown in the recap sheet; null while closed or unconfigured. */
    var aiRecap by mutableStateOf<AiRecapState?>(null)
        private set
    private var aiRecapJob: Job? = null

    /** The language AI recaps and indexes are written in: the title's translation language, else the app's. */
    private suspend fun recapLanguage(): String =
        dao.getTitlePrefs(sourceId, titleId)?.novelTranslateTo ?: Locale.getDefault().language

    /** A chapter's paragraphs in the original: from the story index, the loaded list, or loaded now. */
    private suspend fun chapterText(chapter: Chapter): List<String>? {
        val stored = dao.chapterBlocks(sourceId, titleId, chapter.id).map { it.text }
        if (stored.isNotEmpty()) return stored
        val lc = loaded.firstOrNull { it.chapter.id == chapter.id }
            ?: runCatching { book.loadChapter(chapter) }.getOrNull()
            ?: return null
        return (lc.original ?: lc.blocks).mapNotNull { it.originalText() }
    }

    /** Starts the AI summary for a reader in [first]. */
    private fun startAiRecap(first: LoadedNovelChapter, forceRefresh: Boolean) {
        if (!canShowRecap) return
        val config = AiServices.utilityConfig(app) ?: return
        val lookback = effectiveRecapChapters
        val autoGlossary = titleAi.aiGlossaryAuto
        aiRecapJob?.cancel()
        aiRecap = AiRecapState.Loading
        aiRecapJob = viewModelScope.launch {
            aiRecap = try {
                aiRecapper.recap(
                    client = AiServices.client(app, config),
                    chapters = chapters,
                    current = first.chapter,
                    lang = recapLanguage(),
                    lookbackChapters = lookback,
                    saveCodex = autoGlossary,
                    syncGlossary = autoGlossary,
                    forceRefresh = forceRefresh,
                    text = ::chapterText,
                )?.let { AiRecapState.Ready(it) }
                    ?: AiRecapState.Failed(appString(R.string.recap_empty))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AiRecapState.Failed(e.message ?: e.toString())
            }
        }
    }

    /**
     * A finished chapter gets its structured index now ("After each chapter") only when AI is
     * enabled for this title.
     */
    private fun digestFinished(chapterId: String) {
        if (effectiveIndexingMode != STORY_NOTES_FINISHED || app.prefs.incognito.value) return
        val config = AiServices.utilityConfig(app) ?: return
        val chapter = chapters.firstOrNull { it.id == chapterId } ?: return
        val lc = loaded.firstOrNull { it.chapter.id == chapterId }
        val order = chapterOrder()
        val autoGlossary = titleAi.aiGlossaryAuto
        app.appScope.launch {
            runCatching {
                aiRecapper.digest(
                    client = AiServices.client(app, config),
                    chapter = chapter,
                    lang = recapLanguage(),
                    order = order,
                    saveCodex = autoGlossary,
                    syncGlossary = autoGlossary,
                ) {
                    lc?.let { (it.original ?: it.blocks).mapNotNull { b -> b.originalText() } } ?: chapterText(chapter)
                }
            }
        }
    }

    /**
     * Offers or auto-opens the AI recap when returning after a break. Never fires when AI recap is
     * off for this title or when no AI service is configured (no raw last-text fallback).
     */
    private suspend fun buildRecap(first: LoadedNovelChapter, start: NovelAnchor, lastRead: Long) {
        val prefs = dao.getTitlePrefs(sourceId, titleId) ?: titleAi
        titleAi = prefs
        if (!prefs.aiEnabled || !prefs.aiRecapEnabled) return
        if (!aiUtilityConfigured) return
        if (app.prefs.incognito.value || recapTitleKey in app.prefs.recapMutedTitles.value) return
        val ordered = chapters.inReadingOrder()
        if (ordered.indexOfFirst { it.id == first.chapter.id } <= 0) return

        val away = System.currentTimeMillis() - lastRead
        val longDays = app.prefs.recapLongBreakDays.value
        val longBreak = longDays > 0 && away >= longDays * MS_PER_DAY
        val hours = app.prefs.recapAfterHours.value
        if (!longBreak && (hours <= 0 || away < hours * MS_PER_HOUR)) return
        if (currentChapterId != start.chapterId) return

        if (longBreak) {
            dismissRecapOffer()
            recapAwayDays = (away / MS_PER_DAY).toInt()
            recapOpen = true
            startAiRecap(first, forceRefresh = false)
        } else {
            offeredRecap = first
            recapOffered = true
        }
    }

    // ---- Reading statistics ---------------------------------------------------------------

    private fun markFinished(chapterId: String) {
        // Incognito: nothing about this reading is kept (read marks, trackers).
        if (app.prefs.incognito.value) return
        if (!markedRead.add(chapterId)) return
        // Left behind at its end: reopening it from the list starts from the top.
        val leftBehind = loaded.firstOrNull { it.chapter.id == chapterId }?.takeIf { it.chapter.id != anchor.chapterId }
        book.markRead(chapterId, chapters, leftBehind)
        digestFinished(chapterId)
    }

    /** Save now, in a scope that survives this ViewModel (Back, stop, process going away). */
    /** Called when the reader goes to the background: records brightness activity and flushes progress. */
    fun onPauseReading(now: Long = System.currentTimeMillis()) {
        if (settings.brightness >= 0f) {
            pausedAt = now
            app.appScope.launch { app.prefs.touchNovelBrightness(now) }
        }
        flush()
    }

    /** Called when the reader returns to the foreground: resets custom brightness after inactivity. */
    fun onResumeReading(now: Long = System.currentTimeMillis()) {
        val leftAt = pausedAt
        pausedAt = 0L
        if (leftAt <= 0L || settings.brightness < 0f) return
        if (!NovelReaderSettings.isBrightnessExpired(leftAt, now)) return
        globalSettings = globalSettings.copy(brightness = NovelReaderSettings.BRIGHTNESS_SYSTEM)
        settings = settings.copy(brightness = NovelReaderSettings.BRIGHTNESS_SYSTEM)
        val global = globalSettings
        viewModelScope.launch { app.prefs.setNovelReaderSettings(global) }
    }

    /** Flushes pending progress immediately (on stop, navigation out, or chapter switch). */
    fun flush() {
        book.recorder.finish()
        if (!dirty) return
        val a = anchor
        val atEnd = atChapterEnd
        savedState[KEY_CHAPTER] = a.chapterId
        savedState[KEY_BLOCK] = a.block
        savedState[KEY_FRACTION] = a.fraction
        if (app.prefs.incognito.value || readAloudKeepsProgress()) {
            dirty = false
            return
        }
        val lc = loaded.firstOrNull { it.chapter.id == a.chapterId } ?: return
        dirty = false
        app.appScope.launch {
            withContext(NonCancellable) {
                book.saveProgress(a, lc, completed = atEnd)
            }
        }
    }

    private suspend fun persist(a: NovelAnchor, atEnd: Boolean = atChapterEnd) {
        dirty = false
        savedState[KEY_CHAPTER] = a.chapterId
        savedState[KEY_BLOCK] = a.block
        savedState[KEY_FRACTION] = a.fraction
        // Incognito: the spot survives rotation (saved state) but never reaches history.
        if (app.prefs.incognito.value) return
        if (readAloudKeepsProgress()) return
        val lc = loaded.firstOrNull { it.chapter.id == a.chapterId } ?: return
        book.saveProgress(a, lc, completed = atEnd)
    }

    // ---- Navigation inside the reader -----------------------------------------------------

    /** Previous / next chapter without leaving the reader. */
    fun goChapter(delta: Int) {
        val next = (if (delta < 0) neighbours.previous else neighbours.next) ?: return
        openChapter(next.id)
    }

    /** Opens [chapterId] from its own saved spot (the top when it was finished). */
    fun openChapter(chapterId: String) {
        flush()
        load(NovelAnchor(chapterId, 0, 0f), explicit = false)
    }

    /**
     * Reads [copy] (another team's translation of the current chapter) from the top, and follows
     * its team from here on: next / previous, and the title's preferred team.
     */
    fun switchTranslation(copy: Chapter) {
        if (copy.id == currentChapterId) return
        flush()
        val branch = copy.branchId
        chapters = book.readingList(branch, copy)
        if (branch != null) {
            viewModelScope.launch {
                titleWrites.withLock {
                    val row = dao.getTitlePrefs(sourceId, titleId) ?: TitlePrefsEntity(sourceId = sourceId, titleId = titleId)
                    dao.upsertTitlePrefs(row.copy(branch = branch))
                }
            }
        }
        load(NovelAnchor(copy.id, 0, 0f), explicit = true)
    }

    override fun onCleared() {
        if (settings.brightness >= 0f) {
            val now = System.currentTimeMillis()
            app.appScope.launch { app.prefs.touchNovelBrightness(now) }
        }
        flush()
        translation.close()
        // "Delete after reading": chapters finished in this session lose their download.
        if (app.prefs.deleteAfterRead.value && markedRead.isNotEmpty()) {
            val finished = markedRead.toList()
            app.appScope.launch(Dispatchers.IO) {
                finished.forEach { id -> runCatching { app.downloads.delete(sourceId, titleId, id) } }
            }
        }
    }

    private companion object {
        const val KEY_CHAPTER = "novel.chapterId"
        const val KEY_BLOCK = "novel.block"
        const val KEY_FRACTION = "novel.fraction"
        const val SAVE_DEBOUNCE_MS = 400L
        const val MS_PER_HOUR = 3_600_000L
        const val MS_PER_DAY = 24 * MS_PER_HOUR

        /** Load the next chapter when this many rows or fewer are left below the screen. */
        const val APPEND_WHEN_REMAINING = 15

        /** After a failed chapter load, wait this long before trying the same chapter again. */
        const val APPEND_RETRY_MS = 10_000L

        /** Polite pause between background chapter preloads so sites aren't hammered. */
        const val PRELOAD_DELAY_MS = 1_200L
    }
}
