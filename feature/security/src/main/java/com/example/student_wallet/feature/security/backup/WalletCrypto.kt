package com.example.student_wallet.feature.security.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypts and authenticates `.wallet` backup payloads using PBKDF2-HMAC-SHA256.
 *
 * Format v2 (default for new backups, streaming chunked AES-256-GCM):
 * - Header (41B): `[MAGIC "SWLT"(4B)][VERSION=2(1B)][ITERATIONS(4B BE)][SALT(16B)][BASE_NONCE(12B)][CHUNK_SIZE(4B BE)]`
 * - Frames (`chunkIndex = 0, 1, ...`, last frame has `IS_FINAL = 1`):
 *   `[FRAME_LEN(4B BE)][IS_FINAL(1B)][CIPHERTEXT_PLUS_16B_TAG(FRAME_LEN)]`
 *   - Nonce (12B): `BASE_NONCE` with bytes `4..11` XORed with big-endian `chunkIndex`.
 *   - AAD (50B): `headerBytes(41B) || chunkIndex(8B BE) || isFinal(1B)`.
 * - Trailer (32B): `[OUTER_SHA256(32B)]` over header + all frames.
 *
 * Format v1 (legacy read-only compatibility, streaming AES-256-CBC + dual SHA-256):
 * `[MAGIC "SWLT"(4B)][VERSION=1(1B)][ITERATIONS(4B BE)][SALT(16B)][IV(16B)][CIPHERTEXT(...)][OUTER_SHA256(32B)]`
 * Plaintext inside CIPHERTEXT: `[INNER_SHA256(32B)][ZIP_BYTES(...)]`.
 */
