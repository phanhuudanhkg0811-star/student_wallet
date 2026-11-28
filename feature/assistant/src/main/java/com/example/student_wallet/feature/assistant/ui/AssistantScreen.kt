package com.example.student_wallet.feature.assistant.ui

import androidx.compose.runtime.Composable
import com.example.student_wallet.core.ui.components.PlaceholderScreen

@Composable
fun AssistantScreen(onBack: () -> Unit) {
    PlaceholderScreen(
        title = "Trợ lý AI",
        features = listOf("Feature 14: AI Personal Finance Assistant"),
    )
}
