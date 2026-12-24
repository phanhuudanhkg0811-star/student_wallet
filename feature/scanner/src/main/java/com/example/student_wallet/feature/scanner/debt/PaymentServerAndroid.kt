package com.example.student_wallet.feature.scanner.debt

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** One shared token is only acceptable for a demo, so release builds never offer the server. */
internal fun paymentServer(context: Context): PaymentServer {
    val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    return if (debuggable) HttpPaymentServer(PrivateServerLinkStore(context), UrlConnectionTransport)
    else PaymentServer.Disabled
}

/** Kept out of Android backups, so the token never leaves this phone. */
private class PrivateServerLinkStore(context: Context) : ServerLinkStore {
    private val store = PreferenceDataStoreFactory.create {
        File(context.noBackupFilesDir, "payment_server.preferences_pb")
    }

    override val link = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val address = prefs[ADDRESS]
            val token = prefs[TOKEN]
            if (address == null || token == null) null else ServerLink(address, token, prefs[BANK])
        }

    override suspend fun save(link: ServerLink?) {
        store.edit { prefs ->
            prefs.clear()
            if (link != null) {
                prefs[ADDRESS] = link.address
                prefs[TOKEN] = link.token
                link.bankBin?.let { prefs[BANK] = it }
            }
        }
    }

    private companion object {
        val ADDRESS = stringPreferencesKey("address")
        val TOKEN = stringPreferencesKey("token")
        val BANK = stringPreferencesKey("bank")
    }
}

internal object UrlConnectionTransport : ServerTransport {
    private const val TIMEOUT_MS = 6_000
    private const val MAX_REPLY_BYTES = 16_384

    override suspend fun post(url: String, token: String, body: String) = withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // A redirect could send the token to another host.
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            ServerReply(code, stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4_096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                    if (output.size() > MAX_REPLY_BYTES) throw IOException("Reply too large")
                }
                output.toString("UTF-8")
            }.orEmpty())
        } finally {
            connection.disconnect()
        }
    }
}
