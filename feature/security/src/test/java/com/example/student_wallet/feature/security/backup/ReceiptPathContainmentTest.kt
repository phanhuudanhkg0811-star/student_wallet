package com.example.student_wallet.feature.security.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ReceiptPathContainmentTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `resolveContainedChild returns canonical child for plain filename`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        val resolved = resolveContainedChild(receiptsDir, "receipt_1.jpg")
        assertEquals(File(receiptsDir, "receipt_1.jpg").canonicalFile, resolved)
    }

    @Test
    fun `resolveContainedChild rejects parent traversal`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        assertNull(resolveContainedChild(receiptsDir, "../shared_prefs/student_wallet_group_sync.xml"))
    }

    @Test
    fun `resolveContainedChild rejects subdirectory path`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        assertNull(resolveContainedChild(receiptsDir, "sub/receipt.jpg"))
    }

    @Test
    fun `resolveContainedChild rejects blank name`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        assertNull(resolveContainedChild(receiptsDir, ""))
    }

    @Test
    fun `isFileInsideDirectory returns true for file inside directory`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        assertTrue(isFileInsideDirectory(receiptsDir, File(receiptsDir, "a.jpg")))
    }

    @Test
    fun `isFileInsideDirectory returns false for sibling directory traversal`() {
        val receiptsDir = tempFolder.newFolder("receipts")
        assertFalse(isFileInsideDirectory(receiptsDir, File(receiptsDir, "../databases/student_wallet.db")))
    }
}
