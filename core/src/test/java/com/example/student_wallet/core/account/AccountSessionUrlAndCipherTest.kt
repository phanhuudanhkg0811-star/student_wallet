package com.example.student_wallet.core.account

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AccountSessionUrlAndCipherTest {

    @Test
    fun normalizeServerUrl_publicHostWithoutSchemeInRelease_defaultsToHttps() {
        assertEquals(
            "https://api.studentwallet.app",
            AccountSessionStore.normalizeServerUrl("api.studentwallet.app", allowCleartext = false),
        )
    }

    @Test
    fun normalizeServerUrl_publicHostWithoutSchemeInDebug_stillDefaultsToHttps() {
        assertEquals(
            "https://api.studentwallet.app",
            AccountSessionStore.normalizeServerUrl("api.studentwallet.app/", allowCleartext = true),
        )
    }

    @Test
    fun normalizeServerUrl_emulatorHostInDebug_defaultsToHttp() {
        assertEquals(
            "http://10.0.2.2:3000",
            AccountSessionStore.normalizeServerUrl("10.0.2.2:3000", allowCleartext = true),
        )
    }

    @Test
    fun normalizeServerUrl_lanHostInDebug_defaultsToHttp() {
        assertEquals(
            "http://192.168.1.10:3000",
            AccountSessionStore.normalizeServerUrl("192.168.1.10:3000", allowCleartext = true),
        )
    }

    @Test
    fun requireAllowedServerUrl_emulatorHttpInRelease_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            AccountSessionStore.requireAllowedServerUrl("http://10.0.2.2:3000", allowCleartext = false)
        }
    }

    @Test
    fun requireAllowedServerUrl_publicHttpInRelease_throwsIllegalArgumentException() {
        assertThrows(IllegalArgumentException::class.java) {
            AccountSessionStore.requireAllowedServerUrl("http://example.com", allowCleartext = false)
        }
    }

    @Test
    fun requireAllowedServerUrl_httpsInRelease_returnsNormalizedUrl() {
        assertEquals(
            "https://sync.studentwallet.app",
            AccountSessionStore.requireAllowedServerUrl("https://sync.studentwallet.app", allowCleartext = false),
        )
    }

    @Test
    fun requireAllowedServerUrl_emulatorHttpInDebug_returnsNormalizedUrl() {
        assertEquals(
            "http://10.0.2.2:3000",
            AccountSessionStore.requireAllowedServerUrl("http://10.0.2.2:3000", allowCleartext = true),
        )
    }

    @Test
    fun accountAuthApiClient_checkHealthWithHttpInRelease_throwsAccountApiException() = runTest {
        val client = AccountAuthApiClient(allowCleartext = false)
        val error = try {
            client.checkHealth("http://10.0.2.2:3000")
            null
        } catch (e: AccountApiException) {
            e
        }
        requireNotNull(error) { "Expected AccountApiException for cleartext HTTP in release mode" }
        assertEquals(0, error.statusCode)
    }
}
