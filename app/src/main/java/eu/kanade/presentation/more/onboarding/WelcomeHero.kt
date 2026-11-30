package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RectangleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import mihon.icons.materialsymbols.MaterialSymbols
import tachiyomi.presentation.core.components.material.padding
import mihon.icons.materialsymbols.rounded.CollectionsBookmark

/**
 * 枫漫 V4.2「墨卷」向导页头。
 *
 * 顶部杂志式刊头：纸底色 + 朱砂红品牌印章行 + 宋体大字欢迎语 + 四段进度条。
 * 全部方角、无渐变无投影；颜色取自 MaterialTheme.colorScheme。
 */
@Composable
internal fun WelcomeHero(currentStep: Int, totalSteps: Int) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background, RectangleShape)
            .padding(horizontal = 24.dp)
            .padding(top = 16.dp, bottom = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 墨卷：朱砂红方形印章，替代原圆形图标
            Surface(
                modifier = Modifier.size(32.dp),
                shape = RectangleShape,
                color = scheme.primary,
                contentColor = scheme.onPrimary,
            ) {
                Icon(
                    imageVector = MaterialSymbols.Rounded.CollectionsBookmark,
                    contentDescription = null,
                    modifier = Modifier.padding(6.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = "枫漫 FENGMAN",
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif,
                ),
                color = scheme.primary,
            )
        }

        Spacer(Modifier.height(20.dp))
        // 墨卷：宋体刊头大字
        Text(
            text = "欢迎使用枫漫",
            style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
            color = scheme.onSurface,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "喜欢的漫画，从这里开始。",
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Serif),
            color = scheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(MaterialTheme.padding.medium))
        StepProgress(currentStep = currentStep, totalSteps = totalSteps)
    }
}
