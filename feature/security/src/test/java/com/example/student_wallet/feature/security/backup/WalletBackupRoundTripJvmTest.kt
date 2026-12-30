package com.example.student_wallet.feature.security.backup

import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

class WalletBackupRoundTripJvmTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val crypto = WalletCrypto(defaultIterations = 1_000)

    @Test
    fun `streaming archive rejects a highly compressible receipt over its unpacked limit`() {
        val dbFile = tempFolder.newFile("student_wallet.db").apply {
            writeBytes(buildPopulatedSqlitePayload())
        }
        val unpackedLimit = dbFile.length() + 8_192
        val receipt = tempFolder.newFile("zeros.webp").apply {
            writeBytes(ByteArray(16_384))
        }
        fun pack(limit: Long) = ByteArrayOutputStream().apply {
            WalletBackupArchive.packToStream(
                dbFile = dbFile,
                dbVersion = DB_VERSION,
                createdAtEpochMillis = CREATED_AT,
                transactionCount = TX_COUNT,
                categoryCount = CAT_COUNT,
                settings = populatedSettings(),
                receiptEntries = listOf(ReceiptBackupEntry("zeros.webp", receipt.path, receipt)),
                output = this,
                maxUncompressedBytes = limit,
            )
        }.toByteArray()

        val zip = pack(unpackedLimit + receipt.length())
        val wallet = ByteArrayOutputStream().apply {
            crypto.encryptStream(zip.inputStream(), this, PASSPHRASE)
        }
        assertTrue(wallet.size().toLong() < unpackedLimit)

        val error = assertThrows(WalletBackupException::class.java) { pack(unpackedLimit) }
        assertEquals(WalletBackupErrorReason.INVALID_FORMAT, error.reason)
    }

    @Test
    fun `final file limit includes the encrypted wallet footer`() {
        val db = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)
        val settings = populatedSettings()
        val zip = WalletBackupArchive.packToZipBytes(
            dbBytes = db,
            dbVersion = DB_VERSION,
            createdAtEpochMillis = CREATED_AT,
            transactionCount = TX_COUNT,
            categoryCount = CAT_COUNT,
            settings = settings,
            receiptEntries = emptyList(),
            maxUncompressedBytes = 1_024,
        )
        val baseline = ByteArrayOutputStream().apply {
            crypto.encryptStream(zip.inputStream(), this, PASSPHRASE)
        }
        val walletBytes = baseline.size().toLong()
        assertTrue(zip.size.toLong() < walletBytes - 1)

        val exact = ByteArrayOutputStream()
        crypto.encryptStream(
            zip.inputStream(),
            BackupSizeLimitOutputStream(exact, walletBytes, "Wallet file too large"),
            PASSPHRASE,
        )
        assertEquals(walletBytes, exact.size().toLong())
        val walletFile = tempFolder.newFile("exact.wallet").apply { writeBytes(exact.toByteArray()) }
        val decrypted = ByteArrayOutputStream().apply {
            crypto.decryptStream(walletFile, this, PASSPHRASE)
        }
        val unpacked = WalletBackupArchive.unpackToDirectory(decrypted.toByteArray(), tempFolder.newFolder())
        assertArrayEquals(db, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)

        val oversized = ByteArrayOutputStream()
        val error = assertThrows(WalletBackupException::class.java) {
            crypto.encryptStream(
                zip.inputStream(),
                BackupSizeLimitOutputStream(oversized, walletBytes - 1, "Wallet file too large"),
                PASSPHRASE,
            )
        }
        assertEquals(WalletBackupErrorReason.INVALID_FORMAT, error.reason)
        assertEquals(walletBytes - WalletCrypto.SHA256_BYTES, oversized.size().toLong())
    }

    @Test
    fun `v2 streaming backup round-trip preserves populated db, settings, and multiple receipt files`() {
        val dbBytes = buildPopulatedSqlitePayload()
        val dbFile = File(tempFolder.newFolder("src_db_v2"), "student_wallet.db").apply {
            writeBytes(dbBytes)
        }
        val receiptsDir = tempFolder.newFolder("src_receipts_v2")
        val receipt1Bytes = ByteArray(4_096) { idx -> ((idx * 37 + 11) and 0xFF).toByte() }
        val receipt2Bytes = ByteArray(8_192) { idx -> ((idx * 53 + 29) and 0xFF).toByte() }
        val receipt1 = File(receiptsDir, "receipt_1.webp").apply { writeBytes(receipt1Bytes) }
        val receipt2 = File(receiptsDir, "receipt_2.jpg").apply { writeBytes(receipt2Bytes) }
        val settings = populatedSettings()
        val entries = listOf(
            ReceiptBackupEntry(
                archiveEntryName = "receipt_1.webp",
                originalPath = receipt1.absolutePath,
                sourceFile = receipt1,
            ),
            ReceiptBackupEntry(
                archiveEntryName = "receipt_2.jpg",
                originalPath = receipt2.absolutePath,
                sourceFile = receipt2,
            ),
        )

        val zipFile = File(tempFolder.newFolder("zip_v2"), "backup.zip")
        FileOutputStream(zipFile).buffered().use { out ->
            WalletBackupArchive.packToStream(
                dbFile = dbFile,
                dbVersion = DB_VERSION,
                createdAtEpochMillis = CREATED_AT,
                transactionCount = TX_COUNT,
                categoryCount = CAT_COUNT,
                settings = settings,
                receiptEntries = entries,
                output = out,
            )
        }

        val walletFile = File(tempFolder.newFolder("wallet_v2"), "backup.wallet")
        val encResult = zipFile.inputStream().buffered().use { input ->
            FileOutputStream(walletFile).buffered().use { output ->
                crypto.encryptStream(
                    plaintextInput = input,
                    output = output,
                    passphrase = PASSPHRASE,
                    chunkSize = WalletCrypto.MIN_CHUNK_SIZE,
                )
            }
        }
        val header = walletFile.inputStream().use { it.readNBytes(WalletCrypto.MAGIC.size + 1) }
        assertArrayEquals(WalletCrypto.MAGIC, header.copyOfRange(0, WalletCrypto.MAGIC.size))
        assertEquals(WalletCrypto.FORMAT_VERSION_V2, header[WalletCrypto.MAGIC.size])
        assertEquals(WalletCrypto.FORMAT_VERSION_V2.toInt(), encResult.formatVersion)

        val decryptedZip = File(tempFolder.newFolder("dec_v2"), "decrypted.zip")
        val decResult = FileOutputStream(decryptedZip).buffered().use { out ->
            crypto.decryptStream(walletFile, out, PASSPHRASE)
        }
        assertEquals(WalletCrypto.FORMAT_VERSION_V2.toInt(), decResult.formatVersion)
        assertEquals(encResult.outerSha256Hex, decResult.outerSha256Hex)
        assertEquals(encResult.innerSha256Hex, decResult.innerSha256Hex)

        val extractDir = tempFolder.newFolder("extracted_v2")
        val unpacked = decryptedZip.inputStream().buffered().use { input ->
            WalletBackupArchive.unpackFromStream(input, extractDir)
        }

        assertArrayEquals(dbBytes, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)
        assertEquals(CREATED_AT, unpacked.createdAtEpochMillis)
        assertEquals(DB_VERSION, unpacked.dbVersion)
        assertEquals(TX_COUNT, unpacked.manifestTransactionCount)
        assertEquals(CAT_COUNT, unpacked.manifestCategoryCount)
        assertEquals(2, unpacked.manifestReceiptCount)
        assertEquals(
            mapOf(
                receipt1.absolutePath to "receipt_1.webp",
                receipt2.absolutePath to "receipt_2.jpg",
            ),
            unpacked.receiptEntryByOriginalPath,
        )
        assertTrue(File(unpacked.receiptsDir, "receipt_1.webp").isFile)
        assertTrue(File(unpacked.receiptsDir, "receipt_2.jpg").isFile)
        assertArrayEquals(receipt1Bytes, File(unpacked.receiptsDir, "receipt_1.webp").readBytes())
        assertArrayEquals(receipt2Bytes, File(unpacked.receiptsDir, "receipt_2.jpg").readBytes())
    }

    @Test
    fun `legacy v1 CBC backup restores cleanly through decryptStream and unpackFromStream`() {
        val dbBytes = buildPopulatedSqlitePayload()
        val receiptsDir = tempFolder.newFolder("src_receipts_v1")
        val receipt1Bytes = ByteArray(2_048) { idx -> ((idx * 19 + 3) and 0xFF).toByte() }
        val receipt2Bytes = ByteArray(3_072) { idx -> ((idx * 41 + 7) and 0xFF).toByte() }
        val receipt1 = File(receiptsDir, "receipt_1.webp").apply { writeBytes(receipt1Bytes) }
        val receipt2 = File(receiptsDir, "receipt_2.jpg").apply { writeBytes(receipt2Bytes) }
        val settings = populatedSettings()
        val zipBytes = WalletBackupArchive.packToZipBytes(
            dbBytes = dbBytes,
            dbVersion = DB_VERSION,
            createdAtEpochMillis = CREATED_AT,
            transactionCount = TX_COUNT,
            categoryCount = CAT_COUNT,
            settings = settings,
            receiptEntries = listOf(
                ReceiptBackupEntry("receipt_1.webp", receipt1.absolutePath, receipt1),
                ReceiptBackupEntry("receipt_2.jpg", receipt2.absolutePath, receipt2),
            ),
        )

        val legacyBytes = crypto.encryptV1ForTest(zipBytes, PASSPHRASE)
        assertArrayEquals(WalletCrypto.MAGIC, legacyBytes.copyOfRange(0, WalletCrypto.MAGIC.size))
        assertEquals(WalletCrypto.FORMAT_VERSION_V1, legacyBytes[WalletCrypto.MAGIC.size])

        val legacyFile = File(tempFolder.newFolder("wallet_v1"), "legacy.wallet").apply {
            writeBytes(legacyBytes)
        }
        val decryptedZip = File(tempFolder.newFolder("dec_v1"), "decrypted.zip")
        val decResult = FileOutputStream(decryptedZip).buffered().use { out ->
            crypto.decryptStream(legacyFile, out, PASSPHRASE)
        }
        assertEquals(WalletCrypto.FORMAT_VERSION_V1.toInt(), decResult.formatVersion)

        val extractDir = tempFolder.newFolder("extracted_v1")
        val unpacked = decryptedZip.inputStream().buffered().use { input ->
            WalletBackupArchive.unpackFromStream(input, extractDir)
        }

        assertArrayEquals(dbBytes, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)
        assertEquals(DB_VERSION, unpacked.dbVersion)
        assertEquals(TX_COUNT, unpacked.manifestTransactionCount)
        assertEquals(CAT_COUNT, unpacked.manifestCategoryCount)
        assertEquals(2, unpacked.manifestReceiptCount)
        assertArrayEquals(receipt1Bytes, File(unpacked.receiptsDir, "receipt_1.webp").readBytes())
        assertArrayEquals(receipt2Bytes, File(unpacked.receiptsDir, "receipt_2.jpg").readBytes())
    }

    @Test
    fun `corrupted v2 archive fails before unpack and wrong passphrase fails with WRONG_PASSWORD`() {
        val dbBytes = buildPopulatedSqlitePayload()
        val zipBytes = WalletBackupArchive.packToZipBytes(
            dbBytes = dbBytes,
            dbVersion = DB_VERSION,
            createdAtEpochMillis = CREATED_AT,
            transactionCount = TX_COUNT,
            categoryCount = CAT_COUNT,
            settings = populatedSettings(),
            receiptEntries = emptyList(),
        )
        val encrypted = crypto.encrypt(zipBytes, PASSPHRASE)
        val walletDir = tempFolder.newFolder("wallet_err")
        val validFile = File(walletDir, "valid.wallet").apply { writeBytes(encrypted) }
        val wrongOut = File(walletDir, "wrong.zip")

        try {
            FileOutputStream(wrongOut).buffered().use { out ->
                crypto.decryptStream(validFile, out, "WrongPass@999")
            }
            fail("Expected WRONG_PASSWORD for wrong passphrase")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.WRONG_PASSWORD, expected.reason)
        }

        val corrupted = encrypted.copyOf().also { bytes ->
            val target = WalletCrypto.V2_HEADER_BYTES + WalletCrypto.FRAME_HEADER_BYTES + 2
            bytes[target] = (bytes[target].toInt() xor 0xFF).toByte()
        }
        val corruptedFile = File(walletDir, "corrupted.wallet").apply { writeBytes(corrupted) }
        val corruptedOut = File(walletDir, "corrupted.zip")

        try {
            FileOutputStream(corruptedOut).buffered().use { out ->
                crypto.decryptStream(corruptedFile, out, PASSPHRASE)
            }
            fail("Expected CORRUPTED_CHECKSUM for corrupted v2 archive")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.CORRUPTED_CHECKSUM, expected.reason)
        }
    }

    @Test
    fun `recurring schedule entry round-trips verbatim and a legacy archive without one unpacks as null`() {
        val schedulesJson = """{"schemaVersion":1,"schedules":[{"id":"rent","name":"Rent","amount":2500000,"dayOfMonth":5,"categoryId":1,"paymentMethod":"CASH","nextDueMonth":"2030-01"}]}"""
        fun unpack(json: String?): ExtractedBackupPayload {
            val zipBytes = WalletBackupArchive.packToZipBytes(
                dbBytes = buildPopulatedSqlitePayload(),
                dbVersion = DB_VERSION,
                createdAtEpochMillis = CREATED_AT,
                transactionCount = TX_COUNT,
                categoryCount = CAT_COUNT,
                settings = populatedSettings(),
                receiptEntries = emptyList(),
                recurringSchedulesJson = json,
            )
            return WalletBackupArchive.unpackFromStream(zipBytes.inputStream(), tempFolder.newFolder())
        }

        assertEquals(schedulesJson, unpack(schedulesJson).recurringSchedulesJson)
        assertEquals(null, unpack(null).recurringSchedulesJson)
    }
    private fun buildPopulatedSqlitePayload(): ByteArray {
        val header = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)
        val body = ByteArray(128 * 1024) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
        return header + body
    }

    private fun populatedSettings() = UserSettings(
        themeMode = ThemeMode.DARK,
        currency = CurrencyOption.USD,
        dynamicColor = true,
        language = AppLanguage.JA,
    )

    private companion object {
        const val PASSPHRASE = "RoundTrip@2026"
        const val DB_VERSION = 4
        const val CREATED_AT = 1_765_000_000_000L
        const val TX_COUNT = 18
        const val CAT_COUNT = 7
    }
}
