package eu.kanade.presentation.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import tachiyomi.domain.manga.model.Manga
import tachiyomi.presentation.core.components.material.padding

/**
 * 任务 2：Feed tab 页面。
 *
 * 布局：顶部横向「置顶源最新更新」，下方纵向「待更新预览」；
 * 空态（无置顶源/无内容）与错误态均有中文提示与重试按钮。
 * 不写死颜色，全部从 MaterialTheme.colorScheme 派生；文案硬编码中文，不新增 i18n key。
 */
@Composable
fun FeedScreen(
    state: FeedState,
    onOpenManga: (Manga) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Feed 是少数没有用 Scaffold 的 tab（首页外层刻意不套 Scaffold 以保留玻璃底栏模糊效果），
    // 状态栏 inset 必须由页面自己处理，否则标题会顶到状态栏 / 灵动岛。
    Box(modifier = modifier.fillMaxSize().statusBarsPadding()) {
        when {
            state.isLoading && state.latest.isEmpty() && state.updating.isEmpty() -> {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
            state.error != null && state.latest.isEmpty() && state.updating.isEmpty() -> {
                FeedPlaceholder(
                    text = state.error ?: "加载失败",
                    actionText = "重试",
                    onAction = onRefresh,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            state.latest.isEmpty() && state.updating.isEmpty() -> {
                FeedPlaceholder(
                    text = if (state.hasPinnedSources) "暂无更新内容" else "还没有置顶源，去「浏览」里置顶几个源吧",
                    actionText = "刷新",
                    onAction = onRefresh,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
            else -> FeedContent(state, onOpenManga, onRefresh)
        }
    }
}

@Composable
private fun FeedContent(
    state: FeedState,
    onOpenManga: (Manga) -> Unit,
    onRefresh: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = MaterialTheme.padding.medium),
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.medium),
    ) {
        item(key = "feed_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MaterialTheme.padding.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = "Feed", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                }
            }
        }
        if (state.latest.isNotEmpty()) {
            item(key = "feed_latest") {
                Text(
                    text = "置顶源最新更新",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
                    horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
                ) {
                    items(items = state.latest, key = { it.manga.id to it.sourceName }) { entry ->
                        FeedLatestCard(entry) { onOpenManga(entry.manga) }
                    }
                }
            }
        }
        if (state.updating.isNotEmpty()) {
            item(key = "feed_updating_header") {
                Text(
                    text = "即将更新",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = MaterialTheme.padding.medium),
                )
            }
            items(items = state.updating, key = { "updating_${it.manga.id}" }) { entry ->
                FeedUpdatingRow(entry.manga, onOpenManga)
            }
        }
    }
}

@Composable
private fun FeedLatestCard(entry: FeedItem.Latest, onClick: () -> Unit) {
    val manga = entry.manga
    val placeholder = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
    Column(
        modifier = Modifier
            .width(116.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(placeholder),
        ) {
            manga.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            text = manga.title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall),
        )
        Text(
            text = entry.sourceName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FeedUpdatingRow(manga: Manga, onOpenManga: (Manga) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MaterialTheme.padding.medium)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onOpenManga(manga) }
            .padding(MaterialTheme.padding.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Box(
            modifier = Modifier
                .width(48.dp)
                .height(64.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            manga.thumbnailUrl?.takeIf { it.isNotBlank() }?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = manga.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val next = manga.expectedNextUpdate?.toString() ?: "时间待定"
            Text(
                text = "预计更新：$next",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun FeedPlaceholder(
    text: String,
    actionText: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(MaterialTheme.padding.medium),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onAction) { Text(actionText) }
    }
}
