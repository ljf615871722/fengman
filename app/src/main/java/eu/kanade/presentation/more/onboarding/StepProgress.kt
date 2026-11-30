package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

/** 四段式进度条，对应原型 .onb-steps / .onb-step-bar。 */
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
            val barBrush = if (isDone) {
                Brush.linearGradient(listOf(scheme.primary, scheme.primary))
            } else if (isCurrent) {
                Brush.linearGradient(listOf(scheme.primary, scheme.primary.copy(alpha = 0.45f)))
            } else {
                Brush.linearGradient(
                    listOf(
                        scheme.surfaceVariant,
                        scheme.surfaceVariant,
                    ),
                )
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .background(barBrush, RoundedCornerShape(2.dp)),
            ) {}
        }
    }
}
