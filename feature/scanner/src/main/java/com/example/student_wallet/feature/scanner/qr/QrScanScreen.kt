package com.example.student_wallet.feature.scanner.qr

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.example.student_wallet.feature.scanner.common.ui.PrivateAccount
import com.example.student_wallet.feature.scanner.common.ui.maskedAccount
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQr
import com.example.student_wallet.core.domain.payment.PaymentQrSource
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.camera.CameraPermissionGate
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import com.example.student_wallet.feature.scanner.common.ui.SuccessIcon
import com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit
import com.example.student_wallet.feature.scanner.qr.pay.TransferBlock
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun QrScanRoute(
    onBack: () -> Unit,
    onOpenPayment: (String) -> Unit = {},
    onOpenPayments: () -> Unit = {},
) {
    val viewModel = koinViewModel<QrScanViewModel>()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val currentContext by rememberUpdatedState(LocalContext.current)
    val currentLocale by rememberUpdatedState(LocalAppLocale.current)
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) viewModel.onIntent(QrScanIntent.ImagePicked(uri.toString()))
    }

    val currentOpenPayment by rememberUpdatedState(onOpenPayment)
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is QrScanEffect.OpenPayment -> currentOpenPayment(effect.id)
                is QrScanEffect.CopyToClipboard -> {
                    val localizedLabel = when (effect.label) {
                        PaymentQrDraftMapper.accountLabel(PaymentQr(PaymentQrSource.MOMO)) ->
                            currentContext.getString(R.string.scanner_qr_momo_phone)
                        PaymentQrDraftMapper.accountLabel(PaymentQr(PaymentQrSource.VIETQR)) ->
                            currentContext.getString(R.string.scanner_field_account_number)
                        else -> effect.label
                    }
                    currentContext.getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText(localizedLabel, effect.text))
                    // Android 13 and later show a clipboard confirmation automatically.
                    if (android.os.Build.VERSION.SDK_INT < 33) {
                        snackbarHostState.showSnackbar(
                            currentContext.getString(
                                R.string.scanner_qr_copied,
                                localizedLabel.replaceFirstChar { it.lowercase(currentLocale) },
                            ),
                        )
                    }
                }
            }
        }
    }

    val exit = rememberDraftExit(state.hasEdits && !state.isSaved, state.isSaving) {
        when {
            state.imageUri != null -> viewModel.onIntent(QrScanIntent.ScanAnother)
            state.isSaved || (state.payment == null && state.choices.isEmpty()) -> onBack()
            state.payment != null && state.choices.isNotEmpty() -> viewModel.onIntent(QrScanIntent.ReturnToChoices)
            else -> viewModel.onIntent(QrScanIntent.ScanAnother)
        }
    }
    val scanAgain = rememberDraftExit(state.hasEdits && !state.isSaved, state.isSaving) {
        viewModel.onIntent(QrScanIntent.ScanAnother)
    }
    BackHandler(enabled = state.payment != null || state.choices.isNotEmpty() || state.imageUri != null, onBack = exit)
    val haptic = LocalHapticFeedback.current
    var acknowledged by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.payment) {
        if (state.payment != null && !acknowledged) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        acknowledged = state.payment != null
    }

    QrScanContent(
        state = state,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        onPickImage = {
            imagePicker.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        },
        onBack = exit,
        onScanAgain = scanAgain,
        onOpenPayments = onOpenPayments,
    )
}

