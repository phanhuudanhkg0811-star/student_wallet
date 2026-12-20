package com.example.student_wallet.feature.scanner.receipt

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.ui.locale.CategoryLocalizer
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftError
import com.example.student_wallet.feature.scanner.common.form.TransactionDrafts
import com.example.student_wallet.feature.scanner.common.form.TransactionFormFields
import com.example.student_wallet.feature.scanner.common.ui.DetailToggle
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName
import com.example.student_wallet.feature.scanner.common.ui.rememberDraftExit
import com.example.student_wallet.feature.scanner.common.ui.ScannerAction
import com.example.student_wallet.feature.scanner.common.ui.ScannerCard
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import com.example.student_wallet.feature.scanner.debt.RECOVERY_CATEGORY
import java.io.File
import java.time.format.DateTimeFormatter
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

/**
 * Checks the values read from a receipt before they become a transaction.
 *
 * @param imagePath temporary picture; it is deleted once saved or when the user leaves.
 */
@Composable
fun ReceiptReviewRoute(
    imagePath: String,
    onBack: () -> Unit,
    onSaved: (String, String) -> Unit,
) {
    // Keyed by picture so that a new capture never reuses the previous screen state.
    val viewModel: ReceiptReviewViewModel = koinViewModel(key = "receipt-review:$imagePath") {
        parametersOf(imagePath)
    }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val currentOnBack by rememberUpdatedState(onBack)
    val currentOnSaved by rememberUpdatedState(onSaved)
    val currentContext by rememberUpdatedState(LocalContext.current)

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReceiptReviewEffect.Saved -> {
                    val saved = viewModel.uiState.value
                    val draft = saved.draft
                    val amount = MoneyFormatter.format(draft.amountText.toLong())
                    val rawCategory = TransactionDrafts.selectedCategory(draft, saved.categories)?.name
                    val category = rawCategory?.let {
                        if (it == RECOVERY_CATEGORY) {
                            currentContext.getString(R.string.scanner_debt_recovery_category)
                        } else {
                            CategoryLocalizer.localize(currentContext, it)
                        }
                    }
                    currentOnSaved(effect.path, listOfNotNull(amount, category).joinToString(" · "))
                }
                ReceiptReviewEffect.Close -> currentOnBack()
            }
        }
    }

    ReceiptReviewContent(state = state, onIntent = viewModel::onIntent)
}

