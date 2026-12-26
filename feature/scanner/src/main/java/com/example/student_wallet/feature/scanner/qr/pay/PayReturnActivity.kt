package com.example.student_wallet.feature.scanner.qr.pay

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Brings the app back after a bank payment. Any page can open this link, so it carries no data and
 * changes nothing. The waiting payment on screen still asks the user.
 */
class PayReturnActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Single top keeps the open screen when the app was started from something else than its icon.
        packageManager.getLaunchIntentForPackage(packageName)?.let {
            startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }
}