@Composable
private fun QrScanContent(
    state: QrScanUiState,
    snackbarHostState: SnackbarHostState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    onBack: () -> Unit,
    onScanAgain: () -> Unit,
    onOpenPayments: () -> Unit,
) {
    ScannerScaffold(
        title = stringResource(
            if (state.payment == null) R.string.scanner_qr_title else R.string.scanner_qr_record_title,
        ),
        onBack = onBack,
        snackbarHostState = snackbarHostState,
    ) { padding ->
        val modifier = Modifier
            .fillMaxSize()
            .padding(padding)
        val payment = state.payment
        if (payment == null && state.choices.isNotEmpty()) {
            Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.scanner_qr_choose_recipient_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.scanner_qr_multiple_codes_desc, state.choices.size))
                for (choice in state.choices) {
                    ScannerCard {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Text(
                                choice.amount?.let { MoneyFormatter.format(it) }
                                    ?: stringResource(R.string.scanner_qr_enter_amount_later),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            choice.recipientName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                            Text(
                                listOfNotNull(
                                    choice.source.localizedLabel(),
                                    choice.localizedBankLabel(),
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            choice.accountNumber?.let { PrivateAccount(it) }
                            choice.content?.let { Text(it, maxLines = 2) }
                            OutlinedButton(
                                onClick = { onIntent(QrScanIntent.Choose(choice)) },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.scanner_qr_select_code)) }
                        }
                    }
                }
                TextButton(onClick = onBack) { Text(stringResource(R.string.scanner_qr_rescan)) }
            }
        } else if (payment == null) {
            Column(modifier) {
                if (state.waitingPayments > 0) {
                    TextButton(onClick = onOpenPayments, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.scanner_pay_list_banner, state.waitingPayments))
                    }
                }
                ScanPane(state, onIntent, onPickImage, Modifier.weight(1f).fillMaxWidth())
            }
        } else {
            ResultPane(payment, state, onIntent, onBack, onScanAgain, modifier)
        }
    }
}

