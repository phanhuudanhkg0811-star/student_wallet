package com.example.student_wallet.feature.assistant.domain

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentRouterTest {

    private val context = ParseContext(categoryNames = listOf("Ăn uống"), nowEpochMillis = 0L)
    private val localIntent = AssistantIntent.SpendingQuery(Period.ThisMonth)
    private val cloudIntent = AssistantIntent.TopCategories(Period.ThisMonth)

    private class FakeProvider(
        override val source: IntentSource,
        var result: ProviderResult,
        var throwError: Boolean = false,
    ) : AiProvider {
        var calls = 0
        override suspend fun parse(text: String, context: ParseContext): ProviderResult {
            calls++
            if (throwError) error("boom")
            return result
        }
    }

    private fun local(confidence: Float) = FakeProvider(
        IntentSource.ON_DEVICE,
        ProviderResult.Success(localIntent, confidence, IntentSource.ON_DEVICE),
    )

    private fun cloud(result: ProviderResult = ProviderResult.Success(cloudIntent, 0.9f, IntentSource.CLOUD)) =
        FakeProvider(IntentSource.CLOUD, result)

    @Test
    fun `confident on-device result skips cloud`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.9f), cloud).route("x", context, CloudAccess.ALLOWED)
        assertEquals(localIntent, result.intent)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertFalse(result.cloudUsed)
        assertNull(result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `disabled cloud never asks for consent nor calls cloud`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud, cloudEnabled = { false })
            .route("x", context, CloudAccess.NEEDS_CONSENT)
        assertEquals(localIntent, result.intent)
        assertFalse(result.needsConsent)
        assertEquals(UnavailableReason.DISABLED, result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `threshold is inclusive`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.75f), cloud).route("x", context, CloudAccess.ALLOWED)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `low confidence escalates to cloud when allowed`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.ALLOWED)
        assertEquals(cloudIntent, result.intent)
        assertEquals(IntentSource.CLOUD, result.source)
        assertTrue(result.cloudUsed)
        assertEquals(1, cloud.calls)
    }

    @Test
    fun `cloud unavailable falls back to on-device intent with reason`() = runTest {
        val cloud = cloud(ProviderResult.Unavailable(UnavailableReason.OFFLINE))
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.ALLOWED)
        assertEquals(localIntent, result.intent)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertFalse(result.cloudUsed)
        assertEquals(UnavailableReason.OFFLINE, result.cloudFallbackReason)
    }

    @Test
    fun `cloud exception is reported as error`() = runTest {
        val cloud = cloud().apply { throwError = true }
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.ALLOWED)
        assertEquals(localIntent, result.intent)
        assertEquals(UnavailableReason.ERROR, result.cloudFallbackReason)
    }

    @Test
    fun `missing consent never calls cloud and asks for consent`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.NEEDS_CONSENT)
        assertTrue(result.needsConsent)
        assertEquals(UnavailableReason.NOT_CONSENTED, result.cloudFallbackReason)
        assertEquals(localIntent, result.intent)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `declined consent never calls cloud and does not ask again`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.DECLINED)
        assertFalse(result.needsConsent)
        assertEquals(UnavailableReason.NOT_CONSENTED, result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `exceeded quota never calls cloud`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route("x", context, CloudAccess.QUOTA_EXCEEDED)
        assertEquals(UnavailableReason.QUOTA_EXCEEDED, result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `unavailable on-device and cloud yields Unknown with raw text`() = runTest {
        val onDevice = FakeProvider(IntentSource.ON_DEVICE, ProviderResult.Unavailable(UnavailableReason.ERROR))
        val cloud = cloud(ProviderResult.Unavailable(UnavailableReason.DISABLED))
        val result = IntentRouter(onDevice, cloud).route("abc", context, CloudAccess.ALLOWED)
        assertEquals(AssistantIntent.Unknown("abc"), result.intent)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertEquals(UnavailableReason.DISABLED, result.cloudFallbackReason)
    }

    @Test
    fun `on-device exception still lets cloud answer`() = runTest {
        val onDevice = local(0.9f).apply { throwError = true }
        val result = IntentRouter(onDevice, cloud()).route("abc", context, CloudAccess.ALLOWED)
        assertEquals(cloudIntent, result.intent)
        assertTrue(result.cloudUsed)
    }
}
