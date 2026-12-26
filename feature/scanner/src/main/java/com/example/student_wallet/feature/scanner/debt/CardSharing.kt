package com.example.student_wallet.feature.scanner.debt

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.example.student_wallet.feature.scanner.common.image.savePicture
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Chat apps with their own button. Package names are repeated in the manifest. */
internal enum class ChatApp(val label: String, val app: String) {
    ZALO("Zalo", "com.zing.zalo"),
    MESSENGER("Messenger", "com.facebook.orca"),
}

/** Hands the card to another app. That app asks who receives it, so no contact is ever read here. */
internal class CardSharing(private val context: Context) {
    fun installed(): List<ChatApp> = ChatApp.entries.filter { context.packageManager.getLaunchIntentForPackage(it.app) != null }

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("", text))
    }

    /** Some apps keep the image and drop the text, so the text is copied as well. Null opens the share sheet of Android. */
    suspend fun send(card: PayCard, text: String, to: ChatApp?, title: String): Boolean = attempt {
        val uri = withContext(Dispatchers.IO) { cardUri(card) }
        copy(text)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            clipData = ClipData.newUri(context.contentResolver, "VietQR", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            setPackage(to?.app)
        }
        context.startActivity(if (to == null) Intent.createChooser(share, title) else share)
    }

    /** Text only. A picture would be charged as MMS. */
    suspend fun sms(text: String): Boolean = attempt {
        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).putExtra("sms_body", text))
    }

    /** False when it could not be saved. Before Android 10 the user picks a place instead, see [canSave]. */
    suspend fun save(card: PayCard): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return savePicture(context, "ThuTien_QR_${System.currentTimeMillis()}.png") { writeCardPng(card, it) }
    }

    val canSave = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    private fun cardUri(card: PayCard): Uri {
        val folder = File(context.cacheDir, "payment_qr").apply { mkdirs() }
        folder.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - DAY_MS }?.forEach { it.delete() }
        val file = File.createTempFile("qr_", ".png", folder)
        file.outputStream().use { writeCardPng(card, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.scanner.receipts", file)
    }

    private suspend fun attempt(action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: Exception) {
        false
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }
}
