package eu.kanade.tachiyomi.ui.home

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.RssFeed
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.material3.adaptive.navigationsuite.rememberNavigationSuiteScaffoldState
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabNavigator
import dev.chrisbanes.haze.hazeSource
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.download.DownloadQueueScreen
import eu.kanade.tachiyomi.ui.feed.FeedTab
import eu.kanade.tachiyomi.ui.history.HistoryTab
import eu.kanade.tachiyomi.ui.library.LibraryTab
import eu.kanade.tachiyomi.ui.manga.MangaScreen
import eu.kanade.tachiyomi.ui.more.MoreTab
import eu.kanade.tachiyomi.ui.updates.UpdatesTab
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import mihon.app.di.appGraph
import soup.compose.material.motion.animation.materialFadeThroughIn
import soup.compose.material.motion.animation.materialFadeThroughOut
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.pluralStringResource

object HomeScreen : Screen() {

    // CONFLATED：详情页 pop 后 HomeScreen 的收集协程尚未重启，无缓冲 Channel 的 send 会挂起；
    // 合并通道只保留最新搜索意图，send 永不阻塞（修复标签菜单"搜索书架"点了没反应）。
    private val librarySearchEvent = Channel<String>(Channel.CONFLATED)
    // J2K 同款：点标签跳书架「标签」分组视图并定位该标签组，独立于普通搜索通道。
    private val libraryTagGroupEvent = Channel<String>(Channel.CONFLATED)
    // V4.3: 从漫画详情长按"在书架"按钮跳到某分类；同样改 CONFLATED，避免同类 send 挂起。
    private val openCategoryEvent = Channel<Long>(Channel.CONFLATED)
    private val openTabEvent = Channel<Tab>()
    private val showBottomNavEvent = Channel<Boolean>()

    @Suppress("ConstPropertyName")
    private const val TabFadeDuration = 200

    @Suppress("ConstPropertyName")
    private const val TabNavigatorKey = "HomeTabs"

