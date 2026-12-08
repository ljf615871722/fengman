package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import ca.mpreg.webgpuviewer.viewer.ImagePage
import ca.mpreg.webgpuviewer.viewer.ImageViewerContinuous
import ca.mpreg.webgpuviewer.viewer.ImageViewerContinuousState
import ca.mpreg.webgpuviewer.viewer.ImageViewerContinuousState.ContinuousPosition
import eu.kanade.tachiyomi.ui.reader.ReaderActivity
import eu.kanade.tachiyomi.ui.reader.SavedContinuousScroll
import eu.kanade.tachiyomi.ui.reader.model.ReaderPage
import eu.kanade.tachiyomi.ui.reader.model.ViewerChapters
import eu.kanade.tachiyomi.ui.reader.viewer.mouseWheelPaging
import kotlinx.coroutines.launch
import kotlin.math.max

class WebGpuViewerContinuous(activity: ReaderActivity, val useGap: Boolean = false) :
    WebGpuViewer(activity, isReversed = false, isVertical = true, viewerState = ImageViewerContinuousState()) {

    override val isContinuous: Boolean get() = true

    // How many pages the viewport shows depends on the zoom, and a page on screen has to be
    // decoded rather than merely reserved - so the window follows what the last frame reached.
    override val preloadAhead get() = max(3, state.pagesBelow)
    override val preloadBehind get() = max(2, state.pagesAbove)

    override val cacheSize get() = 2 + 2 * max(4, state.pagesAbove + state.pagesBelow)

    private val state get() = viewerState as ImageViewerContinuousState

    @Composable
    override fun Content(modifier: Modifier) {
        ImageViewerContinuous(modifier = modifier.mouseWheelPaging(this), state = state)
    }

    init {
        state.backgroundColor = readerBackgroundColor()

        state.onViewport = { readThrough ->
            val pageChanged = readThrough !== lastReadThrough
            if (pageChanged) {
                lastReadThrough = readThrough
                readThrough?.let { select(it) }
            }

            val page0 = state.getPage(0)
            val edge = (page0 is TransitionPage && page0.prevChapter == null) ||
                (readThrough is TransitionPage && readThrough.nextChapter == null)

            val first = wasAtEdge == null
            val edgeChanged = edge != wasAtEdge
            wasAtEdge = edge
            if (edge) {
                if (edgeChanged) scope.launch { activity.showMenu() }
            } else if (!first && (edgeChanged || pageChanged) && !activity.isScrollingThroughPages) {
                scope.launch { activity.hideMenu() }
            }

            // Record where the viewport is on every scroll frame, so a rotation or a process
            // kill restores it - the standard webtoon viewer records its offset the same way.
            scope.launch { captureScrollPosition() }
        }
    }

    /** Null until the first frame, so opening mid-document neither shows nor hides. */
    @Volatile
    private var wasAtEdge: Boolean? = null

    @Volatile
    private var lastReadThrough: ImagePage? = null

    /**
     * Mark [imagePage] read - its bottom has cleared the viewport, which is later than
     * onPageChange's "top arrived" and the reason this mode selects from here: scrolling up to
     * reveal the page above would otherwise walk progress back past pages still on screen.
     */
    private fun select(imagePage: ImagePage) {
        val page = readerPageFor(imagePage) ?: return
        scope.launch { activity.onPageSelected(page) }
    }

    private fun readerPageFor(imagePage: ImagePage): ReaderPage? {
        // Off the page itself: a transition page is never currentPage (the scroll walk stops
        // before it), so it is the first thing a preload evicts.
        if (imagePage is TransitionPage) return imagePage.prevChapter?.pages?.lastOrNull()

        // Only an image page needs the lookup - nothing on it names its ReaderPage. Evicted
        // means scrolled well clear of, so there is no progress left to report.
        return (viewerPageFor(imagePage) as? ViewerReaderPage)?.page
    }

    override fun setChapters(chapters: ViewerChapters) {
        // Only the first set positions the reader; later ones (chapter changes) keep the page.
        val firstSet = currentPage == null
        super.setChapters(chapters)
        if (!firstSet) return
        if (!activity.viewModel.readerPreferences.saveScrollOffset.get()) return
        val saved = activity.viewModel.savedContinuousScroll ?: return
        val target = (currentPage as? ViewerReaderPage)?.page ?: return
        // The target page is the last selected one; the saved position was measured on the page
        // at the viewport's top, usually the one after it - so when the target is still the
        // selected page, restore that far down it. When the target moved on (e.g. a mode switch
        // after reading ahead in the pager), the saved page is stale: apply the fraction to the
        // target instead, like the standard viewer applies its offset to the reopened page.
        val hint = if (target.index == saved.selectedPageIndex) {
            saved.currentPageIndex - saved.selectedPageIndex
        } else {
            0
        }
        state.restorePosition(
            ContinuousPosition(
                documentY = saved.documentY,
                scale = state.scale,
                offsetX = state.offsetX,
                pageIndexHint = hint,
                fractionWithinPage = saved.fractionWithinPage,
            ),
        )
    }

    /**
     * Records where the viewport is, for [setChapters] to restore - the standard webtoon
     * viewer records the top offset of the last fully visible item on every scroll (see
     * WebtoonViewer.onScrolled), and restores it against the reopened page. The continuous
     * state's savePosition measures the same thing as a fraction down the page at the
     * viewport's top, plus the page it was measured on, so a restore after a mode switch
     * (where the target page moved on) can still land on the right page.
     */
    private fun captureScrollPosition() {
        if (!activity.viewModel.readerPreferences.saveScrollOffset.get()) return
        val currentReader = (currentPage as? ViewerReaderPage)?.page ?: return
        val position = state.savePosition()
        // The page progress reports - the deepest fully read one - is usually the page above
        // the viewport's top; keep both indices so the restore can tell them apart.
        val selectedReader = lastReadThrough?.let { readerPageFor(it) }
            ?.takeIf { it.chapter == currentReader.chapter }
            ?: currentReader
        activity.viewModel.savedContinuousScroll = SavedContinuousScroll(
            documentY = position.documentY,
            fractionWithinPage = position.fractionWithinPage,
            currentPageIndex = currentReader.index,
            selectedPageIndex = selectedReader.index,
        )
    }

    override fun destroy() {
        // Last position first: the viewer is about to go away (mode switch, rotation), and the
        // next one restores from this.
        captureScrollPosition()
        state.onViewport = null
        lastReadThrough = null
        wasAtEdge = null
        super.destroy()
    }

    private fun scrollByHalfPage(direction: Int) {
        state.animateScroll(direction * state.height / 2f)
    }

    override fun moveRight() = scrollByHalfPage(1)

    override fun moveLeft() = scrollByHalfPage(-1)

    override fun moveToPage(page: ReaderPage) {
        super.moveToPage(page)
        wasAtEdge = null
        lastReadThrough = null
        // Also for a jump to the page already showing, which turns nothing to slide in.
        state.resetScroll()
    }

    override fun animateTurn(direction: Int, fromSpread: ImagePage) {
        state.animateSlideIn(direction)
    }
}
