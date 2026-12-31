package com.example.student_wallet.feature.security

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.export.ExportSource
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.ui.components.SectionHeader
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.core.ui.util.ShareFileHelper
import com.example.student_wallet.feature.security.biometric.BiometricAvailability
import com.example.student_wallet.feature.security.biometric.BiometricPromptHelper
import com.example.student_wallet.feature.security.ui.AccountSettingsPage
import com.example.student_wallet.feature.security.ui.AccountSettingsUiState
import com.example.student_wallet.feature.security.ui.AccountSettingsViewModel
import com.example.student_wallet.feature.security.ui.AppLockSettingsCard
import com.example.student_wallet.feature.security.ui.BackupCreateSheet
import com.example.student_wallet.feature.security.ui.BackupRestoreCard
import com.example.student_wallet.feature.security.ui.BackupRestoreSheet
import com.example.student_wallet.feature.security.ui.WalletRecoveryNotice
import com.example.student_wallet.feature.security.ui.CategoryColorsPage
import com.example.student_wallet.feature.security.ui.HomeWidgetCard
import com.example.student_wallet.feature.security.ui.LanguageSettingsPage
import com.example.student_wallet.feature.security.ui.PinSetupSheet
import com.example.student_wallet.feature.security.ui.WalletFeatureHero
import com.example.student_wallet.feature.security.ui.WalletHeroIcon
import com.example.student_wallet.feature.security.ui.WalletPageHeader
import com.example.student_wallet.feature.security.ui.WalletSettingsCard
import com.example.student_wallet.feature.security.ui.WalletSettingsControlShape
import com.example.student_wallet.feature.security.ui.WalletSettingsMenu
import com.example.student_wallet.feature.security.ui.WalletSettingsPage
import com.example.student_wallet.feature.security.ui.WalletSettingsPagePadding
import com.example.student_wallet.feature.security.ui.WalletSettingsSpacing
import com.example.student_wallet.feature.security.ui.WalletSettingsSwitch
import com.example.student_wallet.feature.security.ui.launchQuickAddDialog
import com.example.student_wallet.feature.security.ui.requestPinWalletWidget
import com.example.student_wallet.feature.security.widget.WalletWidgetUpdater
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import java.io.File

