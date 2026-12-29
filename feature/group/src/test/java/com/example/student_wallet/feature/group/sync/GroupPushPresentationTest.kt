package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountPushEvent
import com.example.student_wallet.core.account.AccountPushEventBus
import com.example.student_wallet.core.account.LinkedAccountSession
import com.example.student_wallet.core.account.LinkedAccountUser
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GroupPushPresentationTest {
    private val legacyData = mapOf(
        "pushId" to "legacy-group-push",
        "groupId" to "731",
        "eventType" to "SETTLEMENT_SUBMITTED",
        "title" to "Synthetic Lake Trip",
        "body" to "Synthetic Alex paid 123,456 VND",
        "recipientId" to "43",
        "unknownExtra" to "synthetic-payment-812",
    )

    @Test
    fun `ignores push when logged out`() {
        assertNull(presentGroupPush(false, legacyData, "Student Wallet", "New group activity.", 0L))
    }

    @Test
    fun `presents generic activity when another account is active and ignores legacy extras`() {
        val session = LinkedAccountSession(
            token = "synthetic-session",
            user = LinkedAccountUser(92L, "other@example.test", "Other account"),
        )
        val event = presentGroupPush(
            session.isLoggedIn,
            legacyData,
            "Student Wallet",
            "Có hoạt động mới trong nhóm.",
            0L,
        )

        assertEquals(
            AccountPushEvent(
                groupId = -1L,
                eventType = "GROUP_ACTIVITY",
                title = "Student Wallet",
                body = "Có hoạt động mới trong nhóm.",
                pushId = "legacy-group-push",
                receivedAt = 0L,
            ),
            event,
        )
    }

    @Test
    fun `duplicate push IDs emit one general refresh`() = runTest {
        val received = mutableListOf<AccountPushEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            AccountPushEventBus.events.collect { received.add(it) }
        }
        val data = mapOf("pushId" to "duplicate-group-presentation-test")
        val event = checkNotNull(
            presentGroupPush(true, data, "Student Wallet", "New group activity.", 0L),
        )
        val duplicate = checkNotNull(
            presentGroupPush(true, legacyData + data, "Student Wallet", "New group activity.", 1L),
        )

        AccountPushEventBus.emit(event)
        AccountPushEventBus.emit(duplicate)

        assertEquals(listOf(event), received)
        assertEquals(-1L, received.single().groupId)
    }
}