@Composable
private fun ScanPane(
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val imageUri = state.imageUri
    if (imageUri != null) {
        Column(modifier) {
            Box(
                Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                AsyncImage(
                    model = remember(imageUri) { Uri.parse(imageUri) },
                    contentDescription = stringResource(R.string.scanner_qr_cd_picked_image),
                    modifier = Modifier.matchParentSize().padding(12.dp),
                    contentScale = ContentScale.Fit,
                )
                val message = if (state.isDecodingImage) {
                    stringResource(R.string.scanner_qr_decoding_image)
                } else {
                    state.scanMessage?.let { localizedQrMessage(it) }
                }
                if (message != null) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp).fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = if (state.isDecodingImage) MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.errorContainer,
                    ) {
                        Text(message, Modifier.padding(12.dp), textAlign = TextAlign.Center)
                    }
                }
            }
            ScanActions(
                state, onIntent, onPickImage, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                showGuide = false,
            )
            TextButton(
                onClick = { onIntent(QrScanIntent.ScanAnother) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.scanner_qr_scan_with_camera)) }
        }
        return
    }
    Box(modifier = modifier) {
        CameraPermissionGate(
            rationale = stringResource(R.string.scanner_qr_camera_rationale),
            fallback = {
                ScanActions(state, onIntent, onPickImage, showGuide = false)
            },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                QrCameraScanner(
                    onFrameScanned = { onIntent(QrScanIntent.FrameScanned(it)) },
                    onFrameFailed = { onIntent(QrScanIntent.FrameFailed(it)) },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                ScanActions(
                    state = state,
                    onIntent = onIntent,
                    onPickImage = onPickImage,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }
}

/** Scan feedback and the gallery button; usable with or without the camera. */
@Composable
private fun ScanActions(
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onPickImage: () -> Unit,
    modifier: Modifier = Modifier,
    showGuide: Boolean = true,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (showGuide && state.scannerError == null && !state.isDecodingImage) {
            Text(stringResource(R.string.scanner_qr_guide_frame), style = MaterialTheme.typography.titleSmall)
        }
        state.scannerError?.let { ErrorText(localizedQrMessage(it)) }
        state.scanMessage?.takeIf { state.imageUri == null }?.let { message ->
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp)) {
                    Text(localizedQrMessage(message))
                    TextButton(
                        onClick = { onIntent(QrScanIntent.DismissScanMessage) },
                        modifier = Modifier.align(Alignment.End),
                    ) { Text(stringResource(R.string.scanner_action_close)) }
                }
            }
        }
        OutlinedButton(
            onClick = onPickImage,
            enabled = !state.isDecodingImage,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(imageVector = Icons.Filled.PhotoLibrary, contentDescription = null)
            Text(
                stringResource(
                    if (showGuide || state.imageUri != null) {
                        R.string.scanner_qr_pick_from_gallery
                    } else {
                        R.string.scanner_action_pick_existing_image
                    },
                ),
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            text = stringResource(R.string.scanner_qr_no_transfer_notice),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultPane(
    payment: PaymentQr,
    state: QrScanUiState,
    onIntent: (QrScanIntent) -> Unit,
    onExit: () -> Unit,
    onScanAgain: () -> Unit,
    modifier: Modifier,
) {
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val scroll = rememberScrollState()
    if (state.isSaved) {
        Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            state.savedTransaction?.let { saved ->
                SavedConfirmation(localizedQrSaveConfirmation(payment, saved))
            }
            Text(stringResource(R.string.scanner_qr_no_transfer_notice), style = MaterialTheme.typography.bodyMedium)
            ScannerAction(stringResource(R.string.scanner_action_done), onClick = onExit)
            OutlinedButton(onClick = { onIntent(QrScanIntent.ScanAnother) },
                modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.scanner_qr_scan_more)) }
        }
        return
    }
    val progress = remember(payment) { Animatable(0f) }
    LaunchedEffect(payment) { progress.animateTo(1f, tween(380)) }
    val accent = MaterialTheme.colorScheme.primary
    val locale = LocalAppLocale.current
    val accountLabel = payment.localizedAccountLabel()
    val amountNotice = state.amountNotice?.let { localizedAmountNotice(payment) ?: it }
    Column(modifier.padding(horizontal = 16.dp)) {
        Column(
            Modifier.weight(1f).padding(bottom = 10.dp).verticalScroll(scroll).padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScannerCard(Modifier.drawWithContent {
                val p = progress.value
                if (p < 1f) {
                    val side = size.width * .78f
                    val w = side + (size.width - side) * p
                    val h = side + (size.height - side) * p
                    drawRoundRect(accent.copy(alpha = 1f - p),
                        topLeft = Offset((size.width - w) / 2, side * .55f * (1f - p)),
                        size = Size(w, h), cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(3.dp.toPx()))
                }
                drawContent()
            }.graphicsLayer {
                alpha = progress.value
                translationY = (1f - progress.value) * 32.dp.toPx()
            }) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                        Icon(Icons.Filled.AccountBalance, null, Modifier.padding(10.dp).size(24.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            listOfNotNull(
                                payment.source.localizedLabel(),
                                payment.localizedBankLabel(),
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        payment.recipientName?.let { Text(it, style = MaterialTheme.typography.titleMedium) }
                        payment.accountNumber?.let { PrivateAccount(it) }
                    }
                    if (payment.accountNumber != null) {
                        IconButton(onClick = { onIntent(QrScanIntent.CopyAccountNumber) }) {
                            Icon(
                                Icons.Filled.ContentCopy,
                                stringResource(
                                    R.string.scanner_cd_copy_field,
                                    accountLabel.replaceFirstChar { it.lowercase(locale) },
                                ),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.primaryContainer) {
                Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Info, null, Modifier.size(20.dp))
                    Text(stringResource(state.transferNotice()), style = MaterialTheme.typography.bodyMedium)
                }
            }
            amountNotice?.let { ErrorText(it) }
            TransactionFormFields(
                draft = state.draft,
                categories = state.categories,
                onDraftChange = { onIntent(QrScanIntent.ChangeDraft(it)) },
                validationAttempt = attempt,
                noteLabel = stringResource(R.string.scanner_form_note),
                categoryRequired = payment.amount == null,
            )
            DetailToggle(stringResource(R.string.scanner_qr_raw_details)) {
                payment.accountNumber?.let {
                    Text(stringResource(R.string.scanner_label_value, accountLabel, maskedAccount(it)))
                }
                Text(
                    payment.amount?.let { stringResource(R.string.scanner_qr_raw_amount, MoneyFormatter.format(it)) }
                        ?: amountNotice
                        ?: stringResource(R.string.scanner_qr_raw_no_amount),
                )
                payment.content?.let { Text(stringResource(R.string.scanner_qr_raw_content, it)) }
            }
        }
        state.formError?.takeUnless { message -> DraftError.entries.any { it.message == message } }
            ?.let { ErrorText(localizedQrMessage(it)) }
        val save = {
            attempt++
            onIntent(QrScanIntent.Save)
        }
        if (state.canPay) {
            ScannerAction(stringResource(R.string.scanner_pay_with_bank), !state.isSaving) {
                attempt++
                onIntent(QrScanIntent.PayWithBank)
            }
            OutlinedButton(
                onClick = save,
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.scanner_pay_only_record)) }
        } else {
            ScannerAction(
                stringResource(if (state.isSaving) R.string.scanner_action_saving else R.string.scanner_action_save_transaction),
                !state.isSaving,
                save,
            )
        }
        if (!WindowInsets.isImeVisible) {
            if (state.choices.isNotEmpty()) {
                TextButton(onClick = onExit, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.scanner_qr_change_recipient))
                }
            }
            TextButton(onClick = onScanAgain, enabled = !state.isSaving, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.scanner_qr_scan_another))
            }
        }
    }
}

