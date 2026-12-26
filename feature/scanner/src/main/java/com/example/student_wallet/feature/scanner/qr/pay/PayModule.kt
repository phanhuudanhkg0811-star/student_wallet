package com.example.student_wallet.feature.scanner.qr.pay

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.example.student_wallet.feature.scanner.common.image.savePicture
import com.example.student_wallet.feature.scanner.debt.writeQrPng
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

internal val payModule = module {
    includes(payVariantModule)
    single<PayStore> {
        val context = androidContext()
        DataStorePayStore(
            PreferenceDataStoreFactory.create { File(context.noBackupFilesDir, "bank_payments.preferences_pb") },
        )
    }
    single<ExpenseWriter> { RoomExpenseWriter(get()) }
    single { BankPayments(get(), get(), get(), get(), get(), get()) }
    single<PaymentDrafts> { get<BankPayments>() }
    viewModel { params -> PayViewModel(params.get(), get(), get(), get()) }
    viewModel { PayListViewModel(get()) }
}

internal fun vietQrLauncher(context: Context, config: PayConfig): VietQrLauncher =
    VietQrLauncher(config, System::currentTimeMillis, PhoneApps(context), browser(context), clipboard(context), gallery(context))

private class PhoneApps(private val context: Context) : InstalledApps {
    override fun has(app: String) = intent(app) != null

    override fun open(app: String): Boolean = try {
        intent(app)?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } != null
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun intent(app: String) = context.packageManager.getLaunchIntentForPackage(app)
}

private fun clipboard(context: Context): (String) -> Unit = { text ->
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", text))
}

/** Keeps at most one picture, so the newest one in the bank's picker is always the current payment. */
private fun gallery(context: Context): (suspend (String) -> Boolean)? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return { text ->
        savePicture(context, "$QR_NAME${System.currentTimeMillis()}.png", replacing = QR_NAME) { writeQrPng(text, it) }
    }
}

private const val QR_NAME = "StudentWallet_QR_"

/** Opens the address in the browser the user chose. */
private fun browser(context: Context): (String) -> Boolean = { url ->
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
