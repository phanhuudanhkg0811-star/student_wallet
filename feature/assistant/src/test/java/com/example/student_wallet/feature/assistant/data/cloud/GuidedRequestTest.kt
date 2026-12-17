package com.example.student_wallet.feature.assistant.data.cloud

import com.example.student_wallet.feature.assistant.domain.*
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class GuidedRequestTest {
    private val categories = listOf("Ăn uống", "Di chuyển")
    private val raw = "Thắt chặt 20% tiền ăn tháng này, đối chiếu tháng trước"
    private val json = """{"intent":"TASKS","actions":["SPENDING_QUERY","COMPARE_PERIODS","SIMULATE_REDUCTION"]}"""

    @Test fun singleCallWithPermissionOnlySharesATaskLabel() = runTest {
        var calls = 0
        var reservations = 0
        val cloud = GeminiIntentProvider(
            modelNameProvider = { "test-model" },
            isOnline = { true },
            reserveCloudCall = { reservations++; null },
            recordCloudRateLimit = {},
            modelCall = { _, instruction, text ->
                calls++
                assertEquals(raw, text)
                assertTrue(instruction.contains("Previous task label only: SPENDING"))
                assertFalse(instruction.contains("Tên bí mật"))
                json
            },
        )
        val context = ParseContext(categories + "Tên bí mật", 0)
        assertFalse(GeminiIntentProvider.buildSystemInstruction(context).contains("Previous task label"))
        val router = IntentRouter(object : AiProvider {
            override val source = IntentSource.ON_DEVICE
            override suspend fun parse(text: String, context: ParseContext) =
                ProviderResult.Success(AssistantIntent.SpendingQuery(Period.ThisMonth), 1f, source)
        }, cloud)
        assertFalse(router.route(raw, context, CloudAccess.DECLINED).cloudUsed)
        val result = router.route(raw, context.copy(hint = ContextHint.SPENDING), CloudAccess.ALLOWED)
        assertEquals(1, calls)
        assertEquals(1, reservations)
        val turn = (result.intent as GuidedRequest).turn as Turn.Scenario
        assertTrue(turn.compare)
        assertEquals(Slice("Ăn uống", percent = 20), turn.slices.single())
    }

    @Test fun unsupportedOrInventedOperationsAreRejected() {
        for (bad in listOf(json.replace("SPENDING_QUERY","DELETE"), json.replace("SPENDING_QUERY","COMPARE_PERIODS"),
            json.replace("SPENDING_QUERY","SAVE"), json.replace("SPENDING_QUERY","SPENDING_QUERY\",\"RECURRING"),
            json.replace("]}", "],\"amount\":900}"))) {
            assertNull(bad, GuidedRequestMapper.decode(JSONObject(bad), raw, categories))
        }
        for (s in listOf("chi tiêu tháng này", raw.replace("20%", "110%"), raw.replace("20%", "2,5%"),
            raw.replace("tháng trước", "tuần trước"), raw.replace("20%", "20% hoặc 30%"))) {
            assertNull(s, GuidedRequestMapper.decode(JSONObject(json), s, categories))
        }
    }

    @Test fun draftFragmentsMustMatchNumbersOrderAndCoverage() {
        val text = "buffet 1 lốp, cà phê 25k"
        val response = """{"intent":"TASKS","items":[{"fragment":"buffet 1 lốp"},{"fragment":"cà phê 25k"}]}"""
        fun parse(input: String, output: String) = GuidedRequestMapper.decode(JSONObject(output), input, categories)
        val correct = parse(text, response)?.turn as Turn.Drafts
        assertEquals(listOf(100000L, 25000L), correct.entries.rows.map { it.amount })
        for (s in listOf(response.replace("25k","35k"), response.replace("buffet ",""),
            response.replace("1 lốp","1 lốp\",\"category\":\"Di chuyển"), response.replace("25k","25k\",\"amount\":1,\"extra\":\""))) {
            assertNull(s,parse(text, s))
        }
        assertNull(parse("chưa mua $text", response))
        assertNull(parse("$text, uống nước 10k", response))
    }
}
