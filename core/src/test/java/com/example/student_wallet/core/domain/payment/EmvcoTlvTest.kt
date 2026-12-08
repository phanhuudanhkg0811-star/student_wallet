package com.example.student_wallet.core.domain.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class EmvcoTlvTest {

    @Test
    fun `decodes consecutive fields`() {
        val fields = EmvcoTlv.decode("0002015802VN")

        assertEquals(listOf(TlvField("00", "01"), TlvField("58", "VN")), fields)
    }

    @Test
    fun `encode and decode round trip`() {
        val fields = listOf(TlvField("00", "01"), TlvField("59", "NGUYEN VAN A"))

        assertEquals(fields, EmvcoTlv.decode(EmvcoTlv.encode(fields)))
    }

    @Test
    fun `rejects malformed payloads`() {
        assertNull(EmvcoTlv.decode(""))
        assertNull(EmvcoTlv.decode("000"))
        assertNull(EmvcoTlv.decode("0009AB"))
        assertNull(EmvcoTlv.decode("00-101"))
        assertNull(EmvcoTlv.decode("hello world"))
    }

    @Test
    fun `refuses values that do not fit a two digit length`() {
        assertThrows(IllegalArgumentException::class.java) {
            EmvcoTlv.encode(listOf(TlvField("59", "A".repeat(100))))
        }
    }
}
