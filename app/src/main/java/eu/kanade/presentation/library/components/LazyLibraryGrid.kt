package eu.kanade.presentation.library.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import eu.kanade.presentation.theme.DesignTokens
import tachiyomi.presentation.core.components.FastScrollLazyVerticalGrid
import tachiyomi.presentation.core.util.plus

@Composable
internal fun LazyLibraryGrid(
    modifier: Modifier = Modifier,
    columns: Int,
    contentPadding: PaddingValues,
    content: LazyGridScope.() -> Unit,
) {
    FastScrollLazyVerticalGrid(
        // P0（2026-12-10 UI 改版）：列数 0（自动）时按 100dp 自适应——360dp 手机
        // 上正好 3 列（DesignTokens.Grid.coverMinWidth 的推导），封面宽保持 ~100dp。
        columns = if (columns == 0) GridCells.Adaptive(DesignTokens.Grid.coverMinWidth) else GridCells.Fixed(columns),
        modifier = modifier,
        // 屏幕边距 16dp（横向）；纵向 8dp，行距另由 verticalArrangement 给。
        contentPadding = contentPadding + PaddingValues(
            horizontal = DesignTokens.Spacing.screenMargin,
            vertical = DesignTokens.Spacing.gridRowVertical,
        ),
        verticalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.gridGutter),
        horizontalArrangement = Arrangement.spacedBy(DesignTokens.Spacing.gridGutter),
        content = content,
    )
}

internal fun LazyGridScope.globalSearchItem(
    searchQuery: String?,
    onGlobalSearchClicked: () -> Unit,
) {
    if (!searchQuery.isNullOrEmpty()) {
        item(
            span = { GridItemSpan(maxLineSpan) },
            contentType = { "library_global_search_item" },
        ) {
            GlobalSearchItem(
                searchQuery = searchQuery,
                onClick = onGlobalSearchClicked,
            )
        }
    }
}
