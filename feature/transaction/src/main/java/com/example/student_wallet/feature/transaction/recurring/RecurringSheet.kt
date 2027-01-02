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
import com.example.student_wallet.core.domain.model.PeriodUnit
import com.example.student_wallet.core.domain.model.Recurrence
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.data.repository.WalletRepository
import java.time.LocalDate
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
    entries: List<Transaction> = emptyList(),
) {
    val schedules by viewModel.schedules.collectAsStateWithLifecycle()
    val wallets = org.koin.compose.koinInject<WalletRepository>()
    val balances by wallets.balances.collectAsStateWithLifecycle(emptyList())
    val action by viewModel.action.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        RecurringContent(schedules, categories, currency, action, onDismiss, viewModel::add, viewModel::remove,
            viewModel::changePlan, entries, balances.associate { it.wallet.id to it.balance }, viewModel::retry)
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
    change: (ExpenseSchedule, PlanAction, MonthlyExpense?) -> Unit = { _, _, _ -> },
    entries: List<Transaction> = emptyList(),
    balances: Map<Long, Long> = emptyMap(),
    onRetry: () -> Unit = {},
) {
    var status by rememberSaveable { mutableIntStateOf(0) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    var skipping by remember { mutableStateOf<ExpenseSchedule?>(null) }
    val today = LocalDate.now()
    val list = rememberLazyListState()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var lastAdded by rememberSaveable { mutableIntStateOf(action.added) }
    LaunchedEffect(action.added) {
        if (lastAdded != action.added) {
            editing = null
            status = 0
            lastAdded = action.added
            list.animateScrollToItem(0)
        }
    }
    Column(Modifier.fillMaxWidth().imePadding()) {
        Box(Modifier.padding(horizontal = 8.dp)) {
            SheetHeading(stringResource(R.string.transaction_recurring_title), onBack = onDismiss)
        }
        if (schedules == null) {
            if (action.failed) LedgerFailure(onRetry) else LedgerLoading()
            return@Column
        }
        if (action.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (action.failed) Text(stringResource(R.string.transaction_storage_failure),
            Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.error)
        val upcoming = remember(schedules, today) {
            schedules.flatMap { plan -> plan.dates(today.plusDays(29)).filter { it >= today }
                .map { it to plan }.toList() }.sortedBy { it.first }
        }
        val historyByPlan = remember(entries) { entries.filter { !it.isDeleted && it.scheduleId != null }.groupBy { it.scheduleId } }
        val costs = upcoming.filter { it.second.expense.rule.type == TransactionType.EXPENSE }
        val groups = remember(schedules) {
            listOf(schedules, schedules.filter { it.active }, schedules.filter { !it.ended && !it.active },
                schedules.filter { it.ended })
        }
        val selected = schedules.find { it.id == editing }
        LazyColumn(
            state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "summary") {
                LedgerHero {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Repeat, null)
                        Text(stringResource(R.string.plan_next30), style = MaterialTheme.typography.titleSmall)
                    }
                    AnimatedContent(costs.sumOf { it.second.expense.amount }, label = "monthlyTotal") { amount ->
                        MoneyText(MoneyFormatter.format(amount, currency), style = MaterialTheme.typography.headlineMedium)
                    }
                    AmountLine(stringResource(R.string.transaction_income), MoneyFormatter.format(
                        upcoming.filter { it.second.expense.rule.type == TransactionType.INCOME }.sumOf { it.second.expense.amount }, currency))
                    costs.firstOrNull()?.let { (date, plan) ->
                        HorizontalDivider(color = LocalContentColor.current.copy(alpha = .25f))
                        Text(stringResource(R.string.transaction_next_payment) + " · " + date.format(dateFormat),
                            style = MaterialTheme.typography.labelLarge)
                        AmountLine(plan.expense.name, MoneyFormatter.format(plan.expense.amount, currency))
                    }
                    Text(stringResource(if (schedules.isEmpty()) R.string.transaction_recurring_empty
                        else R.string.transaction_recurring_timing), style = MaterialTheme.typography.bodySmall)
                }
            }
            if (selected != null) item(key = "edit-" + selected.id) {
                ScheduleForm(categories, currency, action.busy, { change(selected, PlanAction.EDIT, it) }, selected)
                TextButton(onClick = { editing = null }) { Text(stringResource(R.string.transaction_cancel)) }
            }
            if (schedules.isNotEmpty()) item {
                OutlinedButton(onClick = { calendar = !calendar }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.plan_calendar))
                }
            }
            if (calendar && schedules.isNotEmpty() && upcoming.isEmpty()) item { EmptyLedgerNote(R.string.transaction_empty_calendar) }
            if (calendar) items(upcoming) { (date, plan) ->
                AmountLine(date.format(dateFormat) + " · " + plan.expense.name,
                    MoneyFormatter.formatSigned(plan.expense.amount, plan.expense.rule.type == TransactionType.INCOME, currency))
            }
            if (schedules.isNotEmpty()) item(key = "status") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(R.string.transaction_all, R.string.transaction_running_plans,
                        R.string.plan_paused, R.string.plan_ended).forEachIndexed { i, label ->
                        FilterChip(selected = status == i, enabled = !action.busy,
                            onClick = { status = i; editing = null },
                            label = { Text(stringResource(label) + " (" + groups[i].size + ")") })
                    }
                }
                if (groups[status].isEmpty()) EmptyLedgerNote(R.string.transaction_no_results)
            }
            items(groups[status], key = { it.id }) { plan ->
                val category = categories.find { it.id == plan.expense.categoryId }
                Box(Modifier.animateItem()) {
                    LedgerPanel {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CategoryBadge(category?.emoji ?: "–", colorHex = category?.colorHex)
                            Column(Modifier.weight(1f)) {
                                Text(plan.expense.name, fontWeight = FontWeight.Bold)
                                LocalWallets.current.find { it.id == plan.expense.walletId }?.let { Text(it.label()) }
                                Text(plan.expense.rule.interval.toString() + " · " + plan.expense.rule.unit.label(),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { deleting = plan.id }, enabled = !action.busy) {
                                Icon(Icons.Outlined.DeleteOutline,
                                    stringResource(R.string.transaction_recurring_remove_name, plan.expense.name))
                            }
                        }
                        MoneyText(MoneyFormatter.formatSigned(plan.expense.amount, plan.expense.rule.type == TransactionType.INCOME, currency),
                            color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                        if (category == null) {
                            Text(stringResource(R.string.transaction_recurring_missing), color = MaterialTheme.colorScheme.error)
                        } else {
                            Text("${localizedCategoryName(category.name)} · ${plan.expense.payment.label()}", style = MaterialTheme.typography.bodyMedium)
                            Text(when {
                                plan.ended -> stringResource(R.string.plan_ended)
                                plan.expense.rule.paused -> stringResource(R.string.plan_paused)
                                else -> stringResource(R.string.transaction_recurring_next, plan.date.format(dateFormat))
                            },
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                        if (plan.active && plan.expense.rule.type == TransactionType.EXPENSE &&
                            plan.expense.amount > (balances[plan.expense.walletId] ?: Long.MAX_VALUE)) {
                            Text(stringResource(R.string.plan_low), color = MaterialTheme.colorScheme.error)
                        }
                        val enabled = !action.busy && plan.pendingId == null
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            TextButton(modifier = Modifier.weight(1f), enabled = enabled, onClick = { editing = plan.id }) {
                                Text(stringResource(R.string.plan_edit))
                            }
                            if (!plan.ended) TextButton(modifier = Modifier.weight(1f), enabled = enabled,
                                onClick = { change(plan, PlanAction.PAUSE, null) }) {
                                Text(stringResource(if (plan.active) R.string.plan_pause else R.string.plan_resume))
                            }
                            if (plan.active) TextButton(modifier = Modifier.weight(1f), enabled = enabled,
                                onClick = { skipping = plan }) { Text(stringResource(R.string.plan_skip)) }
                        }
                        val history = historyByPlan[plan.id].orEmpty()
                        if (history.isNotEmpty()) {
                            var expanded by remember { mutableStateOf(false) }
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(stringResource(R.string.plan_history) + " (" + history.size + ")")
                            }
                            if (expanded) history.take(12).forEach {
                                Text(java.time.Instant.ofEpochMilli(it.timestampEpochMillis).atZone(java.time.ZoneId.systemDefault()).format(dateFormat) +
                                    " · " + MoneyFormatter.formatSigned(it.amount, it.type == TransactionType.INCOME, currency))
                            }
                        }
                    }
                }
            }
            item(key = "notifications") { NotificationOption() }
            if (selected == null) item(key = "form") {
                key(action.added) { ScheduleForm(categories, currency, action.busy, onAdd) }
            }
        }
    }
    LaunchedEffect(editing) { if (editing != null) list.animateScrollToItem(1) }
    skipping?.let { plan ->
        AlertDialog(onDismissRequest = { skipping = null }, title = { Text(stringResource(R.string.plan_skip)) },
            text = { Text(plan.expense.name + " · " + plan.date.format(dateFormat)) },
            confirmButton = { TextButton(onClick = { skipping = null; change(plan, PlanAction.SKIP, null) }) {
                Text(stringResource(R.string.transaction_confirm))
            } }, dismissButton = { TextButton(onClick = { skipping = null }) { Text(stringResource(R.string.transaction_cancel)) } })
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
    editing: ExpenseSchedule? = null,
) {
    val original = editing?.expense
    val rule = original?.rule ?: Recurrence()
    var type by rememberSaveable { mutableStateOf(rule.type) }
    var unit by rememberSaveable { mutableStateOf(rule.unit) }
    var interval by rememberSaveable { mutableStateOf(rule.interval.toString()) }
    var start by rememberSaveable { mutableStateOf(editing?.date?.takeIf { it > LocalDate.now() }) }
    var until by rememberSaveable { mutableStateOf(rule.until) }
    var remind by rememberSaveable { mutableIntStateOf(rule.remind) }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var digits by rememberSaveable { mutableStateOf(original?.amount?.toString().orEmpty()) }
    var day by rememberSaveable { mutableIntStateOf(original?.day ?: 1) }
    var categoryId by rememberSaveable { mutableStateOf(original?.categoryId) }
    var payment by rememberSaveable { mutableStateOf(original?.payment ?: PaymentMethod.CASH) }
    var walletId by rememberSaveable { mutableStateOf(original?.walletId) }
    val options = categories.filter { it.type == type }
    val source = walletId ?: LocalWallets.current.firstOrNull { it.isDefault }?.id ?: 1L
    val category = options.find { it.id == categoryId }
    val amount = digits.toLongOrNull() ?: 0
    val valid = amount in 1..FinancialCalculator.MAX_AMOUNT
    LedgerPanel {
        Text(stringResource(if (editing != null) R.string.plan_edit else R.string.transaction_recurring_new), style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        OutlinedTextField(
            value = name, onValueChange = { if (it.length <= 40) name = it },
            label = { Text(stringResource(R.string.plan_name)) },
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
        LedgerSegments(TransactionType.entries.map { it.label() }, type.ordinal, !busy) {
            type = TransactionType.entries[it]; categoryId = null
        }
        LedgerPicker(stringResource(R.string.transaction_category),
            category?.let { localizedCategoryName(it.name) } ?: stringResource(R.string.transaction_confirm), options,
            { localizedCategoryName(it.name) }, selected = category, selectedColorHex = category?.colorHex,
            optionIcon = { CategoryOptionIcon(it) }, enabled = !busy) { categoryId = it.id }
        LedgerPicker(stringResource(R.string.transaction_payment), payment.label(), PaymentMethod.entries,
            { it.label() }, selected = payment, optionIcon = { OptionEmoji(it.emoji()) }, enabled = !busy) { payment = it }
        LedgerPicker(stringResource(R.string.plan_unit), unit.label(), PeriodUnit.entries, { it.label() },
            selected = unit, enabled = !busy) { unit = it }
        OutlinedTextField(value = interval, onValueChange = { if (it.length <= 3 && it.all(Char::isDigit)) interval = it },
            label = { Text(stringResource(R.string.plan_interval)) }, singleLine = true,
            enabled = !busy, modifier = Modifier.fillMaxWidth(), isError = interval.toIntOrNull() !in 1..365,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        PlanDate(R.string.transaction_start_date, start, !busy) { start = it; if (it != null) day = it.dayOfMonth }
        if (unit == PeriodUnit.MONTH && start == null) LedgerPicker(stringResource(R.string.transaction_recurring_day), day.toString(), (1..31).toList(),
            { it.toString() }, selected = day, dayGrid = true, enabled = !busy) { day = it }
        PlanDate(R.string.transaction_end_date, until, !busy) { until = it }
        LedgerPicker(stringResource(R.string.plan_remind), remind.toString(), listOf(0, 1, 3, 7),
            { it.toString() }, selected = remind, enabled = !busy) { remind = it }
        AnimatedVisibility(day >= 29 && unit == PeriodUnit.MONTH) {
            Text(stringResource(R.string.transaction_recurring_short_month), style = MaterialTheme.typography.bodySmall)
        }
        WalletPicker(source, enabled = !busy) { walletId = it }
        val first = start ?: if (unit == PeriodUnit.MONTH) null else LocalDate.now().plusDays(1)
        val every = interval.toIntOrNull() ?: 0
        val datesValid = (first == null || first > LocalDate.now()) && (until == null || until!! >= (first ?: LocalDate.now()))
        val candidate = if (valid && name.isNotBlank() && category != null && every in 1..365 && datesValid)
            MonthlyExpense(name.trim(), amount, if (unit == PeriodUnit.YEAR && start == null) requireNotNull(first).dayOfMonth else day, category.id, payment, source,
                Recurrence(unit, every, type, until, remind, rule.paused), first) else null
        val expense = candidate?.takeIf { until == null || it.firstDate(ZonedDateTime.now()) <= until!! }
        if (!datesValid || candidate != null && expense == null) Text(stringResource(R.string.plan_invalid_dates),
            color = MaterialTheme.colorScheme.error)
        if (expense != null) {
            Text(stringResource(R.string.transaction_recurring_next, expense.firstDate(ZonedDateTime.now()).format(dateFormat)),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text(stringResource(R.string.transaction_matched_rule), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(
            onClick = { expense?.let(onAdd) }, enabled = expense != null && !busy, modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Rounded.Repeat, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (editing == null) R.string.transaction_recurring_add else R.string.transaction_save_changes))
        }
    }
}

@Composable
internal fun PeriodUnit.label() = stringResource(when (this) {
    PeriodUnit.DAY -> R.string.plan_day
    PeriodUnit.WEEK -> R.string.plan_week
    PeriodUnit.MONTH -> R.string.plan_month
    PeriodUnit.YEAR -> R.string.plan_year
})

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
