package com.example.student_wallet.feature.transaction.recurring

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.transaction.R
import com.example.student_wallet.feature.transaction.entry.FinancialCalculator
import com.example.student_wallet.feature.transaction.ui.*
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import org.koin.compose.viewmodel.koinViewModel

private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecurringSheet(
    categories: List<Category>,
    currency: CurrencyOption,
    onDismiss: () -> Unit,
    viewModel: RecurringViewModel = koinViewModel(),
) {
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val action by viewModel.action.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        RecurringContent(schedules, categories, currency, action, onDismiss, viewModel::add, viewModel::remove)
    }
}

@Composable
internal fun RecurringContent(
    schedules: List<ExpenseSchedule>?,
    categories: List<Category>,
    currency: CurrencyOption,
    action: ScheduleAction,
    onDismiss: () -> Unit,
    onAdd: (MonthlyExpense) -> Unit,
    onRemove: (String) -> Unit,
) {
    val expenseCategories = categories.filter { it.type == TransactionType.EXPENSE }
    val list = rememberLazyListState()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var lastAdded by rememberSaveable { mutableIntStateOf(action.added) }
    LaunchedEffect(action.added) {
        if (lastAdded != action.added) {
            lastAdded = action.added
            list.animateScrollToItem(0)
        }
    }
    Column(Modifier.fillMaxWidth().imePadding()) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            SheetHeading(stringResource(R.string.transaction_recurring_title), onBack = onDismiss)
        }
        if (action.failed) Text(
            stringResource(if (schedules == null) R.string.transaction_load_failed else R.string.transaction_storage_failure),
            modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error,
        )
        if (schedules == null) {
            if (!action.failed) LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Column
        }
        LazyColumn(
            state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                LedgerHero {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Repeat, null)
                        Text(stringResource(R.string.transaction_recurring_total), style = MaterialTheme.typography.titleSmall)
                    }
                    AnimatedContent(schedules.sumOf { it.expense.amount }, label = "monthlyTotal") { amount ->
                        Text(MoneyFormatter.format(amount, currency), style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.ExtraBold)
                    }
                    Text(stringResource(if (schedules.isEmpty()) R.string.transaction_recurring_empty
                        else R.string.transaction_recurring_timing), style = MaterialTheme.typography.bodySmall)
                }
            }
            items(schedules, key = { it.id }) { plan ->
                val category = expenseCategories.find { it.id == plan.expense.categoryId }
                Box(Modifier.animateItem()) {
                    LedgerPanel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CategoryBadge(category?.emoji ?: "–", colorHex = category?.colorHex)
                            Column(Modifier.weight(1f)) {
                                Text(plan.expense.name, fontWeight = FontWeight.Bold)
                                LocalWallets.current.find { it.id == plan.expense.walletId }?.let { Text(it.label()) }
                                Text(stringResource(R.string.transaction_recurring_date, plan.expense.day),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { deleting = plan.id }, enabled = !action.busy) {
                                Icon(Icons.Outlined.DeleteOutline,
                                    stringResource(R.string.transaction_recurring_remove_name, plan.expense.name))
                            }
                        }
                        Text(MoneyFormatter.format(plan.expense.amount, currency), color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (category == null) {
                            Text(stringResource(R.string.transaction_recurring_missing), color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("${localizedCategoryName(category.name)} · ${plan.expense.payment.label()}", style = MaterialTheme.typography.bodyMedium)
                            Text(stringResource(R.string.transaction_recurring_next, plan.date.format(dateFormat)),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            item(key = "notifications") { NotificationOption() }
            item(key = "form") {
                key(action.added) { ScheduleForm(expenseCategories, currency, action.busy, onAdd) }
            }
        }
    }
    schedules?.find { it.id == deleting }?.let { plan ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.transaction_recurring_remove)) },
            text = { Text(stringResource(R.string.transaction_recurring_question, plan.expense.name)) },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.transaction_cancel)) }
            },
            confirmButton = {
                TextButton(onClick = { deleting = null; onRemove(plan.id) }) {
                    Text(stringResource(R.string.transaction_recurring_remove), color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }
}

@Composable
private fun ScheduleForm(
    categories: List<Category>,
    currency: CurrencyOption,
    busy: Boolean,
    onAdd: (MonthlyExpense) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var digits by rememberSaveable { mutableStateOf("") }
    var day by rememberSaveable { mutableIntStateOf(1) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var payment by rememberSaveable { mutableStateOf(PaymentMethod.CASH) }
    var walletId by rememberSaveable { mutableStateOf<Long?>(null) }
    val source = walletId ?: LocalWallets.current.firstOrNull { it.isDefault }?.id ?: 1L
    val category = categories.find { it.id == categoryId }
    val amount = digits.toLongOrNull() ?: 0
    val valid = amount in 1..FinancialCalculator.MAX_AMOUNT
    LedgerPanel {
        Text(stringResource(R.string.transaction_recurring_new), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = name, onValueChange = { if (it.length <= 40) name = it },
            label = { Text(stringResource(R.string.transaction_recurring_name)) },
            singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = digits, onValueChange = { if (it.length <= 10 && it.all { ch -> ch in '0'..'9' }) digits = it },
            label = { Text(stringResource(R.string.transaction_amount_currency, currency.symbol)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = digits.isNotEmpty() && !valid, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
        )
        if (digits.isNotEmpty()) Text(
            if (valid) MoneyFormatter.format(amount, currency) else stringResource(R.string.transaction_amount_out_of_range),
            style = MaterialTheme.typography.labelMedium,
            color = if (valid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        LedgerPicker(stringResource(R.string.transaction_category),
            category?.let { localizedCategoryName(it.name) } ?: stringResource(R.string.transaction_confirm), categories,
            { localizedCategoryName(it.name) }, selected = category, selectedColorHex = category?.colorHex,
            optionIcon = { CategoryOptionIcon(it) }, enabled = !busy) { categoryId = it.id }
        LedgerPicker(stringResource(R.string.transaction_payment), payment.label(), PaymentMethod.entries,
            { it.label() }, selected = payment, optionIcon = { OptionEmoji(it.emoji()) }, enabled = !busy) { payment = it }
        LedgerPicker(stringResource(R.string.transaction_recurring_day), day.toString(), (1..31).toList(),
            { it.toString() }, selected = day, dayGrid = true, enabled = !busy) { day = it }
        AnimatedVisibility(day >= 29) {
            Text(stringResource(R.string.transaction_recurring_short_month), style = MaterialTheme.typography.bodySmall)
        }
        WalletPicker(source, enabled = !busy) { walletId = it }
        val expense = if (valid && name.isNotBlank() && category != null)
            MonthlyExpense(name.trim(), amount, day, category.id, payment, source) else null
        if (expense != null) {
            Text(stringResource(R.string.transaction_recurring_next, expense.firstDate(ZonedDateTime.now()).format(dateFormat)),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Button(
            onClick = { expense?.let(onAdd) }, enabled = expense != null && !busy, modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Repeat, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.transaction_recurring_add))
        }
    }
}

@Composable
private fun NotificationOption() {
    val context = LocalContext.current
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    var enabled by remember { mutableStateOf(manager.areNotificationsEnabled()) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { enabled = it }
    LifecycleResumeEffect(manager) {
        enabled = manager.areNotificationsEnabled()
        onPauseOrDispose {}
    }
    if (!enabled) {
        TextButton(onClick = {
            if (Build.VERSION.SDK_INT >= 33 && !requested) {
                requested = true
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }
        }) {
            Icon(Icons.Outlined.Notifications, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.transaction_recurring_enable))
        }
    }
}
