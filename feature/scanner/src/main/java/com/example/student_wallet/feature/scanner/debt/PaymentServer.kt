package com.example.student_wallet.feature.scanner.debt

import java.io.IOException
import java.net.URI
import java.net.URISyntaxException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.json.JSONException
import org.json.JSONObject

enum class ServerStatus { PENDING, MATCHED, SHORT, OVER, REVIEW, EXPIRED, CLOSED }

/** What SePay told the server. It never proves settlement, so the user still confirms. */
data class ServerPayment(
    val status: ServerStatus,
    val version: Int,
    val needsReview: Boolean,
    /** Null when there is no transaction or more than one. */
    val received: Long? = null,
)

/** One debit the server matched to the app's own code. [changed] means SePay later sent different data for it. */
data class ServerDebit(val id: Long, val amount: Long, val at: Long, val changed: Boolean)

enum class ServerFailure(val message: String, val retry: Boolean = false) {
    OFFLINE("Chưa kết nối được máy chủ.", retry = true),
    BUSY("Máy chủ đang bận.", retry = true),
    UNAUTHORIZED("Mã kết nối không đúng hoặc đã bị thu hồi."),
    OTHER_ACCOUNT("Tài khoản nhận khác với tài khoản đã nối SePay."),
    CONFLICT("Mã SW này không khớp dữ liệu trên máy chủ."),
    UNSUPPORTED("Máy chủ trả lời không đúng định dạng."),
}

class ServerException(val failure: ServerFailure) : IOException(failure.name)

/** Optional SePay check. Every other part of the debt flow works without it. */
interface PaymentServer {
    val available: Boolean

    /** Host name of the paired server, or null when the app only works on the phone. */
    val host: Flow<String?>

    /** BIN of the bank account linked to the server. Its money out can be checked too. */
    val bankBin: Flow<String?>

    /** Saves the pairing only after the server accepts the token and the receiving account. */
    suspend fun connect(address: String, token: String, account: ReceivingAccount)

    suspend fun disconnect()

    /** Registers the request if needed and returns its latest state. Safe to repeat. */
    suspend fun check(request: RepaymentRequest): ServerPayment

    /** Registers an expense code if needed and returns the debits seen so far. Safe to repeat. */
    suspend fun expense(id: String, code: String, amount: Long, bankBin: String): List<ServerDebit>

    object Disabled : PaymentServer {
        override val available = false
        override val host = flowOf<String?>(null)
        override val bankBin = flowOf<String?>(null)
        override suspend fun connect(address: String, token: String, account: ReceivingAccount) =
            throw ServerException(ServerFailure.UNSUPPORTED)
        override suspend fun disconnect() = Unit
        override suspend fun check(request: RepaymentRequest) = throw ServerException(ServerFailure.UNSUPPORTED)
        override suspend fun expense(id: String, code: String, amount: Long, bankBin: String) =
            throw ServerException(ServerFailure.UNSUPPORTED)
    }
}

/** A plain class, so the token cannot leak through a generated toString. */
internal class ServerLink(val address: String, val token: String, val bankBin: String?)

internal interface ServerLinkStore {
    val link: Flow<ServerLink?>
    suspend fun save(link: ServerLink?)
}

internal class ServerReply(val code: Int, val body: String)

internal fun interface ServerTransport {
    /** @throws IOException when no complete answer arrives. */
    suspend fun post(url: String, token: String, body: String): ServerReply
}

internal object ServerAddress {
    private val LOCAL_HOSTS = setOf("10.0.2.2", "localhost", "127.0.0.1")

    /** Returns a bare origin, or null. Plain HTTP is only accepted for a server on this computer. */
    fun parse(text: String): String? {
        val trimmed = text.trim().trimEnd('/')
        val uri = try {
            URI(if ("://" in trimmed) trimmed else "https://$trimmed")
        } catch (_: URISyntaxException) {
            return null
        }
        val host = uri.host ?: return null
        val secure = uri.scheme == "https" || (uri.scheme == "http" && host in LOCAL_HOSTS)
        val bare = uri.rawPath.isNullOrEmpty() && uri.rawQuery == null && uri.rawFragment == null && uri.rawUserInfo == null
        return if (secure && bare) uri.toString() else null
    }
}

