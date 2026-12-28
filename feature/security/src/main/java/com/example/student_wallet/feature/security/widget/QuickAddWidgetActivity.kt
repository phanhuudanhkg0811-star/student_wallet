package com.example.student_wallet.feature.security.widget

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.R as CoreR
import com.example.student_wallet.core.data.locale.AppLocaleManager
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.ui.components.WalletOrnaments
import com.example.student_wallet.core.ui.locale.ProvideAppLanguage
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.security.R
import com.example.student_wallet.feature.security.lock.AppLockManager
import com.example.student_wallet.feature.security.ui.WalletHeroEnd
import com.example.student_wallet.feature.security.ui.WalletHeroMint
import com.example.student_wallet.feature.security.ui.WalletHeroStart
import com.example.student_wallet.feature.security.ui.WalletSettingsControlShape
import com.example.student_wallet.feature.security.ui.WalletSettingsPanelShape
import com.example.student_wallet.feature.security.ui.WalletSettingsSpacing
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

private val presetAmounts = listOf(
    20_000L to "+20k",
    35_000L to "+35k",
    50_000L to "+50k",
    100_000L to "+100k",
)

private val paymentOptions = listOf(
    PaymentMethod.CASH to CoreR.string.core_payment_cash,
    PaymentMethod.MOMO to CoreR.string.core_payment_momo,
    PaymentMethod.BANK_TRANSFER to CoreR.string.core_payment_bank_transfer,
)

/** Translucent floating dialog launched from the Home Screen Glance Widget Quick Add button. */
class QuickAddWidgetActivity : ComponentActivity() {

