package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.RestaurantMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.assistant.R

@Composable
internal fun AssistantWelcome(
    message: String,
    motionEnabled: Boolean,
    typing: Boolean,
    quickEntry: Boolean,
    onManualEntry: () -> Unit,
    onMeals: () -> Unit,
    onQuickEntry: () -> Unit,
    onSpending: () -> Unit,
    onPlan: () -> Unit,
    /** Null when the app offers no way to the scanner from here. */
    onScan: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WelcomeMascot(motionEnabled)
            Text(
                if (quickEntry) {
                    stringResource(R.string.assistant_welcome_quick_title)
                } else {
                    stringResource(R.string.assistant_welcome_title)
                },
                modifier = Modifier.padding(top = 14.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                color = colors.onSurface,
            )
            Text(
                if (quickEntry) stringResource(R.string.assistant_welcome_quick_example) else message,
                modifier = Modifier.padding(top = 4.dp, bottom = if (typing) 4.dp else 28.dp),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
            if (typing) {
                if (quickEntry) {
                    TextButton(onClick = onManualEntry) {
                        Text(stringResource(R.string.assistant_welcome_manual_entry))
                    }
                }
                return@Column
            }
            val compact = LocalDensity.current.fontScale > 1.35f
            ActionPair(compact, {
                WelcomeAction(
                    stringResource(R.string.assistant_welcome_action_record),
                    Icons.Outlined.EditNote,
                    colors.primary,
                    it,
                    onQuickEntry,
                )
            }, {
                WelcomeAction(
                    stringResource(R.string.assistant_welcome_action_spending),
                    Icons.Outlined.Insights,
                    if (dark) Color(0xFFACCAFF) else Color(0xFF365FA4),
                    it,
                    onSpending,
                )
            })
            Spacer(Modifier.height(12.dp))
            ActionPair(compact, {
                WelcomeAction(
                    stringResource(R.string.assistant_welcome_action_plan),
                    Icons.Outlined.DateRange,
                    if (dark) Color(0xFFD3BBFF) else Color(0xFF76539B),
                    it,
                    onPlan,
                )
            }, {
                // Meals at meal times, the receipt in your hand the rest of the day.
                val mealTime = java.time.LocalTime.now().hour.let { hour -> hour in 10..13 || hour in 17..20 }
                if (onScan != null && !mealTime) WelcomeAction(
                    stringResource(R.string.assistant_place_receipt),
                    Icons.Outlined.ReceiptLong,
                    if (dark) Color(0xFFFFC384) else Color(0xFFAA541D),
                    it,
                    onScan,
                ) else WelcomeAction(
                    stringResource(R.string.assistant_welcome_action_meals),
                    Icons.Outlined.RestaurantMenu,
                    if (dark) Color(0xFFFFC384) else Color(0xFFAA541D),
                    it,
                    onMeals,
                )
            })
        }
    }
}

@Composable
private fun ActionPair(
    stacked: Boolean,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    if (stacked) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.fillMaxWidth())
            second(Modifier.fillMaxWidth())
        }
    } else {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            first(Modifier.weight(1f).fillMaxHeight())
            second(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun WelcomeAction(label: String, icon: ImageVector, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(color = tint.copy(alpha = 0.1f), shape = CircleShape) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(8.dp).size(22.dp))
            }
            Text(label, style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
        }
    }
}

@Composable
private fun WelcomeMascot(motionEnabled: Boolean) {
    val tint = MaterialTheme.colorScheme.primary
    Box(Modifier.size(200.dp, 136.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(tint.copy(alpha = 0.075f), 60.dp.toPx())
            drawCircle(tint.copy(alpha = 0.12f), 67.dp.toPx(), style = Stroke(1.dp.toPx()))
            fun sparkle(x: Int, y: Int, radius: Int) {
                val point = center + Offset(x.dp.toPx(), y.dp.toPx())
                val r = radius.dp.toPx()
                val path = Path().apply {
                    moveTo(point.x, point.y - r)
                    quadraticTo(point.x, point.y, point.x + r, point.y)
                    quadraticTo(point.x, point.y, point.x, point.y + r)
                    quadraticTo(point.x, point.y, point.x - r, point.y)
                    quadraticTo(point.x, point.y, point.x, point.y - r)
                    close()
                }
                drawPath(path, tint.copy(alpha = 0.7f))
            }
            sparkle(-76, -23, 9)
            sparkle(70, 28, 6)
            drawCircle(tint.copy(alpha = 0.35f), 3.dp.toPx(), center + Offset(72.dp.toPx(), -32.dp.toPx()))
            drawCircle(tint.copy(alpha = 0.35f), 2.dp.toPx(), center + Offset(-68.dp.toPx(), 24.dp.toPx()))
        }
        CelebratingMascot(motionEnabled, Modifier.size(116.dp))
    }
}
