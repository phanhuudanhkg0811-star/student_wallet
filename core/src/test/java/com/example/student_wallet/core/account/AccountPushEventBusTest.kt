package com.example.student_wallet.core.account

import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AccountPushEventBusTest {

    @Before
    fun setUp() {
        AccountPushEventBus.clearSeenForTesting()
    }

    @Test
    fun `deduplicates repeated pushId and always emits blank pushId`() = runTest(UnconfinedTestDispatcher()) {
        val received = mutableListOf<String>()
        val job = launch {
            AccountPushEventBus.events.take(4).toList().forEach { received.add("${it.pushId}:${it.title}") }
        }

        AccountPushEventBus.emit(AccountPushEvent(groupId = 1L, eventType = "TEST", title = "First", body = "b", pushId = "id-1"))
        AccountPushEventBus.emit(AccountPushEvent(groupId = 1L, eventType = "TEST", title = "Dup", body = "b", pushId = "id-1"))
        AccountPushEventBus.emit(AccountPushEvent(groupId = 1L, eventType = "TEST", title = "Second", body = "b", pushId = "id-2"))
        AccountPushEventBus.emit(AccountPushEvent(groupId = 1L, eventType = "TEST", title = "Blank1", body = "b", pushId = ""))
        AccountPushEventBus.emit(AccountPushEvent(groupId = 1L, eventType = "TEST", title = "Blank2", body = "b", pushId = "  "))

        job.join()
        assertEquals(
            listOf("id-1:First", "id-2:Second", ":Blank1", "  :Blank2"),
            received,
        )
    }

    @Test
    fun `evicts oldest pushId after 64 unique entries`() = runTest(UnconfinedTestDispatcher()) {
        val received = mutableListOf<String>()
        val job = launch {
            AccountPushEventBus.events.collect { received.add(it.pushId) }
        }

        for (i in 1..65) {
            AccountPushEventBus.emit(
                AccountPushEvent(groupId = 1L, eventType = "TEST", title = "T$i", body = "b", pushId = "p-$i"),
            )
        }
        // p-1 was evicted when p-65 arrived, so re-emitting p-1 must succeed; p-65 is still suppressed.
        AccountPushEventBus.emit(
            AccountPushEvent(groupId = 1L, eventType = "TEST", title = "T65-dup", body = "b", pushId = "p-65"),
        )
        AccountPushEventBus.emit(
            AccountPushEvent(groupId = 1L, eventType = "TEST", title = "T1-again", body = "b", pushId = "p-1"),
        )

        job.cancel()
        assertEquals(66, received.size)
        assertEquals("p-1", received.first())
        assertEquals("p-1", received.last())
    }
}
