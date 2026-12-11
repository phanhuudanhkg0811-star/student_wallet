package com.example.student_wallet.feature.security.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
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
    val context = LocalContext.current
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

    LaunchedEffect(state.lockoutUntilEpochMillis) {
        while (true) {
            val remainingMs = state.lockoutUntilEpochMillis - System.currentTimeMillis()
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
                            errorMessage = "Mã PIN không đúng (còn ${result.remainingAttempts} lần thử)"
                        }
                        is PinVerifyResult.LockedOut -> {
                            shakeTrigger++
                            errorMessage = null
                        }
                        PinVerifyResult.CorruptedKeystore -> {
                            shakeTrigger++
                            showCorruptedReset = true
                            errorMessage = "Khóa bảo mật thiết bị đã thay đổi. Vui lòng đặt lại khóa PIN."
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
    val finance = MaterialTheme.financeColors
    val pulseTransition = rememberInfiniteTransition(label = "lockHaloPulse")
    val haloScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lockHaloScale",
    )
    val haloAlpha by pulseTransition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "lockHaloAlpha",
    )

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier.size(92.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(86.dp)
                            .graphicsLayer {
                                scaleX = haloScale
                                scaleY = haloScale
                                alpha = haloAlpha
                            }
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(finance.heroBannerStart, finance.heroBannerEnd),
                                ),
                            )
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.22f),
                                shape = RoundedCornerShape(22.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
                Text(
                    text = "Mở khóa StudentWallet",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "Nhập mã PIN 6 số để tiếp tục truy cập ví của bạn",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(14.dp))
                PinDotsIndicator(
                    pinLength = pinLength,
                    isError = errorMessage != null || lockoutRemainingSeconds > 0L,
                    shakeTrigger = shakeTrigger,
                )

                Spacer(modifier = Modifier.height(8.dp))
                val statusBanner = when {
                    lockoutRemainingSeconds > 0L ->
                        "Nhập sai quá 5 lần. Thử lại sau ${lockoutRemainingSeconds}s"
                    errorMessage != null -> errorMessage
                    else -> ""
                }
                AnimatedContent(
                    targetState = statusBanner,
                    transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(120))) },
                    label = "lockErrorStatus",
                ) { message ->
                    if (message.isNotEmpty()) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }

                if (showCorruptedReset) {
                    TextButton(onClick = onResetCorruptedClick) {
                        Text("Đặt lại khóa ứng dụng")
                    }
                }
            }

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
