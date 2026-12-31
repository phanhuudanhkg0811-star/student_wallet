package com.example.student_wallet.feature.scanner.notice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NoticePermissionTest {
    private data class Case(
        val label: String,
        val on: Boolean,
        val sdkInt: Int,
        val hasPostPermission: Boolean,
        val notificationsEnabled: Boolean,
        val channelBlocked: Boolean,
        val expected: AutoRecordDecision,
    )

    private val table = listOf(
        // Turn off always disables immediately regardless of platform/state.
        Case("off API 26 enabled", false, 26, true, true, false, AutoRecordDecision.DISABLE),
        Case("off API 33 denied", false, 33, false, false, true, AutoRecordDecision.DISABLE),
        // Pre-Android 13 (API 26, 32): runtime POST_NOTIFICATIONS is not required.
        Case("API 26 eligible", true, 26, false, true, false, AutoRecordDecision.ENABLE),
        Case("API 26 app disabled", true, 26, false, false, false, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 26 channel blocked", true, 26, true, true, true, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 32 eligible", true, 32, false, true, false, AutoRecordDecision.ENABLE),
        Case("API 32 app disabled", true, 32, true, false, false, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 32 channel blocked", true, 32, true, true, true, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        // Android 13+ (API 33, 37): require permission, app notifications, and unblocked channel.
        Case("API 33 missing perm fresh install", true, 33, false, false, false, AutoRecordDecision.REQUEST_PERMISSION),
        Case("API 33 missing perm notif true", true, 33, false, true, false, AutoRecordDecision.REQUEST_PERMISSION),
        Case("API 33 missing perm channel blocked", true, 33, false, false, true, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 33 granted eligible", true, 33, true, true, false, AutoRecordDecision.ENABLE),
        Case("API 33 granted app disabled", true, 33, true, false, false, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 33 granted channel blocked", true, 33, true, true, true, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 37 missing perm", true, 37, false, false, false, AutoRecordDecision.REQUEST_PERMISSION),
        Case("API 37 granted eligible", true, 37, true, true, false, AutoRecordDecision.ENABLE),
        Case("API 37 granted app disabled", true, 37, true, false, false, AutoRecordDecision.BLOCKED_BY_SETTINGS),
        Case("API 37 granted channel blocked", true, 37, true, true, true, AutoRecordDecision.BLOCKED_BY_SETTINGS),
    )

    @Test
    fun denialNeverEnablesAutoRecord() {
        val cases = listOf(
            PostingStatus(sdkInt = 33, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false),
            PostingStatus(sdkInt = 37, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false),
            PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = false, channelBlocked = false),
            PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = true, channelBlocked = true),
            PostingStatus(sdkInt = 26, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false),
            PostingStatus(sdkInt = 26, hasPostPermission = false, notificationsEnabled = true, channelBlocked = true),
        )
        for (status in cases) {
            assertNotEquals(
                "Expected denial/unavailable status not to enable auto-record: $status",
                AutoRecordDecision.ENABLE,
                autoRecordDecision(on = true, status = status),
            )
        }
    }

    @Test
    fun decisionTableCoversPermissionAppAndChannelState() {
        for (case in table) {
            val actual = autoRecordDecision(
                on = case.on,
                status = PostingStatus(
                    sdkInt = case.sdkInt,
                    hasPostPermission = case.hasPostPermission,
                    notificationsEnabled = case.notificationsEnabled,
                    channelBlocked = case.channelBlocked,
                ),
            )
            assertEquals(case.label, case.expected, actual)
        }
    }

    @Test
    fun lateGrantAfterDisableIsIgnored() {
        val gate = AutoRecordRequestGate()
        val missing = PostingStatus(sdkInt = 33, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false)
        val granted = PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = true, channelBlocked = false)
        val writes = mutableListOf<Boolean>()

        fun handle(action: AutoRecordAction) {
            when (action) {
                AutoRecordAction.ENABLE -> writes += true
                AutoRecordAction.DISABLE -> writes += false
                else -> Unit
            }
        }

        assertEquals(AutoRecordAction.REQUEST_PERMISSION, gate.request(on = true, status = missing))
        assertTrue(writes.isEmpty())

        handle(gate.request(on = false, status = missing))
        assertEquals(listOf(false), writes)

        val late = gate.onPermissionResult(granted = true, statusAfterPrompt = granted)
        handle(late)
        assertEquals(AutoRecordAction.NONE, late)
        assertEquals(listOf(false), writes)
    }

    @Test
    fun duplicateTapsAndDuplicateCallbacksOnlyWriteOnce() {
        val gate = AutoRecordRequestGate()
        val missing = PostingStatus(sdkInt = 37, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false)
        val granted = PostingStatus(sdkInt = 37, hasPostPermission = true, notificationsEnabled = true, channelBlocked = false)
        val writes = mutableListOf<Boolean>()

        assertEquals(AutoRecordAction.REQUEST_PERMISSION, gate.request(on = true, status = missing))
        assertEquals(AutoRecordAction.NONE, gate.request(on = true, status = missing))

        val first = gate.onPermissionResult(granted = true, statusAfterPrompt = granted)
        if (first == AutoRecordAction.ENABLE) writes += true
        val second = gate.onPermissionResult(granted = true, statusAfterPrompt = granted)
        if (second == AutoRecordAction.ENABLE) writes += true

        assertEquals(AutoRecordAction.ENABLE, first)
        assertEquals(AutoRecordAction.NONE, second)
        assertEquals(listOf(true), writes)
    }

    @Test
    fun lateGrantAfterDisposeIsIgnored() {
        val gate = AutoRecordRequestGate()
        val missing = PostingStatus(sdkInt = 33, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false)
        val granted = PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = true, channelBlocked = false)

        assertEquals(AutoRecordAction.REQUEST_PERMISSION, gate.request(on = true, status = missing))
        gate.dispose()
        assertEquals(AutoRecordAction.NONE, gate.onPermissionResult(granted = true, statusAfterPrompt = granted))
    }

    @Test
    fun deniedOrBlockedAfterPromptShowsSettingsAndWritesNothing() {
        val missing = PostingStatus(sdkInt = 33, hasPostPermission = false, notificationsEnabled = false, channelBlocked = false)
        val appOff = PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = false, channelBlocked = false)
        val channelOff = PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = true, channelBlocked = true)

        for (after in listOf(missing to false, appOff to true, channelOff to true)) {
            val gate = AutoRecordRequestGate()
            assertEquals(AutoRecordAction.REQUEST_PERMISSION, gate.request(on = true, status = missing))
            assertEquals(AutoRecordAction.SHOW_SETTINGS, gate.onPermissionResult(granted = after.second, statusAfterPrompt = after.first))
        }
    }

    @Test
    fun uncreatedChannelIsEligibleAcrossSupportedApis() {
        assertEquals(
            AutoRecordDecision.ENABLE,
            autoRecordDecision(true, PostingStatus(sdkInt = 26, hasPostPermission = false, notificationsEnabled = true, channelBlocked = false)),
        )
        assertEquals(
            AutoRecordDecision.ENABLE,
            autoRecordDecision(true, PostingStatus(sdkInt = 33, hasPostPermission = true, notificationsEnabled = true, channelBlocked = false)),
        )
    }
}
