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
    fun nextCheckIn_rotatesPromptsAndGeneratesUniqueKeys() {
        val first = MascotCheckInPrompts.nextCheckIn(step = 0, isBudgetOpen = false, hour = 15)
        val second = MascotCheckInPrompts.nextCheckIn(step = 1, isBudgetOpen = false, hour = 15)
        val budget = MascotCheckInPrompts.nextCheckIn(step = 0, isBudgetOpen = true, hour = 15)

        assertNotEquals(first.key, second.key)
        assertNotEquals(first.title, second.title)
        assertTrue(budget.key.startsWith("checkin_budget_"))
    }
}
