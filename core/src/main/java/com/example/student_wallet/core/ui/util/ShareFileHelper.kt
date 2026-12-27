package com.example.student_wallet.core.ui.util

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Shared hardened `FileProvider` file-sharing helper attaching `ClipData` and safely catching
 * `ActivityNotFoundException` on devices without a matching share target.
 */
object ShareFileHelper {
    fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        chooserTitle: String,
        subject: String? = chooserTitle,
        authority: String = "${context.packageName}.fileprovider",
    ): Boolean {
        val uri = FileProvider.getUriForFile(context, authority, file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            if (!subject.isNullOrBlank()) {
                putExtra(Intent.EXTRA_SUBJECT, subject)
            }
            clipData = ClipData.newUri(context.contentResolver, chooserTitle, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(Intent.createChooser(shareIntent, chooserTitle))
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }
}
