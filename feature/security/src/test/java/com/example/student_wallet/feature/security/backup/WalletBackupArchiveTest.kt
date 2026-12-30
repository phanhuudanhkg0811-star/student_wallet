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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class WalletBackupArchiveTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `unpacked limit counts UTF-8 metadata and shared receipts at the exact boundary`() {
        val db = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII)
        val settings = UserSettings()
        val firstReceipt = tempFolder.newFile("receipt.webp").apply { writeBytes(ByteArray(256)) }
        val duplicateReceipt = tempFolder.newFile("duplicate.webp").apply { writeBytes(ByteArray(4096)) }
        val entries = listOf(
            ReceiptBackupEntry("receipt.webp", "/first/biên-lai.webp", firstReceipt),
            ReceiptBackupEntry("receipts/receipt.webp", "/second/biên-lai.webp", duplicateReceipt),
        )
        val schedules = """[{"note":"Cà phê"}]"""
        fun pack(limit: Long) = WalletBackupArchive.packToZipBytes(
            dbBytes = db,
            dbVersion = 3,
            createdAtEpochMillis = 1_765_000_000_000L,
            transactionCount = 2,
            categoryCount = 1,
            settings = settings,
            receiptEntries = entries,
            recurringSchedulesJson = schedules,
            maxUncompressedBytes = limit,
        )

        val exactLimit = ZipInputStream(ByteArrayInputStream(pack(8_192))).use { zip ->
            var total = 0L
            while (zip.nextEntry != null) {
                total += zip.readBytes().size
            }
            total
        }
        val unpacked = WalletBackupArchive.unpackToDirectory(pack(exactLimit), tempFolder.newFolder())
        assertArrayEquals(db, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)
        assertEquals(schedules, unpacked.recurringSchedulesJson)
        assertEquals(entries.associate { it.originalPath to "receipt.webp" }, unpacked.receiptEntryByOriginalPath)
        assertEquals(listOf("receipt.webp"), unpacked.receiptsDir.list()?.toList())
        assertArrayEquals(firstReceipt.readBytes(), File(unpacked.receiptsDir, "receipt.webp").readBytes())

        val error = assertThrows(WalletBackupException::class.java) { pack(exactLimit - 1) }
        assertEquals(WalletBackupErrorReason.INVALID_FORMAT, error.reason)
    }

    @Test
    fun `pack and unpack preserve sqlite header settings and receipt mapping`() {
        val fakeDbBytes = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII) +
            ByteArray(128) { idx -> (idx % 17).toByte() }
        val receiptSource = File(tempFolder.newFolder("src_receipts"), "hoa_don_01.webp").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        }
        val settings = UserSettings(
            themeMode = ThemeMode.DARK,
            currency = CurrencyOption.USD,
            dynamicColor = true,
            language = AppLanguage.JA,
        )

        val zipBytes = WalletBackupArchive.packToZipBytes(
            dbBytes = fakeDbBytes,
            dbVersion = 1,
            createdAtEpochMillis = 1_764_000_000_000L,
            transactionCount = 14,
            categoryCount = 7,
            settings = settings,
            receiptEntries = listOf(
                ReceiptBackupEntry(
                    archiveEntryName = "hoa_don_01.webp",
                    originalPath = receiptSource.absolutePath,
                    sourceFile = receiptSource,
                ),
            ),
        )

        val extractDir = tempFolder.newFolder("extracted")
        val unpacked = WalletBackupArchive.unpackToDirectory(zipBytes, extractDir)

        assertArrayEquals(fakeDbBytes, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)
        assertEquals(1_764_000_000_000L, unpacked.createdAtEpochMillis)
        assertEquals(1, unpacked.dbVersion)
        assertEquals(14, unpacked.manifestTransactionCount)
        assertEquals(7, unpacked.manifestCategoryCount)
        assertEquals(1, unpacked.manifestReceiptCount)
        assertEquals("hoa_don_01.webp", unpacked.receiptEntryByOriginalPath[receiptSource.absolutePath])

        val restoredReceipt = File(unpacked.receiptsDir, "hoa_don_01.webp")
        assertTrue(restoredReceipt.isFile)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6), restoredReceipt.readBytes())
    }

    @Test
    fun `unpack blocks zip slip path traversal entries`() {
        val maliciousZip = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("../../outside_escape.txt"))
                zip.write("evil".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()

        val extractDir = tempFolder.newFolder("safe_extract")
        try {
            WalletBackupArchive.unpackToDirectory(maliciousZip, extractDir)
            fail("Expected WalletBackupException for Zip-Slip entry")
        } catch (expected: WalletBackupException) {
            assertEquals(WalletBackupErrorReason.INVALID_FORMAT, expected.reason)
        }
    }

    @Test
    fun `packToStream_andUnpackFromStream_roundTripsDbSettingsAndReceipts`() {
        val fakeDbBytes = "SQLite format 3\u0000".toByteArray(StandardCharsets.US_ASCII) +
            ByteArray(4096) { idx -> ((idx * 13) and 0xFF).toByte() }
        val dbFile = File(tempFolder.newFolder("src_db"), "student_wallet.db").apply {
            writeBytes(fakeDbBytes)
        }
        val receiptBytes = ByteArray(1024) { idx -> ((idx * 7) and 0xFF).toByte() }
        val receiptSource = File(tempFolder.newFolder("src_receipts_stream"), "hoa_don_02.jpg").apply {
            writeBytes(receiptBytes)
        }
        val settings = UserSettings(
            themeMode = ThemeMode.LIGHT,
            currency = CurrencyOption.EUR,
            dynamicColor = false,
            language = AppLanguage.EN,
        )

        val zipFile = File(tempFolder.newFolder("archive_out"), "payload.zip")
        FileOutputStream(zipFile).buffered().use { out ->
            WalletBackupArchive.packToStream(
                dbFile = dbFile,
                dbVersion = 3,
                createdAtEpochMillis = 1_765_000_000_000L,
                transactionCount = 42,
                categoryCount = 9,
                settings = settings,
                receiptEntries = listOf(
                    ReceiptBackupEntry(
                        archiveEntryName = "hoa_don_02.jpg",
                        originalPath = receiptSource.absolutePath,
                        sourceFile = receiptSource,
                    ),
                ),
                output = out,
            )
        }

        val extractDir = tempFolder.newFolder("extracted_stream")
        val unpacked = zipFile.inputStream().buffered().use { input ->
            WalletBackupArchive.unpackFromStream(input, extractDir)
        }

        assertArrayEquals(fakeDbBytes, unpacked.dbFile.readBytes())
        assertEquals(settings, unpacked.settings)
        assertEquals(1_765_000_000_000L, unpacked.createdAtEpochMillis)
        assertEquals(3, unpacked.dbVersion)
        assertEquals(42, unpacked.manifestTransactionCount)
        assertEquals(9, unpacked.manifestCategoryCount)
        assertEquals(1, unpacked.manifestReceiptCount)
        assertEquals("hoa_don_02.jpg", unpacked.receiptEntryByOriginalPath[receiptSource.absolutePath])

        val restoredReceipt = File(unpacked.receiptsDir, "hoa_don_02.jpg")
        assertTrue(restoredReceipt.isFile)
        assertArrayEquals(receiptBytes, restoredReceipt.readBytes())
    }
}
