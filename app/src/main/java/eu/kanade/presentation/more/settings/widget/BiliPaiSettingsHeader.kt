package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.automirroredrounded.ArrowBack
import mihon.icons.materialsymbols.rounded.Search
import tachiyomi.presentation.core.util.secondaryItemAlpha

/**
 * 枫漫 V4.2「墨卷」：设置页大标题头部。
 *
 * 保留原有结构：返回按钮 + 大标题 + 搜索入口。
 * 视觉改为杂志编辑风：宋体大标题、朱砂红细分割线、全方角搜索框、
 * 发丝线描边、无投影；颜色全部取自 MaterialTheme.colorScheme。
 */
@Composable
fun BiliPaiSettingsHeader(
    title: String,
    navigateUp: () -> Unit,
    onSearchClick: () -> Unit,
    searchPlaceholder: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 16.dp, bottom = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    // 墨卷：方形返回按钮 + 发丝线描边，无投影
                    .background(scheme.surface, RectangleShape)
                    .border(width = 1.dp, color = scheme.outlineVariant, shape = RectangleShape)
                    .clickable(onClick = navigateUp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = MaterialSymbols.AutoMirroredRounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = scheme.onSurface,
                )
            }
            Text(
                text = title,
                modifier = Modifier.padding(start = 16.dp),
                // 墨卷：宋体刊头 28sp Bold
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = androidx.compose.ui.text.font.FontFamily.Serif,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = scheme.onSurface,
            )
        }
        // 墨卷：标题下朱砂红细线，分隔刊头与搜索区
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(3.dp)
                .background(scheme.primary, RectangleShape),
        )

        Row(
            modifier = Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .height(48.dp)
                // 墨卷：方角搜索框 + 发丝线，纸底色
                .background(scheme.surface, RectangleShape)
                .border(width = 1.dp, color = scheme.outlineVariant, shape = RectangleShape)
                .clickable(onClick = onSearchClick)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = MaterialSymbols.Rounded.Search,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                // 墨卷：搜索图标用朱砂红点题
                tint = scheme.primary,
            )
            Text(
                text = searchPlaceholder,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.secondaryItemAlpha(),
            )
        }
    }
}
