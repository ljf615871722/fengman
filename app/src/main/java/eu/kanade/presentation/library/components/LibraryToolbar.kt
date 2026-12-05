package eu.kanade.presentation.library.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.kanade.presentation.components.AdaptiveSheet
import eu.kanade.presentation.components.AppBar
import eu.kanade.presentation.components.AppBarActions
import eu.kanade.presentation.components.SearchToolbar
import mihon.icons.custommaterialsymbols.CustomMaterialSymbols
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.QueryStats
import mihon.icons.materialsymbols.rounded.Explore
import mihon.icons.materialsymbols.rounded.FilterList
import mihon.icons.materialsymbols.rounded.FlipToBack
import mihon.icons.materialsymbols.rounded.Folder
import mihon.icons.materialsymbols.rounded.Refresh
import mihon.icons.materialsymbols.rounded.SelectAll
import mihon.icons.materialsymbols.rounded.MoreVert
import mihon.icons.materialsymbols.rounded.Search
import mihon.icons.custommaterialsymbols.rounded.ReaderLongStrip
import mihon.icons.materialsymbols.rounded.CollectionsBookmark
import mihon.icons.materialsymbols.rounded.FormatListNumbered
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.theme.active

@Composable
fun LibraryToolbar(
    hasActiveFilters: Boolean,
    selectedCount: Int,
    title: LibraryToolbarTitle,
    // P0: 点标题打开分组选择器（为 null 时标题不可点）。
    onClickTitle: (() -> Unit)? = null,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    // Fork V4.6.11：更多页移到这里（底栏不再有更多 tab）；菜单里显示“更多”。
    onClickSettings: () -> Unit,
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    // Fork V4.6.21：轮换搜索提示（书架真实数据随机挑），搜索框为空时当 placeholder；
    // 为 null 时 SearchToolbar 回落默认提示。
    searchHint: String? = null,
    // P1: 全局搜索入口、组内筛选（为 null 时不显示对应入口）。
    // P1→P3: 书架视图三态循环（分组列表 → 作者网格 → 单列 → 分组列表），
    // onCycleLibraryView 为 null 时不显示切换入口；isAuthorGridView/isSingleColumnView
    // 表示当前视图（都为 false = 分组列表）。
    onClickGlobalSearch: (() -> Unit)? = null,
    onCycleLibraryView: (() -> Unit)? = null,
    isAuthorGridView: Boolean = false,
    isSingleColumnView: Boolean = false,
    onClickGroupFilter: (() -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior?,
) = when {
    selectedCount > 0 -> LibrarySelectionToolbar(
        selectedCount = selectedCount,
        onClickUnselectAll = onClickUnselectAll,
        onClickSelectAll = onClickSelectAll,
        onClickInvertSelection = onClickInvertSelection,
    )
    else -> LibraryRegularToolbar(
        title = title,
        // P0: 点标题打开分组选择器。
        onClickTitle = onClickTitle,
        hasFilters = hasActiveFilters,
        searchQuery = searchQuery,
        onSearchQueryChange = onSearchQueryChange,
        searchHint = searchHint,
        onClickFilter = onClickFilter,
        onClickRefresh = onClickRefresh,
        onClickGlobalUpdate = onClickGlobalUpdate,
        onClickOpenRandomManga = onClickOpenRandomManga,
        onClickSettings = onClickSettings,
        // P1: 全局搜索入口、作者网格切换、组内筛选。
        onClickGlobalSearch = onClickGlobalSearch,
        onCycleLibraryView = onCycleLibraryView,
        isAuthorGridView = isAuthorGridView,
        isSingleColumnView = isSingleColumnView,
        onClickGroupFilter = onClickGroupFilter,
        scrollBehavior = scrollBehavior,
    )
}

@Composable
private fun LibraryRegularToolbar(
    title: LibraryToolbarTitle,
    // P0: 点标题打开分组选择器（为 null 时标题不可点）。
    onClickTitle: (() -> Unit)? = null,
    hasFilters: Boolean,
    searchQuery: String?,
    onSearchQueryChange: (String?) -> Unit,
    searchHint: String? = null,
    onClickFilter: () -> Unit,
    onClickRefresh: () -> Unit,
    onClickGlobalUpdate: () -> Unit,
    onClickOpenRandomManga: () -> Unit,
    onClickSettings: () -> Unit,
    // P1: 全局搜索入口、组内筛选（为 null 时不显示对应入口）。
    // P1→P3: 书架视图三态循环（分组列表 → 作者网格 → 单列 → 分组列表）。
    onClickGlobalSearch: (() -> Unit)? = null,
    onCycleLibraryView: (() -> Unit)? = null,
    isAuthorGridView: Boolean = false,
    isSingleColumnView: Boolean = false,
    onClickGroupFilter: (() -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior?,
) {
    // Fork V4.6.21：搜索打开时，右上角多一个可视化查询构造器入口（J2K 同款），
    // 点字段就把 token 追加到搜索框里。
    var showSearchBuilder by remember { mutableStateOf(false) }

    SearchToolbar(
        titleContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = if (onClickTitle != null) {
                    Modifier
                        .clickable(onClick = onClickTitle)
                        .semantics {
                            contentDescription = "选择分组"
                            role = Role.Button
                        }
                } else {
                    Modifier
                },
            ) {
                Text(
                    text = title.text,
                    maxLines = 1,
                    modifier = Modifier.weight(1f, false),
                    overflow = TextOverflow.Ellipsis,
                )
                if (title.numberOfManga != null) {
                    LibraryCountPill(count = title.numberOfManga)
                }
            }
        },
        searchQuery = searchQuery,
        onChangeSearchQuery = onSearchQueryChange,
        // Fork V4.6.21：搜索框为空时显示轮换提示（为 null 时用默认提示）。
        placeholderText = searchHint,
        actions = {
            val filterTint = if (hasFilters) MaterialTheme.colorScheme.active else LocalContentColor.current
            AppBarActions(
                listOfNotNull(
                    if (searchQuery != null) {
                        AppBar.Action(
                            title = stringResource(MR.strings.action_library_search_builder),
                            icon = MaterialSymbols.Rounded.QueryStats,
                            onClick = { showSearchBuilder = true },
                        )
                    } else {
                        null
                    },
                    // P1: 全局搜索（命令面板式）与作者网格切换；顶栏搜索打开时不显示，
                    // 免得两个搜索入口并排。
                    if (searchQuery == null && onClickGlobalSearch != null) {
                        AppBar.Action(
                            title = stringResource(MR.strings.action_global_search),
                            icon = MaterialSymbols.Rounded.Search,
                            onClick = onClickGlobalSearch,
                        )
                    } else {
                        null
                    },
                    // P1→P3: 书架视图切换：图标与标题显示「下一个」视图
                    // （P1 的两态切换同款做法：图标即切换目标）。
                    // 分组列表 → 作者网格（书签图标），作者网格 → 单列（长条图标），
                    // 单列 → 分组列表（编号列表图标）。
                    if (searchQuery == null && onCycleLibraryView != null) {
                        val (viewIcon, viewTitleRes) = when {
                            isSingleColumnView -> MaterialSymbols.Rounded.FormatListNumbered to MR.strings.action_author_list_view
                            isAuthorGridView -> CustomMaterialSymbols.Rounded.ReaderLongStrip to MR.strings.action_single_column_view
                            else -> MaterialSymbols.Rounded.CollectionsBookmark to MR.strings.action_author_grid_view
                        }
                        AppBar.Action(
                            title = stringResource(viewTitleRes),
                            icon = viewIcon,
                            onClick = onCycleLibraryView,
                        )
                    } else {
                        null
                    },
                    AppBar.Action(
                        title = stringResource(MR.strings.action_filter),
                        icon = MaterialSymbols.Rounded.FilterList,
                        iconTint = filterTint,
                        onClick = onClickFilter,
                    ),
                    AppBar.OverflowAction(
                        // Fork V4.6.20：原来的更多页，菜单里叫“更多”（之前叫设置，但点的
                        // 其实是更多页；更多页本身标题就是 label_more）。
                        title = stringResource(MR.strings.label_more),
                        icon = MaterialSymbols.Rounded.MoreVert,
                        onClick = onClickSettings,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_library),
                        icon = MaterialSymbols.Rounded.Refresh,
                        onClick = onClickGlobalUpdate,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_update_category),
                        icon = MaterialSymbols.Rounded.Folder,
                        onClick = onClickRefresh,
                    ),
                    AppBar.OverflowAction(
                        title = stringResource(MR.strings.action_open_random_manga),
                        icon = MaterialSymbols.Rounded.Explore,
                        dividerBefore = true,
                        onClick = onClickOpenRandomManga,
                    ),
                    // P1: 组内筛选（只对当前分组生效）。
                    if (onClickGroupFilter != null) {
                        AppBar.OverflowAction(
                            title = stringResource(MR.strings.action_group_filter),
                            icon = MaterialSymbols.Rounded.FilterList,
                            onClick = onClickGroupFilter,
                        )
                    } else {
                        null
                    },
                ),
            )
        },
        scrollBehavior = scrollBehavior,
    )

    if (showSearchBuilder && searchQuery != null) {
        AdaptiveSheet(onDismissRequest = { showSearchBuilder = false }) {
            LibrarySearchBuilderSheet(
                onInsertToken = { token ->
                    val current = searchQuery.orEmpty()
                    onSearchQueryChange(
                        if (current.isBlank()) token else "${current.trimEnd()} $token",
                    )
                    showSearchBuilder = false
                },
                onDismiss = { showSearchBuilder = false },
            )
        }
    }
}