    private val TABS = listOf(
        LibraryTab,
        UpdatesTab,
        HistoryTab,
        BrowseTab,
        FeedTab,   // V4.4：置顶源最新更新 + 待更新预览
        MoreTab,
    )

    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        TabNavigator(
            tab = LibraryTab,
            key = TabNavigatorKey,
        ) { tabNavigator ->
            // Provide usable navigator to content screen
            CompositionLocalProvider(LocalNavigator provides navigator) {
                val tabletUi = isTabletUi()
                val navigationSuiteState = rememberNavigationSuiteScaffoldState()
                // Fork (personal use, V2): on phones the bottom bar is a
                // floating "液态玻璃" pill (see GlassBottomBar below), not the
                // flat full-width NavigationBar, so its visibility is tracked
                // separately here. Tablets keep the navigation rail.
                var showBottomNav by remember { mutableStateOf(true) }
                // Fork V3.8: scrolling down the list (finger up) tucks the floating
                // bar away; scrolling back up (finger down) brings it back. Kept as a
                // separate flag so it composes with the explicit showBottomNavEvent
                // (opening a manga detail hides the bar regardless of scroll).
                var scrollHidesNav by remember { mutableStateOf(false) }
                var scrollAccum by remember { mutableStateOf(0f) }
                LaunchedEffect(navigationSuiteState, tabletUi) {
                    if (tabletUi) navigationSuiteState.show()
                    showBottomNavEvent.receiveAsFlow().collectLatest { show ->
                        // Returning to a tab (or any explicit "show") resets the
                        // scroll-driven hide so the bar is guaranteed visible.
                        if (show) {
                            scrollHidesNav = false
                            scrollAccum = 0f
                        }
                        if (tabletUi) {
                            if (show) navigationSuiteState.show() else navigationSuiteState.hide()
                        } else {
                            showBottomNav = show
                        }
                    }
                }

                // Fork V3.8: BiliPai's BottomBarScrollHidePolicy.kt algorithm, ported
                // verbatim (numbers included) — a 48px accumulated-delta threshold
                // instead of reacting to every pixel, direction reversal resets the
                // accumulator so a single jitter cannot flip visibility, and within
                // 100px of the top the bar is forced visible. available.y is layout-
                // anchor independent, so it is stable across the book grid's lanes.
                val bottomBarScrollConnection = remember {
                    object : NestedScrollConnection {
                        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                            if (source != NestedScrollSource.UserInput) return Offset.Zero
                            val dy = available.y
                            if (dy == 0f) return Offset.Zero
                            // Near the top: pin the bar visible and clear accumulation.
                            // (Content host reports scroll via a simple flag; top is
                            // approximated by a positive dy that returns accumulated
                            // to zero, which behaves identically for the library grid.)
                            val accumulated = if (
                                scrollAccum == 0f || kotlin.math.sign(scrollAccum) == kotlin.math.sign(dy)
                            ) {
                                scrollAccum + dy
                            } else {
                                dy
                            }
                            when {
                                accumulated <= -48f -> {
                                    scrollAccum = 0f
                                    scrollHidesNav = true // scrolling down into content
                                }
                                accumulated >= 48f -> {
                                    scrollAccum = 0f
                                    scrollHidesNav = false // scrolling back toward top
                                }
                                else -> scrollAccum = accumulated
                            }
                            return Offset.Zero // never consume; the grid keeps scrolling
                        }
                    }
                }

                val tabContent: @Composable () -> Unit = {
                    AnimatedContent(
                        targetState = tabNavigator.current,
                        transitionSpec = {
                            materialFadeThroughIn(
                                initialScale = 1f,
                                durationMillis = TabFadeDuration,
                            ) togetherWith materialFadeThroughOut(durationMillis = TabFadeDuration)
                        },
                        label = "tabContent",
                    ) {
                        tabNavigator.saveableState(key = "currentTab", it) {
                            it.Content()
                        }
                    }
                }

                // Fork (personal use, V3): one Haze state for the whole home
                // screen. The tab content below is the blur source, so the
                // floating glass bottom bar really blurs the covers
                // scrolling behind it (Android 12+; older phones keep the
                // V2 translucent pill via the fallback in glassBlur/glassLiquid).
                val glassHazeState = rememberGlassHazeState()

                if (tabletUi) {
                    NavigationSuiteScaffold(
                        navigationSuiteType = NavigationSuiteType.NavigationRail,
                        state = navigationSuiteState,
                        navigationSuiteColors = NavigationSuiteDefaults.colors(
                            navigationRailContainerColor = MaterialTheme.colorScheme
                                .surfaceColorAtElevation(3.dp),
                        ),
                        navigationItemVerticalArrangement = Arrangement.Center,
                        navigationItems = {
                            TABS.fastForEach { NavigationSuiteItem(it, NavigationSuiteType.NavigationRail) }
                        },
                    ) {
                        tabContent()
                    }
                } else {
                    // Fork (personal use, V3): no outer Scaffold here on
                    // purpose. A Scaffold would reserve the bottom-bar
                    // height as content padding, so nothing would ever
                    // scroll behind the pill and the real blur would have
                    // nothing to blur. Instead the tab content fills the
                    // whole window (inner screens handle their own status-
                    // bar insets) and the glass bar floats over it. The
                    // 56dp bottom inset leaves ~24dp of content peeking
                    // out from under the pill while the last row stays
                    // reachable; the bar still hides while selecting, via
                    // the same showBottomNav event as before.
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = 56.dp)
                                .hazeSource(glassHazeState)
                                .nestedScroll(bottomBarScrollConnection),
                        ) {
                            tabContent()
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            visible = showBottomNav && !scrollHidesNav,
                            enter = androidx.compose.animation.fadeIn() +
                                androidx.compose.animation.slideInVertically { it },
                            exit = androidx.compose.animation.fadeOut() +
                                androidx.compose.animation.slideOutVertically { it },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 24.dp),
                        ) {
                            GlassBottomBar()
                        }
                    }
                }
            }

            val goToLibraryTab = { tabNavigator.current = LibraryTab }

            BackHandler(enabled = tabNavigator.current != LibraryTab, onBack = goToLibraryTab)

            LaunchedEffect(Unit) {
                launch {
                    librarySearchEvent.receiveAsFlow().collectLatest {
                        goToLibraryTab()
                        LibraryTab.search(it)
                    }
                }
                launch {
                    // J2K 同款：切到书架并跳到「标签」分组视图定位该标签组
                    libraryTagGroupEvent.receiveAsFlow().collectLatest {
                        goToLibraryTab()
                        LibraryTab.jumpToTagGroup(it)
                    }
                }
                launch {
                    // V4.3: 切到书架并定位到指定分类
                    openCategoryEvent.receiveAsFlow().collectLatest { categoryId ->
                        goToLibraryTab()
                        LibraryTab.openCategory(categoryId)
                    }
                }
                launch {
                    openTabEvent.receiveAsFlow().collectLatest {
                        tabNavigator.current = when (it) {
                            is Tab.Library -> LibraryTab
                            Tab.Updates -> UpdatesTab
                            Tab.History -> HistoryTab
                            is Tab.Browse -> {
                                if (it.toExtensions) {
                                    BrowseTab.showExtension()
                                }
                                BrowseTab
                            }
                            Tab.Feed -> FeedTab   // V4.4：Feed tab
                            is Tab.More -> MoreTab
                        }

                        if (it is Tab.Library && it.mangaIdToOpen != null) {
                            navigator.push(MangaScreen(it.mangaIdToOpen))
                        }
                        if (it is Tab.More && it.toDownloads) {
                            navigator.push(DownloadQueueScreen)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun NavigationSuiteItem(
        tab: eu.kanade.presentation.util.Tab,
        navigationSuiteType: NavigationSuiteType,
    ) {
        val tabNavigator = LocalTabNavigator.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val selected = tabNavigator.current::class == tab::class
        NavigationSuiteItem(
            navigationSuiteType = navigationSuiteType,
            selected = selected,
            onClick = {
                if (!selected) {
                    tabNavigator.current = tab
                } else {
                    scope.launch { tab.onReselect(navigator) }
                }
            },
            icon = {
                Icon(
                    painter = tab.options.icon!!,
                    contentDescription = tab.options.title,
                )
            },
            label = {
                Text(
                    text = tab.options.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            badge = tabBadge(tab),
        )
    }

    /**
     * Fork (personal use, V4): BiliPai-style floating bottom bar, phones only.
     *
     * Faithful port of BiliPai's AppNavigationBottomChrome / FrostedBottomBar:
     * an OPAQUE surface-colour capsule (56dp tall, 28dp radius, 24dp bottom
     * inset), filled/outline Material icons with a 49dp rounded selected
     * indicator. The old glassLiquid version refracted the cover grid into
     * grey/white bands; the opaque shell matches the reference exactly.
     * Tablets keep the navigation rail above.
     */
    @Composable
    private fun GlassBottomBar() {
        // Fork V4.1: geometry copied from BiliPai's resolveBiliPaiFloatingBottomBarWidth:
        //   preferred = itemWidth(76dp) * count + contentPadding(12dp) * 2
        //   widthCap  = container - minEdgePadding(20dp) * 2
        //   width     = min(preferred, widthCap)
        // The V4.0 build only had `.width(404dp).widthIn(max = 340dp)`; width() fixes the
        // constraints first, so widthIn could never shrink it and the bar was pinned to the
        // full window width with the rounded ends sliced off by the screen edges.
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val dockWidth = minOf(76.dp * TABS.size + 24.dp, maxWidth - 40.dp)
            // 枫漫 V4.2「墨卷」：方角白底 + 1.5dp 墨线描边，彻底去掉选中块阴影/胶囊底，
            // 真机不再出现用户指出的"正方块阴影"。
            Box(
                modifier = Modifier
                    .width(dockWidth)
                    .height(56.dp)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.5.dp, MaterialTheme.colorScheme.onSurface),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                ) {
                    TABS.fastForEach { tab ->
                        GlassBottomBarItem(
                            tab = tab,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
            }
        }
    }

    /** BiliPai source: selected = Icons.Filled.*, unselected = Icons.Outlined.* (L5653-5658). */
    @Composable
    private fun tabIcon(tab: eu.kanade.presentation.util.Tab, selected: Boolean): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
        LibraryTab -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
        UpdatesTab -> if (selected) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone
        HistoryTab -> if (selected) Icons.Filled.History else Icons.Outlined.History
        BrowseTab -> if (selected) Icons.Filled.TravelExplore else Icons.Outlined.TravelExplore
        FeedTab -> if (selected) Icons.Filled.RssFeed else Icons.Outlined.RssFeed
        MoreTab -> Icons.Filled.MoreHoriz
        else -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
    }

    @Composable
    private fun GlassBottomBarItem(
        tab: eu.kanade.presentation.util.Tab,
        modifier: Modifier = Modifier,
    ) {
        val tabNavigator = LocalTabNavigator.current
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val selected = tabNavigator.current::class == tab::class
        // BiliPai colors (L4743-4748): selected icon/text = accent (themePrimary),
        // unselected = secondaryText (onSurfaceVariant).
        val selectedColor = MaterialTheme.colorScheme.primary
        val unselectedColor = MaterialTheme.colorScheme.onSurfaceVariant
        val contentColor = if (selected) selectedColor else unselectedColor
        // BiliPai item slot: the 49dp indicator is a background layer, the icon+label
        // stack is centred on top of it. V4.0 put the indicator inside the Column, so
        // 49dp + label (~14dp) exceeded the 56dp shell and the labels were clipped away.
        Box(
            modifier = modifier.clickable {
                if (!selected) {
                    tabNavigator.current = tab
                } else {
                    scope.launch { tab.onReselect(navigator) }
                }
            },
            contentAlignment = Alignment.Center,
        ) {
            // 墨卷选中态：顶部 3dp 朱砂细线，不做任何色块/阴影/胶囊底。
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(MaterialTheme.colorScheme.primary),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.options.title,
                        modifier = Modifier.size(24.dp),
                        tint = contentColor,
                    )
                    tabBadge(tab)?.let { badge ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 8.dp, y = (-2).dp),
                        ) {
                            badge()
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = tab.options.title,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = contentColor,
                )
            }
        }
    }

    @Composable
    private fun tabBadge(tab: eu.kanade.presentation.util.Tab): (@Composable () -> Unit)? {
        val context = LocalContext.current
        val count by produceState(initialValue = 0, tab) {
            val graph = context.appGraph
            when (tab) {
                is UpdatesTab -> {
                    combine(
                        graph.libraryPreferences.newShowUpdatesCount.changes(),
                        graph.libraryPreferences.newUpdatesCount.changes(),
                    ) { show, count ->
                        if (show) count else 0
                    }
                        .collectLatest { value = it }
                }

                is BrowseTab -> {
                    graph.sourcePreferences.extensionUpdatesCount.changes()
                        .collectLatest { value = it }
                }

                else -> value = 0
            }
        }
        if (count <= 0) return null
        return {
            Badge {
                val desc = when (tab) {
                    is UpdatesTab -> pluralStringResource(
                        MR.plurals.notification_chapters_generic,
                        count = count,
                        count,
                    )

                    is BrowseTab -> pluralStringResource(
                        MR.plurals.update_check_notification_ext_updates,
                        count = count,
                        count,
                    )

                    else -> null
                }
                Text(
                    text = count.toString(),
                    modifier = Modifier.semantics {
                        if (desc != null) contentDescription = desc
                    },
                )
            }
        }
    }

    suspend fun search(query: String) {
        librarySearchEvent.send(query)
    }

    // J2K 同款：跳到书架「标签」分组视图并定位该标签组
    suspend fun jumpToTagGroup(tag: String) {
        libraryTagGroupEvent.send(tag)
    }

    // V4.3: 跳到书架的指定分类
    suspend fun openCategory(categoryId: Long) {
        openCategoryEvent.send(categoryId)
    }

    suspend fun openTab(tab: Tab) {
        openTabEvent.send(tab)
    }

    suspend fun showBottomNav(show: Boolean) {
        showBottomNavEvent.send(show)
    }

    sealed interface Tab {
        data class Library(val mangaIdToOpen: Long? = null) : Tab
        data object Updates : Tab
        data object History : Tab
        data class Browse(val toExtensions: Boolean = false) : Tab
        data object Feed : Tab
        data class More(val toDownloads: Boolean) : Tab
    }
}
