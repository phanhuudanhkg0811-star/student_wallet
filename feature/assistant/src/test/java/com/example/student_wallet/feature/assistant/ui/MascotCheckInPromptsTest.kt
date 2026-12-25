package com.example.student_wallet.feature.assistant.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MascotCheckInPromptsTest {

    @Test
    fun greetingForHour_prioritizesFirstVisitOnInitialSession() {
        val prompt = MascotCheckInPrompts.greetingForHour(
            hour = 12,
            isFirstWalletVisit = true,
            session = 1,
        )
        assertEquals("greeting_first_visit", prompt.key)
        assertEquals(MascotPromptAction.OPEN_ASSISTANT, prompt.action)
    }

    @Test
    fun greetingForHour_suggestsMealsAtLunchAndDinner() {
        val lunch = MascotCheckInPrompts.greetingForHour(
            hour = 12,
            isFirstWalletVisit = false,
            session = 2,
        )
        val dinner = MascotCheckInPrompts.greetingForHour(
            hour = 19,
            isFirstWalletVisit = false,
            session = 2,
        )
        val morning = MascotCheckInPrompts.greetingForHour(
            hour = 8,
            isFirstWalletVisit = false,
            session = 2,
        )
        assertEquals(MascotPromptAction.OPEN_MEAL_SUGGESTIONS, lunch.action)
        assertEquals(MascotPromptAction.OPEN_MEAL_SUGGESTIONS, dinner.action)
        assertEquals(MascotPromptAction.OPEN_ASSISTANT, morning.action)
    }

    @Test
    fun budgetTip_changesBetweenVisits() {
        val first = MascotCheckInPrompts.budgetTip(session = 0)
        val second = MascotCheckInPrompts.budgetTip(session = 1)
        assertNotEquals(first.key, second.key)
        assertTrue(first.key.startsWith("checkin_budget_"))
        assertEquals(first, MascotCheckInPrompts.budgetTip(session = 2))
    }
}
