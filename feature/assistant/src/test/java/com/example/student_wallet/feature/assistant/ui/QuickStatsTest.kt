package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.data.rules.CategoryKeywordMatcher
import com.example.student_wallet.feature.assistant.data.rules.RuleBasedIntentParser
import com.example.student_wallet.feature.assistant.domain.AssistantIntent
import com.example.student_wallet.feature.assistant.domain.CloudInputGuard
import com.example.student_wallet.feature.assistant.domain.IntentRouter
import com.example.student_wallet.feature.assistant.domain.LocalAssistantHelp
import com.example.student_wallet.feature.assistant.domain.Period
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickStatsTest {
    @Test
    fun eachShortcutUnderstandsTheExpectedQueryOnDevice() {
        val expected = listOf(
            AssistantIntent.SpendingQuery(Period.Today),
            AssistantIntent.SpendingQuery(Period.ThisMonth, TransactionType.INCOME),
            AssistantIntent.SpendingQuery(Period.ThisMonth, categoryName = CategoryKeywordMatcher.FOOD),
            AssistantIntent.TopCategories(Period.ThisMonth, limit = 3),
            AssistantIntent.ComparePeriods(Period.ThisMonth, Period.LastMonth),
            AssistantIntent.RecentTransactions(limit = 5),
            AssistantIntent.SpendingQuery(Period.LastNDays(7)),
        )
        val parser = RuleBasedIntentParser()
        val prompts = QuickStatsShortcut.entries.map(QuickStatsShortcut::question)
        val categories = listOf(CategoryKeywordMatcher.FOOD)
        assertEquals(expected.size, prompts.size)
        for ((prompt, intent) in prompts.zip(expected)) {
            assertNull(prompt, LocalAssistantHelp.answer(prompt))
            assertNull(prompt, CloudInputGuard.blockReason(prompt))
            assertTrue(prompt, CloudInputGuard.isFinanceRequest(prompt, categories))
            val result = parser.parseText(prompt, categories)
            assertEquals(prompt, intent, result.intent)
            assertTrue(prompt, result.confidence >= IntentRouter.DEFAULT_THRESHOLD)
        }
    }
}