// Fork V4.6.17：总数改成细线描边 pill（透明底、主色描边、数字主色 + 灰字“部”），
// 替换原来灰底实心 Pill。
@Composable
private fun LibraryCountPill(count: Int) {
    Surface(
        modifier = Modifier.padding(start = 6.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$count",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
            Spacer(modifier = Modifier.width(2.dp))
            Text(
                text = "部",
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LibrarySelectionToolbar(
    selectedCount: Int,
    onClickUnselectAll: () -> Unit,
    onClickSelectAll: () -> Unit,
    onClickInvertSelection: () -> Unit,
) {
    AppBar(
        titleContent = { Text(text = "$selectedCount") },
        actions = {
            AppBarActions(
                listOf(
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_all),
                        icon = MaterialSymbols.Rounded.SelectAll,
                        onClick = onClickSelectAll,
                    ),
                    AppBar.Action(
                        title = stringResource(MR.strings.action_select_inverse),
                        icon = MaterialSymbols.Rounded.FlipToBack,
                        onClick = onClickInvertSelection,
                    ),
                ),
            )
        },
        isActionMode = true,
        onCancelActionMode = onClickUnselectAll,
    )
}

@Immutable
data class LibraryToolbarTitle(
    val text: String,
    val numberOfManga: Int? = null,
)
