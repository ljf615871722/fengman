package eu.kanade.presentation.manga.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.util.clickableNoIndication

/**
 * 相关推荐的单条数据。
 *
 * coverUrl 来自追踪服务的 TrackSearch.cover_url，可能是直链或站点相对路径；
 * 加载失败时卡片显示由主题色派生的渐变封面占位，不影响列表其余内容。
 */
data class RelatedManga(
    val title: String,
    val coverUrl: String?,
    val source: String,
)

/**
 * 详情页「相关推荐」横向卡片行。
 *
 * 注意：本项目约定新文案可硬编码中文，不新增 i18n key；
 * 所有颜色均从 MaterialTheme.colorScheme 派生，不写死十六进制色值。
 */
@Composable
fun RelatedMangaRow(
    related: List<RelatedManga>,
    onOpen: (RelatedManga) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (related.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = "相关推荐",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(
                horizontal = MaterialTheme.padding.medium,
                vertical = MaterialTheme.padding.small,
            ),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = MaterialTheme.padding.medium),
            horizontalArrangement = Arrangement.spacedBy(MaterialTheme.padding.small),
        ) {
            items(items = related, key = { it.source to it.title }) { item ->
                RelatedMangaCard(item = item, onClick = { onOpen(item) })
            }
        }
    }
}

@Composable
private fun RelatedMangaCard(
    item: RelatedManga,
    onClick: () -> Unit,
) {
    val shape = MaterialTheme.shapes.extraSmall
    // 占位渐变两端均来自主题色，深色/浅色模式自动适配
    val placeholder = Brush.verticalGradient(
        listOf(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    )
    Column(
        modifier = Modifier
            .width(112.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickableNoIndication(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(shape)
                .background(placeholder),
            contentAlignment = Alignment.BottomStart,
        ) {
            val cover = item.coverUrl?.takeIf { it.isNotBlank() }
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    // 失败/空 URL 时保留 Box 的主题渐变底色，静默降级
                )
            }
        }
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.padding(top = MaterialTheme.padding.extraSmall),
        )
        Text(
            text = item.source,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}