@Composable
private fun ReceiptReviewContent(
    state: ReceiptReviewUiState,
    onIntent: (ReceiptReviewIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPicture by rememberSaveable { mutableStateOf(false) }

    var inspectTotal by rememberSaveable { mutableStateOf(false) }
    val exit = rememberDraftExit(state.hasEdits, state.isSaving) { onIntent(ReceiptReviewIntent.Leave) }
    BackHandler(onBack = exit)
    var attempt by rememberSaveable { mutableIntStateOf(0) }
    val locale = LocalAppLocale.current
    val dateFormatter = remember(locale) { DateTimeFormatter.ofPattern("dd/MM/yyyy", locale) }
    ScannerScaffold(
        title = stringResource(R.string.scanner_receipt_review_title),
        onBack = exit,
        modifier = modifier,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ScannerCard {
                    Row(
                        Modifier.fillMaxWidth().clickable { inspectTotal = false; showPicture = true }.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = File(state.imagePath),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp, 60.dp).clip(MaterialTheme.shapes.small),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                state.detection.storeName ?: stringResource(R.string.scanner_library_receipt_photo),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                when (state.scanStatus) {
                                    ReceiptScanStatus.Scanning -> stringResource(R.string.scanner_receipt_status_scanning)
                                    is ReceiptScanStatus.Failed -> stringResource(R.string.scanner_receipt_status_failed)
                                    ReceiptScanStatus.Completed -> if (state.detection.isEmpty) {
                                        stringResource(R.string.scanner_receipt_status_empty)
                                    } else {
                                        stringResource(R.string.scanner_receipt_status_completed)
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(
                            stringResource(R.string.scanner_action_view_image),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                }
                val retry = { onIntent(ReceiptReviewIntent.RetryScan) }
                when (val status = state.scanStatus) {
                    ReceiptScanStatus.Scanning -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    is ReceiptScanStatus.Failed -> {
                        Text(localizedReceiptMessage(status.message), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = retry) { Text(stringResource(R.string.scanner_action_retry)) }
                    }
                    ReceiptScanStatus.Completed -> if (state.detection.isEmpty) {
                        Text(stringResource(R.string.scanner_receipt_empty_hint))
                        OutlinedButton(onClick = retry) { Text(stringResource(R.string.scanner_action_retry)) }
                    }
                }
                if (state.scanStatus == ReceiptScanStatus.Completed && !state.detection.isEmpty) {
                    val missing = mutableListOf<String>()
                    if (state.detection.totalAmount == null && state.draft.amountText.isEmpty()) {
                        missing += stringResource(R.string.scanner_receipt_missing_amount)
                    }
                    if (state.detection.storeName == null && state.draft.note.isBlank()) {
                        missing += stringResource(R.string.scanner_receipt_missing_store)
                    }
                    if (state.detection.date == null) {
                        missing += stringResource(R.string.scanner_receipt_missing_date)
                    }
                    if (state.draft.categoryId == null) {
                        missing += stringResource(R.string.scanner_receipt_missing_category)
                    }
                    if (missing.isNotEmpty()) {
                        Text(
                            stringResource(R.string.scanner_receipt_check_more, missing.joinToString()),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Text(stringResource(R.string.scanner_receipt_check_before_save), style = MaterialTheme.typography.titleMedium)
                if (state.detection.estimated) {
                    Text(
                        stringResource(R.string.scanner_receipt_estimated_warning),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                TransactionFormFields(
                    inspectLabel = stringResource(
                        when {
                            state.detection.totalRegion == null -> R.string.scanner_action_view_original_image
                            state.detection.estimated -> R.string.scanner_receipt_inspect_suggested
                            else -> R.string.scanner_receipt_inspect_total
                        },
                    ),
                    draft = state.draft,
                    categories = state.categories,
                    onDraftChange = { onIntent(ReceiptReviewIntent.ChangeDraft(it)) },
                    validationAttempt = attempt,
                    noteLabel = stringResource(R.string.scanner_receipt_note_label),
                    readingAmount = state.scanStatus == ReceiptScanStatus.Scanning,
                    detectedTotal = state.detection.totalAmount,
                    onInspectTotal = {
                        inspectTotal = true
                        showPicture = true
                    },
                )
                if (!state.detection.isEmpty) {
                    DetailToggle(stringResource(R.string.scanner_receipt_detection_title)) {
                        val detection = state.detection
                        DetectionLine(
                            stringResource(
                                if (detection.estimated) {
                                    R.string.scanner_receipt_suggested_amount
                                } else {
                                    R.string.scanner_receipt_total_amount
                                },
                            ),
                            detection.totalAmount?.let { MoneyFormatter.format(it) },
                        )
                        DetectionLine(stringResource(R.string.scanner_receipt_store), detection.storeName)
                        DetectionLine(stringResource(R.string.scanner_form_date), detection.date?.format(dateFormatter))
                        DetectionLine(
                            stringResource(R.string.scanner_receipt_suggested_category),
                            detection.categoryName?.let { localizedScannerCategoryName(it) },
                        )
                    }
                }
            }
            state.errorMessage?.takeUnless { message -> DraftError.entries.any { it.message == message } }
                ?.let { Text(localizedReceiptMessage(it), color = MaterialTheme.colorScheme.error) }
            Column(Modifier.padding(vertical = 12.dp)) {
                val waitingForAmount = state.scanStatus == ReceiptScanStatus.Scanning &&
                    TransactionDrafts.parseAmount(state.draft.amountText) == null
                ScannerAction(
                    stringResource(
                        if (state.isSaving) R.string.scanner_action_saving else R.string.scanner_action_save_transaction,
                    ),
                    !state.isSaving && !waitingForAmount,
                ) {
                    attempt++
                    onIntent(ReceiptReviewIntent.Save)
                }
            }
        }
    }

    if (showPicture) {
        ReceiptImageViewer(
            imagePath = state.imagePath,
            region = state.detection.totalRegion.takeIf { inspectTotal },
            onDismiss = { showPicture = false },
        )
    }
}

@Composable
private fun DetectionLine(label: String, value: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = if (value != null) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = if (value != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline
            },
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(
                R.string.scanner_label_value,
                label,
                value ?: stringResource(R.string.scanner_receipt_not_detected),
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun localizedReceiptMessage(message: String): String = when (message) {
    ReceiptReviewViewModel.MODEL_UNAVAILABLE_MESSAGE ->
        stringResource(R.string.scanner_receipt_error_model_unavailable)
    ReceiptReviewViewModel.SCAN_FAILED_MESSAGE ->
        stringResource(R.string.scanner_receipt_error_scan_failed)
    ReceiptReviewViewModel.IMAGE_SAVE_FAILED_MESSAGE ->
        stringResource(R.string.scanner_receipt_error_image_save)
    ReceiptReviewViewModel.SAVE_FAILED_MESSAGE ->
        stringResource(R.string.scanner_receipt_error_save_failed)
    else -> message
}
