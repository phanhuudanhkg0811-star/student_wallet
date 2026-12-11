package com.example.student_wallet.feature.scanner.library

import org.junit.Assert.assertEquals
import org.junit.Test

class StorageSizeFormatterTest {

    @Test
    fun `sizes below one kilobyte are shown in bytes`() {
        assertEquals("0 B", StorageSizeFormatter.format(0L))
        assertEquals("1023 B", StorageSizeFormatter.format(1023L))
    }

    @Test
    fun `negative sizes are treated as empty`() {
        assertEquals("0 B", StorageSizeFormatter.format(-5L))
    }

    @Test
    fun `larger sizes use one decimal with a comma`() {
        assertEquals("1,5 KB", StorageSizeFormatter.format(1536L))
        assertEquals("1,2 MB", StorageSizeFormatter.format(1_258_291L))
    }

    @Test
    fun `a zero decimal is dropped`() {
        assertEquals("1 KB", StorageSizeFormatter.format(1024L))
        assertEquals("3 GB", StorageSizeFormatter.format(3L * 1024 * 1024 * 1024))
    }

    @Test
    fun `rounding up moves on to the next unit`() {
        assertEquals("1 MB", StorageSizeFormatter.format(1024L * 1024 - 1))
        assertEquals("1 GB", StorageSizeFormatter.format(1024L * 1024 * 1024 - 1))
    }

    @Test
    fun `gigabytes are the largest unit`() {
        assertEquals("2000 GB", StorageSizeFormatter.format(2000L * 1024 * 1024 * 1024))
    }
}
