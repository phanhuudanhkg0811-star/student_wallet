package com.example.student_wallet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkedGroupIntentTest {

    @Test
    fun returnsPositiveGroupId() {
        assertEquals(42L, extractPendingLinkedGroupId(42L))
    }

    @Test
    fun returnsNullForNonPositiveIds() {
        assertNull(extractPendingLinkedGroupId(0L))
        assertNull(extractPendingLinkedGroupId(-1L))
        assertNull(extractPendingLinkedGroupId(Long.MIN_VALUE))
    }
}
