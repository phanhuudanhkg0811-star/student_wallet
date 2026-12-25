package com.example.student_wallet.feature.assistant.domain

import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntentRouterTest {

    private val context = ParseContext(categoryNames = listOf("Ăn uống"), nowEpochMillis = 0L)
    private val question = "Mình nên bớt nhóm chi nào trước?"
    /** Not open-ended, so only how sure the device is decides. */
    private val plain = "Tóm tắt các khoản chi trong thời gian gần đây"
    private val unknown = AssistantIntent.Unknown(question)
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
        val result = IntentRouter(local(0.9f), cloud).route(plain, context, CloudAccess.ALLOWED)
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
            .route(question, context, CloudAccess.NEEDS_CONSENT)
        assertEquals(unknown, result.intent)
        assertFalse(result.needsConsent)
        assertEquals(UnavailableReason.DISABLED, result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `threshold is inclusive`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.75f), cloud).route(plain, context, CloudAccess.ALLOWED)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `not being understood is not a reason to call the cloud`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route(plain, context, CloudAccess.ALLOWED)
        assertEquals(AssistantIntent.Unknown(plain), result.intent)
        assertNull(result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `low confidence escalates to cloud when allowed`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.ALLOWED)
        assertEquals(cloudIntent, result.intent)
        assertEquals(IntentSource.CLOUD, result.source)
        assertTrue(result.cloudUsed)
        assertEquals(1, cloud.calls)
    }

    @Test
    fun `cloud unavailable does not promote an uncertain local answer`() = runTest {
        val cloud = cloud(ProviderResult.Unavailable(UnavailableReason.OFFLINE))
        val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.ALLOWED)
        assertEquals(unknown, result.intent)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertFalse(result.cloudUsed)
        assertEquals(UnavailableReason.OFFLINE, result.cloudFallbackReason)
    }

    @Test
    fun `cloud exception is reported as error`() = runTest {
        val cloud = cloud().apply { throwError = true }
        val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.ALLOWED)
        assertEquals(unknown, result.intent)
        assertEquals(UnavailableReason.ERROR, result.cloudFallbackReason)
    }

    @Test
    fun `missing consent never calls cloud and asks for consent`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.NEEDS_CONSENT)
        assertTrue(result.needsConsent)
        assertEquals(UnavailableReason.NOT_CONSENTED, result.cloudFallbackReason)
        assertEquals(unknown, result.intent)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `declined consent never calls cloud and does not ask again`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.DECLINED)
        assertFalse(result.needsConsent)
        assertEquals(UnavailableReason.NOT_CONSENTED, result.cloudFallbackReason)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `quota and rate limits surface from the cloud provider`() = runTest {
        for (reason in listOf(UnavailableReason.QUOTA_EXCEEDED, UnavailableReason.RATE_LIMITED)) {
            val cloud = cloud(ProviderResult.Unavailable(reason))
            val result = IntentRouter(local(0.4f), cloud).route(question, context, CloudAccess.ALLOWED)
            assertEquals(reason, result.cloudFallbackReason)
            assertEquals(unknown, result.intent)
            assertEquals(1, cloud.calls)
        }
    }

    @Test
    fun `unavailable on-device and cloud yields Unknown with raw text`() = runTest {
        val onDevice = FakeProvider(IntentSource.ON_DEVICE, ProviderResult.Unavailable(UnavailableReason.ERROR))
        val cloud = cloud(ProviderResult.Unavailable(UnavailableReason.DISABLED))
        val result = IntentRouter(onDevice, cloud).route(question, context, CloudAccess.ALLOWED)
        assertEquals(unknown, result.intent)
        assertEquals(IntentSource.ON_DEVICE, result.source)
        assertEquals(UnavailableReason.DISABLED, result.cloudFallbackReason)
    }

    @Test
    fun `on-device exception still lets cloud answer`() = runTest {
        val onDevice = local(0.9f).apply { throwError = true }
        val result = IntentRouter(onDevice, cloud()).route(question, context, CloudAccess.ALLOWED)
        assertEquals(cloudIntent, result.intent)
        assertTrue(result.cloudUsed)
    }

    @Test
    fun `sensitive or invalid input never asks for consent and leaves no raw fallback text`() = runTest {
        val onDevice = local(0.4f)
        val cloud = cloud()
        val router = IntentRouter(onDevice, cloud)
        val blocked = listOf(
            "$question, email name@example.com" to UnavailableReason.SENSITIVE,
            ("$question ".repeat(30)) to UnavailableReason.INVALID_INPUT,
        )
        for ((text, reason) in blocked) {
            val result = router.route(text, context, CloudAccess.NEEDS_CONSENT)
            assertFalse(result.needsConsent)
            assertEquals(reason, result.cloudFallbackReason)
            assertEquals(AssistantIntent.Unknown(""), result.intent)
        }
        assertEquals(0, onDevice.calls)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `out of scope questions cannot become a spending query even when the parser is confident`() = runTest {
        val cloud = cloud()
        val router = IntentRouter(local(0.95f), cloud)
        val questions = listOf(
            "Giá vàng hôm nay bao nhiêu?",
            "Thời tiết hôm nay bao nhiêu độ?",
            "2+2 bằng bao nhiêu?",
            "Tiền thuê trọ còn phải trả bao nhiêu?",
            "100 USD bằng bao nhiêu tiền Việt?",
        )
        for (text in questions) {
            val result = router.route(text, context, CloudAccess.NEEDS_CONSENT)
            assertEquals(AssistantIntent.Unknown(text), result.intent)
            assertFalse(result.needsConsent)
        }
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `spending for a requested category never becomes a total across categories`() = runTest {
        val text = "Tháng này chi cho bánh cho mèo bao nhiêu?"
        val cloud = cloud(ProviderResult.Success(localIntent, 0.95f, IntentSource.CLOUD))
        val result = IntentRouter(local(0.95f), cloud).route(text, context, CloudAccess.ALLOWED)
        assertEquals(AssistantIntent.Unknown(text), result.intent)
    }

    @Test
    fun `food quick stat with a renamed category does not return all expenses`() = runTest {
        val text = "Tháng này ăn uống hết bao nhiêu?"
        val customCategories = context.copy(categoryNames = listOf("Sinh hoạt"))
        val cloud = cloud()
        val result = IntentRouter(RuleBasedIntentParser(), cloud).route(text, customCategories, CloudAccess.LOCAL_ONLY)
        assertEquals(AssistantIntent.Unknown(text), result.intent)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `past rent spending is still a supported category query`() = runTest {
        val housing = context.copy(categoryNames = listOf(CategoryKeywordMatcher.HOUSING))
        val cloud = cloud()
        val result = IntentRouter(RuleBasedIntentParser(), cloud)
            .route("Tiền trọ tháng này hết bao nhiêu?", housing, CloudAccess.ALLOWED)
        assertEquals(AssistantIntent.SpendingQuery(Period.ThisMonth, categoryName = CategoryKeywordMatcher.HOUSING), result.intent)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `a missing category is asked on the device and never sent to the cloud`() = runTest {
        val cloud = cloud()
        val result = IntentRouter(RuleBasedIntentParser(), cloud).route("đám cưới bạn 500k", context, CloudAccess.ALLOWED)
        assertEquals(500_000L, (result.intent as AssistantIntent.AddTransaction).amount)
        assertNull((result.intent as AssistantIntent.AddTransaction).categoryName)
        assertEquals(0, cloud.calls)
    }

    @Test
    fun `rankings about other topics are not answered from the ledger`() = runTest {
        val text = "Ai ghi bàn nhiều nhất Ngoại hạng Anh"
        val result = IntentRouter(RuleBasedIntentParser(), cloud()).route(text, context, CloudAccess.ALLOWED)
        assertEquals(AssistantIntent.Unknown(text), result.intent)
    }
}