    private val appLockManager: AppLockManager by inject()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    override fun onStart() {
        super.onStart()
        appLockManager.enforceAutoLockIfExpired()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialLock = appLockManager.state.value
        if (!initialLock.isInitialized || initialLock.isPinEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        appLockManager.enforceAutoLockIfExpired()
        val initialLanguage = AppLocaleManager.readSavedLanguage(this)
        setContent {
            val lockState by appLockManager.state.collectAsStateWithLifecycle()

            LaunchedEffect(lockState.isInitialized, lockState.isPinEnabled) {
                if (!lockState.isInitialized || lockState.isPinEnabled) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            LaunchedEffect(lockState.isInitialized, lockState.isLocked) {
                if (lockState.isInitialized && lockState.isLocked) {
                    packageManager.getLaunchIntentForPackage(packageName)?.apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }?.let(::startActivity)
                    finish()
                }
            }

            if (!lockState.isInitialized || lockState.isLocked) {
                return@setContent
            }

            val settingsRepository: SettingsRepository = koinInject()
            val settings by settingsRepository.observeSettings()
                .collectAsStateWithLifecycle(initialValue = UserSettings(language = initialLanguage))
            val viewModel: QuickAddWidgetViewModel = koinViewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            val darkTheme = when (settings.themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }

            ProvideAppLanguage(language = settings.language) {
                val localizedResources = LocalResources.current
                Student_walletTheme(
                    darkTheme = darkTheme,
                    dynamicColor = settings.dynamicColor,
                ) {
                    QuickAddDialogContent(
                        uiState = uiState,
                        onDismiss = ::finish,
                        onAmountChange = viewModel::onAmountInputChange,
                        onAddPreset = viewModel::onAddQuickPreset,
                        onTypeChange = viewModel::onTypeChange,
                        onCategorySelect = viewModel::onCategorySelected,
                        onNoteChange = viewModel::onNoteChange,
                        onPaymentSelect = viewModel::onPaymentMethodSelected,
                        onSubmit = {
                            viewModel.submit { savedAmount, currency ->
                                withContext(NonCancellable) {
                                    WalletWidgetUpdater.refreshAll(applicationContext)
                                }
                                Toast.makeText(
                                    applicationContext,
                                    localizedResources.getString(
                                        R.string.security_quickadd_saved_toast,
                                        MoneyFormatter.format(savedAmount, currency),
                                    ),
                                    Toast.LENGTH_SHORT,
                                ).show()
                                finish()
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickAddDialogContent(
    uiState: QuickAddUiState,
    onDismiss: () -> Unit,
    onAmountChange: (String) -> Unit,
    onAddPreset: (Long) -> Unit,
    onTypeChange: (TransactionType) -> Unit,
    onCategorySelect: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onPaymentSelect: (PaymentMethod) -> Unit,
    onSubmit: () -> Unit,
) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val dialogScale by animateFloatAsState(
        targetValue = if (entered) 1f else 0.92f,
        animationSpec = WalletMotion.SnappySpring,
        label = "quickAddDialogScale",
    )
    val dialogAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(200),
        label = "quickAddDialogAlpha",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f * dialogAlpha))
            .safeDrawingPadding()
            .imePadding()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = WalletSettingsPanelShape,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = dialogScale
                    scaleY = dialogScale
                    alpha = dialogAlpha
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(WalletSettingsControlShape)
                        .background(Brush.horizontalGradient(listOf(WalletHeroStart, WalletHeroEnd))),
                ) {
                    WalletOrnaments(
                        tint = WalletHeroMint.copy(alpha = 0.22f),
                        modifier = Modifier.matchParentSize(),
                        animate = true,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.security_quickadd_header),
                                style = MaterialTheme.typography.labelLarge,
                                color = WalletHeroMint,
                            )
                            AnimatedMetricText(
                                text = MoneyFormatter.format(uiState.amountDigits.toLongOrNull() ?: 0L, uiState.currency),
                                color = Color.White,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            colors = IconButtonDefaults.iconButtonColors(contentColor = Color.White),
                        ) {
                            Icon(imageVector = Icons.Filled.Close, contentDescription = stringResource(R.string.security_close))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QuickChip(
                        label = stringResource(R.string.security_quickadd_expense),
                        selected = uiState.type == TransactionType.EXPENSE,
                        onClick = { onTypeChange(TransactionType.EXPENSE) },
                        modifier = Modifier.weight(1f),
                    )
                    QuickChip(
                        label = stringResource(R.string.security_quickadd_income),
                        selected = uiState.type == TransactionType.INCOME,
                        onClick = { onTypeChange(TransactionType.INCOME) },
                        modifier = Modifier.weight(1f),
                    )
                }

                OutlinedTextField(
                    value = uiState.amountDigits,
                    onValueChange = onAmountChange,
                    label = { Text(stringResource(R.string.security_quickadd_amount_label, uiState.currency.symbol)) },
                    placeholder = { Text(stringResource(R.string.security_quickadd_amount_placeholder)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presetAmounts.forEach { (delta, label) ->
                        QuickChip(
                            label = label,
                            selected = false,
                            onClick = { onAddPreset(delta) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                if (uiState.availableCategories.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.security_quickadd_category),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        uiState.availableCategories.forEach { category ->
                            QuickChip(
                                label = "${category.emoji} ${localizedCategoryName(category.name)}",
                                selected = uiState.selectedCategoryId == category.id,
                                onClick = { onCategorySelect(category.id) },
                                categoryColorHex = category.colorHex,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    paymentOptions.forEach { (method, labelRes) ->
                        QuickChip(
                            label = stringResource(labelRes),
                            selected = uiState.paymentMethod == method,
                            onClick = { onPaymentSelect(method) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                OutlinedTextField(
                    value = uiState.note,
                    onValueChange = onNoteChange,
                    label = { Text(stringResource(R.string.security_quickadd_note_label)) },
                    singleLine = true,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (uiState.errorMessage != null) {
                    Text(
                        text = uiState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Button(
                    onClick = onSubmit,
                    enabled = !uiState.isSaving,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Spacer(modifier = Modifier.width(2.dp))
                        Text(stringResource(R.string.security_quickadd_save_btn))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    categoryColorHex: Long? = null,
) {
    val shape = WalletSettingsControlShape
    val bg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(200),
        label = "quickChipBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(200),
        label = "quickChipBorder",
    )
    val fg by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(200),
        label = "quickChipFg",
    )

    Surface(
        shape = shape,
        color = bg,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border),
        modifier = modifier
            .clip(shape)
            .pressScaleClickable(pressedScale = 0.93f, onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            categoryColorHex?.let { Box(Modifier.size(8.dp).background(Color(it), CircleShape)) }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
