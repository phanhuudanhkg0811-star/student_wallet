package com.example.student_wallet.feature.assistant.domain

/** The provider can select bounded local operations, never execute a write. */
internal data class GuidedRequest(val turn: Turn) : AssistantIntent
enum class ContextHint { SPENDING, INCOME, BUDGET, DRAFT }
