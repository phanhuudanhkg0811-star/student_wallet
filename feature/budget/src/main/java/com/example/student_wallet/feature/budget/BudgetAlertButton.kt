package com.example.student_wallet.feature.budget

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

@Composable
internal fun BudgetAlertButton(events: List<AlertEvent>, busy: Boolean, onSent: () -> Unit, message: (String) -> Unit) {
    val context = LocalContext.current
    val latestEvents = rememberUpdatedState(events)
    val latestOnSent = rememberUpdatedState(onSent)
    val latestMessage = rememberUpdatedState(message)
    fun deliver() {
        if (latestEvents.value.isEmpty()) return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channelId = "budget_threshold_alerts"
        manager.createNotificationChannel(NotificationChannel(channelId, "Cảnh báo ngân sách", NotificationManager.IMPORTANCE_DEFAULT))
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled() || manager.getNotificationChannel(channelId)?.importance == NotificationManager.IMPORTANCE_NONE) {
            latestMessage.value("Thông báo đang bị tắt trong cài đặt hệ thống; cảnh báo vẫn hiển thị trong ứng dụng")
            return
        }
        runCatching {
            latestEvents.value.forEach { event ->
                manager.notify(event.key.hashCode(), NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("${event.category}: đạt ${event.threshold}% ngân sách")
                    .setContentText("Cảnh báo dựa trên hạn mức kế hoạch của bạn. Mở StudentWallet để kiểm tra.")
                    .setAutoCancel(true).build())
            }
        }.onSuccess { latestOnSent.value() }
            .onFailure { latestMessage.value("Chưa gửi được thông báo; vui lòng kiểm tra quyền trong cài đặt") }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) deliver() else latestMessage.value("Chưa cấp quyền thông báo; cảnh báo vẫn có trong ứng dụng")
    }
    OutlinedButton(onClick = {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else deliver()
    }, enabled = events.isNotEmpty() && !busy) { Text("Gửi cảnh báo trên thiết bị") }
}
