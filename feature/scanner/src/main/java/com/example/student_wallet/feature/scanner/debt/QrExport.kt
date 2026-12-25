package com.example.student_wallet.feature.scanner.debt

import androidx.core.graphics.createBitmap
import android.content.ClipData
import android.content.Intent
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
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.student_wallet.core.domain.payment.qr.QrEncoder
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
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    fun export(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Toast.makeText(context, "Không thể xuất mã QR. Hãy thử lại.", Toast.LENGTH_SHORT).show()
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
            Toast.makeText(context, "Đã lưu ảnh QR", Toast.LENGTH_SHORT).show()
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = {
            export {
                val uri = withContext(Dispatchers.IO) {
                    val folder = File(context.cacheDir, "payment_qr").apply { mkdirs() }
                    folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000L }
                        ?.forEach { it.delete() }
                    val file = File.createTempFile("qr_", ".png", folder)
                    file.outputStream().use { writeQrPng(payload, it) }
                    FileProvider.getUriForFile(context, "${context.packageName}.scanner.receipts", file)
                }
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newUri(context.contentResolver, "VietQR", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(share, "Chia sẻ VietQR"))
            }
        }, enabled = !busy, modifier = Modifier.weight(1f)) { Text("Chia sẻ QR") }
        OutlinedButton(onClick = { save.launch("VietQR.png") }, enabled = !busy,
            modifier = Modifier.weight(1f)) { Text("Lưu ảnh QR") }
    }
}
