package com.example.student_wallet.feature.budget

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.theme.financeColors

@Composable
internal fun BudgetHero(
    label: String,
    value: String,
    progress: Float? = null,
    leftCaption: String? = null,
    rightCaption: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val financeColors = MaterialTheme.financeColors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(financeColors.heroBannerStart, financeColors.heroBannerEnd)))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(label, color = financeColors.onHeroBanner, style = MaterialTheme.typography.labelLarge)
        Text(value, color = financeColors.onHeroBanner, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                 color = financeColors.heroGlow,
                 trackColor = financeColors.heroPillBackground,
            )
        }
        if (leftCaption != null || rightCaption != null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                 leftCaption?.let { Text(it, color = financeColors.onHeroBanner, style = MaterialTheme.typography.bodySmall) }
                 rightCaption?.let { Text(it, color = financeColors.onHeroBanner, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
internal fun BudgetPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
