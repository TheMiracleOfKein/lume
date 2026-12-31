package com.lume.app.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import com.lume.app.readaloud.textLength
import androidx.compose.material3.ExperimentalMaterial3Api
import com.lume.app.ui.components.LumeBottomSheet
import com.lume.app.ui.components.rememberEasyDismissSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lume.app.readaloud.ReadAloud
import com.lume.app.readaloud.ReadAloudProblem
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.lume.app.LocalAppContainer
import androidx.compose.ui.graphics.ColorFilter
import com.lume.app.ui.components.BrightnessWindowEffect
import com.lume.app.ui.components.ReaderDimOverlay
import com.lume.app.ui.components.ReaderOrientationEffect
import com.lume.app.ui.components.TapZone
import com.lume.app.ui.components.colorFilterLayer
import com.lume.app.ui.components.tapZoneOf
import com.lume.app.ui.components.warmColorMatrix
import com.lume.app.ui.components.ErrorRetryBox
import com.lume.app.ui.components.LoadingBox
import com.lume.app.ui.components.LocalNavExiting
import com.lume.app.domain.LinkedChapterId
import com.lume.app.ui.components.TranslationPickerSheet
import com.lume.app.ui.components.chapterCopyLabel
import com.lume.app.ui.nav.openTitleFromReader
import com.lume.app.ui.theme.AppColors
import com.lume.app.ui.theme.Motion
import androidx.compose.ui.res.stringResource
import com.lume.app.R
import com.lume.app.translate.OriginalDialog
import com.lume.app.translate.TranslateSheet
import com.lume.app.translate.glossaryRoute
import com.lume.app.translate.translationStatusLine
import com.lume.app.ui.nav.Routes
import com.lume.app.ui.screens.settings.SettingsPage
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the list shows right now, for reporting the position. */
private data class Viewport(val index: Int, val offset: Int, val size: Int, val last: Int)

/** Fraction of the viewport a tap on the top or bottom third scrolls. */
private const val TAP_SCROLL_FRACTION = 0.9f

/** Auto-scroll speed in dp per second for each step of [com.lume.app.data.prefs.NovelReaderSettings.autoScrollSpeed]. */
private const val AUTO_SCROLL_DP_PER_STEP = 12f

