package com.example.student_wallet.feature.group.sync

import java.io.IOException
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkedOutboxStoreTest {

    @Test
    fun `atomic persistence round-trip and clearAll wipe entries and proof cache`() = runTest {
        val root = Files.createTempDirectory("outbox_test").toFile()
        try {
            val outboxFile = root.resolve("linked_outbox.json")
            val proofDir = root.resolve("outbox_proofs")
            val store = LinkedOutboxStore(outboxFile, proofDir)

            val proofRef = store.writeProofBase64("mut-0001", "base64data")
            assertEquals("base64data", store.readProofBase64(proofRef))

            val entry = OutboxEntry(
                mutationId = "mut-0001",
                groupId = 10L,
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = """{"title":"Lunch","totalAmount":50000,"proofFile":"$proofRef"}""",
                createdAtMillis = 1_000L,
                ownerUserId = 42L,
                serverUrl = "https://sync.example",
            )
            store.update { LinkedMutationQueueReducer.enqueue(it, entry) }

            val reloaded = LinkedOutboxStore(outboxFile, proofDir)
            assertEquals(listOf(entry), reloaded.snapshot())

            reloaded.clearAll()
            assertTrue(reloaded.snapshot().isEmpty())
            assertNull(reloaded.readProofBase64(proofRef))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `pruneEntriesNotOwnedBy isolates by userId and serverUrl and drops legacy unscoped entries`() = runTest {
        val root = Files.createTempDirectory("outbox_prune_test").toFile()
        try {
            val outboxFile = root.resolve("linked_outbox.json")
            val proofDir = root.resolve("outbox_proofs")
            val store = LinkedOutboxStore(outboxFile, proofDir)

            val proofA = store.writeProofBase64("mut-a", "proof-a")
            val proofB = store.writeProofBase64("mut-b", "proof-b")
            val entryA = OutboxEntry(
                mutationId = "mut-a",
                groupId = 1L,
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = """{"proofFile":"$proofA"}""",
                createdAtMillis = 1_000L,
                ownerUserId = 1L,
                serverUrl = "https://orig.example",
            )
            val entryLegacy = OutboxEntry(
                mutationId = "mut-legacy",
                groupId = 1L,
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = "{}",
                createdAtMillis = 1_500L,
            )
            val entryWrongServer = OutboxEntry(
                mutationId = "mut-srv",
                groupId = 2L,
                kind = OutboxMutationKind.ADD_EXPENSE,
                payloadJson = "{}",
                createdAtMillis = 1_750L,
                ownerUserId = 2L,
                serverUrl = "https://other.example",
            )
            val entryB = OutboxEntry(
                mutationId = "mut-b",
                groupId = 2L,
                kind = OutboxMutationKind.SUBMIT_SETTLEMENT,
                payloadJson = """{"proofFile":"$proofB"}""",
                createdAtMillis = 2_000L,
                ownerUserId = 2L,
                serverUrl = "https://orig.example",
            )
            store.update { listOf(entryA, entryLegacy, entryWrongServer, entryB) }

            val kept = store.pruneEntriesNotOwnedBy(userId = 2L, serverUrl = "https://orig.example")
            assertEquals(listOf(entryB), kept)
            assertNull(store.readProofBase64(proofA))
            assertEquals("proof-b", store.readProofBase64(proofB))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun `classifyOutboxFailure matches GroupSyncApiException before generic IOException`() {
        val http400 = classifyOutboxFailure(GroupSyncApiException(400, "Bad request"))
        assertEquals(DeliveryOutcome.HttpError(400, "Bad request"), http400)

        val http401 = classifyOutboxFailure(GroupSyncApiException(401, "Unauthorized"))
        assertEquals(DeliveryOutcome.HttpError(401, "Unauthorized"), http401)

        val transport = classifyOutboxFailure(IOException("Connection reset"))
        assertEquals(DeliveryOutcome.TransportError("Connection reset"), transport)
    }
}
