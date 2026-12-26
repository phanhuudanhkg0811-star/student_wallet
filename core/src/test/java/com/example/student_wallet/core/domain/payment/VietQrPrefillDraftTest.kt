package com.example.student_wallet.core.domain.payment

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VietQrPrefillDraftTest {

    @Test
    fun `returns null for zero or negative amounts`() {
        assertNull(VietQrPrefillDraft.fromSettlement("Trip", "An", "Binh", 0L))
        assertNull(VietQrPrefillDraft.fromSettlement("Trip", "An", "Binh", -10_000L))
    }

    @Test
    fun `builds sanitized memo within 50 chars for valid settlement`() {
        val draft = VietQrPrefillDraft.fromSettlement("Đà Lạt", "An", "Bình", 150_000L)
        assertEquals(150_000L, draft?.amount)
        assertEquals("Đà Lạt An tra Bình", draft?.note)

        val longDraft = VietQrPrefillDraft.fromSettlement(
            "Chuyến đi thực tập dài ngày cùng nhóm CNTT\n2026",
            "Nguyễn Văn An",
            "Trần Thị Bình",
            250_000L,
        )
        assertTrue(longDraft != null && longDraft.note.length <= VietQrPrefillDraft.MAX_NOTE_LENGTH)
        assertTrue(!longDraft!!.note.contains('\n'))
    }
}