/** Room for the read aloud panel (its buttons and one line of messages) below the text. */
private val READ_ALOUD_PANEL_SPACE = 112.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NovelReaderScreen(
    nav: NavHostController,
    sourceId: String,
    titleId: String,
    chapterId: String,
    block: Int? = null,
    offset: Float? = null,
) {
    val container = LocalAppContainer.current
    val vm: NovelReaderViewModel = viewModel {
        NovelReaderViewModel(container, sourceId, titleId, chapterId, block, offset, createSavedStateHandle())
    }
    // Leaving the app or the screen: save now instead of waiting for the debounce.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onPauseReading() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onResumeReading() }
    val leave = {
        vm.flush()
        nav.popBackStack()
        Unit
    }

    val settings = vm.settings
    val palette = novelPalette(settings.theme)
    var chromeVisible by rememberSaveable { mutableStateOf(true) }
    // Height of the bottom bar (navigation bar included), for the lines that sit above it.
    var bottomBarHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var chaptersOpen by rememberSaveable { mutableStateOf(false) }
    var translationsOpen by rememberSaveable { mutableStateOf(false) }
    var readAloudOpen by rememberSaveable { mutableStateOf(false) }
    var translateOpen by rememberSaveable { mutableStateOf(false) }
    var titleAiOpen by rememberSaveable { mutableStateOf(false) }
    var galleryOpen by rememberSaveable { mutableStateOf(false) }
    var lightboxIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var cleanupOpen by rememberSaveable { mutableStateOf(false) }
    /** The original shown for a long-pressed translated paragraph. */
    var originalText by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val readAloud = vm.readAloud

    // Reading: the screen stays on, and the system bars hide with the reader's own bars.
    val view = LocalView.current
    DisposableEffect(view, settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    val activity = LocalActivity.current
    ReaderOrientationEffect(activity, settings.orientation)
    val window = activity?.window
    val insetsController = remember(window, view) { window?.let { WindowCompat.getInsetsController(it, view) } }
    val exiting = LocalNavExiting.current
    val lookupOpen = vm.lookupState != null
    val recapOpen = vm.recapOpen
    val hideSystemBars = !chromeVisible && !settingsOpen && !chaptersOpen && !translationsOpen && !readAloudOpen && !translateOpen &&
        !titleAiOpen && !galleryOpen && lightboxIndex == null && !cleanupOpen && !lookupOpen && !recapOpen && originalText == null && !exiting
    LaunchedEffect(insetsController, hideSystemBars) {
        insetsController?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideSystemBars) {
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    DisposableEffect(insetsController) {
        onDispose { insetsController?.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // The reader's own brightness; while the edge is swiped the live value, saved on release.
    var liveBrightness by remember { mutableStateOf<Float?>(null) }
    BrightnessWindowEffect(window,liveBrightness ?: settings.brightness)
    // Auto-scroll (scrolling mode only); read aloud moves the text itself, so it stops this.
    var autoScroll by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(settings.paged, readAloud != null) { if (settings.paged || readAloud != null) autoScroll = false }
    // Volume keys turn the page while no sheet or dialog is open.
    val pageTurns = remember { MutableSharedFlow<Int>(extraBufferCapacity = 4) }
    val focusRequester = remember { FocusRequester() }
    val overlayOpen = settingsOpen || chaptersOpen || translationsOpen || readAloudOpen || translateOpen ||
        titleAiOpen || galleryOpen || lightboxIndex != null || cleanupOpen || lookupOpen || recapOpen || originalText != null
    LaunchedEffect(overlayOpen, vm.loading) {
        if (!overlayOpen && !vm.loading) runCatching { focusRequester.requestFocus() }
    }
    // Status and navigation bar icons follow the reader's colours while reading.
    val darkReader = palette.dark
    DisposableEffect(insetsController, darkReader) {
        val previousStatus = insetsController?.isAppearanceLightStatusBars
        val previousNav = insetsController?.isAppearanceLightNavigationBars
        insetsController?.isAppearanceLightStatusBars = !darkReader
        insetsController?.isAppearanceLightNavigationBars = !darkReader
        onDispose {
            previousStatus?.let { insetsController?.isAppearanceLightStatusBars = it }
            previousNav?.let { insetsController?.isAppearanceLightNavigationBars = it }
        }
    }

    val openTitle = {
        vm.flush()
        nav.openTitleFromReader(sourceId, titleId)
    }
    val readerContext = androidx.compose.ui.platform.LocalContext.current
    val fallbackNotice = vm.fallbackNotice
    LaunchedEffect(fallbackNotice) {
        if (fallbackNotice != null) {
            android.widget.Toast.makeText(readerContext, fallbackNotice, android.widget.Toast.LENGTH_SHORT).show()
            vm.clearFallbackNotice()
        }
    }
    val hasLinkedCopies = remember(vm.translations) { vm.translations.any { LinkedChapterId.isLinked(it.id) } }
    val showTeam = remember(vm.chapters) { vm.hasMultipleTeams }
    val copyLabelOf: (com.lume.app.domain.Chapter) -> String = { ch ->
        chapterCopyLabel(ch, sourceId, { id -> container.sources.sourceById(id)?.manifest?.name ?: id }, hasLinkedCopies, showTeam)
    }
    val topBar = @Composable { modifier: Modifier ->
        NovelTopBar(
            titleName = vm.titleName,
            chapterTitle = vm.currentChapterTitle,
            palette = palette,
            onBack = leave,
            onOpenTitle = openTitle,
            modifier = modifier,
            translation = vm.currentChapter?.takeIf { vm.translations.isNotEmpty() }?.let(copyLabelOf),
            onTranslation = { translationsOpen = true },
            onCodex = { nav.navigate(codexRoute(sourceId, titleId, vm.titleName, chapterId = vm.currentChapterId)) },
            onTranslate = { translateOpen = true },
            translated = vm.translation.activeDisplayLang != null,
            translateStatus = translationStatusLine(vm.translation.progress),
            onRecap = vm::recapNow.takeIf { vm.currentChapter != null && vm.canShowRecap },
            onTitleAi = { titleAiOpen = true },
            aiEnabled = vm.aiEnabled,
            onSavedWords = { nav.navigate(wordsRoute(sourceId, titleId, vm.titleName)) },
            illustrationsCount = vm.illustrations.size,
            onIllustrations = { galleryOpen = true },
            onTextCleanup = { cleanupOpen = true },
        )
    }
    // A long press looks the word up; with no word under it, a translated paragraph shows its original.
    val longPress = { chapterId: String, index: Int, offset: Int? ->
        vm.lookup(chapterId, index, offset) { original -> originalText = original }
    }

    val warmFilter = remember(settings.warmFilter) {
        if (settings.warmFilter) ColorFilter.colorMatrix(warmColorMatrix()) else null
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(palette.background)
            .colorFilterLayer(warmFilter)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (!settings.volumeKeys || overlayOpen) return@onPreviewKeyEvent false
                val delta = when (event.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> 1
                    android.view.KeyEvent.KEYCODE_VOLUME_UP -> -1
                    else -> return@onPreviewKeyEvent false
                }
                // Both down and up are taken, so the system volume doesn't change.
                if (event.type == KeyEventType.KeyDown) pageTurns.tryEmit(delta)
                true
            },
    ) {
        val error = vm.error
        when {
            vm.loading -> {
                LoadingBox()
                topBar(Modifier.align(Alignment.TopCenter))
            }
            error != null -> {
                ErrorRetryBox(message = error, onRetry = vm::retry)
                topBar(Modifier.align(Alignment.TopCenter))
            }
            else -> {
                BrightnessEdge(
                    enabled = settings.brightnessSwipe,
                    brightness = liveBrightness ?: settings.brightness,
                    palette = palette,
                    onLive = { liveBrightness = it },
                    onDone = {
                        vm.updateSettings(vm.settings.copy(brightness = it), commit = true)
                        liveBrightness = null
                    },
                    modifier = Modifier.fillMaxSize(),
                ) {
                    NovelReaderContent(
                        vm = vm,
                        palette = palette,
                        onTapCentre = {
                            // A tap while auto-scrolling pauses it and brings the bars.
                            if (autoScroll) {
                                autoScroll = false
                                chromeVisible = true
                            } else {
                                chromeVisible = !chromeVisible
                            }
                        },
                        onScrolled = { chromeVisible = false },
                        onLongPress = longPress,
                        pageTurns = pageTurns,
                        autoScroll = autoScroll,
                        onAutoScrollStop = { autoScroll = false },
                        onImageClick = { src ->
                            val idx = vm.illustrations.indexOfFirst { it.src == src }
                            if (idx >= 0) lightboxIndex = idx
                        },
                    )
                }
                // Night dimming above the text, below the bars.
                ReaderDimOverlay(settings.dim)
                AnimatedVisibility(
                    visible = chromeVisible,
                    modifier = Modifier.align(Alignment.TopCenter),
                    enter = Motion.barEnterFromTop,
                    exit = Motion.barExitToTop,
                ) {
                    topBar(Modifier)
                }
                // The bottom bar slides on a layer of its own. In the column below, its exit
                // animation kept its space for a moment: the status line showed up above the
                // leaving bar and then dropped. The column now follows the bar's target state.
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = if (chromeVisible) bottomBarHeight else 0.dp),
                ) {
                    // Back after a break: the recap is offered, not pushed; reading on hides the offer.
                    AnimatedVisibility(visible = vm.recapOffered, enter = Motion.barEnterFromBottom, exit = Motion.barExitToBottom) {
                        LaunchedEffect(Unit) {
                            val at = vm.currentBlock
                            snapshotFlow { vm.currentBlock }.first { it != at }
                            vm.dismissRecapOffer()
                        }
                        RecapOffer(
                            palette = palette,
                            onShow = vm::showOfferedRecap,
                            onDismiss = vm::dismissRecapOffer,
                            modifier = if (chromeVisible) {
                                Modifier
                            } else {
                                Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom))
                            },
                        )
                    }
                    // Time, progress and battery while the bars are away (the bottom bar shows progress itself).
                    if (settings.statusLine && !chromeVisible) {
                        NovelStatusLine(
                            percent = vm.percent,
                            palette = palette,
                            remainingMinutes = vm.remainingMinutes,
                            bookChapterPosition = vm.bookChapterPosition,
                            modifier = if (readAloud != null) {
                                Modifier
                            } else {
                                Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom))
                            },
                        )
                    }
                    // Read aloud's controls stay on screen when the bars hide.
                    if (readAloud != null) {
                        ReadAloudPanel(
                            state = readAloud,
                            following = vm.followVoice,
                            palette = palette,
                            onFollow = { vm.changeFollowVoice(true) },
                            onSettings = { readAloudOpen = true },
                            modifier = if (chromeVisible) {
                                Modifier
                            } else {
                                Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Bottom))
                            },
                        )
                    }
                }
                AnimatedVisibility(
                    visible = chromeVisible,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = Motion.barEnterFromBottom,
                    exit = Motion.barExitToBottom,
                ) {
                    Box(Modifier.onSizeChanged { bottomBarHeight = with(density) { it.height.toDp() } }) {
                        NovelBottomBar(
                            percent = vm.percent,
                            hasPrev = vm.neighbours.previous != null,
                            hasNext = vm.neighbours.next != null,
                            palette = palette,
                            onPrev = { vm.goChapter(-1) },
                            onNext = { vm.goChapter(1) },
                            onChapters = { chaptersOpen = true },
                            onSettings = { settingsOpen = true },
                            onReadAloud = {
                                if (readAloud != null) readAloudOpen = true else vm.startReadAloud(context)
                            },
                            autoScroll = autoScroll.takeIf { !settings.paged && readAloud == null },
                            remainingMinutes = vm.remainingMinutes,
                            bookChapterPosition = vm.bookChapterPosition,
                            bookPercent = vm.bookPercent,
                            onToggleAutoScroll = {
                                autoScroll = !autoScroll
                                if (autoScroll) chromeVisible = false
                            },
                        )
                    }
                }
            }
        }
    }

    if (settingsOpen) {
        val sheetState = rememberEasyDismissSheetState()
        LumeBottomSheet(onDismissRequest = { settingsOpen = false }, sheetState = sheetState) {
            NovelReaderSettingsSheet(
                settings = settings,
                onChange = { vm.updateSettings(it, commit = false) },
                onCommit = { vm.updateSettings(it, commit = true) },
                onReset = vm::resetSettings,
                saveForTitle = vm.saveForTitle,
                onSaveForTitleChange = vm::changeSaveForTitle,
            )
        }
    }
    if (chaptersOpen) {
        val sheetState = rememberEasyDismissSheetState()
        LumeBottomSheet(onDismissRequest = { chaptersOpen = false }, sheetState = sheetState) {
            NovelChapterList(
                chapters = vm.chapters,
                currentId = vm.currentChapterId,
                onPick = { picked ->
                    vm.openChapter(picked.id)
                    scope.launch { sheetState.hide() }.invokeOnCompletion { chaptersOpen = false }
                },
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { chaptersOpen = false } },
            )
        }
    }
    if (readAloudOpen && readAloud != null) {
        val sheetState = rememberEasyDismissSheetState()
        val readAloudSettings by container.prefs.readAloudSettings.collectAsStateWithLifecycle()
        LumeBottomSheet(onDismissRequest = { readAloudOpen = false }, sheetState = sheetState) {
            ReadAloudSheet(
                state = readAloud,
                settings = readAloudSettings,
                onSettings = ReadAloud::updateSettings,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { readAloudOpen = false } },
            )
        }
    }
    if (readAloud?.problem == ReadAloudProblem.NoEngine) {
        NoEngineDialog(onDismiss = ReadAloud::stop)
    }
    if (translateOpen) {
        val sheetState = rememberEasyDismissSheetState()
        LumeBottomSheet(onDismissRequest = { translateOpen = false }, sheetState = sheetState) {
            TranslateSheet(
                translation = vm.translation,
                onOpenGlossary = {
                    translateOpen = false
                    nav.navigate(glossaryRoute(sourceId, titleId, vm.titleName))
                },
                onOpenSettings = {
                    translateOpen = false
                    nav.navigate(Routes.settingsPage(SettingsPage.Ai.key))
                },
                onOpenTitleAi = {
                    translateOpen = false
                    titleAiOpen = true
                },
                aiEnabled = vm.aiEnabled,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { translateOpen = false } },
            )
        }
    }
    if (titleAiOpen) {
        val sheetState = rememberEasyDismissSheetState()
        val indexedCount by vm.indexedChapterCount.collectAsStateWithLifecycle()
        LumeBottomSheet(onDismissRequest = { titleAiOpen = false }, sheetState = sheetState) {
            TitleAiSheet(
                vm = vm,
                indexedCount = indexedCount,
                onOpenCodex = {
                    titleAiOpen = false
                    nav.navigate(codexRoute(sourceId, titleId, vm.titleName, chapterId = vm.currentChapterId))
                },
                onOpenTranslate = {
                    titleAiOpen = false
                    translateOpen = true
                },
                onOpenSettings = {
                    titleAiOpen = false
                    nav.navigate(Routes.settingsPage(SettingsPage.Ai.key))
                },
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { titleAiOpen = false } },
            )
        }
    }
    vm.lookupState?.let { state ->
        val sheetState = rememberEasyDismissSheetState()
        LumeBottomSheet(onDismissRequest = vm::dismissLookup, sheetState = sheetState, containerColor = AppColors.surface) {
            LookupSheet(
                state = state,
                onSearch = vm::lookupTerm,
                loadContext = vm::mentionContext,
                onSaveCodex = vm::saveCodex,
                onDeleteCodex = vm::deleteCodex,
                onSummarize = vm::summarizeEntry,
                onDeleteRelation = vm::deleteRelation,
                onShowOriginal = state.original?.let { text ->
                    {
                        vm.dismissLookup()
                        originalText = text
                    }
                },
                onAllEntries = {
                    vm.dismissLookup()
                    nav.navigate(codexRoute(sourceId, titleId, vm.titleName, chapterId = vm.currentChapterId))
                },
                onRebuild = vm::rebuildIndexForTitle,
                word = vm.wordPart,
                onToggleSaveWord = vm::toggleSaveWord,
                onSavedWords = {
                    vm.dismissLookup()
                    nav.navigate(wordsRoute(sourceId, titleId, vm.titleName))
                },
                onPickEngine = {
                    vm.dismissLookup()
                    nav.navigate(Routes.settingsPage(SettingsPage.Ai.key))
                },
            )
        }
    }
    if (vm.recapOpen) {
        val sheetState = rememberEasyDismissSheetState()
        val recapMuted by vm.recapMutedTitles.collectAsStateWithLifecycle()
        // Reading on (the position moved) closes it too.
        LaunchedEffect(vm.recapOpen) {
            val at = vm.currentBlock
            snapshotFlow { vm.currentBlock }.first { it != at }
            vm.dismissRecap()
        }
        LumeBottomSheet(onDismissRequest = vm::dismissRecap, sheetState = sheetState, containerColor = AppColors.surface) {
            RecapSheet(
                ai = vm.aiRecap,
                lookbackChapters = vm.effectiveRecapChapters,
                onContinue = { scope.launch { sheetState.hide() }.invokeOnCompletion { vm.dismissRecap() } },
                onRefresh = vm::refreshRecap,
                onOpenTitleAi = {
                    vm.dismissRecap()
                    titleAiOpen = true
                },
                onSetUpAi = {
                    vm.dismissRecap()
                    nav.navigate(Routes.settingsPage(SettingsPage.Ai.key))
                }.takeIf { vm.aiRecapNeedsSetup },
                awayDays = vm.recapAwayDays,
                muted = vm.recapTitleKey in recapMuted,
                onMutedChange = vm::setRecapMuted,
            )
        }
    }
    originalText?.let { text ->
        OriginalDialog(text = text, onAddTerm = vm.translation::addTerm, onDismiss = { originalText = null })
    }
    if (translationsOpen) {
        TranslationPickerSheet(
            copies = vm.translations,
            currentId = vm.currentChapterId,
            onPick = vm::switchTranslation,
            onDismiss = { translationsOpen = false },
            title = stringResource(if (hasLinkedCopies) R.string.reader_source_or_translation else R.string.reader_translation),
            labelOf = copyLabelOf,
        )
    }
    if (galleryOpen) {
        val sheetState = rememberEasyDismissSheetState()
        LumeBottomSheet(onDismissRequest = { galleryOpen = false }, sheetState = sheetState) {
            IllustrationGallerySheet(
                illustrations = vm.illustrations,
                onOpen = { idx ->
                    galleryOpen = false
                    lightboxIndex = idx
                },
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { galleryOpen = false } },
            )
        }
    }
    lightboxIndex?.let { idx ->
        IllustrationLightboxDialog(
            illustrations = vm.illustrations,
            initialIndex = idx,
            onDismiss = { lightboxIndex = null },
        )
    }
    if (cleanupOpen) {
        val sheetState = rememberEasyDismissSheetState()
        val cleanupRules by vm.cleanupStore.rules.collectAsStateWithLifecycle()
        LumeBottomSheet(onDismissRequest = { cleanupOpen = false }, sheetState = sheetState) {
            TextCleanupSheet(
                rules = cleanupRules,
                titleKey = vm.cleanupTitleKey,
                onAdd = vm::addCleanupRule,
                onAddPreset = vm::addCleanupPreset,
                onToggle = vm::toggleCleanupRule,
                onDelete = vm::deleteCleanupRule,
                onClose = { scope.launch { sheetState.hide() }.invokeOnCompletion { cleanupOpen = false } },
            )
        }
    }
}