internal class HttpPaymentServer(
    private val links: ServerLinkStore,
    private val transport: ServerTransport,
) : PaymentServer {
    override val available = true
    override val host = links.link.map { it?.let { link -> URI(link.address).host } }
    override val bankBin = links.link.map { it?.bankBin }

    override suspend fun connect(address: String, token: String, account: ReceivingAccount) {
        val origin = requireNotNull(ServerAddress.parse(address))
        val link = ServerLink(origin, token.trim(), account.bankBin)
        post(link, "/v1/receiver/check", receiver(account))
        links.save(link)
    }

    override suspend fun disconnect() = links.save(null)

    override suspend fun check(request: RepaymentRequest): ServerPayment {
        val link = links.link.first() ?: throw ServerException(ServerFailure.UNAUTHORIZED)
        val code = requireNotNull(request.paymentCode)
        val reply = post(link, "/v1/requests", receiver(request.account)
            .put("requestId", request.id)
            .put("paymentCode", code)
            .put("amountVnd", request.amount))
        try {
            val payment = ServerPayment(
                status = ServerStatus.valueOf(reply.getString("status")),
                version = reply.getInt("version"),
                needsReview = reply.getBoolean("needsReview"),
                received = if (reply.isNull("receivedVnd")) null else reply.getLong("receivedVnd"),
            )
            val sameRequest = reply.getString("requestId") == request.id &&
                reply.getString("paymentCode") == code && reply.getLong("amountVnd") == request.amount
            val consistent = payment.status != ServerStatus.MATCHED ||
                (payment.received == request.amount && !payment.needsReview)
            if (sameRequest && consistent) return payment
        } catch (_: JSONException) {
        } catch (_: IllegalArgumentException) {
        }
        throw ServerException(ServerFailure.UNSUPPORTED)
    }

    override suspend fun expense(id: String, code: String, amount: Long, bankBin: String): List<ServerDebit> {
        val link = links.link.first() ?: throw ServerException(ServerFailure.UNAUTHORIZED)
        val reply = post(link, "/v1/expenses", JSONObject()
            .put("requestId", id)
            .put("paymentCode", code)
            .put("amountVnd", amount)
            .put("bankBin", bankBin))
        try {
            if (reply.getString("requestId") == id && reply.getString("paymentCode") == code && reply.getLong("amountVnd") == amount) {
                val rows = reply.getJSONArray("transactions")
                return List(rows.length()) { index ->
                    val row = rows.getJSONObject(index)
                    ServerDebit(
                        id = row.getLong("transactionId"),
                        amount = row.getLong("amountVnd"),
                        at = row.getLong("occurredAt"),
                        changed = row.getBoolean("changed"),
                    )
                }
            }
        } catch (_: JSONException) {
        }
        throw ServerException(ServerFailure.UNSUPPORTED)
    }

    private fun receiver(account: ReceivingAccount) = JSONObject()
        .put("bankBin", account.bankBin)
        .put("accountNumber", account.accountNumber)

    private suspend fun post(link: ServerLink, path: String, body: JSONObject): JSONObject {
        val reply = try {
            transport.post(link.address + path, link.token, body.toString())
        } catch (_: IOException) {
            throw ServerException(ServerFailure.OFFLINE)
        }
        val json = try {
            JSONObject(reply.body)
        } catch (_: JSONException) {
            null
        }
        val failure = when {
            reply.code == 200 && json != null -> return json
            reply.code == 401 -> ServerFailure.UNAUTHORIZED
            reply.code == 409 && json?.optString("error") == "account_mismatch" -> ServerFailure.OTHER_ACCOUNT
            reply.code == 409 -> ServerFailure.CONFLICT
            reply.code == 429 || reply.code >= 500 -> ServerFailure.BUSY
            else -> ServerFailure.UNSUPPORTED
        }
        throw ServerException(failure)
    }
}
