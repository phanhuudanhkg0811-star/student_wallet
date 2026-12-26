package com.example.student_wallet.feature.scanner.library

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.scanner.R
import com.example.student_wallet.feature.scanner.common.form.DraftDates
import com.example.student_wallet.feature.scanner.common.ui.ScannerScaffold
import com.example.student_wallet.feature.scanner.common.ui.localizedScannerCategoryName
import java.io.File
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun ReceiptLibraryRoute(
    onBack: () -> Unit,
    onCapture: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    val viewModel: ReceiptLibraryViewModel = koinViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LifecycleResumeEffect(viewModel) {
        viewModel.onIntent(ReceiptLibraryIntent.Refresh)
        onPauseOrDispose { }
    }
    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is ReceiptLibraryEffect.ShowMessage ->
                    snackbarHostState.showSnackbar(effect.message)
            }
        }
    }

    val selecting = uiState.isSelecting
    val gridState = rememberLazyGridState()
    var searching by rememberSaveable { mutableStateOf(false) }
    val closeSearch = {
        searching = false
        viewModel.onIntent(ReceiptLibraryIntent.Search(""))
    }
    val leave = {
        when {
            uiState.viewerItem != null -> viewModel.onIntent(ReceiptLibraryIntent.CloseViewer)
            selecting -> viewModel.onIntent(ReceiptLibraryIntent.ClearSelection)
            searching -> closeSearch()
            else -> onBack()
        }
    }
    BackHandler(enabled = uiState.viewerItem != null || selecting || searching, onBack = leave)
    var listMode by rememberSaveable { mutableStateOf(false) }
    val viewerItem = uiState.viewerItem
    var lastQuery by rememberSaveable { mutableStateOf(uiState.query) }
    var lastFilter by rememberSaveable { mutableStateOf(uiState.filter) }
    LaunchedEffect(uiState.filter, uiState.query) {
        if (lastQuery != uiState.query || lastFilter != uiState.filter) {
            lastQuery = uiState.query
            lastFilter = uiState.filter
            gridState.requestScrollToItem(0)
        }
    }
    LaunchedEffect(viewerItem?.path) {
        if (viewerItem != null && gridState.layoutInfo.visibleItemsInfo.none { it.key == viewerItem.path }) {
            val headings = uiState.receipts.take(uiState.viewerIndex + 1).map { it.month() }.distinct().size
            gridState.requestScrollToItem(uiState.viewerIndex + headings)
        }
    }
    SharedTransitionLayout {
        AnimatedContent(targetState = viewerItem, contentKey = { it != null },
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(180)) },
            label = "Receipt viewer") { picture ->
            val visibility = this
            val shared: @Composable (String) -> Modifier = { path ->
                Modifier.sharedElement(rememberSharedContentState(path), visibility,
                    boundsTransform = { _, _ -> tween(410) })
            }
            if (picture != null) {
                ReceiptViewer(
                    item = picture,
                    modifier = shared(picture.path),
                    position = uiState.viewerIndex,
                    count = uiState.receipts.size,
                    isDeleting = uiState.isDeleting,
                    snackbarHostState = snackbarHostState,
                    onIntent = viewModel::onIntent,
                )
            } else {
                val context = LocalContext.current
                val resources = LocalResources.current
                val scope = rememberCoroutineScope()
                ScannerScaffold(
                    title = if (selecting) {
                        stringResource(R.string.scanner_library_selected_count, uiState.selectedPaths.size)
                    } else {
                        stringResource(R.string.scanner_library_title)
                    },
                    onBack = leave,
                    snackbarHostState = snackbarHostState,
                    actions = {
                        if (selecting) {
                            IconButton(
                                onClick = { viewModel.onIntent(ReceiptLibraryIntent.SelectAll) },
                                enabled = !uiState.isDeleting && uiState.selectedPaths.size < uiState.receipts.size,
                            ) { Icon(Icons.Filled.SelectAll, stringResource(R.string.scanner_library_cd_select_all)) }
                            IconButton(
                                onClick = {
                                    if (!shareReceipts(context, uiState.selectedPaths)) {
                                        scope.launch {
                                            snackbarHostState.showSnackbar(
                                                resources.getString(R.string.scanner_library_share_failed),
                                            )
                                        }
                                    }
                                },
                                enabled = !uiState.isDeleting,
                            ) { Icon(Icons.Filled.Share, stringResource(R.string.scanner_library_cd_share)) }
                            IconButton(
                                onClick = { viewModel.onIntent(ReceiptLibraryIntent.RequestDeleteSelected) },
                                enabled = !uiState.isDeleting,
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    stringResource(R.string.scanner_library_cd_delete_selected),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else if (searching) {
                            TextButton(onClick = closeSearch) { Text(stringResource(R.string.scanner_action_close)) }
                        } else if (uiState.receipts.isNotEmpty() || uiState.filter != ReceiptFilter.ALL) {
                            IconButton(onClick = { onCapture() }) {
                                Icon(Icons.Filled.Add, stringResource(R.string.scanner_library_cd_add))
                            }
                            IconButton(onClick = { searching = true }) {
                                Icon(Icons.Filled.Search, stringResource(R.string.scanner_library_cd_search))
                            }
                        }
                    },
                ) { padding ->
                    ReceiptLibraryContent(
                        uiState = uiState,
                        gridState = gridState,
                        searching = searching,
                        listMode = listMode,
                        shared = shared,
                        onCapture = onCapture,
                        onSwitch = { listMode = !listMode },
                        onReset = {
                            closeSearch()
                            viewModel.onIntent(ReceiptLibraryIntent.Filter(ReceiptFilter.ALL))
                        },
                        onIntent = viewModel::onIntent,
                        modifier = Modifier.padding(padding),
                    )
                }
            }
        }
    }

    uiState.deleteConfirmation?.let { confirmation ->
        DeleteReceiptsDialog(
            confirmation = confirmation,
            onConfirm = { viewModel.onIntent(ReceiptLibraryIntent.ConfirmDelete) },
            onDismiss = { viewModel.onIntent(ReceiptLibraryIntent.DismissDelete) },
        )
    }
}

