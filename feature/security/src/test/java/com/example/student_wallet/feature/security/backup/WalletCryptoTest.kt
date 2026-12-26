package com.example.student_wallet.feature.security.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

class WalletCryptoTest {

    private val crypto = WalletCrypto(defaultIterations = 1_000)
    private val samplePayload = "StudentWallet Backup Payload · Thu 5.000.000 đ".toByteArray(StandardCharsets.UTF_8)

    @Test
    fun `encrypt and decrypt round-trip restores original bytes and SHA-256 hashes`() {
        val encrypted = crypto.encrypt(samplePayload, "MatKhau@123")
        val decrypted = crypto.decrypt(encrypted, "MatKhau@123")

        assertArrayEquals(samplePayload, decrypted.zipBytes)
        assertEquals(64, decrypted.outerSha256Hex.length)
        assertEquals(64, decrypted.innerSha256Hex.length)
    }

    @Test
    fun `encrypt produces distinct salt iv and ciphertext for identical input`() {
        val first = crypto.encrypt(samplePayload, "MatKhau@123")
        val second = crypto.encrypt(samplePayload, "MatKhau@123")

        assertFalse(first.contentEquals(second))
        assertArrayEquals(samplePayload, crypto.decrypt(first, "MatKhau@123").zipBytes)
        assertArrayEquals(samplePayload, crypto.decrypt(second, "MatKhau@123").zipBytes)
    }

