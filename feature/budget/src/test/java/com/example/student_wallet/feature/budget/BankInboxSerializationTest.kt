package com.example.student_wallet.feature.budget

import com.example.student_wallet.feature.budget.banklistener.BankDirection
import com.example.student_wallet.feature.budget.banklistener.BankDraft
import com.example.student_wallet.feature.budget.banklistener.BankInboxCodec
import com.example.student_wallet.feature.budget.banklistener.BankInboxItem
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BankInboxSerializationTest {
    private val sample = listOf(
        BankInboxItem(BankDraft(50_000L, BankDirection.EXPENSE, "Ăn trưa", "fp-1", setOf("DEMO123", "DEMO456")), "demo.bank", 1_000L),
        BankInboxItem(BankDraft(120_000L, BankDirection.INCOME, "SW1234ABCD", "fp-2"), "demo.bank", 2_000L),
    )

    @Test fun roundTripsPendingItems() {
        val encoded = BankInboxCodec.encodePending(sample)
        assertEquals(sample, BankInboxCodec.decodePending(encoded))
        assertTrue(BankInboxCodec.decodePending(null).isEmpty())
    }

    @Test fun malformedOuterJsonReturnsEmptyList() {
        assertTrue(BankInboxCodec.decodePending("not json {").isEmpty())
        assertTrue(BankInboxCodec.decodeReviewed("{oops").isEmpty())
    }

    @Test fun skipsCorruptPendingEntryAndPreservesValidSiblings() {
        val mixed = JSONArray().apply {
            put(
                JSONObject()
                    .put("id", "fp-1")
                    .put("amount", 50_000L)
                    .put("type", "EXPENSE")
                    .put("note", "Coffee")
                    .put("source", "demo.bank")
                    .put("at", 1_000L),
            )
            put(
                JSONObject()
                    .put("id", "fp-bad-type")
                    .put("amount", 10_000L)
                    .put("type", "UNKNOWN")
                    .put("note", "Broken")
                    .put("source", "demo.bank")
                    .put("at", 1_500L),
            )
            put(
                JSONObject()
                    .put("id", "fp-missing-amount")
                    .put("type", "INCOME")
                    .put("note", "Broken")
                    .put("source", "demo.bank")
                    .put("at", 1_600L),
            )
            put(
                JSONObject()
                    .put("id", "fp-2")
                    .put("amount", 80_000L)
                    .put("type", "INCOME")
                    .put("note", "Bonus")
                    .put("source", "demo.bank")
                    .put("at", 2_000L),
            )
        }.toString()

        val decoded = BankInboxCodec.decodePending(mixed)
        assertEquals(listOf("fp-1", "fp-2"), decoded.map { it.draft.fingerprint })
        assertTrue(decoded.all { it.draft.mentions.isEmpty() })
    }

    @Test fun reviewedCodecRoundTripsAndAppendsFifoWithDeduplication() {
        val encoded = BankInboxCodec.encodeReviewed(listOf("a", "b", "c"))
        assertEquals(listOf("a", "b", "c"), BankInboxCodec.decodeReviewed(encoded))

        val appended = BankInboxCodec.appendReviewed(listOf("a", "b", "c"), "d", maxSize = 3)
        assertEquals(listOf("b", "c", "d"), appended)

        val deduped = BankInboxCodec.appendReviewed(listOf("a", "b", "c"), "a", maxSize = 3)
        assertEquals(listOf("b", "c", "a"), deduped)
    }
}
