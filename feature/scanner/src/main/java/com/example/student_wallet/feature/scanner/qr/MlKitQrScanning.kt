package com.example.student_wallet.feature.scanner.qr

import android.content.Context
import androidx.core.net.toUri
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The caller owns the returned scanner and must close it. */
internal fun newQrScanner(): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build(),
)

internal fun List<Barcode>.rawValues(): List<String> =
    mapNotNull { barcode -> barcode.rawValue?.takeIf { it.isNotBlank() } }

internal fun Throwable.toQrDecodeFailure(): QrDecodeFailure =
    if (this is MlKitException && errorCode == MlKitException.UNAVAILABLE) {
        QrDecodeFailure.MODEL_NOT_READY
    } else {
        QrDecodeFailure.SCANNER_ERROR
    }

class MlKitQrImageDecoder(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : QrImageDecoder {

    override suspend fun decode(imageUri: String): List<String> {
        val image = withContext(ioDispatcher) {
            try {
                InputImage.fromFilePath(context, imageUri.toUri())
            } catch (e: Exception) {
                // Besides IOException, broken or revoked pictures surface as runtime errors.
                throw QrDecodeException(QrDecodeFailure.UNREADABLE_IMAGE, e)
            }
        }
        val scanner = newQrScanner()
        return try {
            scanner.process(image).awaitResult().rawValues()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw QrDecodeException(e.toQrDecodeFailure(), e)
        } finally {
            scanner.close()
        }
    }
}

private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resume(task.result)
        }
    }
}
