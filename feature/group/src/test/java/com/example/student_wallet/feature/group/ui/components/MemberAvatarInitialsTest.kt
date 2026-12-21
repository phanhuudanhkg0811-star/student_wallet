package com.example.student_wallet.feature.group.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class MemberAvatarInitialsTest {
    @Test
    fun memberInitials_preserveEmojiAndUserPerceivedCharacters() {
        assertEquals("👩‍💻", memberInitials("👩‍💻"))
        assertEquals("ĐN", memberInitials("Đặng Ngọc"))
        assertEquals("A", memberInitials("A"))
    }
}
