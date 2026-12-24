package com.example.student_wallet.feature.group.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.motion.rememberReducedMotionEnabled
import com.example.student_wallet.core.ui.motion.shakeOnTrigger
import com.example.student_wallet.core.ui.theme.financeColors

/**
 * Unified top-of-sheet / dialog error banner for `:feature:group`:
 * displays a warning icon, soft error-tinted surface, polite accessibility live region,
 * smooth expand/fade transitions, and damped horizontal shake on invalid submit.
 */
@Composable
fun GroupErrorBanner(
    message: String?,
    errorTrigger: Int = 0,
    modifier: Modifier = Modifier,
) {
    val finColors = MaterialTheme.financeColors
    val reducedMotion = rememberReducedMotionEnabled()

    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = if (reducedMotion) {
            fadeIn(tween(90))
        } else {
            fadeIn(tween(180)) + expandVertically(tween(180))
        },
        exit = if (reducedMotion) {
            fadeOut(tween(90))
        } else {
            fadeOut(tween(140)) + shrinkVertically(tween(140))
        },
        modifier = modifier.fillMaxWidth(),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shakeOnTrigger(errorTrigger),
            shape = RoundedCornerShape(16.dp),
            color = finColors.expense.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, finColors.expense.copy(alpha = 0.35f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = finColors.expense,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = finColors.expense,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
    }
}
