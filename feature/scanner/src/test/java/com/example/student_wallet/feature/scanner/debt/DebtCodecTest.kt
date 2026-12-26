package com.example.student_wallet.feature.scanner.debt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DebtCodecTest {

    private val account = ReceivingAccount("970436", "0123456789", "Nguyễn Văn A")

    private val plain = RepaymentRequest(
        id = "a",
        debtorName = "Bình",
        amount = 50_000L,
        content = "Tiền ăn trưa",
        account = account,
        createdAtEpochMillis = 1_000L,
    )

    private val awkward = RepaymentRequest(
        id = "b",
        debtorName = "An | \"Tí\"\nphòng 2\r\n\\p\\n\\",
        amount = 999_999_999_999L,
        content = "|||\\\\\n\t",
        account = account.copy(holderName = "A|B\\C\nD"),
        createdAtEpochMillis = 2_000L,
        paidAtEpochMillis = 3_000L,
        receiptPath = "/data/files/receipts/odd|name.webp",
    )

    @Test
    fun requestsSurviveARoundTrip() {
        val decoded = DebtCodec.decodeRequests(DebtCodec.encodeRequests(listOf(plain, awkward)))

        assertEquals(listOf(plain, awkward), decoded.requests)
        assertTrue(decoded.unreadable.isEmpty())
    }

    @Test
    fun linkedAndLegacyRecordsCanCoexist() {
        val legacy = "1|old|An|2000||970436|DEMO0000|A|10|20|"
        val linked = awkward.copy(walletTransactionId = 55L)
        val encoded = DebtCodec.encodeRequests(listOf(linked))
        val broken = listOf(encoded.dropLast(2) + "0", encoded.dropLast(2) + "bad")
        val data = DebtCodec.decodeRequests((listOf(legacy, encoded) + broken).joinToString("\n"))
        assertNull(data.requests.first().walletTransactionId)
        assertEquals(legacy, DebtCodec.encodeRequests(data.requests.take(1)))
        assertEquals(linked, data.requests.last())
        assertEquals(broken, data.unreadable)
    }

    @Test
    fun theLastAppUsedSurvivesWithEveryOtherField() {
        val asked = plain.copy(paymentCode = "SW12AB34CD", askedAtEpochMillis = 9L, askedVia = "Zalo")
        val all = listOf(
            asked, asked.copy(id = "2", askedVia = null),
            asked.copy(id = "3", paidAtEpochMillis = 20L, walletTransactionId = 5L, serverVersion = 2, recordInWallet = false, notificationId = "n"),
            plain.copy(id = "4", paymentCode = "SW12AB34CE"),
        )
        val text = DebtCodec.encodeRequests(all)
        assertEquals(all, DebtCodec.decodeRequests(text).requests)
        assertEquals(1, DebtCodec.decodeRequests(DebtCodec.encodeRequests(listOf(asked)).replace("|9|", "|x|")).unreadable.size)
    }

    @Test
    fun groupsAndCashSurviveAndOlderRecordsKeepTheirFormat() {
        val coded = plain.copy(paymentCode = "SW12AB34CD")
        val all = listOf(
            coded.copy(groupId = "g|1"),
            coded.copy(id = "2", groupId = "g|1", changed = true, askedAtEpochMillis = 9L, askedVia = "Zalo"),
            coded.copy(id = "3", byCash = true, paidAtEpochMillis = 20L, walletTransactionId = 5L, serverVersion = 2, notificationId = "n"),
            coded.copy(id = "4"),
        )
        val text = DebtCodec.encodeRequests(all)
        assertEquals(listOf("6", "6", "6", "3"), text.lines().map { it.substringBefore('|') })
        assertEquals(all, DebtCodec.decodeRequests(text).requests)
        val broken = text.lines().first().replace("|false|false", "|false|maybe")
        assertEquals(listOf(broken), DebtCodec.decodeRequests(broken).unreadable)
    }

    @Test
    fun emptyTextHoldsNoRequests() {
        val decoded = DebtCodec.decodeRequests(DebtCodec.encodeRequests(emptyList()))

        assertTrue(decoded.requests.isEmpty())
        assertTrue(decoded.unreadable.isEmpty())
    }

    @Test
    fun accountSurvivesARoundTrip() {
        val odd = account.copy(holderName = "Lê | Thị\n\\ B")

        assertEquals(odd, DebtCodec.decodeAccount(DebtCodec.encodeAccount(odd)))
    }

    @Test
    fun corruptRecordsAreSkippedAndTheRestKept() {
        val good = DebtCodec.encodeRequests(listOf(plain))
        val corrupt = listOf(
            "garbage",
            "1|too|few|fields",
            "2|c|Name|10|x|970436|0123456789|A|1||",
            "1||Name|10|x|970436|0123456789|A|1||",
            "1|c|Name|abc|x|970436|0123456789|A|1||",
            "1|c|Name|0|x|970436|0123456789|A|1||",
            "1|c|Name|10|x|97|0123456789|A|1||",
            "1|c|Name|10|x|970436|!!|A|1||",
            "1|c|Name|10|x|970436|0123456789|A|soon||",
            "1|c|Name|10|x|970436|0123456789|A|1|later|",
            "1|c|Bad\\q|10|x|970436|0123456789|A|1||",
            "1|c|Name|10|x|970436|0123456789|A|1||dangling\\",
        )

        val decoded = DebtCodec.decodeRequests((corrupt + good).joinToString("\n"))

        assertEquals(listOf(plain), decoded.requests)
        assertEquals(corrupt, decoded.unreadable)
    }

    @Test
    fun repeatedIdIsReadOnce() {
        val text = DebtCodec.encodeRequests(listOf(plain, plain.copy(amount = 1L)))

        val decoded = DebtCodec.decodeRequests(text)

        assertEquals(listOf(plain), decoded.requests)
        assertEquals(1, decoded.unreadable.size)
    }

    @Test
    fun unreadableRecordsAreWrittenBack() {
        val text = DebtCodec.encodeRequests(listOf(plain), unreadable = listOf("from|elsewhere"))

        val decoded = DebtCodec.decodeRequests(text)

        assertEquals(listOf(plain), decoded.requests)
        assertEquals(listOf("from|elsewhere"), decoded.unreadable)
    }

    @Test
    fun corruptAccountIsIgnored() {
        assertNull(DebtCodec.decodeAccount(""))
        assertNull(DebtCodec.decodeAccount("1|970436|0123456789"))
        assertNull(DebtCodec.decodeAccount("1|bank|0123456789|A"))
        assertNull(DebtCodec.decodeAccount("1|970436|0123456789|A\\x"))
    }

    @Test
    fun serverConfirmationSurvivesARoundTripAndOldRecordsStillRead() {
        val coded = plain.copy(paymentCode = "SW12AB34CD", paidAtEpochMillis = 9L)
        val confirmed = coded.copy(id = "s", serverVersion = 2, notificationId = "n", walletTransactionId = 4L)
        val text = DebtCodec.encodeRequests(listOf(coded, confirmed))
        assertEquals(listOf("3", "4"), text.lines().map { it.substringBefore('|') })
        assertEquals(listOf(coded, confirmed), DebtCodec.decodeRequests(text).requests)

        val broken = listOf(text.lines()[1].dropLast(1) + "0", text.lines()[1].substringBeforeLast('|'))
        assertEquals(broken, DebtCodec.decodeRequests(broken.joinToString("\n")).unreadable)
    }
}
