package com.example.student_wallet.feature.security

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.ThemeMode
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.SectionHeader
import com.example.student_wallet.core.ui.motion.AnimatedCircularScoreRing
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.AnimatedMetricText
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.security.audit.AuditGrade
import com.example.student_wallet.feature.security.biometric.BiometricAvailability
import com.example.student_wallet.feature.security.biometric.BiometricPromptHelper
import com.example.student_wallet.feature.security.ui.AppLockSettingsCard
import com.example.student_wallet.feature.security.ui.BackupCreateSheet
import com.example.student_wallet.feature.security.ui.BackupRestoreCard
import com.example.student_wallet.feature.security.ui.BackupRestoreSheet
import com.example.student_wallet.feature.security.ui.HomeWidgetCard
import com.example.student_wallet.feature.security.ui.PinSetupSheet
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
    viewModel: SecurityViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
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
                    shareExportFile(context, effect.file, effect.mimeType, effect.title)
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

    SecurityContent(
        uiState = uiState,
        biometricAvailability = biometricAvailability,
        onIntent = viewModel::onIntent,
        onOpenAuditJournal = onOpenAuditJournal,
        onPinWidgetClick = {
            if (!requestPinWalletWidget(context)) {
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(
                        "Trình khởi chạy không hỗ trợ ghim tự động. Giữ màn hình chính → Widget → StudentWallet.",
                    )
                }
            }
        },
        onQuickAddTestClick = { launchQuickAddDialog(context) },
        snackbarHostState = snackbarHostState,
        modifier = modifier,
    )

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
                isBusy = uiState.isBackupBusy,
                externalError = uiState.backupDialogError,
                onDismiss = { viewModel.onIntent(SecurityIntent.DismissBackupDialog) },
                onInspectWithPassphrase = { passphrase ->
                    viewModel.onIntent(SecurityIntent.InspectRestoreWithPassphrase(passphrase))
                },
                onConfirmRestore = { viewModel.onIntent(SecurityIntent.ConfirmRestoreBackup) },
            )
        }
        null -> Unit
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
    onPinWidgetClick: () -> Unit = {},
    onQuickAddTestClick: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                AnimatedEntrance(index = 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.security_title),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = stringResource(R.string.security_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        SecurityStatusChip(isPinEnabled = uiState.lockState.isPinEnabled)
                    }
                }
            }

            item {
                AnimatedEntrance(index = 1) {
                    FinancialHealthHeroBanner(
                        score = uiState.currentAuditScore,
                        grade = uiState.currentAuditGrade,
                        onClick = onOpenAuditJournal,
                    )
                }
            }

            item {
                AnimatedEntrance(index = 2) {
                    AppearanceSettingsCard(
                        settings = uiState.settings,
                        onSelectTheme = { onIntent(SecurityIntent.SelectTheme(it)) },
                        onToggleDynamicColor = { onIntent(SecurityIntent.ToggleDynamicColor(it)) },
                    )
                }
            }

            item {
                AnimatedEntrance(index = 3) {
                    CurrencySettingsCard(
                        selectedCurrency = uiState.settings.currency,
                        onSelectCurrency = { onIntent(SecurityIntent.SelectCurrency(it)) },
                    )
                }
            }

            item {
                AnimatedEntrance(index = 4) {
                    AppLockSettingsCard(
                        lockState = uiState.lockState,
                        biometricAvailability = biometricAvailability,
                        onIntent = onIntent,
                        cardContainer = { SettingsCard(content = it) },
                        badgeIcon = { icon, container, content -> IconBadge(icon, container, content) },
                        selectablePill = { label, selected, onClick, itemMod ->
                            SelectablePill(label = label, selected = selected, onClick = onClick, modifier = itemMod)
                        },
                    )
                }
            }

            item {
                AnimatedEntrance(index = 5) {
                    ExportReportCard(
                        uiState = uiState,
                        onIntent = onIntent,
                    )
                }
            }

            item {
                AnimatedEntrance(index = 6) {
                    BackupRestoreCard(
                        transactionCount = uiState.totalTransactionCount,
                        isBusy = uiState.isBackupBusy,
                        onCreateBackupClick = { onIntent(SecurityIntent.OpenCreateBackupSheet) },
                        onRestoreBackupClick = { onIntent(SecurityIntent.RequestOpenBackupPicker) },
                        cardContainer = { SettingsCard(content = it) },
                        badgeIcon = { icon, container, content -> IconBadge(icon, container, content) },
                    )
                }
            }

            item {
                AnimatedEntrance(index = 7) {
                    HomeWidgetCard(
                        onPinWidgetClick = onPinWidgetClick,
                        onQuickAddTestClick = onQuickAddTestClick,
                        cardContainer = { SettingsCard(content = it) },
                        badgeIcon = { icon, container, content -> IconBadge(icon, container, content) },
                    )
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
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemeOptionChip(
                    label = "Theo máy",
                    icon = Icons.Filled.PhoneAndroid,
                    mode = ThemeMode.SYSTEM,
                    selected = settings.themeMode == ThemeMode.SYSTEM,
                    onClick = { onSelectTheme(ThemeMode.SYSTEM) },
                    modifier = Modifier.weight(1f),
                )
                ThemeOptionChip(
                    label = "Sáng",
                    icon = Icons.Filled.LightMode,
                    mode = ThemeMode.LIGHT,
                    selected = settings.themeMode == ThemeMode.LIGHT,
                    onClick = { onSelectTheme(ThemeMode.LIGHT) },
                    modifier = Modifier.weight(1f),
                )
                ThemeOptionChip(
                    label = "Tối",
                    icon = Icons.Filled.DarkMode,
                    mode = ThemeMode.DARK,
                    selected = settings.themeMode == ThemeMode.DARK,
                    onClick = { onSelectTheme(ThemeMode.DARK) },
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))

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
                            text = "Material You (Dynamic Color)",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "Dùng bảng màu theo hình nền Android 12+",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = settings.dynamicColor,
                    onCheckedChange = onToggleDynamicColor,
                )
            }
        }
    }
}