@Composable
fun SecurityScreen(
    modifier: Modifier = Modifier,
    onOpenAuditJournal: () -> Unit = {},
    openAccountPageRequest: Int = 0,
    onConsumeOpenAccountPage: () -> Unit = {},
    viewModel: SecurityViewModel = koinViewModel(),
    accountViewModel: AccountSettingsViewModel = koinViewModel(),
    isAppLocked: Boolean = false,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val accountUiState by accountViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var biometricAvailability by remember(context) {
        mutableStateOf(BiometricPromptHelper.checkAvailability(context))
    }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                biometricAvailability = BiometricPromptHelper.checkAvailability(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = CreateExportDocumentContract,
    ) { uri ->
        if (uri != null) {
            viewModel.onIntent(
                SecurityIntent.ExportToStream { context.contentResolver.openOutputStream(uri) },
            )
        }
    }

    val createBackupLauncher = rememberLauncherForActivityResult(
        contract = CreateBackupDocumentContract,
    ) { uri ->
        if (uri != null) {
            viewModel.onIntent(
                SecurityIntent.BackupToStream { context.contentResolver.openOutputStream(uri) },
            )
        }
    }

    val openBackupLauncher = rememberLauncherForActivityResult(
        contract = OpenBackupDocumentContract,
    ) { uri ->
        if (uri != null) {
            val fileName = resolveUriDisplayName(context, uri)
            viewModel.onIntent(
                SecurityIntent.BackupFilePicked(
                    fileName = fileName,
                    openStream = { context.contentResolver.openInputStream(uri) },
                ),
            )
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is SecurityEffect.SettingWriteFailed -> {
                    val settingLabel = when (effect.setting) {
                        SecuritySetting.THEME -> resources.getString(R.string.security_setting_theme)
                        SecuritySetting.CURRENCY -> resources.getString(R.string.security_setting_currency)
                        SecuritySetting.DYNAMIC_COLOR -> resources.getString(R.string.security_setting_dynamic_color)
                        SecuritySetting.LANGUAGE -> resources.getString(R.string.security_setting_language)
                        SecuritySetting.BIOMETRIC_LOCK -> resources.getString(R.string.security_setting_biometric)
                        SecuritySetting.AUTO_LOCK_DELAY -> resources.getString(R.string.security_setting_auto_lock)
                    }
                    snackbarHostState.showSnackbar(resources.getString(R.string.security_setting_save_failed, settingLabel))
                }
                is SecurityEffect.LaunchCreateDocument -> {
                    createDocumentLauncher.launch(effect)
                }
                is SecurityEffect.LaunchCreateBackupDocument -> {
                    createBackupLauncher.launch(effect.suggestedFileName)
                }
                SecurityEffect.LaunchOpenBackupDocument -> {
                    openBackupLauncher.launch(Unit)
                }
                is SecurityEffect.ShareExportedFile -> {
                    val shared = ShareFileHelper.shareFile(
                        context = context,
                        file = effect.file,
                        mimeType = effect.mimeType,
                        chooserTitle = resources.getString(R.string.security_share_chooser_title),
                        subject = effect.title,
                    )
                    if (!shared) {
                        snackbarHostState.showSnackbar(resources.getString(R.string.security_share_no_app))
                    }
                }
                SecurityEffect.RefreshWidgets -> {
                    WalletWidgetUpdater.refreshAll(context)
                }
                is SecurityEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(effect.message)
                }
            }
        }
    }

    LaunchedEffect(accountViewModel) {
        accountViewModel.messages.collect { message ->
            snackbarHostState.showSnackbar(message.resolve(resources))
        }
    }

    SecurityContent(
        uiState = uiState,
        accountUiState = accountUiState,
        accountViewModel = accountViewModel,
        openAccountPageRequest = openAccountPageRequest,
        onConsumeOpenAccountPage = onConsumeOpenAccountPage,
        biometricAvailability = biometricAvailability,
        onIntent = viewModel::onIntent,
        onOpenAuditJournal = onOpenAuditJournal,
        onPinWidgetClick = {
            if (!requestPinWalletWidget(context)) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.security_widget_pin_unsupported),
                    )
                }
            }
        },
        onQuickAddTestClick = { launchQuickAddDialog(context) },
        snackbarHostState = snackbarHostState,
        isAppLocked = isAppLocked,
        modifier = modifier,
    )

    if (!isAppLocked) {
        uiState.activePinDialog?.let { mode ->
            PinSetupSheet(
                mode = mode,
                externalError = uiState.pinDialogError,
                isProcessing = uiState.isProcessingPin,
                onDismiss = { viewModel.onIntent(SecurityIntent.DismissPinDialog) },
                onSubmitCreate = { newPin -> viewModel.onIntent(SecurityIntent.SubmitCreatePin(newPin)) },
                onSubmitChange = { oldPin, newPin ->
                    viewModel.onIntent(SecurityIntent.SubmitChangePin(oldPin, newPin))
                },
                onSubmitDisable = { currentPin ->
                    viewModel.onIntent(SecurityIntent.SubmitDisablePin(currentPin))
                },
            )
        }

        when (val backupDialog = uiState.activeBackupDialog) {
            BackupDialogState.CreatePassphrase -> {
                BackupCreateSheet(
                    isBusy = uiState.isBackupBusy,
                    externalError = uiState.backupDialogError,
                    onDismiss = { viewModel.onIntent(SecurityIntent.DismissBackupDialog) },
                    onSaveToDevice = { passphrase ->
                        viewModel.onIntent(SecurityIntent.RequestSaveBackup(passphrase))
                    },
                    onShareFile = { passphrase ->
                        viewModel.onIntent(SecurityIntent.RequestShareBackup(passphrase))
                    },
                )
            }
            is BackupDialogState.RestoreFlow -> {
                BackupRestoreSheet(
                    fileName = backupDialog.fileName,
                    preview = backupDialog.preview,
                    recurringRiskAcknowledged = backupDialog.recurringRiskAcknowledged,
                    previewMismatchDetected = backupDialog.previewMismatchDetected,
                    isBusy = uiState.isBackupBusy,
                    externalError = uiState.backupDialogError,
                    onDismiss = { viewModel.onIntent(SecurityIntent.DismissBackupDialog) },
                    onInspectWithPassphrase = { passphrase ->
                        viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase(passphrase))
                    },
                    onRecurringRiskAcknowledgedChange = { acknowledged ->
                        viewModel.onIntent(SecurityIntent.SetRestoreRiskAcknowledged(acknowledged))
                    },
                    onConfirmRestore = { viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup) },
                )
            }
            null -> Unit
        }
    }
}

