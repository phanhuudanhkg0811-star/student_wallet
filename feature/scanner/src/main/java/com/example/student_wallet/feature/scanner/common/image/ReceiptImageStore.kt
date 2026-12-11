package com.example.student_wallet.feature.scanner.common.image

import android.net.Uri
import java.io.File

/** A compressed receipt picture kept in app storage. */
data class StoredReceipt(
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
)

interface ReceiptImageStore {

    /** A new, not yet existing temporary file for a camera shot. */
    fun newCaptureFile(): File

    /** Copies a gallery picture into a temporary file. Returns null when it cannot be read. */
    suspend fun importFromUri(uri: Uri): File?

    /**
     * Compresses [source] to WebP in the receipts folder, applying its EXIF orientation.
     * The source file is left in place.
     *
     * @return absolute path to store in `Transaction.receiptImagePath`.
     * @throws java.io.IOException when the source is not a readable image or cannot be written.
     */
    suspend fun saveAsReceipt(source: File): String

    /** Saved receipts, newest first. */
    suspend fun listReceipts(): List<StoredReceipt>

    /** Deletes a saved receipt or a temporary capture. Other files are never touched. */
    suspend fun delete(path: String): Boolean
}
