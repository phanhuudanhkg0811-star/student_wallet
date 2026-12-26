package com.example.student_wallet.feature.security.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.ui.components.WalletLogo
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.biometric.BiometricAvailability
import com.example.student_wallet.feature.security.biometric.BiometricPromptHelper
import com.example.student_wallet.feature.security.crypto.PinHasher
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.lock.PinVerifyResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.ceil

@Composable
fun AppLockOverlayRoute(
    modifier: Modifier = Modifier,
    appLockManager: AppLockManager = koinInject(),
) {
    val state by appLockManager.state.collectAsStateWithLifecycle()
    BackHandler(enabled = state.isLocked) { /* Consume back gesture while locked */ }
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()

    val canUseBiometric = remember(context, state.isBiometricEnabled) {
        state.isBiometricEnabled &&
            BiometricPromptHelper.checkAvailability(context) == BiometricAvailability.AVAILABLE &&
            context.findFragmentActivity() != null
    }

    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isVerifying by remember { mutableStateOf(false) }
    var showCorruptedReset by remember { mutableStateOf(false) }
    var autoPromptedBiometric by rememberSaveable { mutableStateOf(false) }
    var lockoutRemainingSec by remember { mutableLongStateOf(0L) }
    var shakeTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(state.lockoutUntilElapsedMillis, state.lockoutUntilEpochMillis) {
        while (true) {
            val remainingMs = appLockManager.remainingLockoutMillis()
            if (remainingMs <= 0L) {
                lockoutRemainingSec = 0L
                break
            }
            lockoutRemainingSec = ceil(remainingMs / 1000.0).toLong().coerceAtLeast(1L)
            delay(1_000L)
        }
    }

    val launchBiometric: () -> Unit = {
        val activity = context.findFragmentActivity()
        if (activity != null) {
            BiometricPromptHelper.authenticate(
                activity = activity,
                title = resources.getString(R.string.security_biometric_prompt_title),
                subtitle = resources.getString(R.string.security_biometric_prompt_subtitle),
                negativeButtonText = resources.getString(R.string.security_biometric_prompt_negative),
                onSuccess = {
                    errorMessage = null
                    pinInput = ""
                    appLockManager.unlockWithBiometric()
                },
                onError = { message ->
                    errorMessage = message
                },
            )
        }
    }

    LaunchedEffect(state.isLocked, canUseBiometric) {
        if (state.isLocked && canUseBiometric && !autoPromptedBiometric) {
            autoPromptedBiometric = true
            launchBiometric()
        } else if (!state.isLocked) {
            autoPromptedBiometric = false
        }
    }

    AppLockScreen(
        pinLength = pinInput.length,
        isBiometricVisible = canUseBiometric,
        isVerifying = isVerifying,
        lockoutRemainingSeconds = lockoutRemainingSec,
        errorMessage = errorMessage,
        showCorruptedReset = showCorruptedReset,
        shakeTrigger = shakeTrigger,
        onDigitClick = { digit ->
            if (isVerifying || lockoutRemainingSec > 0L || pinInput.length >= PinHasher.PIN_LENGTH) {
                return@AppLockScreen
            }
            errorMessage = null
            val updated = pinInput + digit
            pinInput = updated
            if (updated.length == PinHasher.PIN_LENGTH) {
                isVerifying = true
                coroutineScope.launch {
                    val result = appLockManager.verifyPinToUnlock(updated)
                    isVerifying = false
                    pinInput = ""
                    when (result) {
                        PinVerifyResult.Success -> Unit
                        is PinVerifyResult.Incorrect -> {
                            shakeTrigger++
                            errorMessage = resources.getString(
                                R.string.security_lock_pin_incorrect,
                                result.remainingAttempts,
                            )
                        }
                        is PinVerifyResult.LockedOut -> {
                            shakeTrigger++
                            errorMessage = null
                        }
                        PinVerifyResult.CorruptedKeystore -> {
                            shakeTrigger++
                            showCorruptedReset = true
                            errorMessage = resources.getString(R.string.security_lock_keystore_corrupted)
                        }
                    }
                }
            }
        },
        onBackspaceClick = {
            if (!isVerifying && pinInput.isNotEmpty()) {
                pinInput = pinInput.dropLast(1)
            }
        },
        onBiometricClick = launchBiometric,
        onResetCorruptedClick = {
            coroutineScope.launch {
                appLockManager.resetAfterCorruptedKeystore()
                showCorruptedReset = false
                errorMessage = null
            }
        },
        modifier = modifier,
    )
}

@Composable
internal fun AppLockScreen(
    pinLength: Int,
    isBiometricVisible: Boolean,
    isVerifying: Boolean,
    lockoutRemainingSeconds: Long,
    errorMessage: String?,
    showCorruptedReset: Boolean,
    onDigitClick: (Char) -> Unit,
    onBackspaceClick: () -> Unit,
    onBiometricClick: () -> Unit,
    onResetCorruptedClick: () -> Unit,
    modifier: Modifier = Modifier,
    shakeTrigger: Int = 0,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 430.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                AnimatedEntrance {
                    WalletFeatureHero(
                        label = "Student Wallet",
                        title = stringResource(R.string.security_lock_screen_title),
                        description = stringResource(R.string.security_lock_screen_desc),
                    ) {
                        WalletLogo(Modifier.size(54.dp))
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PinDotsIndicator(
                        pinLength = pinLength,
                        isError = errorMessage != null || lockoutRemainingSeconds > 0L,
                        shakeTrigger = shakeTrigger,
                    )
                    val status = when {
                        lockoutRemainingSeconds > 0L -> stringResource(R.string.security_lock_retry_after, lockoutRemainingSeconds)
                        errorMessage != null -> errorMessage
                        isVerifying -> stringResource(R.string.security_lock_verifying)
                        else -> ""
                    }
                    AnimatedContent(
                        targetState = status,
                        transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(120))) },
                        label = "lockStatus",
                    ) { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isVerifying) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier.heightIn(min = 20.dp),
                        )
                    }
                    if (showCorruptedReset) {
                        TextButton(onClick = onResetCorruptedClick) {
                            Text(stringResource(R.string.security_lock_reset_action))
                        }
                    }
                }
                AnimatedEntrance(index = 2) {
                    NumericPinKeypad(
                        onDigitClick = onDigitClick,
                        onBackspaceClick = onBackspaceClick,
                        enabled = !isVerifying && lockoutRemainingSeconds <= 0L,
                        showBiometricKey = isBiometricVisible,
                        onBiometricClick = onBiometricClick,
                    )
                }
            }
        }
    }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

@Preview(showBackground = true)
@Composable
private fun AppLockScreenPreview() {
    Student_walletTheme {
        AppLockScreen(
            pinLength = 4,
            isBiometricVisible = true,
            isVerifying = false,
            lockoutRemainingSeconds = 0L,
            errorMessage = null,
            showCorruptedReset = false,
            onDigitClick = {},
            onBackspaceClick = {},
            onBiometricClick = {},
            onResetCorruptedClick = {},
        )
    }
}
