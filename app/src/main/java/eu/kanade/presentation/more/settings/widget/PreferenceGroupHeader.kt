package eu.kanade.presentation.more.settings.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * 枫漫 V4.2「墨卷」：设置分组小标题。
 * 朱砂红短竖线 + 宋体小标题，方角硬边，无圆角无投影。
 */
@Composable
fun PreferenceGroupHeader(title: String, highlighted: Boolean = false) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .highlightBackground(highlighted)
            .padding(bottom = 8.dp, top = 24.dp)
            .padding(horizontal = PrefsHorizontalPadding),
    ) {
        // 墨卷：朱砂红刊头短线
        Box(
            modifier = Modifier
                .height(14.dp)
                .width(3.dp)
                .background(MaterialTheme.colorScheme.primary, RectangleShape),
        )
        Text(
            text = title,
            // 墨卷：分组标题朱砂红、宋体 SemiBold
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.titleSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Serif,
            ),
        )
    }
}
