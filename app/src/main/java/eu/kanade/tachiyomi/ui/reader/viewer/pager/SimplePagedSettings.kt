package eu.kanade.tachiyomi.ui.reader.viewer.pager

import eu.kanade.tachiyomi.ui.reader.viewer.DualPageSettings

/**
 * Settings only the pager viewers use, all of them part of what the pages are made with.
 */
data class SimplePagedSettings(
    override val dualPageSplit: Boolean,
    override val dualPageInvert: Boolean,
    override val dualPageRotateToFit: Boolean,
    override val dualPageRotateToFitInvert: Boolean,
    // V4.4: 横幅宽图自动适配竖屏（页漫），及适配方式 0=旋转 / 1=拆分
    val autoAdaptWidePagesToPortrait: Boolean,
    val widePageFitMode: Int,
) : DualPageSettings
