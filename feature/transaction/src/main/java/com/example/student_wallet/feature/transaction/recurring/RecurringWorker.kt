package com.example.student_wallet.feature.transaction.recurring

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.feature.transaction.R
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

internal interface ExpenseScheduler {
    suspend fun ensure(now: ZonedDateTime)
    suspend fun reschedule(now: ZonedDateTime)
    suspend fun cancel()
}

internal class WorkExpenseScheduler(context: Context) : ExpenseScheduler {
    private val work = WorkManager.getInstance(context)
    private val name = "transaction.monthly"

    override suspend fun ensure(now: ZonedDateTime) = enqueue(now, ExistingPeriodicWorkPolicy.KEEP)

    override suspend fun reschedule(now: ZonedDateTime) = enqueue(now, ExistingPeriodicWorkPolicy.UPDATE)

    private suspend fun enqueue(now: ZonedDateTime, policy: ExistingPeriodicWorkPolicy) {
        // Re-anchor each run to local time, even after Doze delays or DST changes.
        val request = PeriodicWorkRequestBuilder<RecurringWorker>(1, TimeUnit.DAYS)
            .setNextScheduleTimeOverride(nextCheck(now).toInstant().toEpochMilli())
            .build()
        work.enqueueUniquePeriodicWork(name, policy, request).await()
    }

    override suspend fun cancel() {
        work.cancelUniqueWork(name).await()
    }
}

internal fun canPostRecurringNotification(
    sdkInt: Int,
    notificationsEnabled: Boolean,
    postPermissionGranted: Boolean,
): Boolean = notificationsEnabled && (sdkInt < Build.VERSION_CODES.TIRAMISU || postPermissionGranted)

class RecurringWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params), KoinComponent {
    override suspend fun doWork(): Result {
        val now = ZonedDateTime.now()
        val store = get<RecurringStore>()
        val (count, upcoming) = try {
            val posted = store.postDue(now)
            val today = now.toLocalDate()
            posted to store.exportAll().count { plan ->
                val days = plan.expense.rule.remind
                val target = today.plusDays(days.toLong())
                plan.active && days > 0 && plan.dates(target).any { it == target }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("RecurringWorker", "Recurring posting failed", error)
            return Result.retry()
        }
        if (count > 0) confirm(count)
        if (upcoming > 0) confirm(upcoming, true)
        return Result.success()
    }

    private fun confirm(count: Int, reminder: Boolean = false) {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val granted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!canPostRecurringNotification(Build.VERSION.SDK_INT, manager.areNotificationsEnabled(), granted)) return
        val channel = "transaction.recurring"
        val localizedContext = AppLocaleManager.wrapContext(context)
        val title = localizedContext.getString(R.string.transaction_recurring_title)
        try {
            manager.createNotificationChannel(NotificationChannel(channel, title, NotificationManager.IMPORTANCE_DEFAULT))
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.transaction_repeat)
                .setContentTitle(title)
                .setContentText(if (reminder) localizedContext.getString(R.string.plan_due, count)
                    else localizedContext.getString(R.string.plan_posted, count))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
                    PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
                })
                .setAutoCancel(true)
                .build()
            manager.notify(channel, if (reminder) 2 else 1, notification)
        } catch (_: SecurityException) {
            // Permission may be revoked while posting. The ledger is already committed.
        }
    }
}
