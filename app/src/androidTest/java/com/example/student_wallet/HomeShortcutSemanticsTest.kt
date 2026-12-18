package com.example.student_wallet

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.ui.home.HomeShortcuts
import com.example.student_wallet.ui.home.homeColors
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeShortcutSemanticsTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun shortcutsExposeOneButtonLabelAndPreserveActionsAtNarrowWidth() {
        verifyShortcuts(width = 260.dp, fontScale = 1f)
    }

    @Test
    fun shortcutsKeepAccessibleTargetsWithEnlargedText() {
        verifyShortcuts(width = 320.dp, fontScale = 1.6f)
    }

    private fun verifyShortcuts(width: androidx.compose.ui.unit.Dp, fontScale: Float) {
        val opened = mutableListOf<String>()
        compose.setContent {
            Student_walletTheme(darkTheme = fontScale > 1f) {
                CompositionLocalProvider(LocalDensity provides Density(1f, fontScale)) {
                    Box(Modifier.width(width)) {
                        HomeShortcuts(
                            colors = homeColors(),
                            onOpenScanner = { opened += "scan" },
                            onOpenQrScanner = { opened += "qr" },
                            onOpenGroup = { opened += "group" },
                            onOpenSavings = { opened += "savings" },
                        )
                    }
                }
            }
        }

        val labels = listOf("Quét hóa đơn", "Quét QR", "Chia nhóm", "Hũ tiết kiệm")
        labels.forEach { label ->
            compose.onNodeWithContentDescription(label)
                .assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp)
        }
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertCountEquals(4)
        labels.forEach { compose.onNodeWithContentDescription(it).performClick() }
        assertEquals(listOf("scan", "qr", "group", "savings"), opened)
    }
}
