package com.example.student_wallet.feature.budget

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import org.koin.compose.koinInject

@Composable
internal fun BudgetAlertButton(message: (String) -> Unit) {
    val context = LocalContext.current
    val monitor: BudgetAlertMonitor = koinInject()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) monitor.checkNow()
        else message("Chưa có quyền hiển thị thông báo ngân sách")
    }
    OutlinedButton(onClick = {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            monitor.checkNow()
            message("Đã yêu cầu kiểm tra hạn mức")
        }
    }) { Text("Bật và kiểm tra thông báo") }
}
