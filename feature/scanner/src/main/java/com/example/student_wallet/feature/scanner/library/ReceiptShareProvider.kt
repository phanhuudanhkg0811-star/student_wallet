package com.example.student_wallet.feature.scanner.library

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.student_wallet.feature.scanner.R
import java.io.File

class ReceiptShareProvider : FileProvider()

internal fun shareReceipts(context: Context, paths: Set<String>): Boolean {
    if (paths.isEmpty()) return false
    return try {
        val authority = "${context.packageName}.scanner.receipts"
        val uris = paths.mapTo(ArrayList()) { path ->
            val file = File(path)
            if (!file.isFile) return false
            FileProvider.getUriForFile(context, authority, file)
        }
        val share = Intent().apply {
            type = "image/webp"
            if (uris.size == 1) {
                action = Intent.ACTION_SEND
                putExtra(Intent.EXTRA_STREAM, uris.first())
            } else {
                action = Intent.ACTION_SEND_MULTIPLE
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
            clipData = ClipData.newUri(
                context.contentResolver,
                context.getString(R.string.scanner_library_share_clip_label),
                uris.first(),
            ).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(share, context.getString(R.string.scanner_library_cd_share)))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
