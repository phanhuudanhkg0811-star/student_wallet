package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.model.AmountPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkedSettlementAmountTest {

    private val cap = AmountPolicy.MAX_AMOUNT

    @Test
    fun smallAmountsRemainExact() {
        val amounts = listOf(1L, cap - 1L, cap)
        for (amount in amounts) {
            val transfer = syntheticTransfer(amount = amount)
            assertEquals(amount, transfer.amount)
            assertEquals(amount, transfer.nextPaymentAmount)
            assertEquals(0L, transfer.remainingAfterNextPayment)
            assertFalse(transfer.isCappedInstallment)
            assertTrue(transfer.nextPaymentAmount > 0L)
            assertEquals("10_20", "${transfer.fromUserId}_${transfer.toUserId}")
            assertEquals(LinkedSettlementPairKey(7L, 10L, 20L), transfer.pairKey(7L))

            val qr = buildLinkedTransferQrPayload(transfer)
            assertNotNull(qr)
            assertEquals(amount.toString(), extractEmvTag(qr!!, "54"))
        }
    }

    @Test
    fun installmentConservesDebt() {
        val cases = listOf(
            cap + 1L,
            1_200_000_000L,
            2 * cap,
            2 * cap + 1L,
            2_500_000_000L,
        )
        for (initial in cases) {
            val originalTransfer = syntheticTransfer(amount = initial)
            assertEquals(initial, originalTransfer.amount)
            assertTrue(originalTransfer.isCappedInstallment)
            assertEquals(cap, originalTransfer.nextPaymentAmount)
            assertEquals(initial - cap, originalTransfer.remainingAfterNextPayment)

            var remaining = initial
            var paidTotal = 0L
            var installments = 0
            while (remaining > 0L) {
                val step = syntheticTransfer(amount = remaining)
                val next = step.nextPaymentAmount
                assertTrue("Expected positive installment for remaining=$remaining", next > 0L)
                assertTrue("Expected installment <= cap for remaining=$remaining", next <= cap)
                assertEquals(remaining - next, step.remainingAfterNextPayment)
                assertEquals("10_20", "${step.fromUserId}_${step.toUserId}")
                paidTotal += next
                remaining = step.remainingAfterNextPayment
                installments++
            }
            assertEquals(0L, remaining)
            assertEquals(initial, paidTotal)
            assertTrue(installments >= 2)
        }
    }

    @Test
    fun fullTotalsAndPairKeysRemainUnchangedForCappedSuggestions() {
        val t1 = syntheticTransfer(fromUserId = 10L, toUserId = 20L, amount = 1_200_000_000L)
        val t2 = syntheticTransfer(fromUserId = 11L, toUserId = 20L, amount = 500_000L)
        val suggestions = listOf(t1, t2)

        assertEquals(1_200_500_000L, suggestions.sumOf { it.amount })
        assertEquals(cap + 500_000L, suggestions.sumOf { it.nextPaymentAmount })
        assertEquals(listOf("10_20", "11_20"), suggestions.map { "${it.fromUserId}_${it.toUserId}" })
        assertEquals(0L, syntheticTransfer(amount = 0L).nextPaymentAmount)
        assertNull(buildLinkedTransferQrPayload(syntheticTransfer(amount = 0L)))
    }

    @Test
    fun syntheticQrEncodesBoundedNextPaymentAmount() {
        val transfer = syntheticTransfer(amount = 1_200_000_000L)
        val qr = buildLinkedTransferQrPayload(transfer)
        assertNotNull(qr)
        assertEquals("999000000", extractEmvTag(qr!!, "54"))
        assertEquals(1_200_000_000L, transfer.amount)
        assertEquals(201_000_000L, transfer.remainingAfterNextPayment)

        val unconfiguredBank = transfer.copy(recipientBankProfile = BankProfile())
        assertNull(buildLinkedTransferQrPayload(unconfiguredBank))
    }

    @Test
    fun blockedPairsAndPendingToConfirmedOrRejectedTransitions() {
        val groupId = 7L
        val pendingRow = syntheticSettlement(
            id = 1L,
            fromUserId = 10L,
            toUserId = 20L,
            amount = cap,
            status = LinkedSettlementStatus.PENDING_CONFIRMATION,
        )
        val pendingDetail = syntheticDetail(
            groupId = groupId,
            transfers = listOf(syntheticTransfer(10L, 20L, 1_200_000_000L)),
            settlements = listOf(pendingRow),
        )
        val pairKey = LinkedSettlementPairKey(groupId, 10L, 20L)

        // Pending confirmation blocks the pair and closes any active sheet for it.
        val blockedPending = deriveBlockedSettlementPairs(emptyList(), pendingDetail)
        assertEquals(setOf(pairKey), blockedPending)
        assertNull(
            revalidateActiveTransferSheet(
                active = pendingDetail.suggestedTransfers.single(),
                detail = pendingDetail,
                isStale = false,
                isLoggedIn = true,
                blockedPairs = blockedPending,
            ),
        )

        // Pending -> Confirmed reduces balance to 201M and unblocks the pair for the next installment.
        val confirmedDetail = syntheticDetail(
            groupId = groupId,
            transfers = listOf(syntheticTransfer(10L, 20L, 201_000_000L)),
            settlements = listOf(pendingRow.copy(status = LinkedSettlementStatus.CONFIRMED, confirmedAt = 2L)),
        )
        val blockedConfirmed = deriveBlockedSettlementPairs(emptyList(), confirmedDetail)
        assertTrue(blockedConfirmed.isEmpty())
        val nextTransfer = confirmedDetail.suggestedTransfers.single()
        assertEquals(201_000_000L, nextTransfer.nextPaymentAmount)
        assertFalse(nextTransfer.isCappedInstallment)
        assertEquals(
            nextTransfer,
            revalidateActiveTransferSheet(
                active = nextTransfer,
                detail = confirmedDetail,
                isStale = false,
                isLoggedIn = true,
                blockedPairs = blockedConfirmed,
            ),
        )
        // A stale sheet still carrying the pre-confirmation 1.2B amount is closed.
        assertNull(
            revalidateActiveTransferSheet(
                active = pendingDetail.suggestedTransfers.single(),
                detail = confirmedDetail,
                isStale = false,
                isLoggedIn = true,
                blockedPairs = blockedConfirmed,
            ),
        )

        // Pending -> Rejected keeps full 1.2B balance and unblocks the pair for a retry.
        val rejectedDetail = syntheticDetail(
            groupId = groupId,
            transfers = listOf(syntheticTransfer(10L, 20L, 1_200_000_000L)),
            settlements = listOf(pendingRow.copy(status = LinkedSettlementStatus.REJECTED, rejectedAt = 3L)),
        )
        val blockedRejected = deriveBlockedSettlementPairs(emptyList(), rejectedDetail)
        assertTrue(blockedRejected.isEmpty())
        assertEquals(cap, rejectedDetail.suggestedTransfers.single().nextPaymentAmount)
    }

    @Test
    fun deriveBlockedSettlementPairs_includesBothOutboxKindsAndTerminalEntries() {
        val entries = listOf(
            OutboxEntry(
                mutationId = "m-submit",
                groupId = 1L,
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = """{"toUserId":20,"amount":999000000}""",
                createdAtMillis = 1L,
                status = OutboxStatus.FAILED_TERMINAL,
                ownerUserId = 10L,
                serverUrl = "https://example.test",
            ),
            OutboxEntry(
                mutationId = "m-offline",
                groupId = 2L,
                kind = OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT,
                payloadJson = """{"fromUserId":30,"toUserId":10,"amount":50000}""",
                createdAtMillis = 2L,
                status = OutboxStatus.QUEUED,
                ownerUserId = 10L,
                serverUrl = "https://example.test",
            ),
            OutboxEntry(
                mutationId = "m-expense",
                groupId = 3L,
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = """{"totalAmount":50000}""",
                createdAtMillis = 3L,
                status = OutboxStatus.FAILED_TERMINAL,
                ownerUserId = 10L,
                serverUrl = "https://example.test",
            ),
            OutboxEntry(
                mutationId = "m-corrupt",
                groupId = 4L,
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = "not-json",
                createdAtMillis = 4L,
                status = OutboxStatus.QUEUED,
                ownerUserId = 10L,
                serverUrl = "https://example.test",
            ),
        )

        assertEquals(
            setOf(
                LinkedSettlementPairKey(1L, 10L, 20L),
                LinkedSettlementPairKey(2L, 30L, 10L),
            ),
            deriveBlockedSettlementPairs(entries, null),
        )
    }

    @Test
    fun revalidateActiveTransferSheet_closesOnStaleLogoutOrMissingPair() {
        val transfer = syntheticTransfer(10L, 20L, 1_200_000_000L)
        val detail = syntheticDetail(7L, transfers = listOf(transfer))

        assertNull(revalidateActiveTransferSheet(transfer, detail, isStale = true, isLoggedIn = true, blockedPairs = emptySet()))
        assertNull(revalidateActiveTransferSheet(transfer, detail, isStale = false, isLoggedIn = false, blockedPairs = emptySet()))
        assertNull(revalidateActiveTransferSheet(transfer, null, isStale = false, isLoggedIn = true, blockedPairs = emptySet()))
        assertNull(
            revalidateActiveTransferSheet(
                active = transfer,
                detail = syntheticDetail(7L, transfers = emptyList()),
                isStale = false,
                isLoggedIn = true,
                blockedPairs = emptySet(),
            ),
        )
    }

    private fun syntheticTransfer(
        fromUserId: Long = 10L,
        toUserId: Long = 20L,
        amount: Long,
    ): LinkedTransferSuggestion = LinkedTransferSuggestion(
        fromUserId = fromUserId,
        fromDisplayName = "Debtor $fromUserId",
        toUserId = toUserId,
        toDisplayName = "Creditor $toUserId",
        amount = amount,
        suggestedMemo = "SW TEST",
        recipientBankProfile = BankProfile(
            bankBin = "970436",
            bankName = "VCB",
            accountNumber = "1234567890",
            accountName = "SYNTHETIC USER",
        ),
        isCurrentUserDebtor = true,
        isCurrentUserCreditor = false,
    )

    private fun syntheticSettlement(
        id: Long,
        fromUserId: Long,
        toUserId: Long,
        amount: Long,
        status: LinkedSettlementStatus,
    ): LinkedSettlement = LinkedSettlement(
        id = id,
        fromUserId = fromUserId,
        fromDisplayName = "Debtor $fromUserId",
        toUserId = toUserId,
        toDisplayName = "Creditor $toUserId",
        amount = amount,
        transferMemo = "SW TEST",
        transactionRef = "REF$id",
        note = "",
        hasProofImage = false,
        status = status,
        submittedAt = 1L,
        confirmedAt = null,
        rejectedAt = null,
        rejectReason = "",
        verificationHash = "hash$id",
        notifyEmail = "",
        canConfirm = false,
    )

    private fun syntheticDetail(
        groupId: Long,
        transfers: List<LinkedTransferSuggestion>,
        settlements: List<LinkedSettlement> = emptyList(),
    ): LinkedGroupDetail = LinkedGroupDetail(
        group = LinkedGroupSummary(
            id = groupId,
            name = "Synthetic Group",
            groupType = "GENERAL",
            description = "",
            inviteCode = "SW-TEST",
            inviteQrPayload = "qr:test",
            totalSpend = 1_200_000_000L,
            currentUserNetBalance = -1_200_000_000L,
            memberCount = 2,
            expenseCount = 1,
            pendingConfirmationsForMe = 0,
            suggestedTransferCount = transfers.size,
        ),
        members = emptyList(),
        expenses = emptyList(),
        suggestedTransfers = transfers,
        settlements = settlements,
        auditLogs = emptyList(),
    )

    /** Reads a top-level EMVCo TLV value (e.g. tag "54" for transaction amount). */
    private fun extractEmvTag(payload: String, targetTag: String): String? {
        var i = 0
        while (i + 4 <= payload.length) {
            val tag = payload.substring(i, i + 2)
            val len = payload.substring(i + 2, i + 4).toIntOrNull() ?: return null
            val start = i + 4
            val end = start + len
            if (end > payload.length) return null
            val value = payload.substring(start, end)
            if (tag == targetTag) return value
            i = end
        }
        return null
    }
}
