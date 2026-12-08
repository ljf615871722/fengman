package eu.kanade.tachiyomi.ui.reader.setting

/**
 * Settings for the reader as a whole and for every viewer alike.
 */
data class GeneralSettings(
    val theme: ReaderPreferences.ReaderTheme,
    val keepScreenOn: Boolean,
    val grayscale: Boolean,
    val invertedColors: Boolean,
    val fullscreen: Boolean,
    val drawUnderCutout: Boolean,
    val longTapEnabled: Boolean,
    val usePageTransitions: Boolean,
    val doubleTapAnimDuration: Int,
    val volumeKeysEnabled: Boolean,
    val volumeKeysInverted: Boolean,
    val alwaysShowChapterTransition: Boolean,
    val navigationOverlayOnStart: Boolean,
    // V4.4: 距章节末尾多少页时预取下一章（默认 5，与上游写死的 5 一致）
    val prefetchDistance: Int,
) {
    val automaticBackground: Boolean
        get() = theme == ReaderPreferences.ReaderTheme.AUTOMATIC
}
