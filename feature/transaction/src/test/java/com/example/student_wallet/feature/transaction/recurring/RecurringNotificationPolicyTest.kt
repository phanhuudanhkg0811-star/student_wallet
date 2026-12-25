package com.example.student_wallet.feature.transaction.recurring

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecurringNotificationPolicyTest {
    @Test
    fun api32_withNotificationsEnabled_allowsPostingEvenWhenPostNotificationsDenied() {
        assertTrue(
            canPostRecurringNotification(
                sdkInt = 32,
                notificationsEnabled = true,
                postPermissionGranted = false,
            ),
        )
    }

    @Test
    fun api33_withNotificationsEnabled_requiresPostNotificationsGrant() {
        assertFalse(
            canPostRecurringNotification(
                sdkInt = 33,
                notificationsEnabled = true,
                postPermissionGranted = false,
            ),
        )
        assertTrue(
            canPostRecurringNotification(
                sdkInt = 33,
                notificationsEnabled = true,
                postPermissionGranted = true,
            ),
        )
    }

    @Test
    fun notificationsDisabledAtOsLevel_blocksPostingOnAllApis() {
        assertFalse(
            canPostRecurringNotification(
                sdkInt = 26,
                notificationsEnabled = false,
                postPermissionGranted = true,
            ),
        )
        assertFalse(
            canPostRecurringNotification(
                sdkInt = 33,
                notificationsEnabled = false,
                postPermissionGranted = true,
            ),
        )
    }
}
