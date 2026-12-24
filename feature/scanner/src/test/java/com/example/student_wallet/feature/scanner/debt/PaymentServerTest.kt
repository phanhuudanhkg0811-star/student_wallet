package com.example.student_wallet.feature.scanner.debt

import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class PaymentServerTest {
    private val account = ReceivingAccount("970422", "0123456789", "NGUYEN VAN A")
    private val request = RepaymentRequest("33333333-3333-4333-8333-333333333333", "Bình", 120_000, "Tiền ăn",
        account, 10, paymentCode = "SWA1B2C3D4")
    private val links = object : ServerLinkStore {
        override val link = MutableStateFlow<ServerLink?>(null)
        override suspend fun save(link: ServerLink?) { this.link.value = link }
    }
    private val sent = mutableListOf<Triple<String, String, String>>()
    private var reply: () -> ServerReply = { ServerReply(200, "{}") }
    private val server = HttpPaymentServer(links) { url, token, body ->
        sent += Triple(url, token, body)
        reply()
    }

    private fun state(status: String, received: Any = JSONObject.NULL, review: Boolean = false) = JSONObject()
        .put("requestId", request.id).put("paymentCode", "SWA1B2C3D4").put("amountVnd", 120_000)
        .put("status", status).put("version", 2).put("needsReview", review).put("receivedVnd", received)

    private fun failureOf(block: suspend () -> Unit): ServerFailure? = runBlocking {
        try {
            block()
            null
        } catch (e: ServerException) {
            e.failure
        }
    }

    @Test fun addressMustBeABareHttpsOrigin() {
        assertEquals("https://f22.test", ServerAddress.parse(" f22.test/ "))
        assertEquals("https://f22.test:8443", ServerAddress.parse("https://f22.test:8443"))
        assertEquals("http://10.0.2.2:8787", ServerAddress.parse("http://10.0.2.2:8787"))
        for (bad in listOf("", "http://f22.test", "http://10.0.2.2.evil.test", "https://user@f22.test", "ftp://f22.test",
            "https://f22.test/v1", "https://f22.test?x=1", "https://f22.test#x", "không hợp lệ")) {
            assertNull(bad, ServerAddress.parse(bad))
        }
    }

    @Test fun pairingIsSavedOnlyAfterTheServerAgrees() = runBlocking {
        reply = { ServerReply(409, """{"error":"account_mismatch"}""") }
        assertEquals(ServerFailure.OTHER_ACCOUNT, failureOf { server.connect("https://f22.test", " secret ", account) })
        assertNull(server.host.first())
        reply = { ServerReply(200, """{"success":true}""") }
        server.connect("https://f22.test/", " secret ", account)
        assertEquals("f22.test", server.host.first())
        assertEquals("https://f22.test/v1/receiver/check" to "secret", sent.last().let { it.first to it.second })
        assertEquals("970422", server.bankBin.first())
        server.disconnect()
        assertEquals(ServerFailure.UNAUTHORIZED, failureOf { server.check(request) })
    }

    @Test fun sendsOnlyWhatMatchingNeeds() = runBlocking {
        links.save(ServerLink("https://f22.test", "secret", "970422"))
        reply = { ServerReply(200, state("MATCHED", 120_000).toString()) }
        assertEquals(ServerPayment(ServerStatus.MATCHED, 2, false, 120_000), server.check(request))
        val body = JSONObject(sent.single().third)
        assertEquals(setOf("requestId", "paymentCode", "amountVnd", "bankBin", "accountNumber"), body.keys().asSequence().toSet())
        assertEquals("0123456789", body.getString("accountNumber"))
        assertFalse(links.link.value.toString().contains("secret"))
        assertFalse(DebtIntent.ConnectServer("a", "secret").toString().contains("secret"))
    }

    @Test fun readsEveryStatus() = runBlocking {
        links.save(ServerLink("https://f22.test", "secret", "970422"))
        reply = { ServerReply(200, state("SHORT", 100_000, true).toString()) }
        assertEquals(ServerPayment(ServerStatus.SHORT, 2, true, 100_000), server.check(request))
        reply = { ServerReply(200, state("REVIEW", review = true).toString()) }
        assertNull(server.check(request).received)
        for (status in listOf("PENDING", "EXPIRED", "CLOSED")) {
            reply = { ServerReply(200, state(status).toString()) }
            assertEquals(status, server.check(request).status.name)
        }
    }

    @Test fun explainsFailures() = runBlocking {
        links.save(ServerLink("https://f22.test", "secret", "970422"))
        val other = state("PENDING").put("paymentCode", "SW00000001").toString()
        val cases = listOf(
            ServerReply(401, "{}") to ServerFailure.UNAUTHORIZED,
            ServerReply(409, """{"error":"conflict"}""") to ServerFailure.CONFLICT,
            ServerReply(409, """{"error":"account_mismatch"}""") to ServerFailure.OTHER_ACCOUNT,
            ServerReply(429, "") to ServerFailure.BUSY,
            ServerReply(500, "<html>") to ServerFailure.BUSY,
            ServerReply(302, "") to ServerFailure.UNSUPPORTED,
            ServerReply(404, "{}") to ServerFailure.UNSUPPORTED,
            ServerReply(200, "<html>") to ServerFailure.UNSUPPORTED,
            ServerReply(200, "{}") to ServerFailure.UNSUPPORTED,
            ServerReply(200, state("NEW").toString()) to ServerFailure.UNSUPPORTED,
            ServerReply(200, state("MATCHED", 100_000).toString()) to ServerFailure.UNSUPPORTED,
            ServerReply(200, other) to ServerFailure.UNSUPPORTED,
        )
        for ((answer, failure) in cases) {
            reply = { answer }
            assertEquals("${answer.code} ${answer.body}", failure, failureOf { server.check(request) })
        }
        reply = { throw IOException("no route") }
        assertEquals(ServerFailure.OFFLINE, failureOf { server.check(request) })
    }

    @Test fun expensesSendNoPersonalDetailsAndReturnEachDebit() = runBlocking {
        links.save(ServerLink("https://f22.test", "secret", "970422"))
        val answer = JSONObject().put("requestId", request.id).put("paymentCode", "SX12AB34CD").put("amountVnd", 35_000)
        fun with(rows: String) = JSONObject(answer.toString()).put("transactions", org.json.JSONArray(rows)).toString()
        suspend fun ask() = server.expense(request.id, "SX12AB34CD", 35_000, "970422")

        reply = { ServerReply(200, with("[]")) }
        assertTrue(ask().isEmpty())
        assertEquals("https://f22.test/v1/expenses", sent.single().first)
        assertEquals(setOf("requestId", "paymentCode", "amountVnd", "bankBin"),
            JSONObject(sent.single().third).keys().asSequence().toSet())

        reply = { ServerReply(200, with("""[{"transactionId":9,"amountVnd":35000,"occurredAt":77,"changed":true}]""")) }
        assertEquals(listOf(ServerDebit(9, 35_000, 77, changed = true)), ask())
        for (bad in listOf(answer.toString(), with("[{}]"), with("[]").replace("SX12AB34CD", "SX00000000"))) {
            reply = { ServerReply(200, bad) }
            assertEquals(bad, ServerFailure.UNSUPPORTED, failureOf { ask() })
        }
        reply = { ServerReply(409, """{"error":"account_mismatch"}""") }
        assertEquals(ServerFailure.OTHER_ACCOUNT, failureOf { ask() })
        server.disconnect()
        assertEquals(ServerFailure.UNAUTHORIZED, failureOf { ask() })
    }

    /** Opt in with F22_SERVER_CONFIG, a JSON file holding url, CLIENT_TOKEN, BANK_BIN and ACCOUNT_NUMBER. */
    @Test fun talksToARunningServer() = runBlocking {
        val path = System.getenv("F22_SERVER_CONFIG")
        assumeTrue(path != null)
        val config = JSONObject(File(path!!).readText())
        val real = HttpPaymentServer(links, UrlConnectionTransport)
        val receiver = ReceivingAccount(config.getString("BANK_BIN"), config.getString("ACCOUNT_NUMBER"), "MAU")
        val url = config.getString("url")
        val token = config.getString("CLIENT_TOKEN")
        assertEquals(ServerFailure.UNAUTHORIZED, failureOf { real.connect(url, "wrong", receiver) })
        assertEquals(ServerFailure.OTHER_ACCOUNT,
            failureOf { real.connect(url, token, receiver.copy(accountNumber = "0000000001")) })
        real.connect(url, token, receiver)
        val id = java.util.UUID.randomUUID().toString()
        val fresh = request.copy(id = id, account = receiver, paymentCode = "SW" + id.take(8).uppercase())
        assertEquals(ServerPayment(ServerStatus.PENDING, 1, false), real.check(fresh))
        assertEquals(ServerFailure.CONFLICT, failureOf { real.check(fresh.copy(amount = 1)) })
        if (config.has("matched")) {
            val matched = config.getJSONObject("matched")
            assertTrue(real.check(fresh.copy(id = matched.getString("id"), paymentCode = matched.getString("code"),
                amount = matched.getLong("amount"))).status != ServerStatus.PENDING)
        }
    }
}