private val QrScanUiState.canPay: Boolean
    get() = transferBlock == null && draft.type == TransactionType.EXPENSE

/** Explains the choice, or why this code can only be recorded. */
private fun QrScanUiState.transferNotice(): Int = when (transferBlock) {
    null -> if (canPay) R.string.scanner_pay_choice_notice else R.string.scanner_qr_no_transfer_notice
    TransferBlock.CARD -> R.string.scanner_pay_block_card
    TransferBlock.BANK -> R.string.scanner_pay_block_bank
    TransferBlock.NOT_AN_ACCOUNT, TransferBlock.CURRENCY, TransferBlock.AMOUNT -> R.string.scanner_qr_no_transfer_notice
}

@Composable
private fun PaymentQrSource.localizedLabel(): String = when (this) {
    PaymentQrSource.VIETQR -> stringResource(R.string.scanner_qr_source_vietqr)
    PaymentQrSource.MOMO -> stringResource(R.string.scanner_qr_source_momo)
    PaymentQrSource.EMVCO -> stringResource(R.string.scanner_qr_source_emvco)
}

@Composable
private fun PaymentQr.localizedBankLabel(): String? {
    val bin = bankBin ?: return null
    return VietnamBanks.findByBin(bin)?.shortName ?: stringResource(R.string.scanner_qr_other_bank, bin)
}

@Composable
private fun localizedAmountNotice(payment: PaymentQr): String? {
    if (payment.currency == null) return stringResource(R.string.scanner_qr_notice_no_currency)
    if (payment.currency != "704") return stringResource(R.string.scanner_qr_notice_foreign_currency)
    if (payment.invalidAmount) return stringResource(R.string.scanner_qr_notice_invalid_amount)
    val amount = payment.amount ?: return stringResource(R.string.scanner_qr_notice_no_amount)
    if (amount <= TransactionDrafts.MAX_AMOUNT) return null
    return stringResource(
        R.string.scanner_qr_notice_over_limit,
        MoneyFormatter.format(amount),
        MoneyFormatter.format(TransactionDrafts.MAX_AMOUNT),
    )
}

@Composable
private fun localizedQrMessage(message: String): String = when (message) {
    QrScanViewModel.CHECKSUM_MESSAGE -> stringResource(R.string.scanner_qr_error_checksum)
    QrScanViewModel.UNSUPPORTED_MESSAGE -> stringResource(R.string.scanner_qr_error_unsupported)
    QrScanViewModel.NO_CODE_IN_IMAGE_MESSAGE -> stringResource(R.string.scanner_qr_error_no_code_in_image)
    QrScanViewModel.AMOUNT_CHANGED_MESSAGE -> stringResource(R.string.scanner_pay_amount_changed)
    QrScanViewModel.SAVE_FAILED_MESSAGE -> stringResource(R.string.scanner_qr_error_save_failed)
    QrDecodeFailure.MODEL_NOT_READY.message -> stringResource(R.string.scanner_qr_error_model_not_ready)
    QrDecodeFailure.UNREADABLE_IMAGE.message -> stringResource(R.string.scanner_qr_error_unreadable_image)
    QrDecodeFailure.SCANNER_ERROR.message -> stringResource(R.string.scanner_qr_error_scanner)
    else -> message
}

@Composable
private fun SavedConfirmation(message: String) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SuccessIcon()
            Text(message, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ErrorText(message: String) {
    Text(
        text = message,
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
