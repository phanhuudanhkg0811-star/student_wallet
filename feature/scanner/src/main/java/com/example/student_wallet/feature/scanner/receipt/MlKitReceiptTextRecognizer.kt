package com.example.student_wallet.feature.scanner.receipt

import android.graphics.BitmapFactory
import android.media.ExifInterface
import com.example.student_wallet.feature.scanner.common.image.ImageSizing
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** On-device recognition backed by the model delivered through Google Play services. */
class MlKitReceiptTextRecognizer(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReceiptTextRecognizer {

    override suspend fun recognize(imagePath: String): List<RecognizedLine> {
        // Decoding is too slow for the main thread.
        val image = withContext(ioDispatcher) { loadImage(imagePath) }
        val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            client.process(image).awaitResult().toLines()
        } catch (e: MlKitException) {
            if (e.errorCode == MlKitException.UNAVAILABLE) throw OcrModelUnavailableException(e)
            throw e
        } finally {
            client.close()
        }
    }

    /**
     * Gallery pictures can reach 50 or 200 megapixels, which do not fit in memory at full size.
     * Large pictures are sub-sampled; ordinary camera shots keep their full resolution.
     */
    private fun loadImage(path: String): InputImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a readable image")
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageSizing.sampleSize(bounds.outWidth, bounds.outHeight, OCR_EDGE_PX)
        }
        val bitmap = try {
            BitmapFactory.decodeFile(path, options)
        } catch (e: OutOfMemoryError) {
            throw IOException("Not enough memory to read the picture", e)
        } ?: throw IOException("Not a readable image")
        return InputImage.fromBitmap(bitmap, rotationDegrees(path))
    }

    private fun rotationDegrees(path: String): Int {
        val orientation = try {
            ExifInterface(path).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        } catch (e: IOException) {
            ExifInterface.ORIENTATION_NORMAL
        }
        return when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
            else -> 0
        }
    }

    private fun Text.toLines(): List<RecognizedLine> =
        textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { box ->
                RecognizedLine(line.text, box.left, box.top, box.right, box.bottom)
            }
        }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
        addOnSuccessListener { continuation.resume(it) }
        addOnFailureListener { continuation.resumeWithException(it) }
        addOnCanceledListener { continuation.cancel() }
    }

    private companion object {
        /** Pictures are sub-sampled only while the longer edge stays at least this long. */
        const val OCR_EDGE_PX = 2048
    }
}
