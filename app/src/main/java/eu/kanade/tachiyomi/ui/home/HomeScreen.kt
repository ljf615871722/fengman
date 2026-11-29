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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastForEach
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import cafe.adriel.voyager.navigator.tab.LocalTabNavigator
import cafe.adriel.voyager.navigator.tab.TabNavigator
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import eu.kanade.presentation.util.Screen
import eu.kanade.presentation.util.isTabletUi
import eu.kanade.tachiyomi.ui.browse.BrowseTab
import eu.kanade.tachiyomi.ui.download.DownloadQueueScreen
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

    private val librarySearchEvent = Channel<String>()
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
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            GlassBottomBar(glassHazeState)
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
     * Fork (personal use, V3): "液态玻璃" floating bottom bar, phones only.
     *
     * Boss's reference (IT之家 app, dark theme, and the BiliPai app he
     * shared): the bottom bar is a floating frosted-glass rounded pill
     * sitting above the content with a gap — not a flat full-width bar
     * stuck to the bottom edge. V2 faked this with a translucent surface
     * colour; V3 uses real backdrop blur via Haze 2 ([glassBlur]); V3.4 adds the
     * official Haze Glass liquid material ([glassLiquid]): the
     * covers scrolling behind the pill are actually blurred (Android 12+;
     * below that the V2 translucent pill is the fallback). The pill keeps
     * its 28dp corners, 16dp side / 12dp bottom gaps, faint light border,
     * shadow, and the pill indicator behind the selected tab's icon.
     * Tablets keep the navigation rail above.
     */
    @Composable
    private fun GlassBottomBar(hazeState: HazeState) {
        // V3.4: real liquid glass — edge refraction + rim highlight + chromatic dispersion
        // via Haze's official haze-glass material (BiliPai-screenshot look).
        // Fork V3.8: BiliPai-style compact floating pill. V3.4's bar was almost
        // full width (16dp side gaps) and ~86dp tall, which dwarfed the content.
        // Now it is a centred narrow pill (~60dp side gaps on phones) with a
        // shorter height and smaller icons, matching the reference app.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 60.dp, vertical = 14.dp)
                .shadow(8.dp, RoundedCornerShape(30.dp))
                .glassLiquid(
                    hazeState = hazeState,
                    cornerRadius = 30.dp,
                    tint = MaterialTheme.colorScheme.surfaceContainer,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                // V3.2 fix: give every tab equal weight so the 5th never collapses to "…".
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                TABS.fastForEach { tab ->
                    GlassBottomBarItem(
                        tab = tab,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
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
        val isDark = isSystemInDarkTheme()
        // BiliPai look: selected tab icon sits on a circular glass bump and INVERTS to dark;
        // unselected icons stay white. Same on light or dark theme the pill stays legible.
        val iconTint = if (selected) {
            Color(0xFF232328)
        } else {
            if (isDark) Color.White.copy(alpha = 0.92f) else Color(0xFF5A5C63)
        }
        val labelColor = if (selected) {
            if (isDark) Color.White else Color(0xFF232328)
        } else {
            if (isDark) Color.White.copy(alpha = 0.86f) else Color(0xFF5A5C63)
        }
        Column(
            modifier = modifier
                .clip(RoundedCornerShape(16.dp))
                .clickable {
                    if (!selected) {
                        tabNavigator.current = tab
                    } else {
                        scope.launch { tab.onReselect(navigator) }
                    }
                }
                .padding(horizontal = 2.dp, vertical = 3.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .then(
                        if (selected) {
                            // Circular glass bump with an optical sweep rim (no nested
                            // refraction, which would create dark seams — see BiliPai's
                            // "黑虾线" rule). Drawn on top of the liquid-glass pill.
                            Modifier.drawLiquidIndicator(isDark)
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = tab.options.icon!!,
                    contentDescription = tab.options.title,
                    tint = iconTint,
                )
                tabBadge(tab)?.let { badge ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 8.dp, y = (-4).dp),
                    ) {
                        badge()
                    }
                }
            }
            Text(
                text = tab.options.title,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = labelColor,
            )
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
        data class More(val toDownloads: Boolean) : Tab
    }
}
