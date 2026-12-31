package com.example.student_wallet.feature.group.sync

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkedMutationQueueTest {

    private val settlementKinds = listOf(
        OutboxMutationKind.SUBMIT_SETTLEMENT,
        OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT,
    )

    private fun entry(
        mutationId: String,
        groupId: Long = 1L,
        kind: OutboxMutationKind = OutboxMutationKind.ADD_EXPENSE,
        createdAtMillis: Long = 1_000L,
        status: OutboxStatus = OutboxStatus.QUEUED,
        attemptCount: Int = 0,
        nextAttemptAtMillis: Long = createdAtMillis,
    ) = OutboxEntry(
        mutationId = mutationId,
        groupId = groupId,
        kind = kind,
        payloadJson = """{"id":"$mutationId"}""",
        createdAtMillis = createdAtMillis,
        status = status,
        attemptCount = attemptCount,
        nextAttemptAtMillis = nextAttemptAtMillis,
    )

    @Test
    fun enqueue_deduplicatesIdenticalMutationId() {
        val first = entry(mutationId = "m-1", groupId = 10L)
        val duplicate = entry(mutationId = "m-1", groupId = 20L, createdAtMillis = 2_000L)
        val second = entry(mutationId = "m-2", groupId = 10L, createdAtMillis = 3_000L)

        var queue = LinkedMutationQueueReducer.enqueue(emptyList(), first)
        queue = LinkedMutationQueueReducer.enqueue(queue, duplicate)
        queue = LinkedMutationQueueReducer.enqueue(queue, second)

        assertEquals(listOf("m-1", "m-2"), queue.map { it.mutationId })
        assertEquals(10L, queue.first().groupId)
    }

    @Test
    fun nextReadyForGroup_enforcesPerGroupFifoWithoutCrossGroupBlocking() {
        val queue = listOf(
            entry(mutationId = "g1-head", groupId = 1L, status = OutboxStatus.IN_FLIGHT),
            entry(mutationId = "g1-tail", groupId = 1L, createdAtMillis = 1_100L),
            entry(mutationId = "g2-head", groupId = 2L, createdAtMillis = 1_200L),
            entry(mutationId = "g2-tail", groupId = 2L, createdAtMillis = 1_300L),
            entry(mutationId = "g3-term", groupId = 3L, status = OutboxStatus.FAILED_TERMINAL),
            entry(mutationId = "g3-tail", groupId = 3L, createdAtMillis = 1_400L),
            entry(mutationId = "g4-auth", groupId = 4L, status = OutboxStatus.PAUSED_AUTH),
            entry(mutationId = "g4-tail", groupId = 4L, createdAtMillis = 1_500L),
            entry(mutationId = "g5-wait", groupId = 5L, status = OutboxStatus.FAILED_RETRYABLE, nextAttemptAtMillis = 9_999L),
            entry(mutationId = "g5-tail", groupId = 5L, createdAtMillis = 1_600L),
        )

        val ready = LinkedMutationQueueReducer.nextReadyForGroup(queue, nowMillis = 2_000L)
        assertEquals(listOf("g2-head"), ready.map { it.mutationId })
    }

    @Test
    fun applyOutcome_ackedRemovesEntryAndUnblocksNextInGroup() {
        val initial = listOf(
            entry(mutationId = "g1-1", groupId = 1L, createdAtMillis = 1_000L),
            entry(mutationId = "g1-2", groupId = 1L, createdAtMillis = 1_100L),
        )

        val inFlight = LinkedMutationQueueReducer.markInFlight(initial, "g1-1")
        assertTrue(LinkedMutationQueueReducer.nextReadyForGroup(inFlight, nowMillis = 2_000L).isEmpty())

        val afterAck = LinkedMutationQueueReducer.applyOutcome(
            queue = inFlight,
            mutationId = "g1-1",
            outcome = DeliveryOutcome.Acked,
            nowMillis = 2_000L,
        )
        assertEquals(listOf("g1-2"), afterAck.map { it.mutationId })
        assertEquals(
            listOf("g1-2"),
            LinkedMutationQueueReducer.nextReadyForGroup(afterAck, nowMillis = 2_000L).map { it.mutationId },
        )
    }

    @Test
    fun applyOutcome_http401PausesWithoutBurningAttemptAndResumeReenables() {
        val initial = listOf(entry(mutationId = "m-auth", groupId = 1L, attemptCount = 2))

        val paused = LinkedMutationQueueReducer.applyOutcome(
            queue = initial,
            mutationId = "m-auth",
            outcome = DeliveryOutcome.HttpError(401, "Session expired"),
            nowMillis = 5_000L,
        )
        val pausedEntry = paused.single()
        assertEquals(OutboxStatus.PAUSED_AUTH, pausedEntry.status)
        assertEquals(2, pausedEntry.attemptCount)
        assertEquals("Session expired", pausedEntry.lastError)
        assertTrue(LinkedMutationQueueReducer.nextReadyForGroup(paused, nowMillis = 10_000L).isEmpty())

        val resumed = LinkedMutationQueueReducer.resumeAfterAuth(paused, nowMillis = 10_000L)
        val resumedEntry = resumed.single()
        assertEquals(OutboxStatus.QUEUED, resumedEntry.status)
        assertEquals(10_000L, resumedEntry.nextAttemptAtMillis)
        assertEquals(2, resumedEntry.attemptCount)
        assertEquals(
            listOf("m-auth"),
            LinkedMutationQueueReducer.nextReadyForGroup(resumed, nowMillis = 10_000L).map { it.mutationId },
        )
    }

    @Test
    fun applyOutcome_terminalClientErrorsPreserveLastError() {
        val initial = listOf(
            entry(mutationId = "m-409", groupId = 1L),
            entry(mutationId = "m-403", groupId = 2L),
        )

        var queue = LinkedMutationQueueReducer.applyOutcome(
            queue = initial,
            mutationId = "m-409",
            outcome = DeliveryOutcome.HttpError(409, "Settlement already confirmed"),
            nowMillis = 5_000L,
        )
        queue = LinkedMutationQueueReducer.applyOutcome(
            queue = queue,
            mutationId = "m-403",
            outcome = DeliveryOutcome.HttpError(403, "Removed from group"),
            nowMillis = 5_000L,
        )

        val conflict = queue.first { it.mutationId == "m-409" }
        assertEquals(OutboxStatus.FAILED_TERMINAL, conflict.status)
        assertEquals("Settlement already confirmed", conflict.lastError)

        val forbidden = queue.first { it.mutationId == "m-403" }
        assertEquals(OutboxStatus.FAILED_TERMINAL, forbidden.status)
        assertEquals("Removed from group", forbidden.lastError)
    }

    @Test
    fun applyOutcome_retryableErrorsUseCappedBackoffAndBecomeTerminalAtMaxAttempts() {
        assertEquals(5_000L, LinkedMutationQueueReducer.backoffMillis(1))
        assertEquals(15_000L, LinkedMutationQueueReducer.backoffMillis(2))
        assertEquals(45_000L, LinkedMutationQueueReducer.backoffMillis(3))
        assertEquals(135_000L, LinkedMutationQueueReducer.backoffMillis(4))
        assertEquals(300_000L, LinkedMutationQueueReducer.backoffMillis(5))
        assertEquals(300_000L, LinkedMutationQueueReducer.backoffMillis(9))

        val outcomes = listOf(
            DeliveryOutcome.TransportError("timeout"),
            DeliveryOutcome.HttpError(503, "unavailable"),
            DeliveryOutcome.HttpError(429, "rate limited"),
            DeliveryOutcome.TransportError("reset"),
            DeliveryOutcome.HttpError(503, "unavailable"),
            DeliveryOutcome.HttpError(429, "rate limited"),
            DeliveryOutcome.TransportError("offline"),
            DeliveryOutcome.HttpError(503, "still down"),
        )
        val expectedDelays = listOf(5_000L, 15_000L, 45_000L, 135_000L, 300_000L, 300_000L, 300_000L)

        var queue = listOf(entry(mutationId = "m-retry", groupId = 1L))
        var now = 10_000L
        outcomes.forEachIndexed { index, outcome ->
            queue = LinkedMutationQueueReducer.applyOutcome(
                queue = queue,
                mutationId = "m-retry",
                outcome = outcome,
                nowMillis = now,
                maxAttempts = 8,
            )
            val current = queue.single()
            assertEquals(index + 1, current.attemptCount)
            if (index < 7) {
                assertEquals(OutboxStatus.FAILED_RETRYABLE, current.status)
                assertEquals(now + expectedDelays[index], current.nextAttemptAtMillis)
                now = current.nextAttemptAtMillis
            } else {
                assertEquals(OutboxStatus.FAILED_TERMINAL, current.status)
                assertEquals("still down", current.lastError)
            }
        }
    }

    @Test
    fun recoverInFlight_and_nextDelayedAttemptMillis() {
        val queue = listOf(
            entry(mutationId = "in-flight", groupId = 1L, status = OutboxStatus.IN_FLIGHT, nextAttemptAtMillis = 9_000L),
            entry(mutationId = "delayed", groupId = 2L, status = OutboxStatus.FAILED_RETRYABLE, nextAttemptAtMillis = 15_000L),
        )
        val recovered = LinkedMutationQueueReducer.recoverInFlight(queue, nowMillis = 5_000L)
        assertEquals(OutboxStatus.QUEUED, recovered.first().status)
        assertEquals(5_000L, recovered.first().nextAttemptAtMillis)
        assertEquals(15_000L, LinkedMutationQueueReducer.nextDelayedAttemptMillis(recovered, nowMillis = 5_000L))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun missingProofStopsDispatch() = runTest {
        for (kind in settlementKinds) {
            val root = Files.createTempDirectory("outbox_missing_proof").toFile()
            try {
                val server = "https://s.example"
                val proofs = root.resolve("proofs")
                val outbox = root.resolve("outbox.json")
                val store = LinkedOutboxStore(outbox, proofs)
                val events = mutableListOf<OutboxAckEvent>()
                val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    store.acknowledged.collect { events += it }
                }
                val evicted = store.writeProofBase64("evicted", "cmVjZWlwdA==")
                val empty = store.writeProofBase64("empty", "cmVjZWlwdA==")
                val directory = store.writeProofBase64("directory", "cmVjZWlwdA==")
                val entries = listOf(
                    entry("evicted", groupId = 1L, kind = kind).copy(payloadJson = """{"proofFile":"$evicted"}"""),
                    entry("empty", groupId = 2L, kind = kind).copy(payloadJson = """{"proofFile":"$empty"}"""),
                    entry("directory", groupId = 3L, kind = kind).copy(payloadJson = """{"proofFile":"$directory"}"""),
                ).map { it.copy(ownerUserId = 1L, serverUrl = server) }
                store.update { entries }
                assertTrue(proofs.resolve(evicted).delete())
                proofs.resolve(empty).writeText("")
                assertTrue(proofs.resolve(directory).delete())
                assertTrue(proofs.resolve(directory).mkdir())

                val dispatched = mutableListOf<String>()
                assertEquals(DrainResult.Complete, drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { queued, _, _ ->
                    dispatched += queued.mutationId
                })
                val reloaded = LinkedOutboxStore(outbox, proofs)
                val failed = entries.map {
                    it.copy(status = OutboxStatus.FAILED_TERMINAL, lastError = OUTBOX_ERROR_MISSING_PROOF)
                }
                assertEquals(failed, reloaded.snapshot())
                assertEquals(DrainResult.Complete, drainOutbox(reloaded, 1L, server, nowProvider = { 2_000L }) { queued, _, _ ->
                    dispatched += queued.mutationId
                })
                assertEquals(failed, reloaded.snapshot())
                assertTrue(dispatched.isEmpty())
                runCurrent()
                assertTrue(events.isEmpty())
                collector.cancel()
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @Test
    fun emptyReferenceIsOptional() = runTest {
        val root = Files.createTempDirectory("outbox_optional_proof").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val entries = settlementKinds.flatMap { kind ->
                listOf("{}", """{"proofFile":""}""", """{"proofFile":"   "}""").mapIndexed { index, payload ->
                    entry("$kind-$index", kind = kind).copy(ownerUserId = 1L, serverUrl = server, payloadJson = payload)
                }
            }
            store.update { entries }
            val dispatched = mutableListOf<Pair<String, String>>()
            assertEquals(DrainResult.Complete, drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { queued, _, proof ->
                dispatched += queued.mutationId to proof
            })
            assertEquals(entries.map { it.mutationId to "" }, dispatched)
            assertTrue(store.snapshot().isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun proofBytesSurviveRetry() = runTest {
        for (kind in settlementKinds) {
            val root = Files.createTempDirectory("outbox_retry_proof").toFile()
            try {
                val server = "https://s.example"
                val outbox = root.resolve("outbox.json")
                val proofs = root.resolve("proofs")
                val store = LinkedOutboxStore(outbox, proofs)
                val proofBytes = "cmVjZWlwdA=="
                val proofRef = store.writeProofBase64("settlement", proofBytes)
                val queued = entry("settlement", kind = kind).copy(
                    ownerUserId = 1L,
                    serverUrl = server,
                    payloadJson = """{"proofFile":"$proofRef"}""",
                )
                store.update { listOf(queued) }
                val events = mutableListOf<OutboxAckEvent>()
                val collector = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                    store.acknowledged.collect { events += it }
                }
                val dispatched = mutableListOf<Pair<String, String>>()
                val retry = drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { entry, _, proof ->
                    dispatched += entry.mutationId to proof
                    throw IOException("offline")
                }
                assertEquals(DrainResult.ScheduleDelay(5_000L), retry)
                assertEquals(proofBytes, store.readProofBase64(proofRef))

                // Cancel after dispatch returns successfully, before the ACK removal can be written.
                val cancelledDrain = launch {
                    drainOutbox(store, 1L, server, nowProvider = { 7_000L }) { entry, _, proof ->
                        dispatched += entry.mutationId to proof
                        cancel()
                    }
                }
                cancelledDrain.join()
                assertTrue(cancelledDrain.isCancelled)
                assertEquals(proofBytes, store.readProofBase64(proofRef))
                assertEquals(OutboxStatus.IN_FLIGHT, LinkedOutboxStore(outbox, proofs).snapshot().single().status)

                // Block the temporary file only after dispatch to fail the ACK removal write.
                val tempFile = root.resolve("outbox.json.tmp")
                val failure = runCatching {
                    drainOutbox(store, 1L, server, nowProvider = { 7_000L }) { entry, _, proof ->
                        dispatched += entry.mutationId to proof
                        assertTrue(tempFile.mkdir())
                    }
                }.exceptionOrNull()
                assertTrue("Expected an I/O error persisting the ACK, got $failure", failure is IOException)
                assertTrue(tempFile.delete())
                assertEquals(proofBytes, store.readProofBase64(proofRef))
                assertEquals(OutboxStatus.IN_FLIGHT, LinkedOutboxStore(outbox, proofs).snapshot().single().status)
                runCurrent()
                assertTrue(events.isEmpty())

                assertEquals(DrainResult.Complete, drainOutbox(store, 1L, server, nowProvider = { 7_000L }) { entry, _, proof ->
                    dispatched += entry.mutationId to proof
                })
                assertEquals(List(4) { queued.mutationId to proofBytes }, dispatched)
                assertTrue(LinkedOutboxStore(outbox, proofs).snapshot().isEmpty())
                assertTrue(!proofs.resolve(proofRef).exists())
                runCurrent()
                assertEquals(listOf(OutboxAckEvent(1L, server, queued.groupId)), events)
                collector.cancel()
            } finally {
                root.deleteRecursively()
            }
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun lostProofBlocksOnlyItsGroup() = runTest {
        val root = Files.createTempDirectory("outbox_group_proof").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val events = mutableListOf<OutboxAckEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                store.acknowledged.collect { events += it }
            }
            val head = entry("head", kind = settlementKinds.first()).copy(
                ownerUserId = 1L,
                serverUrl = server,
                payloadJson = """{"proofFile":"missing.b64"}""",
            )
            val otherHead = head.copy(mutationId = "other-head", groupId = 2L, kind = settlementKinds.last())
            val tail = head.copy(mutationId = "tail", kind = OutboxMutationKind.ADD_EXPENSE, payloadJson = "{}")
            val otherTail = tail.copy(mutationId = "other-tail", groupId = otherHead.groupId)
            val deliverable = tail.copy(mutationId = "deliverable", groupId = 3L)
            store.update { listOf(head, otherHead, tail, otherTail, deliverable) }
            val dispatched = mutableListOf<String>()
            assertEquals(DrainResult.Complete, drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { queued, _, _ ->
                dispatched += queued.mutationId
            })
            assertEquals(listOf(deliverable.mutationId), dispatched)
            assertEquals(
                listOf(
                    head.copy(status = OutboxStatus.FAILED_TERMINAL, lastError = OUTBOX_ERROR_MISSING_PROOF),
                    otherHead.copy(status = OutboxStatus.FAILED_TERMINAL, lastError = OUTBOX_ERROR_MISSING_PROOF),
                    tail,
                    otherTail,
                ),
                store.snapshot(),
            )
            runCurrent()
            assertEquals(listOf(OutboxAckEvent(1L, server, deliverable.groupId)), events)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun drainOutbox_drainsSequentialGroupEntriesAndHandlesCancellationAndDelay() = runTest {
        val root = Files.createTempDirectory("drain_test").toFile()
        try {
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val e1 = entry("seq-1", groupId = 10L).copy(ownerUserId = 1L, serverUrl = "https://s.example")
            val e2 = entry("seq-2", groupId = 10L, createdAtMillis = 1_100L).copy(ownerUserId = 1L, serverUrl = "https://s.example")
            store.update { listOf(e1, e2) }

            val dispatched = mutableListOf<String>()
            val r1 = drainOutbox(store, 1L, "https://s.example", nowProvider = { 2_000L }) { e, _, _ ->
                dispatched += e.mutationId
            }
            assertEquals(DrainResult.Complete, r1)
            assertEquals(listOf("seq-1", "seq-2"), dispatched)
            assertTrue(store.snapshot().isEmpty())

            // Cancellation resets IN_FLIGHT back to QUEUED and rethrows
            store.update { listOf(e1) }
            var cancelled = false
            try {
                drainOutbox(store, 1L, "https://s.example", nowProvider = { 2_000L }) { _, _, _ ->
                    throw CancellationException("preempted")
                }
            } catch (_: CancellationException) {
                cancelled = true
            }
            assertTrue(cancelled)
            assertEquals(OutboxStatus.QUEUED, store.snapshot().single().status)

            // Retryable error schedules delayed retry
            val r2 = drainOutbox(store, 1L, "https://s.example", nowProvider = { 2_000L }) { _, _, _ ->
                throw IOException("offline")
            }
            assertEquals(DrainResult.ScheduleDelay(5_000L), r2)
            assertEquals(OutboxStatus.FAILED_RETRYABLE, store.snapshot().single().status)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun drainOutbox_schedulesHeadThatBecomesReadyDuringZeroAckPass() = runTest {
        val root = Files.createTempDirectory("outbox_ready_test").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val a = entry("a", groupId = 1L).copy(ownerUserId = 1L, serverUrl = server)
            val b = a.copy(mutationId = "b", groupId = 2L, createdAtMillis = 1_100L)
            val future = a.copy(mutationId = "future", groupId = 3L, nextAttemptAtMillis = 20_000L)
            for (pastDeadline in listOf(0L, 1L)) {
                store.update { listOf(a, b, future) }
                var now = 2_000L
                val dispatched = mutableListOf<String>()

                val result = drainOutbox(store, 1L, server, nowProvider = { now }) { entry, _, _ ->
                    dispatched += entry.mutationId
                    if (entry.mutationId == a.mutationId) throw IOException("offline")
                    now += LinkedMutationQueueReducer.BASE_BACKOFF_MILLIS + pastDeadline
                    throw IllegalStateException("permanent failure")
                }

                assertEquals(listOf("a", "b"), dispatched)
                val ready = LinkedMutationQueueReducer.nextReadyForGroup(store.snapshot(), now)
                assertEquals(listOf("a"), ready.map { it.mutationId })
                assertEquals(DrainResult.ScheduleDelay(1_000L), result)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun drainOutbox_ignoresReadyAndDelayedTailsBehindBlockedHeads() = runTest {
        val root = Files.createTempDirectory("outbox_blocked_test").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val terminal = entry("terminal", status = OutboxStatus.FAILED_TERMINAL)
                .copy(ownerUserId = 1L, serverUrl = server)
            val ready = terminal.copy(mutationId = "ready", status = OutboxStatus.QUEUED)
            val paused = terminal.copy(mutationId = "paused", groupId = 2L, status = OutboxStatus.PAUSED_AUTH)
            val delayed = ready.copy(mutationId = "delayed", groupId = 2L, nextAttemptAtMillis = 5_000L)
            val blocked = listOf(terminal, ready, paused, delayed)
            store.update { blocked }

            val result = drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { entry, _, _ ->
                throw AssertionError("Dispatched blocked entry ${entry.mutationId}")
            }

            assertEquals(DrainResult.Complete, result)
            assertEquals(blocked, store.snapshot())
        } finally {
            root.deleteRecursively()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun drainOutbox_emitsAckEventAfterRemovalForAllMutationKinds() = runTest {
        val root = Files.createTempDirectory("outbox_ack_kinds").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val observed = mutableListOf<Pair<OutboxAckEvent, List<String>>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                store.acknowledged.collect { event ->
                    observed += event to store.snapshot().map { it.mutationId }
                }
            }
            runCurrent()

            val entries = listOf(
                entry("m-exp", groupId = 10L, kind = OutboxMutationKind.ADD_EXPENSE)
                    .copy(ownerUserId = 1L, serverUrl = server),
                entry("m-sub", groupId = 20L, kind = OutboxMutationKind.SUBMIT_SETTLEMENT)
                    .copy(ownerUserId = 1L, serverUrl = server),
                entry("m-off", groupId = 30L, kind = OutboxMutationKind.OFFLINE_CONFIRM_SETTLEMENT)
                    .copy(ownerUserId = 1L, serverUrl = server),
            )
            store.update { entries }

            val result = drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ -> }
            runCurrent()

            assertEquals(DrainResult.Complete, result)
            assertEquals(
                listOf(
                    OutboxAckEvent(1L, server, 10L) to listOf("m-sub", "m-off"),
                    OutboxAckEvent(1L, server, 20L) to listOf("m-off"),
                    OutboxAckEvent(1L, server, 30L) to emptyList(),
                ),
                observed,
            )

            // Late subscriber must not receive replayed acknowledgements.
            val replayed = mutableListOf<OutboxAckEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                store.acknowledged.collect { replayed += it }
            }
            runCurrent()
            assertTrue(replayed.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun drainOutbox_doesNotEmitAckEventForFailuresCancellationCleanupOrConcurrentRemoval() = runTest {
        val root = Files.createTempDirectory("outbox_ack_negative").toFile()
        try {
            val server = "https://s.example"
            val store = LinkedOutboxStore(root.resolve("outbox.json"), root.resolve("proofs"))
            val events = mutableListOf<OutboxAckEvent>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                store.acknowledged.collect { events += it }
            }
            runCurrent()

            val base = entry("m-1", groupId = 10L).copy(ownerUserId = 1L, serverUrl = server)

            // Transport IO failure
            store.update { listOf(base) }
            drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ -> throw IOException("offline") }

            // Terminal HTTP 409
            store.update { listOf(base.copy(mutationId = "m-409")) }
            drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ -> throw GroupSyncApiException(409, "conflict") }

            // Auth pause HTTP 401
            store.update { listOf(base.copy(mutationId = "m-401")) }
            drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ -> throw GroupSyncApiException(401, "expired") }

            // Corrupt payload JSON
            store.update { listOf(base.copy(mutationId = "m-bad", payloadJson = "{not-json")) }
            drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ -> }

            // Cancellation
            store.update { listOf(base.copy(mutationId = "m-cancel")) }
            runCatching {
                drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ ->
                    throw CancellationException("stopped")
                }
            }

            // Cleanup (prune foreign owner) and clearAll
            store.update { listOf(base.copy(mutationId = "m-foreign", ownerUserId = 99L)) }
            store.pruneEntriesNotOwnedBy(1L, server)
            store.update { listOf(base.copy(mutationId = "m-clear")) }
            store.clearAll()

            // Concurrent removal before applyOutcome
            store.update { listOf(base.copy(mutationId = "m-gone")) }
            drainOutbox(store, 1L, server, nowProvider = { 2_000L }) { _, _, _ ->
                store.update { emptyList() }
            }

            runCurrent()
            assertTrue("Expected no ack events, got $events", events.isEmpty())
        } finally {
            root.deleteRecursively()
        }
    }
}