@Composable
internal fun ReceiptLibraryContent(
    uiState: ReceiptLibraryUiState,
    gridState: LazyGridState,
    searching: Boolean,
    listMode: Boolean,
    shared: @Composable (String) -> Modifier,
    onSwitch: () -> Unit,
    onReset: () -> Unit,
    onCapture: () -> Unit,
    onIntent: (ReceiptLibraryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.isLoading) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    if (uiState.loadFailed || (uiState.receipts.isEmpty() && uiState.filter == ReceiptFilter.ALL && !searching)) {
        EmptyLibrary(onCapture, uiState.loadFailed, { onIntent(ReceiptLibraryIntent.Refresh) }, modifier)
        return
    }
    val focus = LocalFocusManager.current
    val selecting = uiState.isSelecting
    val empty = uiState.receipts.isEmpty()
    val scroll = rememberScrollState()
    Column(modifier.fillMaxSize().then(if (empty) Modifier.verticalScroll(scroll) else Modifier)) {
        if (!selecting) {
            if (searching) {
                val requester = remember { FocusRequester() }
                OutlinedTextField(
                    value = uiState.query,
                    onValueChange = { onIntent(ReceiptLibraryIntent.Search(it)) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                        .focusRequester(requester),
                    placeholder = { Text(stringResource(R.string.scanner_library_search_placeholder), maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.Search, stringResource(R.string.scanner_library_cd_search_field)) },
                    trailingIcon = {
                        if (uiState.query.isNotEmpty()) {
                            IconButton(onClick = { onIntent(ReceiptLibraryIntent.Search("")) }) {
                                Icon(Icons.Filled.Close, stringResource(R.string.scanner_library_cd_clear_search))
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
                LaunchedEffect(Unit) { if (uiState.query.isEmpty()) requester.requestFocus() }
            }
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ReceiptFilter.entries.forEach { filter ->
                    val active = uiState.filter == filter
                    FilterChip(
                        selected = active,
                        onClick = {
                            focus.clearFocus()
                            onIntent(ReceiptLibraryIntent.Filter(filter))
                        },
                        label = { Text(filter.localizedLabel()) },
                        leadingIcon = if (active) {
                            { Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }
                        } else null,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                        shape = CircleShape,
                    )
                }
            }
        }
        if (uiState.receipts.isEmpty()) {
            val hasQuery = uiState.query.isNotBlank()
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    when {
                        hasQuery -> stringResource(R.string.scanner_library_empty_search)
                        uiState.filter == ReceiptFilter.REPAYMENTS -> stringResource(R.string.scanner_library_empty_repayments)
                        else -> stringResource(R.string.scanner_library_empty_purchases)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = {
                    focus.clearFocus()
                    onReset()
                }) { Text(stringResource(R.string.scanner_library_view_all)) }
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (selecting) {
                    stringResource(
                        R.string.scanner_library_selection_summary,
                        uiState.selectedPaths.size,
                        uiState.receipts.size,
                        StorageSizeFormatter.format(uiState.selectedSizeBytes),
                    )
                } else if (uiState.receipts.size == 1) {
                    stringResource(R.string.scanner_library_single_hint)
                } else {
                    stringResource(R.string.scanner_library_multi_hint, uiState.receipts.size)
                },
                modifier = Modifier.weight(1f).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
            IconButton(onClick = onSwitch, modifier = Modifier.padding(end = 8.dp)) {
                Icon(
                    if (listMode) Icons.Filled.GridView else Icons.AutoMirrored.Filled.ViewList,
                    stringResource(
                        if (listMode) R.string.scanner_library_cd_grid_view else R.string.scanner_library_cd_list_view,
                    ),
                )
            }
        }
        if (uiState.isDeleting) LinearProgressIndicator(Modifier.fillMaxWidth())
        val groups = remember(uiState.receipts) { uiState.receipts.groupBy { it.month() } }
        val query = uiState.query.searchKey()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val measurer = rememberTextMeasurer()
            val twoColumnTextWidth = with(LocalDensity.current) {
                ((maxWidth - 44.dp) / 2 - 24.dp).roundToPx()
            }
            val amountStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            val noAmountLabel = stringResource(R.string.scanner_library_no_amount)
            val resources = LocalResources.current
            val spanBoth = remember(
                uiState.receipts,
                listMode,
                twoColumnTextWidth,
                amountStyle,
                measurer,
                noAmountLabel,
                resources,
            ) {
                if (listMode || twoColumnTextWidth <= 0) {
                    emptySet()
                } else {
                    uiState.receipts.mapNotNullTo(mutableSetOf()) { item ->
                        val amount = item.transactions.firstOrNull()?.amount ?: item.repayments.singleOrNull()?.amount
                        val label = when {
                            amount == null && item.repayments.isEmpty() -> noAmountLabel
                            amount == null -> resources.getString(R.string.scanner_library_request_count, item.debtRequestCount)
                            item.direction == null -> MoneyFormatter.format(amount)
                            else -> MoneyFormatter.formatSigned(amount, item.direction == TransactionType.INCOME)
                        }
                        item.path.takeIf {
                            measurer.measure(text = label, style = amountStyle, softWrap = false).size.width > twoColumnTextWidth
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(if (listMode) 1 else 2),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                groups.forEach { (month, photos) ->
                    item(key = month.toString(), span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            stringResource(
                                R.string.scanner_library_month_header,
                                month.monthValue,
                                month.year,
                                photos.size,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(photos, key = { it.path }, span = { item ->
                        GridItemSpan(if (item.path in spanBoth) maxLineSpan else 1)
                    }) { item ->
                        val toggle = { onIntent(ReceiptLibraryIntent.ToggleSelection(item.path)) }
                        ReceiptCard(
                            item = item,
                            matchingText = item.matchingText(query),
                            listMode = listMode || item.path in spanBoth,
                            modifier = shared(item.path),
                            isSelecting = selecting,
                            isSelected = item.path in uiState.selectedPaths,
                            onClick = {
                                focus.clearFocus()
                                if (selecting) toggle() else onIntent(ReceiptLibraryIntent.OpenReceipt(item.path))
                            },
                            onLongClick = {
                                focus.clearFocus()
                                toggle()
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReceiptCard(
    item: ReceiptItem,
    matchingText: String?,
    listMode: Boolean,
    modifier: Modifier,
    isSelecting: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    var failed by remember(item.path) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = colors.surface,
        border = if (isSelected) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        val action = Modifier.fillMaxWidth()
                .semantics { if (isSelecting) selected = isSelected }
                .combinedClickable(
                    onClickLabel = stringResource(
                        when {
                            !isSelecting -> R.string.scanner_action_view_image
                            isSelected -> R.string.scanner_library_cd_deselect_image
                            else -> R.string.scanner_action_pick_image
                        },
                    ),
                    onLongClickLabel = stringResource(R.string.scanner_action_pick_image),
                    onClick = onClick,
                    onLongClick = onLongClick,
                )
        val thumbnail: @Composable () -> Unit = {
            Box(
                modifier = (if (listMode) Modifier.size(94.dp) else Modifier.fillMaxWidth().aspectRatio(1.1f))
                    .then(modifier).background(colors.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = File(item.path),
                    contentDescription = stringResource(
                        R.string.scanner_library_cd_image_date,
                        item.localizedImageLabel(),
                        DraftDates.format(item.displayDate),
                    ),
                    modifier = Modifier.fillMaxSize().padding(10.dp),
                    contentScale = ContentScale.Fit,
                    onSuccess = { failed = false },
                    onError = { failed = true },
                )
                if (failed) {
                    Icon(
                        Icons.Filled.BrokenImage,
                        stringResource(R.string.scanner_library_cd_broken_image),
                        tint = colors.onSurfaceVariant,
                    )
                }
                if (isSelecting) {
                    if (isSelected) Box(Modifier.matchParentSize().background(colors.primary.copy(alpha = 0.14f)))
                    Surface(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        shape = CircleShape,
                        color = colors.surface,
                    ) {
                        Icon(
                            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            null,
                            tint = if (isSelected) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.padding(2.dp).size(24.dp),
                        )
                    }
                }
            }
        }
        val details: @Composable () -> Unit = {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    item.localizedAmountLabel(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = when (item.direction) {
                        TransactionType.INCOME -> MaterialTheme.financeColors.income
                        TransactionType.EXPENSE -> MaterialTheme.financeColors.expense
                        null -> colors.onSurface
                    },
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        if (item.debtRequestCount > 0) Icons.Outlined.Payments else Icons.AutoMirrored.Outlined.ReceiptLong,
                        null, Modifier.size(16.dp), tint = colors.onSurfaceVariant,
                    )
                    Text(
                        matchingText ?: item.localizedDescription(),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (matchingText == null) 1 else Int.MAX_VALUE,
                        overflow = if (matchingText == null) TextOverflow.Ellipsis else TextOverflow.Clip,
                    )
                }
                Text(
                    DraftDates.format(item.displayDate),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        if (listMode) {
            Row(action, verticalAlignment = Alignment.CenterVertically) {
                thumbnail()
                details()
            }
        } else {
            Column(action) {
                thumbnail()
                details()
            }
        }
    }
}

@Composable
private fun EmptyLibrary(onCapture: () -> Unit, loadFailed: Boolean, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            imageVector = Icons.Filled.PhotoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = stringResource(
                if (loadFailed) R.string.scanner_library_load_failed_title else R.string.scanner_library_empty_title,
            ),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        if (loadFailed) {
            Button(onClick = onRetry) { Text(stringResource(R.string.scanner_action_retry)) }
        } else {
            Text(
                text = stringResource(R.string.scanner_library_empty_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(onClick = onCapture) { Text(stringResource(R.string.scanner_library_empty_action)) }
        }
    }
}

@Composable
private fun DeleteReceiptsDialog(
    confirmation: DeleteConfirmation,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val linkedParts = mutableListOf<String>()
    if (confirmation.linkedTransactionCount > 0) {
        linkedParts += stringResource(R.string.scanner_library_delete_linked_tx, confirmation.linkedTransactionCount)
    }
    if (confirmation.linkedDebtRequestCount > 0) {
        linkedParts += stringResource(R.string.scanner_library_delete_linked_debt, confirmation.linkedDebtRequestCount)
    }
    val linkedText = when (linkedParts.size) {
        2 -> stringResource(R.string.scanner_library_delete_linked_both, linkedParts[0], linkedParts[1])
        1 -> linkedParts[0]
        else -> null
    }
    val keepNote = linkedText?.let { stringResource(R.string.scanner_library_delete_keep_linked, it) }.orEmpty()
    val freedNote = stringResource(
        R.string.scanner_library_delete_freed,
        StorageSizeFormatter.format(confirmation.freedBytes),
    )
    val message = keepNote + freedNote
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (confirmation.receiptCount == 1) {
                    stringResource(R.string.scanner_library_delete_one_title)
                } else {
                    stringResource(R.string.scanner_library_delete_many_title, confirmation.receiptCount)
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.scanner_action_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.scanner_action_cancel)) }
        },
    )
}

@Composable
internal fun ReceiptFilter.localizedLabel(): String = when (this) {
    ReceiptFilter.ALL -> stringResource(R.string.scanner_library_filter_all)
    ReceiptFilter.PURCHASES -> stringResource(R.string.scanner_library_filter_purchases)
    ReceiptFilter.REPAYMENTS -> stringResource(R.string.scanner_library_filter_repayments)
}

@Composable
internal fun ReceiptItem.localizedImageLabel(): String =
    stringResource(
        if (transactions.isEmpty() && repayments.isNotEmpty()) {
            R.string.scanner_library_repayment_receipt
        } else {
            R.string.scanner_library_receipt_photo
        },
    )

@Composable
internal fun ReceiptItem.localizedAmountLabel(): String {
    val amount = transactions.firstOrNull()?.amount ?: repayments.singleOrNull()?.amount
        ?: return if (repayments.isEmpty()) {
            stringResource(R.string.scanner_library_no_amount)
        } else {
            stringResource(R.string.scanner_library_request_count, debtRequestCount)
        }
    return when (val type = direction) {
        null -> MoneyFormatter.format(amount)
        else -> MoneyFormatter.formatSigned(amount, type == TransactionType.INCOME)
    }
}

@Composable
internal fun ReceiptItem.localizedDescription(): String {
    val transaction = transactions.firstOrNull()
    return when {
        transaction != null -> localizedScannerCategoryName(transaction.categoryName) +
            if (transactions.size > 1) " (+${transactions.size - 1})" else ""
        repayments.isEmpty() -> stringResource(R.string.scanner_library_unlinked)
        repayments.size == 1 && repayments.first().paidAt == null ->
            stringResource(R.string.scanner_library_awaiting_payment)
        else -> stringResource(R.string.scanner_library_repayment_receipt)
    }
}
