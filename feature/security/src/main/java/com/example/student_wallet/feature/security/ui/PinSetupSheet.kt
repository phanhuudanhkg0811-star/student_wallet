package com.example.student_wallet.feature.security.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.security.PinDialogMode
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.crypto.PinHasher

private enum class PinFlowStep {
    VERIFY_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PinSetupSheet(
    mode: PinDialogMode,
    externalError: String?,
    isProcessing: Boolean,
    onDismiss: () -> Unit,
    onSubmitCreate: (newPin: String) -> Unit,
    onSubmitChange: (oldPin: String, newPin: String) -> Unit,
    onSubmitDisable: (currentPin: String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val resources = LocalResources.current
    var step by remember(mode) {
        mutableStateOf(
            when (mode) {
                PinDialogMode.CREATE -> PinFlowStep.ENTER_NEW
                PinDialogMode.CHANGE, PinDialogMode.DISABLE -> PinFlowStep.VERIFY_CURRENT
            },
        )
    }
    var currentPinBuffer by remember(mode) { mutableStateOf("") }
    var newPinBuffer by remember(mode) { mutableStateOf("") }
    var activeInput by remember(mode) { mutableStateOf("") }
    var localError by remember(mode) { mutableStateOf<String?>(null) }
    var shakeTrigger by remember(mode) { mutableIntStateOf(0) }

    LaunchedEffect(externalError) {
        if (externalError != null) {
            shakeTrigger++
            if (mode == PinDialogMode.CHANGE) {
                step = PinFlowStep.VERIFY_CURRENT
                currentPinBuffer = ""
                newPinBuffer = ""
                activeInput = ""
            }
        }
    }

    val displayedError = externalError ?: localError

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = WalletSettingsSheetShape,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedContent(
                targetState = step,
                transitionSpec = {
                    (slideInHorizontally(tween(240)) { it / 3 } + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(200)) { -it / 3 } + fadeOut(tween(160)))
                },
                label = "pinSetupStepHeader",
            ) { currentStep ->
                val (title, subtitle) = when (currentStep) {
                    PinFlowStep.VERIFY_CURRENT -> when (mode) {
                        PinDialogMode.DISABLE -> stringResource(R.string.security_pin_disable_title) to
                            stringResource(R.string.security_pin_disable_subtitle)
                        else -> stringResource(R.string.security_pin_change_title) to
                            stringResource(R.string.security_pin_change_step1)
                    }
                    PinFlowStep.ENTER_NEW -> {
                        stringResource(R.string.security_pin_enter_new_title) to stringResource(
                            if (mode == PinDialogMode.CHANGE) {
                                R.string.security_pin_enter_new_step_change
                            } else {
                                R.string.security_pin_enter_new_step_create
                            },
                        )
                    }
                    PinFlowStep.CONFIRM_NEW -> {
                        stringResource(R.string.security_pin_confirm_title) to stringResource(
                            if (mode == PinDialogMode.CHANGE) {
                                R.string.security_pin_confirm_step_change
                            } else {
                                R.string.security_pin_confirm_step_create
                            },
                        )
                    }
                }
                WalletFeatureHero(
                    label = stringResource(R.string.security_page_lock),
                    title = title,
                    description = subtitle,
                ) {
                    WalletHeroIcon(Icons.Outlined.Lock)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            PinDotsIndicator(
                pinLength = activeInput.length,
                isError = displayedError != null,
                shakeTrigger = shakeTrigger,
            )

            if (displayedError != null) {
                Text(
                    text = displayedError,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            } else {
                Spacer(modifier = Modifier.height(18.dp))
            }

            NumericPinKeypad(
                enabled = !isProcessing,
                onDigitClick = { digit ->
                    if (isProcessing || activeInput.length >= PinHasher.PIN_LENGTH) return@NumericPinKeypad
                    localError = null
                    val next = activeInput + digit
                    activeInput = next
                    if (next.length == PinHasher.PIN_LENGTH) {
                        when (step) {
                            PinFlowStep.VERIFY_CURRENT -> {
                                if (mode == PinDialogMode.DISABLE) {
                                    activeInput = ""
                                    onSubmitDisable(next)
                                } else {
                                    currentPinBuffer = next
                                    activeInput = ""
                                    step = PinFlowStep.ENTER_NEW
                                }
                            }
                            PinFlowStep.ENTER_NEW -> {
                                newPinBuffer = next
                                activeInput = ""
                                step = PinFlowStep.CONFIRM_NEW
                            }
                            PinFlowStep.CONFIRM_NEW -> {
                                if (next != newPinBuffer) {
                                    localError = resources.getString(R.string.security_pin_mismatch)
                                    shakeTrigger++
                                    activeInput = ""
                                } else {
                                    activeInput = ""
                                    if (mode == PinDialogMode.CREATE) {
                                        onSubmitCreate(newPinBuffer)
                                    } else {
                                        onSubmitChange(currentPinBuffer, newPinBuffer)
                                    }
                                }
                            }
                        }
                    }
                },
                onBackspaceClick = {
                    if (activeInput.isNotEmpty()) {
                        activeInput = activeInput.dropLast(1)
                    }
                },
            )

            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.security_cancel))
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
