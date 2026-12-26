package com.example.student_wallet.feature.scanner.common.image

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Adds a PNG to Pictures/Student Wallet, where every gallery and bank app finds it. Earlier pictures of this
 * app whose name starts with [replacing] are removed first. Returns false when nothing was saved.
 */
@RequiresApi(Build.VERSION_CODES.Q)
internal suspend fun savePicture(
    context: Context,
    name: String,
    replacing: String? = null,
    write: (OutputStream) -> Unit,
): Boolean = withContext(Dispatchers.IO) {
    val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    val resolver = context.contentResolver
    var added: Uri? = null
    try {
        if (replacing != null) {
            resolver.delete(
                images, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                arrayOf(context.packageName, "$replacing%"),
            )
        }
        val uri = requireNotNull(
            resolver.insert(
                images,
                ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Student Wallet")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                },
            ),
        )
        added = uri
        requireNotNull(resolver.openOutputStream(uri)).use(write)
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        added?.let { runCatching { resolver.delete(it, null, null) } }
        false
    }
}
