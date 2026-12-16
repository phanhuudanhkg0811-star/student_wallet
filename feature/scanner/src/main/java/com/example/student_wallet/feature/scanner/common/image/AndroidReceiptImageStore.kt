package com.example.student_wallet.feature.scanner.common.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import androidx.core.graphics.scale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

class AndroidReceiptImageStore(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptImageStore {

    // The folder name is shared with the encrypted backup feature, which archives it.
    private val receiptsDir get() = File(context.filesDir, RECEIPTS_DIR)
    private val captureDir get() = File(context.cacheDir, CAPTURE_DIR)

    override fun newCaptureFile(): File {
        captureDir.mkdirs()
        // Captures left behind when the process died mid flow are never reused.
        val staleBefore = System.currentTimeMillis() - STALE_CAPTURE_MILLIS
        captureDir.listFiles()?.filter { it.lastModified() < staleBefore }?.forEach { it.delete() }
        return File(captureDir, "capture_${uniqueSuffix()}.jpg")
    }

    override suspend fun importFromUri(uri: Uri): File? = withContext(ioDispatcher) {
        val target = newCaptureFile()
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            input.use { source -> target.outputStream().use { source.copyTo(it) } }
            target
        } catch (e: IOException) {
            target.delete()
            null
        } catch (e: SecurityException) {
            target.delete()
            null
        }
    }

    override suspend fun saveAsReceipt(source: File): String = withContext(ioDispatcher) {
        val bitmap = decodeUpright(source)
        receiptsDir.mkdirs()
        val target = File(receiptsDir, "receipt_${uniqueSuffix()}.webp")
        try {
            target.outputStream().use { output ->
                if (!bitmap.compress(webpFormat(), WEBP_QUALITY, output)) {
                    throw IOException("Could not encode the receipt picture")
                }
            }
        } catch (e: IOException) {
            target.delete()
            throw e
        } finally {
            bitmap.recycle()
        }
        target.absolutePath
    }

    override suspend fun listReceipts(): List<StoredReceipt> = withContext(ioDispatcher) {
        if (!receiptsDir.exists()) return@withContext emptyList()
        (receiptsDir.listFiles() ?: throw IOException("Cannot list receipts"))
            .filter { it.isFile }
            .map { StoredReceipt(it.absolutePath, it.length(), it.lastModified()) }
            .sortedByDescending { it.lastModifiedMillis }
    }

    override suspend fun delete(path: String): Boolean = withContext(ioDispatcher) {
        val file = File(path).canonicalFile
        val allowedParents = listOf(receiptsDir.canonicalFile, captureDir.canonicalFile)
        val parent = file.parentFile ?: return@withContext false
        parent in allowedParents && file.delete()
    }

    private fun decodeUpright(source: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Not a readable image")
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizing.sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE_PX)
        }
        val decoded = BitmapFactory.decodeFile(source.path, options)
            ?: throw IOException("Not a readable image")

        val (width, height) = ImageSizing.fitWithin(decoded.width, decoded.height, MAX_EDGE_PX)
        val scaled = decoded.scale(width, height)
        if (scaled !== decoded) decoded.recycle()

        val matrix = orientationMatrix(source) ?: return scaled
        val rotated = Bitmap.createBitmap(scaled, 0, 0, scaled.width, scaled.height, matrix, true)
        if (rotated !== scaled) scaled.recycle()
        return rotated
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            Bitmap.CompressFormat.WEBP
        }

    private fun uniqueSuffix(): String =
        "${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"

    private companion object {
        const val RECEIPTS_DIR = "receipts"
        const val CAPTURE_DIR = "scanner_captures"
        const val MAX_EDGE_PX = 2048
        const val WEBP_QUALITY = 82
        const val STALE_CAPTURE_MILLIS = 24L * 60 * 60 * 1000
    }
}

internal fun orientationMatrix(source: File): Matrix? {
    val orientation = try {
        ExifInterface(source.path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    } catch (e: IOException) {
        ExifInterface.ORIENTATION_NORMAL
    }
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return null
    }
    return matrix
}
