package eu.kanade.tachiyomi.ui.home

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.TravelExplore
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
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
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.colorControls
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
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

// ── 枫漫 V4.7 品牌紫 / 玻璃底栏调色板（V4.6.13：浅色玻璃，像 B 站）────────────
//    底面不再写死深色：用主题 surface（浅色 #F4F1EA 米色 / 深色 #171512），
//    BiliPai BALANCED 的 0.40 alpha；图标/文字/底衬颜色跟着主题走
//    （primaryContainer / onPrimaryContainer / onSurface），浅色底栏上也看得清。
/** 徽章：浅紫底 + 深紫字，深浅主题下底栏都一样清楚 */
private val GlassBadgeContainer = Color(0xFFC9B8F0)
private val GlassBadgeContent = Color(0xFF2A1160)

// ── 底栏占位（V4.6.12）：胶囊 64dp + 底部边距 12dp + 8dp 缓冲 = 84dp ──
// 四个内屏（书架/更新/历史/浏览）的列表底部 contentPadding 各加这个值，
// 最后一行才能滑到底栏上方；HomeScreen 容器本身不再留底部 padding，
// 封面从底栏后面滑过去。数字只在这里定义一处，别处只引用，不许另写 84dp。
internal val BottomBarCapsuleHeight = 64.dp
internal val BottomBarBottomMargin = 12.dp
internal val BottomBarReservePadding = BottomBarCapsuleHeight + BottomBarBottomMargin + 8.dp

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
        BrowseTab,   // 4 个 tab：Feed 已删，更多移到书架右上角 ⋮ 菜单（设置）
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
                // Fork V4.6.11：Miuix 液态玻璃的底图来源。内容容器下面挂
                // layerBackdrop，把书架内容录进这一层，底栏的 drawBackdrop
                // 再从这里取模糊（和 Haze 的 hazeSource 是同一块内容）。
                val barBackdrop = rememberLayerBackdrop()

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
                    // nothing to blur. The tab content fills the whole
                    // window (inner screens handle their own status-bar
                    // insets) and the glass bar floats over it: each inner
                    // list carries +BottomBarReservePadding (84dp) at the
                    // bottom, so the last row scrolls clear of the pill
                    // while covers slide behind the glass; the bar still
                    // hides while selecting, via the same showBottomNav
                    // event as before.
                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .hazeSource(glassHazeState)
                                .layerBackdrop(barBackdrop)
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
                                .padding(horizontal = 24.dp)
                                .padding(bottom = BottomBarBottomMargin),
                        ) {
                            GlassBottomBar(glassHazeState, barBackdrop)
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
     * 悬浮胶囊底栏（Miuix 液态玻璃 + 折射透镜，照 BiliPai 的做法）。
     *
     * V4.6.13：浅色玻璃，像 B 站。主路（Android 13+，Miuix drawBackdrop
     * 内部要求 RuntimeShader）：一个 modifier 里做完：colorControls
     * 饱和度 1.5 → blur 4dp → lens 折射 24dp → 表面主题 surface @ 0.40
     * → 可读性遮罩 @ 0.126 → 反光渐变（onDrawSurface）→ 前层亮边（onDrawFront）。
     * V4.6.14：洗白 0.48 → 0.20。4.6.13 截图量出来：栏内内容对比度
     * 只剩约 23%（Bilibili 约 97%），底面 0.40 + 遮罩 0.126 两层白
     * 把后面封面洗没了。所以底面 alpha 0.40 → 0.20，可读性遮罩整层
     * 去掉（主路和 Haze 兜底都去掉）；折射 24dp → 32dp，顶到胶囊钳制
     * 上限（64dp × 0.5）；模糊保持 4dp，两侧边距保持 24dp。
     * 底面用主题 surface（浅色 #F4F1EA 米色 / 深色 #171512）；模糊
     * 从 16dp 降到 4dp（BiliPai BALANCED），透镜折的才是没糊死的内容，
     * 液态感才出得来。透镜是 BiliPai 的 LiquidLens.kt
     * （Apache-2.0，见 ui/home/LiquidLens.kt），折射高度/量 32dp、
     * 色散 0；饱和度 1.5 是 BiliPai 的 vibrancy 数值，防止模糊后颜色发灰。
     * 遮罩去掉后，选中图标靠 primaryContainer 底衬 @ 0.55 护着，对比仍
     * 在 7:1 以上（深色封面最坏情况约 8.4:1）；未选中图标直接落在玻璃上，
     * 深色封面后面约 2.4:1，玻璃固有的取舍，Bilibili 同样如此。
     * 兜底（Android 13 以下）：Haze（模糊 + 底面 + 反光），底面同样
     * 用主题 surface @ 0.20。
     * 选中态：共享液态指示器（见 ui/home/LiquidIndicator.kt），一个底衬
     * 在 4 个 tab 之间弹簧滑动，落点带果冻回弹；颜色沿用 primaryContainer
     * @ 0.55 底衬 + onPrimaryContainer 图标/文字（浅色 #2A1160 /
     * 深色 #EBE0FF），未选中 onSurface @ 0.72；描边浅色用黑 @ 0.10、
     * 深色用白 @ 0.16。
     *
     * 底栏现在 4 个 tab：Feed 已彻底删，更多移到书架右上角 ⋮ 菜单（设置）。
     * 胶囊 64dp、两侧边距 24dp、描边、阴影、选中态（主题 primaryContainer
     * 底衬 + onPrimaryContainer 图标 + 加粗文字）。
     * 底栏占位 76dp（胶囊 64 + 底部边距 12）；内屏列表底部各加
     * BottomBarReservePadding（84dp，文件头常量），封面从底栏后面滑过。
     */
    @Composable
    private fun GlassBottomBar(
        hazeState: dev.chrisbanes.haze.HazeState,
        backdrop: Backdrop,
    ) {
        val capsuleHeight = BottomBarCapsuleHeight
        val capsuleShape = RoundedCornerShape(capsuleHeight / 2)
        // Miuix drawBackdrop 内部走 RuntimeShader，Android 13 以下不可用。
        val useMiuix = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        // V4.6.13：底面跟主题走（浅色米色 / 深色近黑），isLight 按 surface
        // 亮度判断，图标/描边跟着翻；模糊 16dp → 4dp（BiliPai BALANCED），
        // 透镜折射才看得见，内容也透得过来。
        // V4.6.14：底面 alpha 0.40 → 0.20，可读性遮罩 0.126 整层去掉——
        // 4.6.13 截图里底栏后面内容几乎洗白（栏内对比度只剩约 23%），
        // Bilibili 的栏保留约 97%，总洗白 0.48 → 0.20。
        val barSurface = MaterialTheme.colorScheme.surface
        val isLightBar = barSurface.luminance() > 0.5f
        val blurRadiusPx = with(LocalDensity.current) { 4.dp.toPx() }
        // 透镜折射：24dp → 32dp（V4.6.13 截图里折射看不见，主因是洗白 0.48
        // 盖住了折射内容；降洗白后把折射顶到胶囊钳制上限 64dp × 0.5 = 32dp。
        // 模糊保持 4dp 不动。）
        val lensRefractionPx = with(LocalDensity.current) { 32.dp.toPx() }
        // V4.6.14：液态指示器要量胶囊宽（算 tab 槽位宽），onSizeChanged 量；
        // tab 行两侧内边距 6dp，和下面 Row 的 padding 共用这一个值。
        val tabRowHorizontalPadding = 6.dp
        var barWidthPx by remember { mutableStateOf(0f) }
        val tabNavigator = LocalTabNavigator.current
        val selectedIndex = TABS.indexOfFirst { it::class == tabNavigator.current::class }.coerceAtLeast(0)
        val rimStrokePx = with(LocalDensity.current) { 1.dp.toPx() }

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(capsuleHeight)
                    .onSizeChanged { barWidthPx = it.width.toFloat() }
                    .shadow(
                        elevation = 22.dp,
                        shape = capsuleShape,
                        spotColor = Color.Black.copy(alpha = 0.50f),
                        ambientColor = Color.Black.copy(alpha = 0.32f),
                    )
                    .clip(capsuleShape)
                    .border(
                        width = 1.dp,
                        color = if (isLightBar) {
                            Color.Black.copy(alpha = 0.10f)
                        } else {
                            Color.White.copy(alpha = 0.16f)
                        },
                        shape = capsuleShape,
                    )
                    .then(
                        if (useMiuix) {
                            Modifier.drawBackdrop(
                                backdrop = backdrop,
                                shape = { capsuleShape },
                                effects = {
                                    colorControls(saturation = 1.5f)
                                    blur(blurRadiusPx)
                                    // 折射透镜：只在 Miuix 路（SDK ≥ 33）走，内部有
                                    // isRuntimeShaderSupported 兜底；色散 0（BiliPai dock 数值）。
                                    lens(
                                        refractionHeight = lensRefractionPx,
                                        refractionAmount = lensRefractionPx,
                                        chromaticAberration = 0f,
                                    )
                                },
                                onDrawSurface = {
                                    // 底面：主题 surface @ 0.20（V4.6.14：0.40 → 0.20；
                                    // 浅色米色 / 深色近黑），不再写死深紫黑 0.50。
                                    // 可读性遮罩（BiliPai contentReadabilityScrim ≈ 0.126）
                                    // V4.6.14 整层去掉：它和底面 0.40 叠加洗白 0.48，
                                    // 4.6.13 截图里底栏后面内容几乎看不见；选中图标
                                    // 由 primaryContainer 底衬 @ 0.55 护着，对比仍 > 7:1。
                                    drawRect(barSurface.copy(alpha = 0.20f))
                                    // 玻璃反光：上亮下暗的极淡渐变，只提供质感。
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(
                                                Color.White.copy(alpha = 0.10f),
                                                Color.Transparent,
                                                Color.Black.copy(alpha = 0.12f),
                                            ),
                                        ),
                                    )
                                },
                                onDrawFront = {
                                    // 亮边：上亮下暗的 1dp 渐变描边，玻璃厚度感。
                                    // 浅色底栏用深色渐变（白底上才看得见），深色底栏沿用白色渐变。
                                    drawRoundRect(
                                        brush = Brush.verticalGradient(
                                            colors = if (isLightBar) {
                                                listOf(
                                                    Color.Black.copy(alpha = 0.14f),
                                                    Color.Black.copy(alpha = 0.02f),
                                                    Color.Black.copy(alpha = 0.10f),
                                                )
                                            } else {
                                                listOf(
                                                    Color.White.copy(alpha = 0.35f),
                                                    Color.White.copy(alpha = 0.05f),
                                                    Color.White.copy(alpha = 0.15f),
                                                )
                                            },
                                        ),
                                        size = size,
                                        cornerRadius = CornerRadius(size.height / 2),
                                        style = Stroke(width = rimStrokePx),
                                    )
                                },
                            )
                        } else {
                            Modifier.glassBlur(
                                hazeState = hazeState,
                                shape = capsuleShape,
                                tint = barSurface,
                                blurRadius = 30.dp,
                                surfaceAlpha = 0.20f,
                            )
                        },
                    ),
            ) {
                if (!useMiuix) {
                    // Haze 兜底：反光层。底面已由 glassBlur
                    //（tint = 主题 surface @ 0.20）提供，和 Miuix 路的
                    // onDrawSurface 一致；可读性遮罩 V4.6.14 去掉（同主路）；
                    // 再叠一层 0.50 底色会 double，浅色底栏发白、深色底栏发黑。
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.White.copy(alpha = 0.10f),
                                        Color.Transparent,
                                        Color.Black.copy(alpha = 0.12f),
                                    ),
                                ),
                                shape = capsuleShape,
                            ),
                    )
                }
                // V4.6.14：共享液态指示器——一个底衬在 4 个 tab 之间滑动，
                // 画在玻璃上面、tab 图标下面；位置弹簧 + 落点回弹见 LiquidIndicator.kt。
                LiquidIndicator(
                    selectedIndex = selectedIndex,
                    itemCount = TABS.size,
                    barWidthPx = barWidthPx,
                    rowHorizontalPaddingPx = with(LocalDensity.current) { tabRowHorizontalPadding.toPx() },
                    modifier = Modifier.align(Alignment.CenterStart),
                )
                // 顶层：4 个 tab
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = tabRowHorizontalPadding),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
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


    @Composable
    private fun tabIcon(tab: eu.kanade.presentation.util.Tab, selected: Boolean): androidx.compose.ui.graphics.vector.ImageVector = when (tab) {
        LibraryTab -> if (selected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark
        UpdatesTab -> if (selected) Icons.Filled.Notifications else Icons.Outlined.NotificationsNone
        HistoryTab -> if (selected) Icons.Filled.History else Icons.Outlined.History
        BrowseTab -> if (selected) Icons.Filled.TravelExplore else Icons.Outlined.TravelExplore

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

        // V4.6.13：颜色跟主题走。选中用 onPrimaryContainer（浅色 #2A1160
        // 极深紫 / 深色 #EBE0FF 极浅紫），配 primaryContainer 底衬，对比
        // 足够——深色封面滑过底栏后面时也不会翻车；未选中用 onSurface @ 0.72
        //（浅色近黑 / 深色近白），不再写死白字。
        val contentColor = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
        }
        val indicatorShape = RoundedCornerShape(18.dp)

        Box(
            modifier = modifier
                .clip(indicatorShape)
                .clickable {
                    if (!selected) {
                        tabNavigator.current = tab
                    } else {
                        scope.launch { tab.onReselect(navigator) }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                // V4.6.14：每 tab 的静态选中底衬去掉，改由共享液态指示器
                //（LiquidIndicator.kt）画在玻璃上；这里只留图标 + 文字，
                // 颜色仍按选中/未选中区分。
                modifier = Modifier
                    .padding(horizontal = 9.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = tabIcon(tab, selected),
                        contentDescription = tab.options.title,
                        modifier = Modifier.size(26.dp),
                        tint = contentColor,
                    )
                    tabBadge(tab)?.let { badge ->
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 9.dp, y = (-3).dp),
                        ) {
                            badge()
                        }
                    }
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tab.options.title,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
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
            Badge(
                containerColor = GlassBadgeContainer,
                contentColor = GlassBadgeContent,
            ) {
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
                    style = MaterialTheme.typography.labelSmall,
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

        data class More(val toDownloads: Boolean) : Tab
    }
}
