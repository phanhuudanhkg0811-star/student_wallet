package com.example.student_wallet.feature.assistant.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.student_wallet.feature.assistant.MemoryStore
import com.example.student_wallet.feature.assistant.domain.CloudBudget
import com.example.student_wallet.feature.assistant.domain.CloudLimits
import com.example.student_wallet.feature.assistant.domain.CloudRequest
import com.example.student_wallet.feature.assistant.domain.QuotaPolicy
import com.example.student_wallet.feature.assistant.domain.QuotaState
import com.example.student_wallet.feature.assistant.domain.UnavailableReason
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant
import java.util.TimeZone

class CloudBudgetTest {
    private var now = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()
    private val store = MemoryStore()
    private val preferences = open()
    /** The time limits get in the way when only the daily limits are being looked at. */
    private val unhurried = CloudLimits(requestsPerMinute = 1_000, cooldownMillis = 0)

    private fun open() = DataStoreAssistantPreferences(store) { now }

    private suspend fun ask(text: String, tokens: Int = 1_000, limits: CloudLimits = CloudLimits(), at: AssistantPreferences = preferences) =
        at.reserveCloudCall(CloudRequest(text, tokens), limits)

    @Test fun aHundredQuestionsAtOnceWithTheNormalLimitsLetOneThrough() = runBlocking {
        preferences.setCloudConsent(true)
        val results = withContext(Dispatchers.Default) { List(100) { i -> async { ask("câu số $i") } }.awaitAll() }
        assertEquals(1, results.count { it == null })
        assertEquals("the other 99 wait for the cooldown", 99, results.count { it == UnavailableReason.RATE_LIMITED })
    }

    @Test fun aHundredQuestionsAtOnceNeverPassTheDailyLimit() = runBlocking {
        preferences.setCloudConsent(true)
        val instances = List(4) { open() }
        val results = withContext(Dispatchers.Default) { List(100) { i -> async { ask("câu số $i", 100, unhurried, instances[i % 4]) } }.awaitAll() }
        assertEquals(10, results.count { it == null })
        assertEquals(90, results.count { it == UnavailableReason.QUOTA_EXCEEDED })
        assertEquals(QuotaState("2026-11-28", 10, 1_000), preferences.quotaState())
    }

    @Test fun aHundredQuestionsAtOnceNeverPassTheTokenLimit() = runBlocking {
        preferences.setCloudConsent(true)
        val byTokens = withContext(Dispatchers.Default) { List(100) { i -> async { ask("câu số $i", 3_000, unhurried) } }.awaitAll() }
        assertEquals(6, byTokens.count { it == null })
        assertEquals(18_000L, preferences.quotaState().tokens)
    }

    @Test fun tenADayThreeAMinuteAndFiveSecondsApart() = runTest {
        preferences.setCloudConsent(true)
        assertNull(ask("một câu"))
        now += 4_999
        assertEquals(UnavailableReason.RATE_LIMITED, ask("câu tiếp"))
        now += 1
        assertNull(ask("câu tiếp"))
        now += 5_000
        assertNull(ask("câu sau nữa"))
        now += 5_000
        assertEquals("fourth within a minute", UnavailableReason.RATE_LIMITED, ask("câu cuối"))
        repeat(7) {
            now += 60_000
            assertNull(ask("câu mỗi phút $it"))
        }
        now += 60_000
        assertEquals("eleventh of the day", UnavailableReason.QUOTA_EXCEEDED, ask("câu mười một"))
        assertEquals(QuotaState("2026-11-28", 10, 10_000), preferences.quotaState())
    }

    @Test fun whicheverLimitComesFirstStops() = runTest {
        preferences.setCloudConsent(true)
        repeat(6) { assertNull(ask("câu $it", 3_000, unhurried)) }
        assertEquals(UnavailableReason.TOKEN_BUDGET, ask("câu lớn", 3_000, unhurried))
        assertNull("a smaller one still fits exactly", ask("câu nhỏ", 2_000, unhurried))
        assertEquals(UnavailableReason.TOKEN_BUDGET, ask("câu bé xíu", 1, unhurried))
        assertEquals(QuotaState("2026-11-28", 7, 20_000), preferences.quotaState())
        assertEquals(0, QuotaPolicy(clock = { now }).check(preferences.quotaState()).remaining)
    }

