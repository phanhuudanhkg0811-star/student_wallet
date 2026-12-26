package com.example.student_wallet.feature.scanner.debt

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.example.student_wallet.core.domain.payment.qr.QrEncoder
import com.example.student_wallet.core.ui.util.ShareFileHelper
import com.example.student_wallet.feature.scanner.R
import java.io.File
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Integer scaling and a four-module quiet zone keep the exported image scannable. */
internal fun writeQrPng(payload: String, stream: OutputStream) {
    val matrix = QrEncoder.encode(payload)
    val scale = 12
    val size = (matrix.size + 8) * scale
    val bitmap = createBitmap(size, size)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val ink = Paint().apply { color = Color.BLACK }
        for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
            if (!matrix.isDark(x, y)) continue
            val left = ((x + 4) * scale).toFloat()
            val top = ((y + 4) * scale).toFloat()
            canvas.drawRect(left, top, left + scale, top + scale, ink)
        }
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
    } finally {
        bitmap.recycle()
    }
}

@Composable
internal fun QrExport(payload: String) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val exportFailedMsg = resources.getString(R.string.scanner_qr_export_failed)
    val savedMsg = resources.getString(R.string.scanner_qr_saved)
    val shareChooserTitle = resources.getString(R.string.scanner_qr_share_chooser)

    fun export(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, exportFailedMsg, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) export {
            withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openOutputStream(uri)).use { writeQrPng(payload, it) }
            }
            Toast.makeText(context, savedMsg, Toast.LENGTH_SHORT).show()
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            export {
                val file = withContext(Dispatchers.IO) {
                    val folder = File(context.cacheDir, "payment_qr").apply { mkdirs() }
                    folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
                        ?.forEach { it.delete() }
                    File.createTempFile("qr_", ".png", folder).also { target ->
                        target.outputStream().use { writeQrPng(payload, it) }
                    }
                }
                val shared = ShareFileHelper.shareFile(
                    context = context,
                    file = file,
                    mimeType = "image/png",
                    chooserTitle = shareChooserTitle,
                    subject = null,
                    authority = "${context.packageName}.scanner.receipts",
                )
                if (!shared) {
                    Toast.makeText(context, exportFailedMsg, Toast.LENGTH_SHORT).show()
                }
            }
        }, enabled = !busy, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.scanner_qr_share_btn))
        }
        OutlinedButton(
            onClick = { save.launch("VietQR.png") },
            enabled = !busy,
            modifier = Modifier.weight(1f),
        ) {
            Text(stringResource(R.string.scanner_qr_save_btn))
        }
    }
}