    @Test
    fun `decrypt rejects wrong passphrase`() {
        val encrypted = crypto.encrypt(samplePayload, "MatKhau@123")

        try {
            crypto.decrypt(encrypted, "SaiMatKhau99")
            fail("Expected WalletBackupException for wrong passphrase")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.WRONG_PASSWORD, expected.reason)
        }
    }

    @Test
    fun `decrypt rejects tampered ciphertext and checksum via SHA-256`() {
        val encrypted = crypto.encrypt(samplePayload, "MatKhau@123")

        val tamperedCipher = encrypted.copyOf()
        tamperedCipher[45] = (tamperedCipher[45].toInt() xor 0x01).toByte()
        try {
            crypto.decrypt(tamperedCipher, "MatKhau@123")
            fail("Expected CORRUPTED_CHECKSUM on tampered ciphertext")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.CORRUPTED_CHECKSUM, expected.reason)
        }

        val tamperedTrailer = encrypted.copyOf()
        tamperedTrailer[tamperedTrailer.lastIndex] = (tamperedTrailer[tamperedTrailer.lastIndex].toInt() xor 0x01).toByte()
        try {
            crypto.decrypt(tamperedTrailer, "MatKhau@123")
            fail("Expected CORRUPTED_CHECKSUM on tampered SHA-256 trailer")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.CORRUPTED_CHECKSUM, expected.reason)
        }
    }

    @Test
    fun `decrypt rejects non-wallet or truncated files`() {
        try {
            crypto.decrypt("NOT_A_WALLET_FILE".toByteArray(), "MatKhau@123")
            fail("Expected INVALID_FORMAT on short bytes")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.INVALID_FORMAT, expected.reason)
        }

        val badMagic = crypto.encrypt(samplePayload, "MatKhau@123").also { bytes ->
            bytes[0] = 'X'.code.toByte()
        }
        try {
            crypto.decrypt(badMagic, "MatKhau@123")
            fail("Expected INVALID_FORMAT on wrong magic bytes")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.INVALID_FORMAT, expected.reason)
            assertTrue(expected.message.contains("StudentWallet"))
        }
    }

    @Test
    fun `encryptStream_v2_roundTripsMultiChunkPayload`() {
        val payloads = listOf(
            ByteArray(3_500) { idx -> ((idx * 31) and 0xFF).toByte() },
            ByteArray(2_048) { idx -> ((idx * 17) and 0xFF).toByte() },
            ByteArray(0),
        )

        payloads.forEach { payload ->
            val encryptedOut = ByteArrayOutputStream()
            val encResult = crypto.encryptStream(
                plaintextInput = ByteArrayInputStream(payload),
                output = encryptedOut,
                passphrase = "MatKhau@123",
                chunkSize = WalletCrypto.MIN_CHUNK_SIZE,
            )
            val encrypted = encryptedOut.toByteArray()

            assertEquals(WalletCrypto.FORMAT_VERSION_V2.toInt(), encResult.formatVersion)
            assertEquals(WalletCrypto.FORMAT_VERSION_V2, encrypted[WalletCrypto.MAGIC.size])

            val decryptedOut = ByteArrayOutputStream()
            val decResult = crypto.decryptStream(
                totalBytes = encrypted.size.toLong(),
                openInput = { ByteArrayInputStream(encrypted) },
                plaintextOutput = decryptedOut,
                passphrase = "MatKhau@123",
            )

            assertArrayEquals(payload, decryptedOut.toByteArray())
            assertEquals(WalletCrypto.FORMAT_VERSION_V2.toInt(), decResult.formatVersion)
            assertEquals(encResult.outerSha256Hex, decResult.outerSha256Hex)
            assertEquals(encResult.innerSha256Hex, decResult.innerSha256Hex)
        }
    }

    @Test
    fun `decryptStream_readsLegacyV1FormatForBackwardCompatibility`() {
        val encryptedV1 = crypto.encryptV1ForTest(samplePayload, "MatKhau@123")
        assertEquals(WalletCrypto.FORMAT_VERSION_V1, encryptedV1[WalletCrypto.MAGIC.size])

        val decryptedOut = ByteArrayOutputStream()
        val result = crypto.decryptStream(
            totalBytes = encryptedV1.size.toLong(),
            openInput = { ByteArrayInputStream(encryptedV1) },
            plaintextOutput = decryptedOut,
            passphrase = "MatKhau@123",
        )

        assertArrayEquals(samplePayload, decryptedOut.toByteArray())
        assertEquals(WalletCrypto.FORMAT_VERSION_V1.toInt(), result.formatVersion)
        assertEquals(64, result.outerSha256Hex.length)
        assertEquals(64, result.innerSha256Hex.length)
    }

    @Test
    fun `decryptStream_v2_rejectsTamperedHeaderOrChunkOrderOrTruncation`() {
        val payload = ByteArray(2_500) { idx -> (idx % 251).toByte() }
        val encryptedOut = ByteArrayOutputStream()
        crypto.encryptStream(
            plaintextInput = ByteArrayInputStream(payload),
            output = encryptedOut,
            passphrase = "MatKhau@123",
            chunkSize = WalletCrypto.MIN_CHUNK_SIZE,
        )
        val valid = encryptedOut.toByteArray()

        val tamperedIterations = valid.copyOf().also { bytes ->
            val iterations = ByteBuffer.wrap(bytes, 5, 4).int
            ByteBuffer.wrap(bytes, 5, 4).putInt(iterations + 1)
        }.let(::withRecomputedOuterSha256)
        assertDecryptStreamFails(tamperedIterations, WalletBackupErrorReason.WRONG_PASSWORD)

        val tamperedChunkSize = valid.copyOf().also { bytes ->
            ByteBuffer.wrap(bytes, 37, 4).putInt(WalletCrypto.MIN_CHUNK_SIZE * 2)
        }.let(::withRecomputedOuterSha256)
        assertDecryptStreamFails(tamperedChunkSize, WalletBackupErrorReason.WRONG_PASSWORD)

        val frames = sliceV2Frames(valid)
        assertTrue("Expected at least 3 frames, got ${frames.size}", frames.size >= 3)
        val header = valid.copyOfRange(0, WalletCrypto.V2_HEADER_BYTES)

        val swappedBody = ByteArrayOutputStream().apply {
            write(header)
            write(frames[1])
            write(frames[0])
            for (i in 2 until frames.size) write(frames[i])
        }.toByteArray()
        assertDecryptStreamFails(
            withRecomputedOuterSha256(swappedBody + ByteArray(WalletCrypto.SHA256_BYTES)),
            WalletBackupErrorReason.WRONG_PASSWORD,
        )

        val truncatedBody = ByteArrayOutputStream().apply {
            write(header)
            for (i in 0 until frames.size - 1) write(frames[i])
        }.toByteArray()
        assertDecryptStreamFails(
            withRecomputedOuterSha256(truncatedBody + ByteArray(WalletCrypto.SHA256_BYTES)),
            WalletBackupErrorReason.WRONG_PASSWORD,
        )
    }

    @Test
    fun `decryptStream_v2_rejectsCorruptedOuterSha256WithCorruptedChecksum`() {
        val encryptedOut = ByteArrayOutputStream()
        crypto.encryptStream(
            plaintextInput = ByteArrayInputStream(samplePayload),
            output = encryptedOut,
            passphrase = "MatKhau@123",
            chunkSize = WalletCrypto.MIN_CHUNK_SIZE,
        )
        val valid = encryptedOut.toByteArray()

        val flippedCiphertext = valid.copyOf().also { bytes ->
            val cipherOffset = WalletCrypto.V2_HEADER_BYTES + WalletCrypto.FRAME_HEADER_BYTES
            bytes[cipherOffset] = (bytes[cipherOffset].toInt() xor 0x01).toByte()
        }
        assertDecryptStreamFails(flippedCiphertext, WalletBackupErrorReason.CORRUPTED_CHECKSUM)

        val flippedTrailer = valid.copyOf().also { bytes ->
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0x80).toByte()
        }
        assertDecryptStreamFails(flippedTrailer, WalletBackupErrorReason.CORRUPTED_CHECKSUM)
    }

    private fun assertDecryptStreamFails(bytes: ByteArray, expectedReason: WalletBackupErrorReason) {
        try {
            crypto.decryptStream(
                totalBytes = bytes.size.toLong(),
                openInput = { ByteArrayInputStream(bytes) },
                plaintextOutput = ByteArrayOutputStream(),
                passphrase = "MatKhau@123",
            )
            fail("Expected WalletBackupException($expectedReason)")
        } catch (expected: WalletBackupException) {
            assertEquals(expectedReason, expected.reason)
        }
    }

    private fun withRecomputedOuterSha256(walletBytes: ByteArray): ByteArray {
        val bodyEnd = walletBytes.size - WalletCrypto.SHA256_BYTES
        val body = walletBytes.copyOfRange(0, bodyEnd)
        val sha = WalletCrypto.sha256(body)
        return ByteArray(body.size + sha.size).also { out ->
            System.arraycopy(body, 0, out, 0, body.size)
            System.arraycopy(sha, 0, out, body.size, sha.size)
        }
    }

    private fun sliceV2Frames(walletBytes: ByteArray): List<ByteArray> {
        val bodyEnd = walletBytes.size - WalletCrypto.SHA256_BYTES
        var offset = WalletCrypto.V2_HEADER_BYTES
        val frames = mutableListOf<ByteArray>()
        while (offset < bodyEnd) {
            val frameLen = ByteBuffer.wrap(walletBytes, offset, 4).int
            val totalFrameBytes = WalletCrypto.FRAME_HEADER_BYTES + frameLen
            frames += walletBytes.copyOfRange(offset, offset + totalFrameBytes)
            offset += totalFrameBytes
        }
        return frames
    }
}
