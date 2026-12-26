package com.example.student_wallet.core.network

import com.example.student_wallet.core.account.AccountSessionStore
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

class WalletHttpException(val statusCode: Int, message: String) : Exception(message)

/**
 * Shared hardened JSON HTTP client backed by [HttpURLConnection].
 * Disables redirects (preventing Bearer token leaks or HTTPS downgrades) and bounds response size.
 */
class WalletHttpClient(
    private val allowCleartext: Boolean = false,
    private val connectTimeoutMs: Int = DEFAULT_CONNECT_TIMEOUT_MS,
    private val readTimeoutMs: Int = DEFAULT_READ_TIMEOUT_MS,
    private val maxResponseBytes: Int = DEFAULT_MAX_RESPONSE_BYTES,
) {

    fun requestJson(
        serverUrl: String,
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
    ): JSONObject {
        val base = try {
            AccountSessionStore.requireAllowedServerUrl(serverUrl, allowCleartext)
        } catch (e: IllegalArgumentException) {
            throw WalletHttpException(0, e.message ?: "HTTPS required")
        }
        val connection = (URL("$base$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Accept", "application/json")
            if (!token.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (body != null) {
                connection.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(body.toString())
                }
            }
            val code = connection.responseCode
            if (code in 300..399) {
                throw WalletHttpException(code, "Unexpected redirect ($code)")
            }
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val raw = stream?.use { readBoundedUtf8(it, code) }.orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (code !in 200..299) {
                val msg = json?.optString("error")?.takeIf { it.isNotBlank() }
                    ?: "Server error ($code)"
                throw WalletHttpException(code, msg)
            }
            return json ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedUtf8(stream: InputStream, statusCode: Int): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxResponseBytes) {
                throw WalletHttpException(statusCode, "Response too large")
            }
            out.write(buffer, 0, read)
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    companion object {
        const val DEFAULT_CONNECT_TIMEOUT_MS = 10_000
        const val DEFAULT_READ_TIMEOUT_MS = 15_000
        const val DEFAULT_MAX_RESPONSE_BYTES = 8 * 1024 * 1024 // 8 MB (supports base64 settlement proof images safely)
    }
}
