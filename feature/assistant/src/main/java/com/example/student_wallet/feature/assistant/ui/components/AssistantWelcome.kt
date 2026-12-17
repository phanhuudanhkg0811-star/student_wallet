package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
internal fun AssistantWelcome(
    message: String,
    onAsk: (String) -> Unit,
    onMeals: () -> Unit,
    onQuickEntry: () -> Unit,
    onSpending: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            shape = RoundedCornerShape(28.dp, 28.dp, 28.dp, 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 14.dp, end = 16.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AssistantMascot(Modifier.size(94.dp), pose = MascotPose.WAVE)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Chào bạn!", style = MaterialTheme.typography.headlineSmall)
                    Text(message, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text("Thử ngay trên máy", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 10.dp))
        WelcomeAction("Ghi nhanh tiền ăn", Icons.Filled.EditNote, onQuickEntry)
        WelcomeAction("Xem chi tiêu tháng này", Icons.Filled.Insights, onSpending)
        WelcomeAction("Nếu giảm 20% tiền ăn?", Icons.Filled.AccountBalanceWallet) { onAsk("Nếu giảm 20% tiền ăn tháng này?") }
        WelcomeAction("Lập kế hoạch tháng tới", Icons.Filled.DateRange) { onAsk("Lập kế hoạch tháng tới") }
        WelcomeAction("Gợi ý món dưới 35k", Icons.Filled.RestaurantMenu, onMeals)
        TextButton(onClick = { onAsk("Cách viết tiền") }, modifier = Modifier.fillMaxWidth()) {
            Text("1 lít, 1 lốp, 1 củ là bao nhiêu?")
        }
    }
}

@Composable
private fun WelcomeAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(17.dp))
        }
    }
}
