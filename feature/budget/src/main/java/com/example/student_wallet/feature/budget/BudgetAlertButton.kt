package com.example.student_wallet.feature.budget

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.feature.budget.R
import org.koin.compose.koinInject

@Composable
internal fun BudgetAlertButton(message: (String) -> Unit) {
    val context = LocalContext.current
    val monitor: BudgetAlertMonitor = koinInject()
    val permissionDenied by rememberUpdatedState(stringResource(R.string.budget_alert_permission_denied))
    val checkRequested = stringResource(R.string.budget_alert_check_requested)
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) monitor.checkNow()
        else message(permissionDenied)
    }
    OutlinedButton(onClick = {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            monitor.checkNow()
            message(checkRequested)
        }
    }) { Text(stringResource(R.string.budget_alert_enable_and_check)) }
}
