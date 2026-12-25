package com.example.student_wallet.feature.group.sync

import com.example.student_wallet.core.account.AccountAuthApiClient
import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.LinkedAccountSession
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupSyncApiClientTest {

    @Test
    fun parseInviteCode_handlesRawCodeAndQrPayloads() {
        assertEquals("SW-AB12CD", GroupSyncApiClient.parseInviteCode("sw-ab12cd"))
        assertEquals("SW-AB12CD", GroupSyncApiClient.parseInviteCode("  SW-AB12CD  "))
        assertEquals(
            "SW-9K8M2P",
            GroupSyncApiClient.parseInviteCode("studentwallet://join?code=SW-9K8M2P"),
        )
        assertEquals(
            "SW-7X4Q1Z",
            GroupSyncApiClient.parseInviteCode("https://example.com/join?foo=1&code=sw-7x4q1z&bar=2"),
        )
    }

    @Test
    fun normalizeServerUrl_appliesDefaultsAndTrimsSlashes() {
        assertEquals(
            LinkedAccountSession.DEFAULT_SERVER_URL,
            AccountSessionStore.normalizeServerUrl("   "),
        )
        assertEquals(
            "https://192.168.1.10:3000",
            AccountSessionStore.normalizeServerUrl("192.168.1.10:3000/"),
        )
        assertEquals(
            "http://192.168.1.10:3000",
            AccountSessionStore.normalizeServerUrl("192.168.1.10:3000/", allowCleartext = true),
        )
        assertEquals(
            "https://wallet-sync.onrender.com",
            AccountSessionStore.normalizeServerUrl("https://wallet-sync.onrender.com///"),
        )
    }

    @Test
    fun bankProfile_isConfigured_validatesSixDigitBinAndAccountLength() {
        assertFalse(BankProfile().isConfigured)
        assertFalse(BankProfile(bankBin = "9704", accountNumber = "12345678").isConfigured)
        assertFalse(BankProfile(bankBin = "970436", accountNumber = "123").isConfigured)
        assertTrue(
            BankProfile(
                bankBin = "970436",
                bankName = "Vietcombank",
                accountNumber = "1029384756",
                accountName = "NGUYEN VAN A",
            ).isConfigured,
        )
    }

    @Test
    fun settlementStatus_parse_mapsAllStatuses() {
        assertEquals(
            LinkedSettlementStatus.PENDING_CONFIRMATION,
            LinkedSettlementStatus.parse("PENDING_CONFIRMATION"),
        )
        assertEquals(
            LinkedSettlementStatus.CONFIRMED,
            LinkedSettlementStatus.parse("confirmed"),
        )
        assertEquals(
            LinkedSettlementStatus.REJECTED,
            LinkedSettlementStatus.parse("REJECTED"),
        )
        assertEquals(
            LinkedSettlementStatus.PENDING_CONFIRMATION,
            LinkedSettlementStatus.parse("UNKNOWN_VALUE"),
        )
    }

    @Test
    fun parseGroupDetail_deserializesFullServerPayload() {
        val payload = JSONObject().apply {
            put(
                "group",
                JSONObject().apply {
                    put("id", 42L)
                    put("name", "Tro Linh Trung")
                    put("groupType", "ROOMMATE")
                    put("description", "Tien dien nuoc")
                    put("inviteCode", "SW-A1B2C3")
                    put("inviteQrPayload", "studentwallet://join?code=SW-A1B2C3")
                    put("totalSpend", 300_000L)
                    put("currentUserNetBalance", -150_000L)
                    put("pendingConfirmationsForMe", 1)
                },
            )
            put(
                "members",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("userId", 1L)
                            put("email", "alice@gmail.com")
                            put("displayName", "Alice")
                            put("role", "OWNER")
                            put("isCurrentUser", false)
                            put("netBalance", 150_000L)
                            put(
                                "bankProfile",
                                JSONObject().apply {
                                    put("bankBin", "970436")
                                    put("bankName", "Vietcombank")
                                    put("accountNumber", "1029384756")
                                    put("accountName", "ALICE NGUYEN")
                                },
                            )
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("userId", 2L)
                            put("email", "bob@gmail.com")
                            put("displayName", "Bob")
                            put("role", "MEMBER")
                            put("isCurrentUser", true)
                            put("isGuest", true)
                            put("contactEmail", "bob.guest@gmail.com")
                            put("netBalance", -150_000L)
                            put("bankProfile", JSONObject())
                        },
                    )
                },
            )
            put(
                "expenses",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("id", 7L)
                            put("title", "Tien dien thang 12")
                            put("payerUserId", 1L)
                            put("payerName", "Alice")
                            put("totalAmount", 300_000L)
                            put("splitMode", "EQUAL")
                            put("note", "Hoa don EVN")
                            put("createdAt", 1_760_000_000_000L)
                            put(
                                "splits",
                                JSONArray().apply {
                                    put(
                                        JSONObject().apply {
                                            put("userId", 1L)
                                            put("displayName", "Alice")
                                            put("shareAmount", 150_000L)
                                        },
                                    )
                                    put(
                                        JSONObject().apply {
                                            put("userId", 2L)
                                            put("displayName", "Bob")
                                            put("shareAmount", 150_000L)
                                        },
                                    )
                                },
                            )
                        },
                    )
                },
            )
            put(
                "suggestedTransfers",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("fromUserId", 2L)
                            put("fromDisplayName", "Bob")
                            put("toUserId", 1L)
                            put("toDisplayName", "Alice")
                            put("amount", 150_000L)
                            put("suggestedMemo", "SW42 Bob->Alice")
                            put("isCurrentUserDebtor", true)
                            put("isCurrentUserCreditor", false)
                            put("fromIsGuest", true)
                            put("toIsGuest", false)
                            put("guestContactEmail", "bob.guest@gmail.com")
                            put(
                                "recipientBankProfile",
                                JSONObject().apply {
                                    put("bankBin", "970436")
                                    put("bankName", "Vietcombank")
                                    put("accountNumber", "1029384756")
                                    put("accountName", "ALICE NGUYEN")
                                },
                            )
                        },
                    )
                },
            )
            put(
                "settlements",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("id", 99L)
                            put("fromUserId", 2L)
                            put("fromDisplayName", "Bob")
                            put("toUserId", 1L)
                            put("toDisplayName", "Alice")
                            put("amount", 150_000L)
                            put("transferMemo", "SW42 Bob->Alice")
                            put("transactionRef", "FT250001")
                            put("note", "Chuyen VCB")
                            put("hasProofImage", true)
                            put("status", "PENDING_CONFIRMATION")
                            put("submittedAt", 1_760_000_100_000L)
                            put("confirmedAt", JSONObject.NULL)
                            put("rejectedAt", JSONObject.NULL)
                            put("rejectReason", "")
                            put("verificationHash", "A1B2C3D4E5F6")
                            put("notifyEmail", "alice@gmail.com")
                            put("canConfirm", false)
                        },
                    )
                },
            )
            put(
                "auditLogs",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("id", 500L)
                            put("eventType", "SETTLEMENT_SUBMITTED")
                            put("actorName", "Bob")
                            put("summary", "Bob gui xac nhan chuyen 150000")
                            put("verificationHash", "A1B2C3D4E5F6")
                            put("createdAt", 1_760_000_100_000L)
                        },
                    )
                },
            )
        }

        val detail = GroupSyncApiClient.parseGroupDetail(payload)
        assertEquals(42L, detail.group.id)
        assertEquals("SW-A1B2C3", detail.group.inviteCode)
        assertEquals(2, detail.members.size)
        assertTrue(detail.members[0].bankProfile.isConfigured)
        assertFalse(detail.members[0].isGuest)
        assertTrue(detail.members[1].isGuest)
        assertEquals("bob.guest@gmail.com", detail.members[1].contactEmail)
        assertEquals(1, detail.expenses.size)
        assertEquals(2, detail.expenses[0].splits.size)
        assertEquals(1, detail.suggestedTransfers.size)
        assertTrue(detail.suggestedTransfers[0].isCurrentUserDebtor)
        assertTrue(detail.suggestedTransfers[0].involvesOfflineMember)
        assertEquals("bob.guest@gmail.com", detail.suggestedTransfers[0].guestContactEmail)
        assertEquals("970436", detail.suggestedTransfers[0].recipientBankProfile.bankBin)
        assertEquals(1, detail.settlements.size)
        assertEquals(LinkedSettlementStatus.PENDING_CONFIRMATION, detail.settlements[0].status)
        assertNull(detail.settlements[0].confirmedAt)
        assertEquals("A1B2C3D4E5F6", detail.settlements[0].verificationHash)
        assertEquals(1, detail.auditLogs.size)
    }

    @Test
    fun parseAuthConfigAndGoogleUserAndPushNotice_deserializeCorrectly() {
        val cfg = AccountAuthApiClient.parseAuthConfig(
            JSONObject().apply {
                put("googleOidcEnabled", true)
                put("googleWebClientId", "12345.apps.googleusercontent.com")
                put("fcmEnabled", true)
            },
        )
        assertTrue(cfg.googleOidcEnabled)
        assertEquals("12345.apps.googleusercontent.com", cfg.googleWebClientId)
        assertTrue(cfg.fcmEnabled)

        val user = AccountAuthApiClient.parseUser(
            JSONObject().apply {
                put("id", 9L)
                put("email", "student@gmail.com")
                put("displayName", "Student A")
                put("authProvider", "google")
                put("avatarUrl", "https://example.com/a.jpg")
                put(
                    "personalProfile",
                    JSONObject().apply {
                        put("phoneNumber", "0912345678")
                        put("schoolName", "HCMUS")
                        put("studentId", "24120224")
                        put("bio", "Nam 2 CNTT")
                    },
                )
                put("bankProfile", JSONObject())
            },
        )
        assertEquals("google", user.authProvider)
        assertEquals("https://example.com/a.jpg", user.avatarUrl)
        assertEquals("HCMUS", user.personalProfile.schoolName)
        assertEquals("24120224", user.personalProfile.studentId)

        val push = GroupSyncApiClient.parsePushNotice(
            JSONObject().apply {
                put("status", "SENT")
                put("targetedUsers", 1)
                put("deliveredTokens", 2)
                put("detail", "Sent to 2 devices")
            },
        )
        assertEquals("SENT", push.status)
        assertEquals(2, push.deliveredTokens)
    }
}