/**
 * The text, as pages when that is the setting ([NovelPagedText]), else scrolling with tap zones:
 * the middle toggles the bars, the top and bottom thirds scroll by a screen. Restores the saved position once per [NovelReaderViewModel.session], then reports
 * the position of the first visible row and how far it is scrolled.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun NovelReaderContent(
    vm: NovelReaderViewModel,
    palette: NovelPalette,
    onTapCentre: () -> Unit,
    onScrolled: () -> Unit,
    /** A block was long-pressed (chapter id, block index, character offset in its text or null). */
    onLongPress: (String, Int, Int?) -> Unit = { _, _, _ -> },
    /** Page turns from the volume keys: +1 forward, -1 back. */
    pageTurns: Flow<Int> = emptyFlow(),
    /** Auto-scroll is on (scrolling mode only). */
    autoScroll: Boolean = false,
    onAutoScrollStop: () -> Unit = {},
    onImageClick: ((String) -> Unit)? = null,
) {
    val layouts = remember { NovelTextLayouts() }
    val codexMatcher = if (vm.settings.codexHighlights) vm.codexMatcher else null
    val topPad = WindowInsets.statusBarsIgnoringVisibility.let { with(LocalDensity.current) { it.getTop(this).toDp() } }
    // While reading aloud its panel stays at the bottom: the text ends above it.
    val panelPad = if (vm.readAloud != null) READ_ALOUD_PANEL_SPACE else 0.dp
    val bottomPad = WindowInsets.navigationBarsIgnoringVisibility.let { with(LocalDensity.current) { it.getBottom(this).toDp() } } + panelPad
    if (vm.settings.paged) {
        NovelPagedText(
            vm, palette, topPad, bottomPad,
            onTapCentre = onTapCentre, onTurned = onScrolled, onLongPress = onLongPress,
            onTapCodex = vm::tapCodexTerm, codexMatcher = codexMatcher,
            pageTurns = pageTurns,
            onImageClick = onImageClick,
        )
        return
    }
    val session = vm.session
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var restored by remember(session) { mutableStateOf(false) }

    LaunchedEffect(session, listState) {
        // Restore: the row first, then (once its height is known) the offset inside it.
        val items = vm.items
        val anchor = vm.anchor
        if (items.isNotEmpty()) {
            val index = novelItemIndex(items, anchor).coerceIn(0, items.lastIndex)
            listState.scrollToItem(index)
            if (anchor.fraction > 0f) {
                val size = withTimeoutOrNull(500L) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.size }
                        .filterNotNull()
                        .first()
                }
                if (size != null) listState.scrollToItem(index, restoreOffsetPx(anchor.fraction, size))
            }
        }
        restored = true
        snapshotFlow {
            val info = listState.layoutInfo
            val first = info.visibleItemsInfo.firstOrNull { it.index == listState.firstVisibleItemIndex }
            if (first == null) {
                null
            } else {
                Viewport(first.index, listState.firstVisibleItemScrollOffset, first.size, info.visibleItemsInfo.last().index)
            }
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { v ->
                novelAnchorAt(vm.items, v.index, v.offset, v.size)?.let { vm.onPosition(session, it, v.last) }
            }
    }
    // Reading on (a real scroll, not the restore) puts the bars away.
    LaunchedEffect(session, listState) {
        snapshotFlow { restored && listState.isScrollInProgress }.filter { it }.collect { onScrolled() }
    }
    // Read aloud: the spoken sentence stays in view until the reader scrolls away by hand.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect {
            if (it is DragInteraction.Start && vm.readAloud != null) vm.changeFollowVoice(false)
        }
    }
    LaunchedEffect(session, listState) {
        snapshotFlow { vm.readAloud?.takeIf { restored && vm.followVoice }?.let { SpokenRange(it.chapterId, it.block, it.start, it.end) } }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { followSpoken(listState, vm.items, it) }
    }
    // Volume keys: a screen down or up, like the tap zones.
    val autoScrolling by rememberUpdatedState(autoScroll)
    LaunchedEffect(listState, pageTurns) {
        pageTurns.collect { delta ->
            if (vm.readAloud != null) vm.changeFollowVoice(false)
            val by = delta * listState.layoutInfo.viewportSize.height * TAP_SCROLL_FRACTION
            // An animated jump would cancel the auto-scroll glide (and the glide it), so jump at once then.
            if (autoScrolling) listState.scrollBy(by) else listState.animateScrollBy(by, Motion.medium())
        }
    }
    // Auto-scroll: a steady glide at the set speed; a drag by hand or the end of the text stops it.
    com.lume.app.ui.components.ReaderAutoScrollEffect(
        listState = listState,
        enabled = autoScroll,
        dpPerSecond = { (AUTO_SCROLL_DP_PER_STEP * vm.settings.autoScrollSpeed).toFloat() },
        atEnd = { !listState.canScrollForward && vm.neighbours.next == null },
        onStop = onAutoScrollStop,
    )

    Box(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.displayCutout.union(WindowInsets.navigationBarsIgnoringVisibility).only(WindowInsetsSides.Horizontal),
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onLongPress = { at ->
                        // The list fills this box; item offsets start after its top padding
                        // (viewportStartOffset is minus that padding).
                        val info = listState.layoutInfo
                        val y = at.y.toInt() + info.viewportStartOffset
                        val row = info.visibleItemsInfo.firstOrNull { y in it.offset until it.offset + it.size }
                        val block = row?.let { vm.items.getOrNull(it.index) } as? NovelItem.Block
                        // The word under the finger, from the layout the block reported (null if it has none yet).
                        if (row != null && block != null) onLongPress(block.chapterId, block.index, layouts.offsetAt(block.key, at.x, (y - row.offset).toFloat()))
                    },
                ) { tap ->
                    // Short tap on a highlighted codex term opens its info sheet instead of scrolling/toggling bars.
                    val info = listState.layoutInfo
                    val y = tap.y.toInt() + info.viewportStartOffset
                    val row = info.visibleItemsInfo.firstOrNull { y in it.offset until it.offset + it.size }
                    val block = row?.let { vm.items.getOrNull(it.index) } as? NovelItem.Block
                    if (row != null && block != null) {
                        val offset = layouts.offsetAt(block.key, tap.x, (y - row.offset).toFloat())
                        if (vm.tapCodexTerm(block.chapterId, block.index, offset)) return@detectTapGestures
                    }
                    val zone = tapZoneOf(tap.y, size.height.toFloat(), vm.settings.tapZones)
                    val delta = listState.layoutInfo.viewportSize.height * TAP_SCROLL_FRACTION
                    if (zone != TapZone.Menu && vm.readAloud != null) vm.changeFollowVoice(false)
                    when (zone) {
                        TapZone.Previous -> scope.launch { listState.animateScrollBy(-delta, Motion.medium()) }
                        TapZone.Next -> scope.launch { listState.animateScrollBy(delta, Motion.medium()) }
                        TapZone.Menu -> onTapCentre()
                    }
                }
            },
    ) {
        NovelTextList(
            items = vm.items,
            settings = vm.settings,
            palette = palette,
            listState = listState,
            // Clear the visible top bar (height ~64dp above status bar) at scroll 0% without shifting on chrome toggle.
            contentPadding = PaddingValues(top = topPad + 64.dp, bottom = bottomPad + 48.dp),
            spoken = vm.spoken,
            codexMatcher = codexMatcher,
            layouts = layouts,
            onImageClick = onImageClick,
        )
    }
}

