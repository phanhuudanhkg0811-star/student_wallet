package com.example.student_wallet.feature.scanner.debt

import androidx.core.graphics.createBitmap
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.example.student_wallet.core.domain.payment.qr.QrEncoder
import java.io.OutputStream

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
