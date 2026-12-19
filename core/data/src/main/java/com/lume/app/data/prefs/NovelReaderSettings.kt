package com.lume.app.data.prefs

/** The typeface family of the text reader. */
enum class NovelFont { Serif, Sans, Mono, System }

/** The reader's colours; [App] follows the app theme, the rest are fixed. */
enum class NovelTheme { App, Light, Sepia, Dark, Black }

/** One-tap lighting presets combining theme, brightness, extra dim and warm filter. */
enum class NovelReadingPreset(
    val theme: NovelTheme,
    val brightness: Float,
    val dim: Float,
    val warmFilter: Boolean,
) {
    Day(theme = NovelTheme.Light, brightness = NovelReaderSettings.BRIGHTNESS_SYSTEM, dim = 0f, warmFilter = false),
    Night(theme = NovelTheme.Dark, brightness = NovelReaderSettings.BRIGHTNESS_SYSTEM, dim = 0f, warmFilter = false),
    Bedtime(theme = NovelTheme.Black, brightness = 0.15f, dim = 0.35f, warmFilter = true),
}

/**
 * How the novel reader lays out text. Every value is kept inside its range by [clamped], so a
 * bad stored value or a restored backup can't break the layout.
 */
data class NovelReaderSettings(
    /** Text size in sp before the system font scale, [FONT_SIZE_RANGE]. */
    val fontSize: Int = 18,
    /** Line height as a multiple of the font size, [LINE_HEIGHT_RANGE]. */
    val lineHeight: Float = 1.5f,
    val font: NovelFont = NovelFont.Serif,
    /** Space left and right of the text in dp, [SIDE_MARGIN_RANGE]. */
    val sideMargin: Int = 20,
    /** Space between paragraphs in dp, [PARAGRAPH_SPACING_RANGE]. */
    val paragraphSpacing: Int = 12,
    val justify: Boolean = false,
    val theme: NovelTheme = NovelTheme.App,
    /** Page by page (turned sideways) instead of one long scroll. */
    val paged: Boolean = false,
    /** The chapter's number and title are shown above its text (the top bar keeps it either way). */
    val showChapterTitle: Boolean = true,
    /** A vertical swipe along the left edge changes the screen brightness. */
    val brightnessSwipe: Boolean = true,
    /** The reader's own screen brightness 0.01..1, or [BRIGHTNESS_SYSTEM] to follow the system. */
    val brightness: Float = BRIGHTNESS_SYSTEM,
    /** The volume keys turn the page (or scroll by a screen). */
    val volumeKeys: Boolean = false,
    /** A small line at the bottom with the time, battery and chapter progress while the bars are hidden. */
    val statusLine: Boolean = true,
    /** First-line indent of paragraphs in em, [PARAGRAPH_INDENT_RANGE]. */
    val paragraphIndent: Int = 0,
    /** Auto-scroll speed step, [AUTO_SCROLL_SPEED_RANGE]. */
    val autoScrollSpeed: Int = 3,
    /** The screen stays on while a chapter is open. */
    val keepScreenOn: Boolean = true,
    /** [ReaderSettings.ORIENTATION_AUTO], [ReaderSettings.ORIENTATION_PORTRAIT] or [ReaderSettings.ORIENTATION_LANDSCAPE]. */
    val orientation: Int = ReaderSettings.ORIENTATION_AUTO,
    /** Tap the top/bottom thirds to scroll (or left/right thirds to turn pages); the middle toggles the bars. */
    val tapZones: Boolean = true,
    /** Extra darkening over the text for night reading, 0 (off) .. [AppPreferences.MAX_DIM]. */
    val dim: Float = 0f,
    /** Less blue light: the whole reader is tinted warm. */
    val warmFilter: Boolean = false,
    /** Imported custom font filename in `filesDir/novel_fonts/`, or null for a built-in [font]. */
    val customFont: String? = null,
    /** Subtly highlight codex terms in text and open their info on short tap. */
    val codexHighlights: Boolean = true,
    /** Whole chapters after the current one loaded ahead while reading, 0 … [ReaderSettings.MAX_PRELOAD_CHAPTERS]. */
    val preloadChapters: Int = 0,
) {
    fun clamped(): NovelReaderSettings = copy(
        fontSize = fontSize.coerceIn(FONT_SIZE_RANGE),
        lineHeight = (Math.round(lineHeight.coerceIn(LINE_HEIGHT_RANGE.start, LINE_HEIGHT_RANGE.endInclusive) * 20) / 20f),
        sideMargin = sideMargin.coerceIn(SIDE_MARGIN_RANGE),
        paragraphSpacing = paragraphSpacing.coerceIn(PARAGRAPH_SPACING_RANGE),
        brightness = if (brightness < 0f || brightness.isNaN()) BRIGHTNESS_SYSTEM else brightness.coerceIn(BRIGHTNESS_MIN, 1f),
        paragraphIndent = paragraphIndent.coerceIn(PARAGRAPH_INDENT_RANGE),
        autoScrollSpeed = autoScrollSpeed.coerceIn(AUTO_SCROLL_SPEED_RANGE),
        orientation = orientation.coerceIn(ReaderSettings.ORIENTATION_AUTO, ReaderSettings.ORIENTATION_LANDSCAPE),
        dim = if (dim.isNaN()) 0f else dim.coerceIn(0f, AppPreferences.MAX_DIM),
        preloadChapters = preloadChapters.coerceIn(0, ReaderSettings.MAX_PRELOAD_CHAPTERS),
    )

    fun applyPreset(preset: NovelReadingPreset): NovelReaderSettings = copy(
        theme = preset.theme,
        brightness = preset.brightness,
        dim = preset.dim,
        warmFilter = preset.warmFilter,
    ).clamped()

    fun matchingPreset(): NovelReadingPreset? = NovelReadingPreset.entries.firstOrNull {
        theme == it.theme && warmFilter == it.warmFilter && kotlin.math.abs(dim - it.dim) < 0.02f
    }

    /** Resets a custom brightness back to system when it has been unused for over [BRIGHTNESS_TIMEOUT_MS]. */
    fun withFreshBrightness(lastUsedAt: Long, now: Long): NovelReaderSettings =
        if (brightness >= 0f && isBrightnessExpired(lastUsedAt, now)) copy(brightness = BRIGHTNESS_SYSTEM) else this

    companion object {
        val FONT_SIZE_RANGE = 14..28
        val LINE_HEIGHT_RANGE = 1.2f..2.0f
        val SIDE_MARGIN_RANGE = 8..48
        val PARAGRAPH_SPACING_RANGE = 0..24
        val PARAGRAPH_INDENT_RANGE = 0..2
        val AUTO_SCROLL_SPEED_RANGE = 1..10
        const val BRIGHTNESS_SYSTEM = -1f
        const val BRIGHTNESS_MIN = 0.01f
        /** Custom novel brightness stays for an hour of inactivity, then resets to system brightness. */
        const val BRIGHTNESS_TIMEOUT_MS = 60 * 60_000L

        fun isBrightnessExpired(lastUsedAt: Long, now: Long): Boolean =
            lastUsedAt <= 0L || now < lastUsedAt || now - lastUsedAt > BRIGHTNESS_TIMEOUT_MS
    }
}
