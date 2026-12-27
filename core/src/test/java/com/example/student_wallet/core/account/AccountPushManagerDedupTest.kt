package com.example.student_wallet.core.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountPushManagerDedupTest {

    @Test
    fun `suppresses duplicates, passes blank ids, and evicts oldest after 64 entries`() {
        val dedup = PushIdDeduplicator(maxSize = 64)
        assertTrue(dedup.markIfNew(""))
        assertTrue(dedup.markIfNew("   "))
        assertTrue(dedup.markIfNew("p-1"))
        assertFalse(dedup.markIfNew("p-1"))
        assertFalse(dedup.markIfNew(" p-1 "))

        for (i in 2..65) {
            assertTrue(dedup.markIfNew("p-$i"))
        }
        // p-65 is still retained, p-1 was evicted after inserting 65th unique ID.
        assertFalse(dedup.markIfNew("p-65"))
        assertTrue(dedup.markIfNew("p-1"))
    }
}
