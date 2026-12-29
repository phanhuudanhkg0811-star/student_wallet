package com.example.student_wallet.feature.scanner.notice

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.feature.scanner.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/** Runs for as long as the app does, because the bank usually answers while another app is open. */
internal val noticeModule = module {
    single(createdAtStart = true) {
        val context = androidContext()
        NoticeRecorder(get(), get(), get(), get(), { context.tell(it) }).also {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch { it.run() }
        }
    }
}

/** Money was recorded without a tap, so the user always hears about it. The amount stays hidden on the lock screen. */
private fun Context.tell(done: AutoRecorded) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return
    val texts = AppLocaleManager.wrapContext(this)
    val manager = getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(AUTO_RECORD_CHANNEL_ID, texts.getString(R.string.scanner_notice_channel), NotificationManager.IMPORTANCE_DEFAULT),
    )
    val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
        PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
    val notification = NotificationCompat.Builder(this, AUTO_RECORD_CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle(texts.getString(if (done.income) R.string.scanner_notice_got else R.string.scanner_notice_spent, done.amount))
        .setContentText(done.who)
        .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
        .setContentIntent(open)
        .setAutoCancel(true)
        .build()
    manager.notify("${done.who}/${done.amount}/${System.currentTimeMillis()}", 0, notification)
}

internal const val AUTO_RECORD_CHANNEL_ID = "payment_auto_record"