@Composable
private fun CurrencySettingsCard(
    selectedCurrency: CurrencyOption,
    onSelectCurrency: (CurrencyOption) -> Unit,
) {
    val options = listOf(
        Triple(CurrencyOption.VND, "VND (đ)", "Ví dụ: ${MoneyFormatter.format(45_000L, CurrencyOption.VND)}"),
        Triple(CurrencyOption.USD, "USD ($)", "Ví dụ: ${MoneyFormatter.format(45_000L, CurrencyOption.USD)}"),
        Triple(CurrencyOption.EUR, "EUR (€)", "Ví dụ: ${MoneyFormatter.format(45_000L, CurrencyOption.EUR)}"),
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = stringResource(R.string.security_currency_section))
        SettingsCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(
                    icon = Icons.Filled.Payments,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Column {
                    Text(
                        text = "Đơn vị hiển thị mặc định",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = "Đổi ký hiệu & định dạng số trên toàn ứng dụng",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (option, label, _) ->
                    SelectablePill(
                        label = label,
                        selected = selectedCurrency == option,
                        onClick = { onSelectCurrency(option) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val sample = options.first { it.first == selectedCurrency }.third
            Text(
                text = sample,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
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

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(title = stringResource(R.string.security_export_section))
        SettingsCard {
            Text(
                text = "Khoảng thời gian",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReportPeriod.entries.forEach { period ->
                    SelectablePill(
                        label = period.label,
                        selected = uiState.selectedPeriod == period,
                        onClick = { onIntent(SecurityIntent.SelectPeriod(period)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.background,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StatMiniColumn(
                        label = "Giao dịch",
                        value = "${uiState.periodStats.transactionCount}",
                        valueColor = MaterialTheme.colorScheme.onSurface,
                    )
                    StatMiniColumn(
                        label = "Tổng thu",
                        value = MoneyFormatter.format(uiState.periodStats.totalIncome, currency),
                        valueColor = finance.income,
                    )
                    StatMiniColumn(
                        label = "Tổng chi",
                        value = MoneyFormatter.format(uiState.periodStats.totalExpense, currency),
                        valueColor = finance.expense,
                    )
                }
            }

            Text(
                text = "Định dạng tệp",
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
                    text = "Kỳ này chưa có giao dịch trong cơ sở dữ liệu — vẫn có thể xuất tệp báo cáo trống để xem mẫu.",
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
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.security_save_file), maxLines = 1)
                }

                Button(
                    onClick = { onIntent(SecurityIntent.RequestShareExport) },
                    enabled = !uiState.isExporting,
                    shape = RoundedCornerShape(14.dp),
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
                        Text(text = stringResource(R.string.security_share_file), maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
private fun SecurityStatusChip(isPinEnabled: Boolean) {
    val finance = MaterialTheme.financeColors
    val bgColor by animateColorAsState(
        targetValue = if (isPinEnabled) finance.income.copy(alpha = 0.14f) else finance.surfaceSubtle,
        animationSpec = tween(260),
        label = "secStatusBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isPinEnabled) finance.income else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(260),
        label = "secStatusFg",
    )

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(99.dp))
            .background(bgColor)
            .border(1.dp, contentColor.copy(alpha = 0.25f), RoundedCornerShape(99.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            imageVector = if (isPinEnabled) Icons.Filled.Lock else Icons.Filled.LockOpen,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = if (isPinEnabled) "PIN đã bật" else "Chưa khóa",
            style = MaterialTheme.typography.labelMedium,
            color = contentColor,
        )
    }
}

@Composable
private fun FinancialHealthHeroBanner(
    score: Int,
    grade: AuditGrade,
    onClick: () -> Unit,
) {
    val finance = MaterialTheme.financeColors
    val shape = RoundedCornerShape(24.dp)
    val hasData = grade != AuditGrade.NO_DATA

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(finance.heroBannerStart, finance.heroBannerEnd),
                ),
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.06f)),
                ),
                shape = shape,
            )
            .pressScaleClickable(pressedScale = 0.975f, onClick = onClick),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(finance.heroGlow.copy(alpha = 0.24f), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.25f),
                    radius = size.width * 0.42f,
                ),
                radius = size.width * 0.42f,
                center = Offset(size.width * 0.85f, size.height * 0.25f),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    text = "Sức khỏe tài chính tháng này",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = Color.White.copy(alpha = 0.84f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (hasData) grade.label else "Nhật ký kỷ luật",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color.White,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CallMade,
                        contentDescription = "Mở Nhật ký kỷ luật",
                        tint = Color(0xFF86EFAC),
                        modifier = Modifier.size(18.dp),
                    )
                }
                Text(
                    text = if (hasData) {
                        "Chạm để xem phân tích 4 trụ cột & Heatmap 12 tuần"
                    } else {
                        "Mở Audit Journal xem điểm kỷ luật 0–100 & chế độ mẫu"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.78f),
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            AnimatedCircularScoreRing(
                progress = if (hasData) score / 100f else 0.25f,
                displayValue = if (hasData) score else 0,
                size = 66.dp,
                strokeWidth = 6.5.dp,
                activeColor = Color(0xFF86EFAC),
                activeAccentColor = Color.White,
                trackColor = Color.White.copy(alpha = 0.18f),
                textColor = Color.White,
                suffix = if (hasData) "%" else "",
                valueTextStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
            )
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    FinoraCard(content = content)
}

@Composable
private fun SelectableOptionSurface(
    selected: Boolean,
    onClick: () -> Unit,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
    content: @Composable (contentColor: Color) -> Unit,
) {
    val shape = RoundedCornerShape(cornerRadius)
    val container by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.financeColors.surfaceSubtle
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
            MaterialTheme.financeColors.cardBorder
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
        cornerRadius = 16.dp,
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
        cornerRadius = 12.dp,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
) {
    Column(horizontalAlignment = Alignment.Start) {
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
            .clip(RoundedCornerShape(12.dp))
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
    }
}

private fun shareExportFile(
    context: Context,
    file: File,
    mimeType: String,
    title: String,
) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(shareIntent, "Chia sẻ tệp"))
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
                currentAuditScore = 92,
                currentAuditGrade = AuditGrade.EXCELLENT,
            ),
            biometricAvailability = BiometricAvailability.AVAILABLE,
            onIntent = {},
            onOpenAuditJournal = {},
            snackbarHostState = SnackbarHostState(),
        )
    }
}
