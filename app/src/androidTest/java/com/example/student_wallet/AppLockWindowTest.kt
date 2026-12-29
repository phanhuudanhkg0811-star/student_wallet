package com.example.student_wallet

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.espresso.Espresso.pressBack
import com.example.student_wallet.feature.security.lock.AppLockState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class AppLockWindowTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun privateDialogLeavesAllRootsOnLock() {
        val state = mutableStateOf(AppLockState(isInitialized = true, isPinEnabled = true))
        var receiptTaps = 0
        var lockTaps = 0
        compose.setContent {
            MaterialTheme {
                AppLockContent(
                    state = state.value,
                    lock = {
                        BackHandler {}
                        Button(
                            onClick = { lockTaps++ },
                            modifier = Modifier.fillMaxSize().testTag("lock"),
                        ) {
                            Text("Locked")
                        }
                    },
                ) {
                    Dialog(
                        onDismissRequest = {},
                        properties = DialogProperties(usePlatformDefaultWidth = false),
                    ) {
                        Button(
                            onClick = { receiptTaps++ },
                            modifier = Modifier.fillMaxSize().testTag("private-receipt"),
                        ) {
                            Text("Synthetic receipt")
                        }
                    }
                }
            }
        }

        compose.onNodeWithTag("private-receipt").assertIsDisplayed().performTouchInput { click() }
        compose.mainClock.autoAdvance = false
        compose.runOnIdle {
            assertEquals(1, receiptTaps)
            state.value = state.value.copy(isLocked = true)
        }

        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("lock").assertIsDisplayed()
        compose.onAllNodesWithTag("private-receipt", useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("lock").performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, lockTaps)
            assertEquals(1, receiptTaps)
        }
        compose.mainClock.autoAdvance = true
        pressBack()
        compose.onNodeWithTag("lock").assertIsDisplayed()
        compose.onAllNodesWithTag("private-receipt", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun unlockRestoresDraftOnce() {
        val state = mutableStateOf(AppLockState(isInitialized = true, isPinEnabled = true))
        var pushPending by mutableStateOf(false)
        var linkedGroupsOpened = 0
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            MaterialTheme {
                AppLockContent(
                    state = state.value,
                    lock = { Text("Locked") },
                ) {
                    val navController = rememberNavController()
                    NavHost(navController, startDestination = "home") {
                        composable("home") {
                            Button(onClick = { navController.navigate("draft") }) { Text("Open draft") }
                        }
                        composable("draft") {
                            var draft by rememberSaveable { mutableStateOf("Set synthetic draft") }
                            Button(onClick = { draft = "Synthetic draft entered" }) { Text(draft) }
                        }
                        composable("linkedGroup") { Text("Linked group") }
                    }
                    LaunchedEffect(pushPending) {
                        if (pushPending) {
                            navController.navigate("linkedGroup")
                            linkedGroupsOpened++
                            pushPending = false
                        }
                    }
                }
            }
        }

        compose.onNodeWithText("Open draft").performClick()
        compose.onNodeWithText("Set synthetic draft").performClick()
        compose.runOnIdle {
            state.value = state.value.copy(isLocked = true)
            pushPending = true
        }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Locked").assertIsDisplayed()
        compose.onNodeWithText("Synthetic draft entered").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(0, linkedGroupsOpened)
            state.value = state.value.copy(isLocked = false)
        }
        compose.onNodeWithText("Linked group").assertIsDisplayed()
        pressBack()
        compose.onNodeWithText("Synthetic draft entered").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(isLocked = true) }
        compose.onNodeWithText("Locked").assertIsDisplayed()
        compose.runOnIdle { state.value = state.value.copy(isLocked = false) }
        compose.onNodeWithText("Synthetic draft entered").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, linkedGroupsOpened) }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun privateSheetIsAvailableWithLockDisabledAndRemovedOnLock() {
        val state = mutableStateOf(AppLockState())
        compose.setContent {
            MaterialTheme {
                AppLockContent(
                    state = state.value,
                    lock = { Text("Locked") },
                ) {
                    ModalBottomSheet(onDismissRequest = {}) {
                        Text("Synthetic private sheet", modifier = Modifier.testTag("private-sheet"))
                    }
                }
            }
        }

        compose.onAllNodesWithTag("private-sheet", useUnmergedTree = true).assertCountEquals(0)
        compose.runOnIdle { state.value = AppLockState(isInitialized = true) }
        compose.onNodeWithTag("private-sheet", useUnmergedTree = true).assertIsDisplayed()
        compose.runOnIdle {
            state.value = state.value.copy(isPinEnabled = true, isLocked = true)
        }
        compose.onNodeWithText("Locked").assertIsDisplayed()
        compose.onAllNodesWithTag("private-sheet", useUnmergedTree = true).assertCountEquals(0)
    }
}
