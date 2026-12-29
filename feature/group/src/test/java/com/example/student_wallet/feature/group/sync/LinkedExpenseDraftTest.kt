package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkedExpenseDraftTest {
    private val members = (1L..3L).map { id ->
        LinkedGroupMember(id, "", "Member $id", "MEMBER", id == 1L, 0L, BankProfile())
    }

    @Test
    fun balanceRefreshPreservesSelection() {
        val selection = LinkedExpenseSelection.initial(members)
            .copy(payerUserId = 2L, participantIds = setOf(2L, 3L))
        val refreshed = members.map { it.copy(netBalance = it.userId * 100L) }

        val reconciled = selection.reconcile(refreshed)

        assertEquals(2L, reconciled.payerUserId)
        assertEquals(setOf(2L, 3L), reconciled.participantIds)
        assertTrue(reconciled.canSubmit)
        val reordered = refreshed.reversed().map { it.copy(displayName = "Updated ${it.userId}") }
        assertEquals(listOf(2L, 3L), reconciled.reconcile(reordered).participantIds.toList())
    }

    @Test
    fun joinDoesNotExpandSplit() {
        val selection = LinkedExpenseSelection.initial(members)
        val reconciled = selection.reconcile(members + members.last().copy(userId = 4L))

        assertEquals(1L, reconciled.payerUserId)
        assertEquals(setOf(1L, 2L, 3L), reconciled.participantIds)
        assertTrue(reconciled.canSubmit)
    }

    @Test
    fun departedPayerBlocksSubmit() {
        val selection = LinkedExpenseSelection.initial(members).copy(payerUserId = 2L)
        val reconciled = selection.reconcile(members.filterNot { it.userId == 2L })

        assertNull(reconciled.payerUserId)
        assertEquals(setOf(1L, 3L), reconciled.participantIds)
        assertFalse(reconciled.canSubmit)
        assertTrue(reconciled.copy(payerUserId = 3L).canSubmit)
        assertNull(reconciled.reconcile(members).payerUserId)
    }

    @Test
    fun lastParticipantMustBeReselected() {
        val selection = LinkedExpenseSelection.initial(members).copy(participantIds = setOf(3L))
        val reconciled = selection.reconcile(members.take(2))

        assertEquals(1L, reconciled.payerUserId)
        assertEquals(emptySet<Long>(), reconciled.participantIds)
        assertFalse(reconciled.canSubmit)
        val reselected = reconciled.withParticipant(2L, included = true)
        assertEquals(setOf(2L), reselected.withParticipant(2L, included = false).participantIds)
        assertTrue(reselected.canSubmit)
        assertEquals(emptySet<Long>(), reconciled.reconcile(members).participantIds)
    }

    @Test
    fun changedOwnerDropsDraft() {
        val session = LinkedAccountSession(
            serverUrl = "https://example.test",
            token = "test-token",
            user = LinkedAccountUser(1L, "", "Member 1"),
        )
        val owner = checkNotNull(LinkedExpenseDraftOwner.from(session, 7L))
        val draft = LinkedExpenseDraft(owner)

        assertSame(draft, draft.forOwner(LinkedExpenseDraftOwner.from(session.copy(token = "renewed"), 7L)))
        assertNull(draft.forOwner(LinkedExpenseDraftOwner.from(session.copy(serverUrl = "https://other.test"), 7L)))
        assertNull(draft.forOwner(LinkedExpenseDraftOwner.from(session.copy(user = LinkedAccountUser(2L, "", "Member 2")), 7L)))
        assertNull(draft.forOwner(LinkedExpenseDraftOwner.from(session, 8L)))
        assertNull(draft.forOwner(LinkedExpenseDraftOwner.from(session, null)))
        assertNull(draft.forOwner(LinkedExpenseDraftOwner.from(session.copy(token = null), 7L)))

        assertNotSame(draft, LinkedExpenseDraft(owner))
        assertEquals(LinkedExpenseSelection(1L, setOf(1L, 2L, 3L)), LinkedExpenseSelection.initial(members))
    }
}