/**
 * Scrolls so the spoken sentence sits in the upper part of the screen; does nothing while it is
 * already well in view, so the text doesn't jump with every sentence.
 */
private suspend fun followSpoken(state: LazyListState, items: List<NovelItem>, spoken: SpokenRange) {
    // A hidden title (or title heading) has no row of its own: follow the chapter's first row.
    val index = items.indexOfFirst { it is NovelItem.Block && it.chapterId == spoken.chapterId && it.index == spoken.block }
        .takeIf { spoken.block >= 0 && it >= 0 } ?: chapterStartIndex(items, spoken.chapterId)
    if (index < 0) return
    val own = (items[index] as? NovelItem.Block)?.takeIf { it.chapterId == spoken.chapterId && it.index == spoken.block }
    val length = own?.block?.textLength() ?: 0
    val fraction = if (length > 0) spoken.start.toFloat() / length else 0f
    fun sentenceY(): Float? {
        val info = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
        return info.offset + fraction * info.size
    }
    val viewport = state.layoutInfo.viewportSize.height.toFloat()
    val y = sentenceY()
    if (y != null && y in viewport * 0.12f..viewport * 0.7f) return
    if (y == null) state.animateScrollToItem(index)
    val target = sentenceY() ?: return
    if (target !in viewport * 0.12f..viewport * 0.7f) state.animateScrollBy(target - viewport * 0.25f, Motion.medium())
}