class WalletCrypto(
    private val defaultIterations: Int = DEFAULT_PBKDF2_ITERATIONS,
    private val random: SecureRandom = SecureRandom(),
) {

    data class DecryptedWallet(
        val zipBytes: ByteArray,
        val outerSha256Hex: String,
        val innerSha256Hex: String,
    )

    data class StreamCryptoResult(
        val outerSha256Hex: String,
        val innerSha256Hex: String,
        val formatVersion: Int,
    )

    fun encrypt(plaintextZip: ByteArray, passphrase: String): ByteArray {
        val out = ByteArrayOutputStream()
        ByteArrayInputStream(plaintextZip).use { input ->
            encryptStream(input, out, passphrase)
        }
        return out.toByteArray()
    }

    fun encryptStream(
        plaintextInput: InputStream,
        output: OutputStream,
        passphrase: String,
        chunkSize: Int = DEFAULT_CHUNK_SIZE,
    ): StreamCryptoResult {
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Mật khẩu sao lưu phải có ít nhất $MIN_PASSPHRASE_LENGTH ký tự."
        }
        require(defaultIterations > 0) { "PBKDF2 iteration count must be positive." }
        require(chunkSize in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
            "Kích thước khối mã hóa phải nằm trong khoảng $MIN_CHUNK_SIZE..$MAX_CHUNK_SIZE byte."
        }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val baseNonce = ByteArray(GCM_NONCE_BYTES).also(random::nextBytes)
        val headerBytes = ByteBuffer.allocate(V2_HEADER_BYTES)
            .put(MAGIC)
            .put(FORMAT_VERSION_V2)
            .putInt(defaultIterations)
            .put(salt)
            .put(baseNonce)
            .putInt(chunkSize)
            .array()

        val keyBytes = deriveAesKey(passphrase, salt, defaultIterations)
        val outerDigest = MessageDigest.getInstance("SHA-256")
        val innerDigest = MessageDigest.getInstance("SHA-256")

        return try {
            val keySpec = SecretKeySpec(keyBytes, AES_ALGORITHM)
            outerDigest.update(headerBytes)
            output.write(headerBytes)

            val currentBuf = ByteArray(chunkSize)
            var currentLen = readUpTo(plaintextInput, currentBuf, chunkSize)
            var nextByte = if (currentLen == chunkSize) plaintextInput.read() else -1
            var chunkIndex = 0L

            while (true) {
                val isFinal = (currentLen < chunkSize) || (nextByte == -1)
                val isFinalByte: Byte = if (isFinal) 1 else 0

                if (currentLen > 0) {
                    innerDigest.update(currentBuf, 0, currentLen)
                }

                val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                val aad = buildChunkAad(headerBytes, chunkIndex, isFinalByte)
                val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
                cipher.updateAAD(aad)
                val encryptedFrame = cipher.doFinal(currentBuf, 0, currentLen)

                val frameHeader = ByteBuffer.allocate(FRAME_HEADER_BYTES)
                    .putInt(encryptedFrame.size)
                    .put(isFinalByte)
                    .array()

                outerDigest.update(frameHeader)
                outerDigest.update(encryptedFrame)
                output.write(frameHeader)
                output.write(encryptedFrame)

                if (isFinal) break

                chunkIndex++
                currentBuf[0] = nextByte.toByte()
                val readMore = readUpTo(plaintextInput, currentBuf, chunkSize - 1, offset = 1)
                currentLen = 1 + readMore
                nextByte = if (currentLen == chunkSize) plaintextInput.read() else -1
            }

            val outerSha256 = outerDigest.digest()
            output.write(outerSha256)
            output.flush()

            StreamCryptoResult(
                outerSha256Hex = outerSha256.toHexString(),
                innerSha256Hex = innerDigest.digest().toHexString(),
                formatVersion = FORMAT_VERSION_V2.toInt(),
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(walletBytes: ByteArray, passphrase: String): DecryptedWallet {
        val output = ByteArrayOutputStream()
        val result = decryptStream(
            totalBytes = walletBytes.size.toLong(),
            openInput = { ByteArrayInputStream(walletBytes) },
            plaintextOutput = output,
            passphrase = passphrase,
        )
        return DecryptedWallet(
            zipBytes = output.toByteArray(),
            outerSha256Hex = result.outerSha256Hex,
            innerSha256Hex = result.innerSha256Hex,
        )
    }

    fun decryptStream(
        walletFile: File,
        plaintextOutput: OutputStream,
        passphrase: String,
    ): StreamCryptoResult = decryptStream(
        totalBytes = walletFile.length(),
        openInput = { walletFile.inputStream().buffered() },
        plaintextOutput = plaintextOutput,
        passphrase = passphrase,
    )

    fun decryptStream(
        totalBytes: Long,
        openInput: () -> InputStream,
        plaintextOutput: OutputStream,
        passphrase: String,
    ): StreamCryptoResult {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) {
            throw WalletBackupException(
                WalletBackupErrorReason.WRONG_PASSWORD,
                "Mật khẩu sao lưu cần tối thiểu $MIN_PASSPHRASE_LENGTH ký tự.",
            )
        }
        if (totalBytes < MIN_WALLET_V1_FILE_BYTES || totalBytes > MAX_WALLET_FILE_BYTES) {
            throw WalletBackupException(
                WalletBackupErrorReason.INVALID_FORMAT,
                "Tệp .wallet không đúng định dạng hoặc bị cắt ngắn.",
            )
        }

        val prefix = openInput().use { input ->
            readExact(input, MAGIC.size + 1)
        }
        val fileMagic = prefix.copyOfRange(0, MAGIC.size)
        if (!fileMagic.contentEquals(MAGIC)) {
            throw WalletBackupException(
                WalletBackupErrorReason.INVALID_FORMAT,
                "Không phải tệp sao lưu StudentWallet (.wallet) hợp lệ.",
            )
        }

        return when (val version = prefix[MAGIC.size]) {
            FORMAT_VERSION_V2 -> decryptV2Stream(totalBytes, openInput, plaintextOutput, passphrase)
            FORMAT_VERSION_V1 -> decryptV1Stream(totalBytes, openInput, plaintextOutput, passphrase)
            else -> throw WalletBackupException(
                WalletBackupErrorReason.INVALID_FORMAT,
                "Phiên bản tệp .wallet ($version) chưa được hỗ trợ.",
            )
        }
    }

    private fun decryptV2Stream(
        totalBytes: Long,
        openInput: () -> InputStream,
        plaintextOutput: OutputStream,
        passphrase: String,
    ): StreamCryptoResult {
        if (totalBytes < MIN_WALLET_V2_FILE_BYTES) {
            throw WalletBackupException(
                WalletBackupErrorReason.INVALID_FORMAT,
                "Tệp .wallet không đúng định dạng hoặc bị cắt ngắn.",
            )
        }

        val outerSha256Hex = verifyOuterSha256(totalBytes, openInput)
        val innerDigest = MessageDigest.getInstance("SHA-256")

        openInput().use { input ->
            val headerBytes = readExact(input, V2_HEADER_BYTES)
            val headerBuffer = ByteBuffer.wrap(headerBytes)
            headerBuffer.position(MAGIC.size + 1)

            val fileIterations = headerBuffer.int
            if (fileIterations !in 1..MAX_ALLOWED_ITERATIONS) {
                throw WalletBackupException(
                    WalletBackupErrorReason.INVALID_FORMAT,
                    "Tham số mã hóa trong tệp .wallet không hợp lệ.",
                )
            }

            val salt = ByteArray(SALT_BYTES).also(headerBuffer::get)
            val baseNonce = ByteArray(GCM_NONCE_BYTES).also(headerBuffer::get)
            val chunkSize = headerBuffer.int
            if (chunkSize !in MIN_CHUNK_SIZE..MAX_CHUNK_SIZE) {
                throw WalletBackupException(
                    WalletBackupErrorReason.INVALID_FORMAT,
                    "Kích thước khối mã hóa trong tệp .wallet không hợp lệ.",
                )
            }

            val keyBytes = deriveAesKey(passphrase, salt, fileIterations)
            try {
                val keySpec = SecretKeySpec(keyBytes, AES_ALGORITHM)
                var remainingPayloadBytes = totalBytes - V2_HEADER_BYTES - SHA256_BYTES
                var chunkIndex = 0L
                var sawFinal = false

                while (remainingPayloadBytes > 0L) {
                    if (sawFinal) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.INVALID_FORMAT,
                            "Tệp .wallet chứa dữ liệu thừa sau khối kết thúc.",
                        )
                    }
                    if (remainingPayloadBytes < FRAME_HEADER_BYTES) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.INVALID_FORMAT,
                            "Khung dữ liệu mã hóa trong tệp .wallet bị cắt ngắn.",
                        )
                    }

                    val frameHeader = readExact(input, FRAME_HEADER_BYTES)
                    remainingPayloadBytes -= FRAME_HEADER_BYTES
                    val frameBuffer = ByteBuffer.wrap(frameHeader)
                    val frameLen = frameBuffer.int
                    val isFinalByte = frameBuffer.get()

                    if (frameLen !in GCM_TAG_BYTES..(chunkSize + GCM_TAG_BYTES)) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.INVALID_FORMAT,
                            "Kích thước khung dữ liệu trong tệp .wallet không hợp lệ.",
                        )
                    }
                    if (isFinalByte != 0.toByte() && isFinalByte != 1.toByte()) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.INVALID_FORMAT,
                            "Cờ kết thúc khối trong tệp .wallet không hợp lệ.",
                        )
                    }
                    if (remainingPayloadBytes < frameLen) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.INVALID_FORMAT,
                            "Khung dữ liệu mã hóa trong tệp .wallet bị cắt ngắn.",
                        )
                    }

                    val encryptedFrame = readExact(input, frameLen)
                    remainingPayloadBytes -= frameLen

                    val nonce = deriveChunkNonce(baseNonce, chunkIndex)
                    val aad = buildChunkAad(headerBytes, chunkIndex, isFinalByte)
                    val plainChunk = try {
                        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
                        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, nonce))
                        cipher.updateAAD(aad)
                        cipher.doFinal(encryptedFrame)
                    } catch (e: GeneralSecurityException) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.WRONG_PASSWORD,
                            "Mật khẩu giải mã không đúng hoặc tệp đã bị hỏng.",
                            e,
                        )
                    }

                    if (plainChunk.isNotEmpty()) {
                        innerDigest.update(plainChunk)
                        plaintextOutput.write(plainChunk)
                    }

                    if (isFinalByte == 1.toByte()) {
                        sawFinal = true
                    }
                    chunkIndex++
                }

                if (!sawFinal) {
                    throw WalletBackupException(
                        WalletBackupErrorReason.WRONG_PASSWORD,
                        "Tệp .wallet bị thiếu khối kết thúc hoặc dữ liệu đã bị chỉnh sửa.",
                    )
                }

                plaintextOutput.flush()
            } finally {
                keyBytes.fill(0)
            }
        }

        return StreamCryptoResult(
            outerSha256Hex = outerSha256Hex,
            innerSha256Hex = innerDigest.digest().toHexString(),
            formatVersion = FORMAT_VERSION_V2.toInt(),
        )
    }

    private fun decryptV1Stream(
        totalBytes: Long,
        openInput: () -> InputStream,
        plaintextOutput: OutputStream,
        passphrase: String,
    ): StreamCryptoResult {
        val outerSha256Hex = verifyOuterSha256(totalBytes, openInput)
        val innerDigest = MessageDigest.getInstance("SHA-256")

        openInput().use { input ->
            val headerBytes = readExact(input, V1_HEADER_BYTES)
            val buffer = ByteBuffer.wrap(headerBytes)
            buffer.position(MAGIC.size + 1)

            val fileIterations = buffer.int
            if (fileIterations !in 1..MAX_ALLOWED_ITERATIONS) {
                throw WalletBackupException(
                    WalletBackupErrorReason.INVALID_FORMAT,
                    "Tham số mã hóa trong tệp .wallet không hợp lệ.",
                )
            }

            val salt = ByteArray(SALT_BYTES).also(buffer::get)
            val iv = ByteArray(IV_BYTES).also(buffer::get)

            val ciphertextLen = totalBytes - V1_HEADER_BYTES - SHA256_BYTES
            if (ciphertextLen <= 0L || ciphertextLen % AES_BLOCK_BYTES != 0L) {
                throw WalletBackupException(
                    WalletBackupErrorReason.INVALID_FORMAT,
                    "Khối dữ liệu mã hóa trong tệp .wallet không hợp lệ.",
                )
            }

            val keyBytes = deriveAesKey(passphrase, salt, fileIterations)
            try {
                val cipher = try {
                    Cipher.getInstance(AES_CBC_TRANSFORMATION).apply {
                        init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, AES_ALGORITHM), IvParameterSpec(iv))
                    }
                } catch (e: GeneralSecurityException) {
                    throw WalletBackupException(
                        WalletBackupErrorReason.WRONG_PASSWORD,
                        "Mật khẩu giải mã không đúng hoặc tệp đã bị hỏng.",
                        e,
                    )
                }

                val boundedCipherInput = BoundedInputStream(input, ciphertextLen)
                CipherInputStream(boundedCipherInput, cipher).use { cipherStream ->
                    val expectedInnerSha = ByteArray(SHA256_BYTES)
                    val headerRead = try {
                        readUpTo(cipherStream, expectedInnerSha, SHA256_BYTES)
                    } catch (e: IOException) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.WRONG_PASSWORD,
                            "Mật khẩu giải mã không đúng hoặc tệp đã bị hỏng.",
                            e,
                        )
                    }
                    if (headerRead < SHA256_BYTES) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.WRONG_PASSWORD,
                            "Mật khẩu giải mã không đúng.",
                        )
                    }

                    val ioBuffer = ByteArray(STREAM_BUFFER_BYTES)
                    var payloadBytes = 0L
                    while (true) {
                        val read = try {
                            cipherStream.read(ioBuffer)
                        } catch (e: IOException) {
                            throw WalletBackupException(
                                WalletBackupErrorReason.WRONG_PASSWORD,
                                "Mật khẩu giải mã không đúng hoặc tệp đã bị hỏng.",
                                e,
                            )
                        }
                        if (read <= 0) break
                        payloadBytes += read
                        innerDigest.update(ioBuffer, 0, read)
                        plaintextOutput.write(ioBuffer, 0, read)
                    }

                    if (payloadBytes == 0L) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.WRONG_PASSWORD,
                            "Mật khẩu giải mã không đúng.",
                        )
                    }

                    val actualInnerSha = innerDigest.digest()
                    if (!MessageDigest.isEqual(expectedInnerSha, actualInnerSha)) {
                        throw WalletBackupException(
                            WalletBackupErrorReason.WRONG_PASSWORD,
                            "Mật khẩu giải mã không đúng (sai SHA-256 dữ liệu gốc).",
                        )
                    }

                    plaintextOutput.flush()
                    return StreamCryptoResult(
                        outerSha256Hex = outerSha256Hex,
                        innerSha256Hex = actualInnerSha.toHexString(),
                        formatVersion = FORMAT_VERSION_V1.toInt(),
                    )
                }
            } finally {
                keyBytes.fill(0)
            }
        }
    }

    private fun verifyOuterSha256(totalBytes: Long, openInput: () -> InputStream): String {
        val bodyEndOffset = totalBytes - SHA256_BYTES
        val outerDigest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_BYTES)

        val expectedOuterSha = openInput().use { input ->
            var remaining = bodyEndOffset
            while (remaining > 0L) {
                val toRead = minOf(remaining, buffer.size.toLong()).toInt()
                val read = input.read(buffer, 0, toRead)
                if (read < 0) {
                    throw WalletBackupException(
                        WalletBackupErrorReason.INVALID_FORMAT,
                        "Tệp .wallet không đúng định dạng hoặc bị cắt ngắn.",
                    )
                }
                outerDigest.update(buffer, 0, read)
                remaining -= read
            }
            readExact(input, SHA256_BYTES)
        }

        val actualOuterSha = outerDigest.digest()
        if (!MessageDigest.isEqual(expectedOuterSha, actualOuterSha)) {
            throw WalletBackupException(
                WalletBackupErrorReason.CORRUPTED_CHECKSUM,
                "Tệp .wallet bị lỗi hoặc đã bị chỉnh sửa (sai SHA-256 checksum).",
            )
        }
        return actualOuterSha.toHexString()
    }

    internal fun encryptV1ForTest(plaintextZip: ByteArray, passphrase: String): ByteArray {
        require(passphrase.length >= MIN_PASSPHRASE_LENGTH) {
            "Mật khẩu sao lưu phải có ít nhất $MIN_PASSPHRASE_LENGTH ký tự."
        }
        require(defaultIterations > 0) { "PBKDF2 iteration count must be positive." }

        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val keyBytes = deriveAesKey(passphrase, salt, defaultIterations)

        return try {
            val innerSha256 = sha256(plaintextZip)
            val innerPayload = ByteArray(SHA256_BYTES + plaintextZip.size)
            System.arraycopy(innerSha256, 0, innerPayload, 0, SHA256_BYTES)
            System.arraycopy(plaintextZip, 0, innerPayload, SHA256_BYTES, plaintextZip.size)

            val cipher = Cipher.getInstance(AES_CBC_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, AES_ALGORITHM), IvParameterSpec(iv))
            val ciphertext = cipher.doFinal(innerPayload)

            val body = ByteBuffer.allocate(V1_HEADER_BYTES + ciphertext.size)
                .put(MAGIC)
                .put(FORMAT_VERSION_V1)
                .putInt(defaultIterations)
                .put(salt)
                .put(iv)
                .put(ciphertext)
                .array()

            val outerSha256 = sha256(body)
            ByteArray(body.size + SHA256_BYTES).also { result ->
                System.arraycopy(body, 0, result, 0, body.size)
                System.arraycopy(outerSha256, 0, result, body.size, SHA256_BYTES)
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = passphrase.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, AES_KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun deriveChunkNonce(baseNonce: ByteArray, chunkIndex: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (i in 0 until Long.SIZE_BYTES) {
            val shift = (Long.SIZE_BYTES - 1 - i) * 8
            val indexByte = ((chunkIndex ushr shift) and 0xFFL).toInt()
            nonce[4 + i] = (nonce[4 + i].toInt() xor indexByte).toByte()
        }
        return nonce
    }

    private fun buildChunkAad(headerBytes: ByteArray, chunkIndex: Long, isFinalByte: Byte): ByteArray =
        ByteBuffer.allocate(headerBytes.size + Long.SIZE_BYTES + 1)
            .put(headerBytes)
            .putLong(chunkIndex)
            .put(isFinalByte)
            .array()

    private fun readUpTo(input: InputStream, buffer: ByteArray, maxLen: Int, offset: Int = 0): Int {
        var total = 0
        while (total < maxLen) {
            val read = input.read(buffer, offset + total, maxLen - total)
            if (read < 0) break
            total += read
        }
        return total
    }

    private fun readExact(input: InputStream, length: Int): ByteArray {
        val buffer = ByteArray(length)
        val read = readUpTo(input, buffer, length)
        if (read < length) {
            throw WalletBackupException(
                WalletBackupErrorReason.INVALID_FORMAT,
                "Tệp .wallet không đúng định dạng hoặc bị cắt ngắn.",
                EOFException("Expected $length bytes, got $read"),
            )
        }
        return buffer
    }

    private class BoundedInputStream(
        private val delegate: InputStream,
        private var remaining: Long,
    ) : InputStream() {
        override fun read(): Int {
            if (remaining <= 0L) return -1
            val value = delegate.read()
            if (value >= 0) remaining--
            return value
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (remaining <= 0L) return -1
            val toRead = minOf(len.toLong(), remaining).toInt()
            val count = delegate.read(b, off, toRead)
            if (count > 0) remaining -= count
            return count
        }
    }

    companion object {
        const val MIN_PASSPHRASE_LENGTH = 6
        const val DEFAULT_PBKDF2_ITERATIONS = 100_000
        const val DEFAULT_CHUNK_SIZE = 65_536
        const val MIN_CHUNK_SIZE = 1_024
        const val MAX_CHUNK_SIZE = 1_048_576
        const val MAX_WALLET_FILE_BYTES = 128L * 1024L * 1024L

        internal val MAGIC = byteArrayOf('S'.code.toByte(), 'W'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
        internal const val FORMAT_VERSION_V1: Byte = 1
        internal const val FORMAT_VERSION_V2: Byte = 2
        internal const val V2_HEADER_BYTES = 4 + 1 + 4 + 16 + 12 + 4
        internal const val FRAME_HEADER_BYTES = 4 + 1
        internal const val SHA256_BYTES = 32

        private const val MAX_ALLOWED_ITERATIONS = 1_000_000
        private const val SALT_BYTES = 16
        private const val IV_BYTES = 16
        private const val GCM_NONCE_BYTES = 12
        private const val GCM_TAG_BYTES = 16
        private const val GCM_TAG_BITS = GCM_TAG_BYTES * 8
        private const val AES_BLOCK_BYTES = 16
        private const val AES_KEY_BITS = 256
        private const val STREAM_BUFFER_BYTES = 8 * 1024
        private const val V1_HEADER_BYTES = 4 + 1 + 4 + SALT_BYTES + IV_BYTES
        private const val MIN_WALLET_V1_FILE_BYTES = V1_HEADER_BYTES + AES_BLOCK_BYTES + SHA256_BYTES
        private const val MIN_WALLET_V2_FILE_BYTES = V2_HEADER_BYTES + FRAME_HEADER_BYTES + GCM_TAG_BYTES + SHA256_BYTES
        private const val AES_ALGORITHM = "AES"
        private const val AES_CBC_TRANSFORMATION = "AES/CBC/PKCS5Padding"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"

        fun sha256(data: ByteArray, offset: Int = 0, length: Int = data.size): ByteArray =
            MessageDigest.getInstance("SHA-256").run {
                update(data, offset, length)
                digest()
            }

        private fun ByteArray.toHexString(): String =
            joinToString(separator = "") { b -> "%02x".format(Locale.US, b.toInt() and 0xFF) }
    }
}
