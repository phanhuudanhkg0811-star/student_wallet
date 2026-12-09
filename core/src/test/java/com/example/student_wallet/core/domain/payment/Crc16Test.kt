package com.example.student_wallet.core.domain.payment

import org.junit.Assert.assertEquals
import org.junit.Test

class Crc16Test {

    @Test
    fun `matches the standard CCITT-FALSE check value`() {
        assertEquals(0x29B1, Crc16.ccittFalse("123456789"))
    }

    @Test
    fun `empty input keeps the initial value`() {
        assertEquals(0xFFFF, Crc16.ccittFalse(""))
    }

    @Test
    fun `hex form is four upper case digits`() {
        assertEquals("29B1", Crc16.ccittFalseHex("123456789"))
        // CRC of "A" is 0xB915.
        assertEquals("B915", Crc16.ccittFalseHex("A"))
    }
}
