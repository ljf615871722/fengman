package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 枫漫 V4.2「墨卷」：四段式进度条，已完成/当前朱砂红实线，未来发丝线占位，全方角。 */
@Composable
internal fun StepProgress(currentStep: Int, totalSteps: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(totalSteps) { index ->
            val isDone = index < currentStep
            val isCurrent = index == currentStep
            val scheme = MaterialTheme.colorScheme
            val barColor = if (isDone || isCurrent) {
                scheme.primary
            } else {
                scheme.outlineVariant
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    // 墨卷：当前步加粗到 3dp，其余 2dp；全部方角
                    .height(if (isCurrent) 3.dp else 2.dp)
                    .background(barColor, RectangleShape),
            ) {}
        }
    }
}