@Composable
internal fun SecurityContent(
    uiState: SecurityUiState,
    biometricAvailability: BiometricAvailability,
    onIntent: (SecurityIntent) -> Unit,
    onOpenAuditJournal: () -> Unit,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    accountUiState: AccountSettingsUiState = AccountSettingsUiState(),
    accountViewModel: AccountSettingsViewModel? = null,
    openAccountPageRequest: Int = 0,
    onConsumeOpenAccountPage: () -> Unit = {},
    onPinWidgetClick: () -> Unit = {},
    onQuickAddTestClick: () -> Unit = {},
    isAppLocked: Boolean = false,
) {
    var page by rememberSaveable { mutableStateOf(WalletSettingsPage.OVERVIEW) }
    LaunchedEffect(openAccountPageRequest) {
        if (openAccountPageRequest > 0) {
            page = WalletSettingsPage.ACCOUNT
            onConsumeOpenAccountPage()
        }
    }
    val darkTheme = when (uiState.settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val onBack = { page = WalletSettingsPage.OVERVIEW }
    BackHandler(enabled = page != WalletSettingsPage.OVERVIEW && !isAppLocked, onBack = onBack)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            transitionSpec = {
                val direction = if (targetState == WalletSettingsPage.OVERVIEW) -1 else 1
                (slideInHorizontally(tween(280)) { direction * it / 5 } + fadeIn(tween(240)))
                    .togetherWith(slideOutHorizontally(tween(220)) { -direction * it / 8 } + fadeOut(tween(150)))
            },
            label = "walletSettingsPage",
        ) { currentPage ->
            Column {
                if (currentPage != WalletSettingsPage.OVERVIEW) {
                    WalletPageHeader(title = stringResource(currentPage.titleRes), onBack = onBack)
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = WalletSettingsPagePadding,
                    verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing),
                ) {
                    when (currentPage) {
                        WalletSettingsPage.OVERVIEW -> item {
                            WalletSettingsMenu(
                                darkTheme = darkTheme,
                                currency = uiState.settings.currency,
                                language = uiState.settings.language,
                                accountSession = accountUiState.session,
                                onToggleDarkTheme = { enabled ->
                                    onIntent(SecurityIntent.SelectTheme(if (enabled) ThemeMode.DARK else ThemeMode.LIGHT))
                                },
                                onSelectCurrency = { onIntent(SecurityIntent.SelectCurrency(it)) },
                                onOpenAuditJournal = onOpenAuditJournal,
                                onOpen = { page = it },
                            )
                        }
                        WalletSettingsPage.ACCOUNT -> item {
                            if (accountViewModel != null) {
                                AccountSettingsPage(
                                    uiState = accountUiState,
                                    viewModel = accountViewModel,
                                )
                            }
                        }
                        WalletSettingsPage.LANGUAGE -> item {
                            LanguageSettingsPage(
                                selectedLanguage = uiState.settings.language,
                                onSelectLanguage = { onIntent(SecurityIntent.SelectLanguage(it)) },
                            )
                        }
                        WalletSettingsPage.CATEGORY_COLORS -> item { CategoryColorsPage() }
                        WalletSettingsPage.LOCK -> item {
                            AppLockSettingsCard(
                                lockState = uiState.lockState,
                                biometricAvailability = biometricAvailability,
                                onIntent = onIntent,
                                cardContainer = { WalletSettingsCard(content = it) },
                                badgeIcon = { icon, container, content -> IconBadge(icon, container, content) },
                                selectablePill = { label, selected, onClick, itemMod ->
                                    SelectablePill(label = label, selected = selected, onClick = onClick, modifier = itemMod)
                                },
                            )
                        }
                        WalletSettingsPage.BACKUP -> item {
                            Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
                                BackupRestoreCard(
                                    transactionCount = uiState.totalTransactionCount,
                                    isBusy = uiState.isBackupBusy,
                                    recoveryPending = uiState.recoveryPending,
                                    onCreateBackupClick = { onIntent(SecurityIntent.OpenCreateBackupSheet) },
                                    onRestoreBackupClick = { onIntent(SecurityIntent.RequestOpenBackupPicker) },
                                )
                                if (uiState.recoveryPending) {
                                    WalletRecoveryNotice(
                                        isBusy = uiState.isBackupBusy,
                                        error = uiState.recoveryError,
                                        onRetry = { onIntent(SecurityIntent.RetryWalletRecovery) },
                                    )
                                }
                            }
                        }
                        WalletSettingsPage.WIDGET -> item {
                            HomeWidgetCard(
                                currency = uiState.settings.currency,
                                onPinWidgetClick = onPinWidgetClick,
                                onQuickAddTestClick = onQuickAddTestClick,
                            )
                        }
                        WalletSettingsPage.APPEARANCE -> {
                            item {
                                WalletFeatureHero(
                                    label = stringResource(R.string.security_appearance_hero_label),
                                    title = stringResource(R.string.security_appearance_hero_title),
                                    description = stringResource(R.string.security_appearance_hero_description),
                                ) { WalletHeroIcon(Icons.Filled.Palette) }
                            }
                            item {
                                AppearanceSettingsCard(
                                    settings = uiState.settings,
                                    onSelectTheme = { onIntent(SecurityIntent.SelectTheme(it)) },
                                    onToggleDynamicColor = { onIntent(SecurityIntent.ToggleDynamicColor(it)) },
                                )
                            }
                        }
                        WalletSettingsPage.EXPORT -> item {
                            ExportReportCard(uiState = uiState, onIntent = onIntent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceSettingsCard(
    settings: UserSettings,
    onSelectTheme: (ThemeMode) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = stringResource(R.string.security_appearance_section))
        WalletSettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeOptionChip(
                    label = stringResource(R.string.security_theme_system),
                    icon = Icons.Filled.PhoneAndroid,
                    mode = ThemeMode.SYSTEM,
                    selected = settings.themeMode == ThemeMode.SYSTEM,
                    onClick = { onSelectTheme(ThemeMode.SYSTEM) },
                    modifier = Modifier.weight(1f),
                )
                ThemeOptionChip(
                    label = stringResource(R.string.security_theme_light),
                    icon = Icons.Filled.LightMode,
                    mode = ThemeMode.LIGHT,
                    selected = settings.themeMode == ThemeMode.LIGHT,
                    onClick = { onSelectTheme(ThemeMode.LIGHT) },
                    modifier = Modifier.weight(1f),
                )
                ThemeOptionChip(
                    label = stringResource(R.string.security_theme_dark),
                    icon = Icons.Filled.DarkMode,
                    mode = ThemeMode.DARK,
                    selected = settings.themeMode == ThemeMode.DARK,
                    onClick = { onSelectTheme(ThemeMode.DARK) },
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IconBadge(
                        icon = Icons.Filled.Palette,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.security_dynamic_color_title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.security_dynamic_color_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                WalletSettingsSwitch(
                    checked = settings.dynamicColor,
                    onCheckedChange = onToggleDynamicColor,
                )
            }
        }
    }
}

@Composable
private fun ExportReportCard(
    uiState: SecurityUiState,
    onIntent: (SecurityIntent) -> Unit,
) {
    val currency = uiState.settings.currency
    val finance = MaterialTheme.financeColors

    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        WalletFeatureHero(
            label = stringResource(R.string.security_export_hero_label),
            title = stringResource(R.string.security_export_hero_title),
            description = stringResource(R.string.security_export_hero_description),
        ) {
            WalletHeroIcon(Icons.Outlined.Description)
        }
        WalletSettingsCard {
            Text(
                text = stringResource(R.string.security_export_source_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SelectablePill(
                    label = stringResource(R.string.security_export_source_personal),
                    selected = uiState.selectedExportSource is ExportSource.PersonalLedger,
                    onClick = { onIntent(SecurityIntent.SelectExportSource(ExportSource.PersonalLedger)) },
                    modifier = Modifier.weight(1f),
                )
                SelectablePill(
                    label = stringResource(R.string.security_export_source_budget),
                    selected = uiState.selectedExportSource is ExportSource.BudgetAndSavings,
                    onClick = { onIntent(SecurityIntent.SelectExportSource(ExportSource.BudgetAndSavings())) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (uiState.selectedExportSource is ExportSource.BudgetAndSavings) {
                if (uiState.budgetPlans.isEmpty()) {
                    Text(
                        text = stringResource(R.string.security_export_budget_no_plan),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        uiState.budgetPlans.forEach { plan ->
                            SelectablePill(
                                label = plan.key,
                                selected = uiState.selectedBudgetPeriodKey == plan.key,
                                onClick = { onIntent(SecurityIntent.SelectBudgetExportPeriod(plan.key)) },
                            )
                        }
                    }
                }
            }
        }
        if (uiState.selectedExportSource is ExportSource.PersonalLedger) WalletSettingsCard {
            Text(
                text = stringResource(R.string.security_export_period_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReportPeriod.entries.forEach { period ->
                    val periodLabel = when (period) {
                        ReportPeriod.THIS_MONTH -> stringResource(R.string.security_export_period_this_month)
                        ReportPeriod.LAST_MONTH -> stringResource(R.string.security_export_period_last_month)
                        ReportPeriod.ALL_TIME -> stringResource(R.string.security_export_period_all_time)
                    }
                    SelectablePill(
                        label = periodLabel,
                        selected = uiState.selectedPeriod == period,
                        onClick = { onIntent(SecurityIntent.SelectPeriod(period)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Surface(
                shape = WalletSettingsControlShape,
                color = MaterialTheme.colorScheme.surfaceVariant,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatMiniColumn(
                        label = stringResource(R.string.security_export_stat_transactions),
                        value = "${uiState.periodStats.transactionCount}",
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    StatMiniColumn(
                        label = stringResource(R.string.security_export_stat_income),
                        value = MoneyFormatter.format(uiState.periodStats.totalIncome, currency),
                        valueColor = finance.income,
                        modifier = Modifier.weight(1f),
                    )
                    StatMiniColumn(
                        label = stringResource(R.string.security_export_stat_expense),
                        value = MoneyFormatter.format(uiState.periodStats.totalExpense, currency),
                        valueColor = finance.expense,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        WalletSettingsCard {
            Text(
                text = stringResource(R.string.security_export_format_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExportFormat.entries.forEach { format ->
                    SelectablePill(
                        label = format.displayLabel,
                        selected = uiState.selectedFormat == format,
                        onClick = { onIntent(SecurityIntent.SelectFormat(format)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (uiState.periodStats.transactionCount == 0) {
                Text(
                    text = stringResource(R.string.security_export_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onIntent(SecurityIntent.RequestSaveExport) },
                    enabled = !uiState.isExporting,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.security_save_file))
                }

                Button(
                    onClick = { onIntent(SecurityIntent.RequestShareExport) },
                    enabled = !uiState.isExporting,
                    shape = WalletSettingsControlShape,
                    modifier = Modifier.weight(1f),
                ) {
                    if (uiState.isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.security_share_file))
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectableOptionSurface(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val shape = WalletSettingsControlShape
    val container by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        animationSpec = tween(220),
        label = "pillContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(220),
        label = "pillContent",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(220),
        label = "pillBorder",
    )

    Surface(
        shape = shape,
        color = container,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(shape)
            .pressScaleClickable(pressedScale = 0.94f, onClick = onClick),
    ) {
        content(contentColor)
    }
}

@Composable
private fun ThemeOptionChip(
    label: String,
    icon: ImageVector,
    mode: ThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iconScale by animateFloatAsState(
        targetValue = if (selected) 1.12f else 1f,
        animationSpec = WalletMotion.SnappySpring,
        label = "themeIconScale_${mode.name}",
    )

    SelectableOptionSurface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    ) { contentColor ->
        Column(
            modifier = Modifier.padding(vertical = 11.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .size(19.dp)
                        .graphicsLayer {
                            scaleX = iconScale
                            scaleY = iconScale
                        },
                )
                ThemePreviewSwatch(mode = mode)
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ThemePreviewSwatch(mode: ThemeMode) {
    Canvas(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape),
    ) {
        when (mode) {
            ThemeMode.LIGHT -> {
                drawCircle(color = Color(0xFFF4F9F6))
                drawArc(
                    color = Color(0xFF0A6847),
                    startAngle = -90f,
                    sweepAngle = 140f,
                    useCenter = true,
                )
            }
            ThemeMode.DARK -> {
                drawCircle(color = Color(0xFF09110E))
                drawArc(
                    color = Color(0xFF34D399),
                    startAngle = -90f,
                    sweepAngle = 140f,
                    useCenter = true,
                )
            }
            ThemeMode.SYSTEM -> {
                drawArc(
                    color = Color(0xFFF4F9F6),
                    startAngle = 90f,
                    sweepAngle = 180f,
                    useCenter = true,
                )
                drawArc(
                    color = Color(0xFF09110E),
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                )
            }
        }
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SelectableOptionSurface(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
    ) { contentColor ->
        Box(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private object CreateExportDocumentContract :
    ActivityResultContract<SecurityEffect.LaunchCreateDocument, Uri?>() {
    override fun createIntent(
        context: Context,
        input: SecurityEffect.LaunchCreateDocument,
    ): Intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
        addCategory(Intent.CATEGORY_OPENABLE)
        type = input.mimeType
        putExtra(Intent.EXTRA_TITLE, input.suggestedFileName)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

private object CreateBackupDocumentContract : ActivityResultContract<String, Uri?>() {
    override fun createIntent(context: Context, input: String): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/octet-stream"
            putExtra(Intent.EXTRA_TITLE, input)
        }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

private object OpenBackupDocumentContract : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        if (resultCode == Activity.RESULT_OK) intent?.data else null
}

private fun resolveUriDisplayName(context: Context, uri: Uri): String {
    val queried = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    }.getOrNull()
    if (!queried.isNullOrBlank()) return queried
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "backup.wallet"
}

@Composable
private fun StatMiniColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(2.dp))
        AnimatedMetricText(
            text = value,
            color = valueColor,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            maxLines = 2,
        )
    }
}

@Composable
private fun IconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .background(containerColor, WalletSettingsControlShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
    }
}

@Preview(showBackground = true)
@Composable
private fun SecurityScreenPreview() {
    Student_walletTheme {
        SecurityContent(
            uiState = SecurityUiState(
                periodStats = PeriodStats(
                    transactionCount = 12,
                    totalIncome = 5_000_000L,
                    totalExpense = 2_450_000L,
                    netBalance = 2_550_000L,
                ),
            ),
            biometricAvailability = BiometricAvailability.AVAILABLE,
            onIntent = {},
            onOpenAuditJournal = {},
            snackbarHostState = SnackbarHostState(),
        )
    }
}
