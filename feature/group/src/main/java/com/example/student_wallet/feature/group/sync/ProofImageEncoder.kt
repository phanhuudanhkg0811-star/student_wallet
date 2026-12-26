package com.example.student_wallet.feature.group.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import kotlin.math.max

/** Compresses gallery receipt screenshots to lightweight Base64 JPEG and decodes proof images for review. */
internal object ProofImageEncoder {
    private const val MAX_DIMENSION = 960
    private const val JPEG_QUALITY = 76
    private const val MAX_ENCODED_BASE64_CHARS = 8 * 1024 * 1024
    private const val MAX_RAW_URI_BYTES = 20L * 1024L * 1024L

    fun encodeUriToBase64(context: Context, uri: Uri): String? = runCatching {
        val knownSize = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
        }.getOrNull()
        if (knownSize != null && knownSize > MAX_RAW_URI_BYTES) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        } ?: return null

        val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight)
        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            )
        } ?: return null

        val scaled = if (max(decoded.width, decoded.height) > MAX_DIMENSION) {
            val ratio = MAX_DIMENSION.toFloat() / max(decoded.width, decoded.height).toFloat()
            val w = (decoded.width * ratio).toInt().coerceAtLeast(1)
            val h = (decoded.height * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, w, h, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        scaled.recycle()
        val encoded = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        encoded.takeIf { it.length <= MAX_ENCODED_BASE64_CHARS }
    }.getOrNull()

    fun decodeBase64ToImageBitmap(base64: String): ImageBitmap? {
        if (base64.isBlank() || base64.length > MAX_ENCODED_BASE64_CHARS) return null
        return runCatching {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val sampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight)
            BitmapFactory.decodeByteArray(
                bytes,
                0,
                bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            )?.asImageBitmap()
        }.getOrNull()
    }

    private fun computeSampleSize(width: Int, height: Int): Int {
        val largest = max(width, height)
        if (largest <= MAX_DIMENSION) return 1
        var s = 1
        while (largest / (s * 2) >= MAX_DIMENSION) s *= 2
        return s
    }
}
