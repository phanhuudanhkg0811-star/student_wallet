package com.example.student_wallet.feature.assistant.ui

import com.example.student_wallet.feature.assistant.domain.answer.ReplyStatus

/** What the robot shows. Everything comes from what the chat is doing; Gemini is never asked for it. */
internal enum class AssistantMood { IDLE, GREETING, LISTENING, THINKING, SUCCESS, NEED_CLARIFICATION, WARNING, ERROR }

/** [listening] while the voice screen is open. A finished save counts until the next message. */
internal fun moodOf(state: AssistantUiState, listening: Boolean = false): AssistantMood {
    if (listening) return AssistantMood.LISTENING
    if (state.isThinking || state.busyMessage != null) return AssistantMood.THINKING
    val last = state.messages.lastOrNull() ?: return AssistantMood.IDLE
    if (last.role == ChatRole.USER) return AssistantMood.IDLE
    if (last.saved) return AssistantMood.SUCCESS
    if (state.messages.size == 1) return AssistantMood.GREETING
    return when (last.status) {
        ReplyStatus.FAILED -> AssistantMood.ERROR
        ReplyStatus.BLOCKED, ReplyStatus.CLOUD_UNAVAILABLE -> AssistantMood.WARNING
        ReplyStatus.ASKED, ReplyStatus.NOT_UNDERSTOOD -> AssistantMood.NEED_CLARIFICATION
        else -> AssistantMood.IDLE
    }
}

/**
 * Up to two follow-ups that belong to the last reply. When the assistant is waiting for an answer all of its choices are
 * shown, and the general starters only when there was nothing to follow up on.
 */
internal fun followUps(state: AssistantUiState): List<String> {
    val last = state.messages.lastOrNull { it.role == ChatRole.ASSISTANT }
    val lost = last?.status == ReplyStatus.NOT_UNDERSTOOD || last?.status == ReplyStatus.BLOCKED || last?.status == ReplyStatus.FAILED
    val shown = if (state.suggestions == AssistantDefaults.SUGGESTIONS && !lost) emptyList() else state.suggestions
    return shown.take(if (last?.status == ReplyStatus.ASKED) 4 else 2)
}