    @Test fun theDayIsVietnameseWhateverTheTimeZoneOfThePhone() = runTest {
        val before = TimeZone.getDefault()
        try {
            preferences.setCloudConsent(true)
            now = Instant.parse("2026-11-28T16:59:59Z").toEpochMilli()
            preferences.saveQuotaState(QuotaState("2026-11-28", 10, 9_000))
            for (zone in listOf("America/Los_Angeles", "Pacific/Kiritimati", "UTC")) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(zone, UnavailableReason.QUOTA_EXCEEDED, ask("câu trong ngày"))
            }
            now += 1_000
            assertNull("midnight in Vietnam", ask("câu ngày mới"))
            assertEquals(QuotaState("2026-11-29", 1, 1_000), preferences.quotaState())
        } finally {
            TimeZone.setDefault(before)
        }
    }

    @Test fun movingTheClockBackGivesNothingAndDoesNotLockTheUserOutForGood() = runTest {
        preferences.setCloudConsent(true)
        val real = now
        now += 400L * 24 * 3_600_000
        repeat(10) { assertNull(ask("câu tương lai $it", limits = unhurried)) }
        preferences.recordCloudRateLimit()
        now = real
        assertEquals(10, QuotaPolicy(clock = { now }).usedToday(preferences.quotaState()))
        assertEquals(UnavailableReason.RATE_LIMITED, ask("câu hôm nay"))
        now += 60_000
        assertEquals(UnavailableReason.QUOTA_EXCEEDED, ask("câu hôm nay"))
        assertEquals("the used quota now counts for the real day", "2026-11-28", preferences.quotaState().dayKey)
        now += 24 * 3_600_000L
        assertNull(ask("câu hôm sau"))
    }

    @Test fun closingTheAppKeepsEveryLimit() = runTest {
        preferences.setCloudConsent(true)
        assertNull(ask("một câu"))
        assertEquals(UnavailableReason.DUPLICATE, ask("Một câu!!", at = open()))
        assertEquals(UnavailableReason.RATE_LIMITED, ask("câu khác", at = open()))
        preferences.saveQuotaState(QuotaState("2026-11-28", 10, 100))
        now += 60_000
        assertEquals(UnavailableReason.QUOTA_EXCEEDED, ask("câu khác", at = open()))
    }

    @Test fun aStoreThatFailsNeverHandsOutARequestOrResetsAnything() = runTest {
        preferences.setCloudConsent(true)
        assertNull(ask("một câu"))
        now += 60_000
        store.readFails = true
        assertTrue(runCatching { ask("câu khác") }.exceptionOrNull() is IOException)
        store.readFails = false
        store.writeFails = true
        assertTrue(runCatching { ask("câu khác") }.exceptionOrNull() is IOException)
        store.writeFails = false
        assertEquals(QuotaState("2026-11-28", 1, 1_000), preferences.quotaState())
    }

    @Test fun theReportedTokensReplaceTheEstimateOnce() = runTest {
        preferences.setCloudConsent(true)
        val request = CloudRequest("một câu", 1_700)
        assertNull(preferences.reserveCloudCall(request, CloudLimits()))
        assertEquals(1_700L, preferences.quotaState().tokens)
        repeat(3) { preferences.settleCloudCall(request, 2_400) }
        preferences.settleCloudCall(request, 900)
        assertEquals("only the first report counts, and in full", 2_400L, preferences.quotaState().tokens)
        preferences.settleCloudCall(CloudRequest("một câu", 1), 50_000)
        assertEquals(QuotaState("2026-11-28", 1, 2_400), preferences.quotaState())
    }

    @Test fun aReplyAfterMidnightIsNotChargedToTheNewDay() = runTest {
        preferences.setCloudConsent(true)
        now = Instant.parse("2026-11-28T16:59:58Z").toEpochMilli()
        val late = CloudRequest("câu cuối ngày", 1_000)
        assertNull(preferences.reserveCloudCall(late, unhurried))
        now += 5_000
        assertNull(ask("câu đầu ngày", 1_000, unhurried))
        preferences.settleCloudCall(late, 3_000)
        assertEquals(QuotaState("2026-11-29", 1, 1_000), preferences.quotaState())
    }

    @Test fun theSameQuestionInAnotherCostumeIsStillTheSame() = runTest {
        preferences.setCloudConsent(true)
        assertNull(ask("Mình nên bớt nhóm chi nào trước?", limits = unhurried))
        for (same in listOf("mình nên bớt nhóm chi nào trước", "MÌNH NÊN BỚT NHÓM CHI NÀO TRƯỚC!!!", "  Mình  nên bớt\nnhóm chi nào trước ??", "Mình nên bớt nhóm chi nào trước 😂😂😂",
            "Mìnhhhh nên bớt nhóm chi nàoooo trước", "minh nen bot nhom chi nao truoc", "Mình, nên bớt... nhóm chi nào trước\u200B?"))
            assertEquals(same, UnavailableReason.DUPLICATE, ask(same, limits = unhurried))
        assertEquals(1, preferences.quotaState().count)
        for ((a, b) in listOf("Giảm tiền ăn 10%" to "Giảm tiền ăn 20%", "Tháng này ăn uống bao nhiêu?" to "Tháng trước ăn uống bao nhiêu?", "Bớt 1.500.000 thì sao" to "Bớt 15.000.000 thì sao", "Bớt 100k" to "Bớt 1000k")) {
            assertNull(a, ask(a, 10, unhurried))
            assertNull(b, ask(b, 10, unhurried))
        }
        assertEquals("only separators differ", UnavailableReason.DUPLICATE, ask("Bớt 1500000 thì sao", 10, unhurried))
    }

    @Test fun nothingReadableIsStoredAboutTheQuestion() = runTest {
        preferences.setCloudConsent(true)
        ask("Lương 7 triệu mà tháng nào cũng hết, sao vậy?")
        val stored = store.data.first().asMap().toString()
        for (part in listOf("Lương", "luong", "7", "triệu").filter { it != "7" }) assertFalse(part, part in stored)
        assertEquals(1, store.data.first()[stringSetPreferencesKey("cloud_attempts")].orEmpty().size)
    }

    @Test fun agreeingToAnEarlierVersionIsAskedAgainButARefusalIsNot() = runTest {
        // What the app stored before there were versions.
        store.edit { it[androidx.datastore.preferences.core.booleanPreferencesKey("cloud_consent")] = true }
        assertNull(preferences.cloudConsent.first())
        assertEquals(UnavailableReason.NOT_CONSENTED, ask("một câu"))
        store.edit { it[androidx.datastore.preferences.core.booleanPreferencesKey("cloud_consent")] = false }
        assertEquals(false, preferences.cloudConsent.first())
        preferences.setCloudConsent(true)
        assertEquals(true, open().cloudConsent.first())
        assertNull(ask("một câu"))
    }

    @Test fun usageRecordedByTheVersionBeforeIsKept() = runTest {
        store.edit {
            it[stringPreferencesKey("quota_day")] = "2026-11-28"
            it[androidx.datastore.preferences.core.intPreferencesKey("quota_count")] = 4
            it[stringSetPreferencesKey("cloud_attempts")] = setOf("${now - 1_000}:${"A".repeat(43)}=")
        }
        preferences.setCloudConsent(true)
        assertEquals(UnavailableReason.RATE_LIMITED, ask("một câu"))
        assertEquals(4, preferences.quotaState().count)
    }

    @Test fun requestsThatTurnOutLargeAreNotFollowedByOneThatCannotFit() = runTest {
        preferences.setCloudConsent(true)
        var asked = 0
        while (true) {
            now += 60_000
            val request = CloudRequest("câu $asked", 1_600)
            if (preferences.reserveCloudCall(request, CloudLimits()) != null) break
            preferences.settleCloudCall(request, 3_000)
            asked++
        }
        assertEquals(6, asked)
        assertEquals(CloudBudget(actual = 18_000, pending = 0, limit = 20_000, expected = 3_000), preferences.cloudBudget(CloudLimits()))
        assertEquals(2_000L, preferences.cloudBudget(CloudLimits()).remaining)
        now += 24 * 3_600_000L
        assertEquals("a new day starts with what was learnt", 6, QuotaPolicy(clock = { now }).check(preferences.quotaState(), preferences.recentCloudTokens()).remaining)
    }

    @Test fun oneOddReadingDoesNotLockGeminiForGood() = runTest {
        preferences.setCloudConsent(true)
        val huge = CloudRequest("câu lạ", 1_600)
        assertNull(preferences.reserveCloudCall(huge, unhurried))
        preferences.settleCloudCall(huge, 90_000)
        assertEquals(0L, preferences.cloudBudget(CloudLimits()).remaining)
        assertEquals(UnavailableReason.TOKEN_BUDGET, ask("câu khác"))
        repeat(5) {
            now += 24 * 3_600_000L
            val request = CloudRequest("câu $it", 1_600)
            assertNull(preferences.reserveCloudCall(request, unhurried))
            preferences.settleCloudCall(request, 1_500)
        }
        assertEquals(1_600L, QuotaPolicy(clock = { now }).expectedTokens(1_600, preferences.recentCloudTokens()).toLong())
    }

    @Test fun everyReportFindsItsOwnReservation() = runTest {
        preferences.setCloudConsent(true)
        val morning = CloudRequest("cùng một câu", 1_000)
        val noon = CloudRequest("cùng một câu", 1_000)
        assertNull(preferences.reserveCloudCall(morning, unhurried))
        now += 3 * 3_600_000L
        assertNull(preferences.reserveCloudCall(noon, unhurried))
        assertEquals(CloudBudget(0, 2_000, 20_000, 1_900), preferences.cloudBudget(CloudLimits()))
        preferences.settleCloudCall(morning, 700)
        assertEquals("hours late, and only the first one", CloudBudget(700, 1_000, 20_000, 1_900), preferences.cloudBudget(CloudLimits()))
        preferences.settleCloudCall(noon, 900)
        assertEquals(CloudBudget(1_600, 0, 20_000, 1_900), preferences.cloudBudget(CloudLimits()))
        assertEquals(2, preferences.quotaState().count)
    }

    @Test fun anAppThatIsClosedDuringARequestKeepsTheReservation() = runTest {
        preferences.setCloudConsent(true)
        val request = CloudRequest("một câu", 1_700)
        assertNull(preferences.reserveCloudCall(request, unhurried))
        val again = open()
        assertEquals(CloudBudget(0, 1_700, 20_000, 1_900), again.cloudBudget(CloudLimits()))
        now += 24 * 3_600_000L
        assertEquals("not carried into the next day", CloudBudget(0, 0, 20_000, 1_900), again.cloudBudget(CloudLimits()))
        again.settleCloudCall(request, 5_000)
        assertEquals(0L, again.cloudBudget(CloudLimits()).actual)
    }

    /** H: how many questions fit into a day for different real sizes, starting without any earlier reading. */
    @Test fun simulatedNumberOfQuestionsPerDay() = runTest {
        suspend fun day(estimate: Int, actual: Long?): Pair<Int, Long> {
            store.state.value = androidx.datastore.preferences.core.emptyPreferences()
            preferences.setCloudConsent(true)
            var asked = 0
            while (true) {
                now += 60_000
                val request = CloudRequest("câu $asked", estimate)
                if (preferences.reserveCloudCall(request, CloudLimits()) != null) break
                actual?.let { preferences.settleCloudCall(request, it) }
                asked++
            }
            val spent = preferences.quotaState().tokens
            now += 24 * 3_600_000L
            return asked to spent
        }
        val sizes = listOf(500L, 1_000L, 1_500L, 2_000L, 3_000L, 4_500L)
        assertEquals(listOf(10 to 5_000L, 10 to 10_000L, 10 to 15_000L, 10 to 20_000L, 6 to 18_000L, 4 to 18_000L), sizes.map { day(1_600, it) })
        assertEquals("without a count the reservation stays", 10 to 16_000L, day(1_600, null))
        assertEquals("a failure after sending keeps the reservation", 6 to 18_000L, day(3_000, null))
    }
}
