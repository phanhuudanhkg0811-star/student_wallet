package com.example.student_wallet.feature.budget

import android.animation.ValueAnimator
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import com.example.student_wallet.feature.budget.banklistener.BankReview
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.budget.observePostedTransactions
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.ui.components.BudgetProgressBar
import com.example.student_wallet.core.ui.components.ThousandsGroupingVisualTransformation
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.budget.R
import org.koin.compose.koinInject
import java.time.Instant
import java.time.YearMonth
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.atan2

private class AmountRangeException(val maxAmount: Long) :
    IllegalArgumentException("Nhập số nguyên từ 0 đến $maxAmount")

internal fun amount(value: String): Long = AmountPolicy.parseNonNegative(value)
    ?: throw AmountRangeException(AmountPolicy.MAX_AMOUNT)

@Composable
fun BudgetScreen(
    modifier: Modifier = Modifier,
    model: BudgetViewModel = koinViewModel(),
    currency: CurrencyOption = CurrencyOption.VND,
) {
    fun money(value: Long) = MoneyFormatter.format(value, currency)
    val state by model.state.collectAsStateWithLifecycle()
    val repository: TransactionRepository = koinInject()
    val balanceOffset by remember(repository) { repository.observeBalanceOffset() }.collectAsStateWithLifecycle(0L)
    val transactions by remember(repository) { repository.observePostedTransactions() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by remember(repository) { repository.observeCategories() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val categoriesById = remember(categories) { categories.associateBy { it.id } }
    val expenses = remember(transactions) { transactions.filter { !it.isDeleted && it.type == TransactionType.EXPENSE }.map {
        Spending(it.id, it.categoryId, it.categoryName, it.amount, Instant.ofEpochMilli(it.timestampEpochMillis).atZone(ZoneId.systemDefault()).toLocalDate())
    } }
    val workspace = state.workspace
    val mutationsBlocked = state.busy || state.pendingRemoval != null
    val today = LocalDate.now()
    val periodSpending = remember(expenses, workspace.period, today) {
        expenses.filter { workspace.period.contains(it.date) && !it.date.isAfter(today) }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var editingBudget by rememberSaveable { mutableStateOf(false) }
    var editPeriodKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedCategory by rememberSaveable { mutableStateOf<Long?>(null) }
    var limit by rememberSaveable { mutableStateOf("") }
    val currentPeriodKey = "${workspace.period.start}/${workspace.period.end}"
    fun resetLimitEditor() {
        editingBudget = false
        editPeriodKey = null
        selectedCategory = null
        limit = ""
    }
    LaunchedEffect(currentPeriodKey, workspace.allocations) {
        val selected = selectedCategory
        if (editingBudget && (
                editPeriodKey != currentPeriodKey ||
                    (selected != null && workspace.allocations.none { it.categoryId == selected })
                )) {
            resetLimitEditor()
        }
    }
    var removalTarget by remember { mutableStateOf<Allocation?>(null) }
    val totalLimit = remember(workspace.allocations) { workspace.allocations.sumOf { it.limit } }
    val summary = remember(workspace.period, totalLimit, expenses, today) {
        BudgetEngine.summary(workspace.period, totalLimit, expenses, today)
    }
    val resources = LocalResources.current
    val tabs = listOf(
        stringResource(R.string.budget_tab_budget),
        stringResource(R.string.budget_tab_savings),
        stringResource(R.string.budget_tab_alerts),
        stringResource(R.string.budget_tab_transfer),
        stringResource(R.string.budget_tab_charts),
        stringResource(R.string.budget_tab_detection),
    )
    val resolvedMessage = state.message ?: state.messageRes?.let { resources.getString(it) }
    val snackbar = remember { SnackbarHostState() }
    BudgetRemovalUndoSnackbar(state.pendingRemoval, snackbar, model::undoRemoval)
    LaunchedEffect(state.message, state.messageRes, resources) {
        resolvedMessage?.let { message ->
            snackbar.showSnackbar(message)
            model.message(null)
        }
    }
    Scaffold(modifier = modifier, containerColor = MaterialTheme.colorScheme.background, snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val heading = stringResource(when (tab) {
                0 -> if (editingBudget) R.string.budget_edit_limit else R.string.budget_tab_budget
                1 -> R.string.budget_heading_savings
                2 -> R.string.budget_heading_alerts
                3 -> R.string.budget_heading_allocation
                4 -> R.string.budget_heading_analytics
                else -> R.string.budget_heading_detection
            })
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    if (state.ready && tab == 0) {
                        Text(
                            "${workspace.period.start} – ${workspace.period.end}",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text(heading, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                }
                if (state.ready && tab == 0) {
                    TextButton(onClick = {
                        if (editingBudget) {
                            resetLimitEditor()
                        } else {
                            editingBudget = true
                            editPeriodKey = currentPeriodKey
                            selectedCategory = null
                            limit = ""
                        }
                    }) {
                        Text(stringResource(if (editingBudget) R.string.budget_back else R.string.budget_edit_limit))
                    }
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                tabs.forEachIndexed { index, title -> FilterChip(selected = tab == index, onClick = { tab = index; resetLimitEditor() }, label = { Text(title) }) }
            }
            if (!state.ready) { Text(resolvedMessage ?: stringResource(R.string.budget_loading), Modifier.padding(16.dp)); return@Column }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            val tabScroll = key(tab, editingBudget) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(tabScroll).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                fun safely(block: () -> Unit) {
                    runCatching(block).onFailure { error ->
                        val text = when (error) {
                            is AmountRangeException -> resources.getString(R.string.budget_amount_range_error, error.maxAmount)
                            else -> error.message ?: resources.getString(R.string.budget_invalid_data)
                        }
                        model.message(text)
                    }
                }
                when (tab) {
                    0 -> if (!editingBudget) {
                        BudgetHero(
                            label = stringResource(R.string.budget_period_limit),
                            value = money(totalLimit),
                            progress = if (totalLimit > 0) summary.spent.toFloat() / totalLimit else 0f,
                            leftCaption = if (workspace.income > 0) stringResource(R.string.budget_income_value, money(workspace.income))
                            else stringResource(R.string.budget_no_income_set),
                            rightCaption = stringResource(R.string.budget_allocated_value, money(totalLimit)),
                        )
                        Text(
                            stringResource(R.string.budget_spent_remaining, money(summary.spent), money(summary.remaining.coerceAtLeast(0))),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.budget_spending_by_category), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            TextButton(onClick = { tab = 4 }) { Text(stringResource(R.string.budget_analytics_action)) }
                        }
                        BudgetPanel {
                            if (workspace.allocations.isEmpty()) {
                                Text(stringResource(R.string.budget_no_category_limits), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                OutlinedButton(onClick = {
                                    editingBudget = true
                                    editPeriodKey = currentPeriodKey
                                }) { Text(stringResource(R.string.budget_add_limit)) }
                            }
                            workspace.allocations.forEach { allocation ->
                                val spent = periodSpending.filter { it.categoryId == allocation.categoryId }.sumOf { it.amount }
                                BudgetProgressBar(
                                    localizedCategoryName(allocation.name), "${money(spent)} / ${money(allocation.limit)}", spent, allocation.limit,
                                    categoryColor = categoriesById[allocation.categoryId]?.let { Color(it.colorHex) },
                                )
                            }
                        }
                        if (totalLimit > 0L && summary.daysLeft > 0L) {
                            Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(
                                    if (summary.remaining > 0) stringResource(R.string.budget_daily_safe_spend, money(summary.dailySafe))
                                    else stringResource(R.string.budget_limit_exhausted),
                                    Modifier.fillMaxWidth().padding(14.dp),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        val forecast = state.cashflowForecast
                        if (forecast != null && forecast.committedUpcoming > 0L && summary.daysLeft > 0L) {
                            val adjustedRemaining = totalLimit - summary.spent - forecast.committedUpcoming
                            val adjustedDailySafe = adjustedRemaining.coerceAtLeast(0L) / summary.daysLeft
                            val overAllocated = adjustedRemaining < 0L
                            BudgetPanel {
                                Text(
                                    stringResource(R.string.budget_forecast_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    stringResource(R.string.budget_forecast_upcoming_total, money(forecast.committedUpcoming)),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    if (overAllocated) {
                                        stringResource(R.string.budget_forecast_over_allocated)
                                    } else {
                                        stringResource(R.string.budget_forecast_discretionary_daily, money(adjustedDailySafe))
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (overAllocated) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                )
                                forecast.upcomingOccurrences.take(3).forEach { occ ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("${occ.name} (${occ.dueDate})", style = MaterialTheme.typography.bodySmall)
                                        Text(money(occ.amount), style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { tab = 1 }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.budget_tab_savings)) }
                            OutlinedButton(onClick = { tab = 3 }, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.budget_allocate_action)) }
                        }
                    } else {
                        var income by rememberSaveable(currentPeriodKey, workspace.income) { mutableStateOf(workspace.income.takeIf { it > 0 }?.toString() ?: "") }
                        var start by rememberSaveable(currentPeriodKey) { mutableStateOf(workspace.period.start.toString()) }
                        var end by rememberSaveable(currentPeriodKey) { mutableStateOf(workspace.period.end.toString()) }
                        BudgetHero(stringResource(R.string.budget_planned_income), money(income.toLongOrNull() ?: workspace.income))
                        AmountField(stringResource(R.string.budget_planned_income), income, currency) { income = it }
                        Field(stringResource(R.string.budget_start_date_label), start) { start = it }
                        Field(stringResource(R.string.budget_end_date_label), end) { end = it }
                        Button(onClick = { safely { model.plan(amount(income), LocalDate.parse(start), LocalDate.parse(end)) } }, enabled = !mutationsBlocked) { Text(stringResource(R.string.budget_save_period_income)) }
                        Text(stringResource(R.string.budget_period_income_hint), style = MaterialTheme.typography.bodySmall)
                        Text(stringResource(R.string.budget_period_change_hint), style = MaterialTheme.typography.bodySmall)
                        workspace.otherPlans.forEach { saved ->
                            TextButton(onClick = {
                                income = saved.income.toString(); start = saved.period.start.toString(); end = saved.period.end.toString()
                                model.plan(saved.income, saved.period.start, saved.period.end)
                            }, enabled = !mutationsBlocked) { Text(stringResource(R.string.budget_open_period, saved.period.start.toString(), saved.period.end.toString())) }
                        }
                        val available = categories.filter { it.type == TransactionType.EXPENSE }
                        BudgetLimitEditor(
                            workspace = workspace,
                            available = available,
                            currency = currency,
                            selectedCategory = selectedCategory,
                            limit = limit,
                            periodKey = currentPeriodKey,
                            editPeriodKey = editPeriodKey,
                            enabled = !mutationsBlocked,
                            onSelectCategory = { id ->
                                selectedCategory = id
                                limit = workspace.allocations.find { it.categoryId == id }?.limit?.toString().orEmpty()
                            },
                            onLimitChange = { limit = it },
                            onSave = { id, name, value, expectedPeriodKey ->
                                safely { model.allocate(id, name, amount(value), expectedPeriodKey) }
                            },
                            onEdit = { allocation ->
                                editPeriodKey = currentPeriodKey
                                selectedCategory = allocation.categoryId
                                limit = allocation.limit.toString()
                            },
                            onRemove = { removalTarget = it },
                            spentFor = { allocation -> periodSpending.filter { it.categoryId == allocation.categoryId }.sumOf { it.amount } },
                            colorFor = { categoriesById[it]?.let { category -> Color(category.colorHex) } },
                        )
                    }
                    1 -> {
                        val net = remember(transactions) {
                            transactions.sumOf { if (it.type == TransactionType.INCOME) it.amount else -it.amount }
                        }
                        val available = balanceOffset + net - workspace.goals.sumOf { it.saved }
                        BudgetHero(
                            stringResource(R.string.budget_available_balance),
                            money(available),
                            leftCaption = stringResource(R.string.budget_goals_tracking_count, workspace.goals.size),
                        )
                        var name by rememberSaveable { mutableStateOf("") }
                        var target by rememberSaveable { mutableStateOf("") }
                        var daily by rememberSaveable { mutableStateOf("") }
                        Field(stringResource(R.string.budget_goal_name_label), name) { name = it }
                        AmountField(stringResource(R.string.budget_goal_target_label), target, currency) { target = it }
                        AmountField(stringResource(R.string.budget_goal_daily_deposit_label), daily, currency) { daily = it }
                        Button(onClick = { safely { model.goal(name, amount(target), amount(daily)) } }, enabled = !state.busy) { Text(stringResource(R.string.budget_add_goal)) }
                        workspace.goals.forEach { goal -> key(goal.id) {
                            var deposit by rememberSaveable { mutableStateOf("") }
                            var editing by rememberSaveable { mutableStateOf(false) }
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(18.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                BudgetProgressBar(goal.name, "${money(goal.saved)} / ${money(goal.target)}", goal.saved, goal.target)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        stringResource(
                                            R.string.budget_goal_forecast,
                                            goal.forecast(today)?.toString() ?: stringResource(R.string.budget_goal_no_daily_savings),
                                        ),
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { editing = true }, enabled = !state.busy) {
                                        Text(stringResource(R.string.budget_edit))
                                    }
                                }
                                if (goal.saved == goal.target) {
                                    GoalCelebration()
                                    Text(stringResource(R.string.budget_goal_reached), style = MaterialTheme.typography.titleLarge)
                                }
                                run {
                                    val plannedDeposit = minOf(goal.dailyDeposit, goal.target - goal.saved)
                                    if (plannedDeposit > 0L) {
                                        Button(
                                            onClick = { safely { model.contribute(goal.id, plannedDeposit) } },
                                            enabled = !state.busy,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(stringResource(R.string.budget_deposit_planned, money(plannedDeposit)))
                                        }
                                    } else if (goal.dailyDeposit == 0L && goal.saved < goal.target) {
                                        Text(
                                            stringResource(R.string.budget_goal_no_planned_deposit),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    AmountField(stringResource(R.string.budget_deposit_or_withdraw_label), deposit, currency) { deposit = it }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = { safely { model.contribute(goal.id, amount(deposit)) } },
                                            enabled = !state.busy,
                                            modifier = Modifier.weight(1f),
                                        ) { Text(stringResource(R.string.budget_deposit_other), maxLines = 1) }
                                        OutlinedButton(
                                            onClick = { safely { model.contribute(goal.id, -amount(deposit)) } },
                                            enabled = !state.busy && goal.saved > 0,
                                            modifier = Modifier.weight(1f),
                                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                        ) { Text(stringResource(R.string.budget_withdraw_to_wallet), maxLines = 1) }
                                    }
                                }
                            } }
                            if (editing) {
                                var editName by rememberSaveable(goal.id, editing) { mutableStateOf(goal.name) }
                                var editTarget by rememberSaveable(goal.id, editing) { mutableStateOf(goal.target.toString()) }
                                var editDaily by rememberSaveable(goal.id, editing) { mutableStateOf(goal.dailyDeposit.toString()) }
                                AlertDialog(
                                    onDismissRequest = { editing = false },
                                    title = { Text(stringResource(R.string.budget_edit_goal_title)) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Field(stringResource(R.string.budget_goal_name_label), editName) { editName = it }
                                            AmountField(stringResource(R.string.budget_goal_target_label), editTarget, currency) { editTarget = it }
                                            AmountField(stringResource(R.string.budget_goal_daily_deposit_label), editDaily, currency) { editDaily = it }
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(
                                            enabled = !state.busy,
                                            onClick = {
                                                safely {
                                                    model.updateGoal(goal.id, editName, amount(editTarget), amount(editDaily))
                                                    editing = false
                                                }
                                            },
                                        ) { Text(stringResource(R.string.budget_save)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { editing = false }) { Text(stringResource(R.string.budget_cancel)) }
                                    },
                                )
                            }
                        } }
                    }
                    2 -> {
                        Text(stringResource(R.string.budget_alerts_description))
                        workspace.allocations.forEach { row -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(localizedCategoryName(row.name), Modifier.weight(1f).padding(top = 12.dp))
                            Switch(checked = row.alerts, onCheckedChange = { model.toggleAlert(row.categoryId) }, enabled = !mutationsBlocked)
                        } }
                        BudgetAlertButton { model.message(it) }
                    }
                    3 -> TransferPanel(
                        workspace = workspace,
                        spending = periodSpending,
                        busy = mutationsBlocked,
                        currency = currency,
                        onTransfer = { from, to, transferAmount -> model.transfer(from, to, transferAmount) },
                        onError = model::message,
                    )
                    4 -> SpendingCharts(workspace.period, expenses, today, currency, categoriesById)
                    5 -> BankReview { model.message(it) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    removalTarget?.let { target ->
        BudgetRemovalConfirmation(
            target = target,
            enabled = !mutationsBlocked,
            onConfirm = {
                removalTarget = null
                model.removeLimit(target.categoryId)
            },
            onDismiss = { removalTarget = null },
        )
    }
}

@Composable
internal fun BudgetRemovalUndoSnackbar(
    pending: BudgetLimit?,
    snackbar: SnackbarHostState,
    onUndo: () -> Unit,
    undoWindowMillis: Long = 5_000L,
) {
    val undoMessage = pending?.let { stringResource(R.string.budget_removal_undo_message, localizedCategoryName(it.name)) }
    val undoLabel = stringResource(R.string.budget_undo)
    LaunchedEffect(pending) {
        if (pending == null) {
            snackbar.currentSnackbarData?.dismiss()
            return@LaunchedEffect
        }
        val dismissUndo = launch {
            kotlinx.coroutines.delay(undoWindowMillis)
            snackbar.currentSnackbarData?.dismiss()
        }
        val result = snackbar.showSnackbar(
            message = requireNotNull(undoMessage),
            actionLabel = undoLabel,
            withDismissAction = true,
            duration = SnackbarDuration.Indefinite,
        )
        dismissUndo.cancel()
        if (result == SnackbarResult.ActionPerformed) onUndo()
    }
}

@Composable
internal fun BudgetRemovalConfirmation(
    target: Allocation,
    enabled: Boolean = true,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.budget_remove_confirm_title)) },
        text = { Text(stringResource(R.string.budget_remove_confirm_message, localizedCategoryName(target.name))) },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text(stringResource(R.string.budget_remove_limit)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.budget_cancel)) }
        },
    )
}

@Composable
private fun Field(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = change, label = { Text(label) }, modifier = Modifier.fillMaxWidth())
}
@Composable
private fun AmountField(label: String, value: String, currency: CurrencyOption, change: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { change(AmountPolicy.sanitizeDigits(it)) },
        label = { Text("$label ($currency)") },
        visualTransformation = ThousandsGroupingVisualTransformation(currency),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}
@Composable
private fun CategoryPicker(categories: List<Category>, selected: Long?, choose: (Long) -> Unit) {
    Column {
        categories.forEach { category ->
            FilterChip(
                selected = selected == category.id,
                onClick = { choose(category.id) },
                label = { Text("${category.emoji} ${localizedCategoryName(category.name)}") },
                leadingIcon = { Box(Modifier.size(8.dp).background(Color(category.colorHex), CircleShape)) },
            )
        }
    }
}

@Composable
internal fun BudgetLimitEditor(
    workspace: BudgetWorkspace,
    available: List<Category>,
    currency: CurrencyOption,
    selectedCategory: Long?,
    limit: String,
    periodKey: String,
    editPeriodKey: String?,
    enabled: Boolean,
    onSelectCategory: (Long) -> Unit,
    onLimitChange: (String) -> Unit,
    onSave: (Long, String, String, String?) -> Unit,
    onEdit: (Allocation) -> Unit,
    onRemove: (Allocation) -> Unit,
    spentFor: (Allocation) -> Long,
    colorFor: (Long) -> Color?,
) {
    fun money(value: Long) = MoneyFormatter.format(value, currency)
    val resources = LocalResources.current
    Text(stringResource(R.string.budget_create_category_limit), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.budget_create_category_limit_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    CategoryPicker(available, selectedCategory, onSelectCategory)
    AmountField(stringResource(R.string.budget_category_limit_label), limit, currency, onLimitChange)
    val sliderMax = workspace.income.coerceAtLeast(1).toFloat()
    Slider(
        value = (limit.toLongOrNull() ?: 0L).toFloat().coerceIn(0f, sliderMax),
        onValueChange = { onLimitChange(it.toLong().toString()) },
        valueRange = 0f..sliderMax,
    )
    Button(
        onClick = {
            val category = available.find { it.id == selectedCategory }
                ?: error(resources.getString(R.string.budget_select_category_error))
            onSave(category.id, category.name, limit, editPeriodKey)
        },
        enabled = enabled && editPeriodKey == periodKey,
    ) {
        Text(
            stringResource(
                if (workspace.allocations.any { it.categoryId == selectedCategory }) {
                    R.string.budget_update_category_limit
                } else {
                    R.string.budget_save_category_limit
                },
            ),
        )
    }
    if (available.isEmpty()) Text(stringResource(R.string.budget_no_categories))
    workspace.allocations.forEach { allocation ->
        val spent = spentFor(allocation)
        Column {
            BudgetProgressBar(
                localizedCategoryName(allocation.name), "${money(spent)} / ${money(allocation.limit)}", spent, allocation.limit,
                categoryColor = colorFor(allocation.categoryId),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onEdit(allocation) }, enabled = enabled) {
                    Text(stringResource(R.string.budget_edit_limit))
                }
                TextButton(
                    onClick = { onRemove(allocation) },
                    enabled = enabled,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.budget_remove_limit)) }
            }
        }
    }
}

@Composable
private fun TransferPanel(
    workspace: BudgetWorkspace,
    spending: List<Spending>,
    busy: Boolean,
    currency: CurrencyOption,
    onTransfer: (Long, Long, Long) -> Unit,
    onError: (String?) -> Unit,
) {
    fun money(value: Long) = MoneyFormatter.format(value, currency)
    val resources = LocalResources.current
    val selectSourceError = stringResource(R.string.budget_select_source_error)
    val selectTargetError = stringResource(R.string.budget_select_target_error)
    var from by rememberSaveable { mutableStateOf<Long?>(null) }
    var to by rememberSaveable { mutableStateOf<Long?>(null) }
    var value by rememberSaveable { mutableStateOf("") }
    var dragging by remember { mutableStateOf<Long?>(null) }
    val bounds = remember { mutableStateMapOf<Long, Rect>() }
    LaunchedEffect(workspace.allocations) {
        val activeIds = workspace.allocations.mapTo(mutableSetOf()) { it.categoryId }
        bounds.keys.retainAll(activeIds)
        if (from !in activeIds) from = null
        if (to !in activeIds) to = null
    }
    var pointer by remember { mutableStateOf(Offset.Zero) }
    BudgetPanel {
        Text(stringResource(R.string.budget_transfer_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.budget_total_budget_value, money(workspace.allocations.sumOf { it.limit })))
        Text(
            stringResource(R.string.budget_transfer_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    workspace.allocations.forEach { allocation ->
        val displayName = localizedCategoryName(allocation.name)
        Card(Modifier.fillMaxWidth().onGloballyPositioned { bounds[allocation.categoryId] = it.boundsInRoot() }
            .pointerInput(allocation.categoryId, busy) {
                detectDragGesturesAfterLongPress(onDragStart = { position ->
                    if (!busy) { dragging = allocation.categoryId; pointer = (bounds[allocation.categoryId]?.topLeft ?: Offset.Zero) + position }
                }, onDrag = { change, delta -> change.consume(); pointer += delta }, onDragCancel = { dragging = null }, onDragEnd = {
                    val target = bounds.entries.firstOrNull { it.key != dragging && it.value.contains(pointer) }?.key
                    if (target != null && dragging != null) { from = dragging; to = target }
                    dragging = null
                })
            }) { Column(Modifier.padding(12.dp)) {
            Text(if (dragging == allocation.categoryId) stringResource(R.string.budget_transfer_dragging, displayName) else displayName)
            Text(stringResource(R.string.budget_unspent_value, money((allocation.limit - spending.filter { it.categoryId == allocation.categoryId }.sumOf { it.amount }).coerceAtLeast(0))))
            Row {
                TextButton(onClick = { from = allocation.categoryId }) { Text(stringResource(R.string.budget_transfer_source)) }
                TextButton(onClick = { to = allocation.categoryId }) { Text(stringResource(R.string.budget_transfer_target)) }
            }
        } }
    }
    val notSelected = stringResource(R.string.budget_not_selected)
    val fromName = workspace.allocations.find { it.categoryId == from }?.let { localizedCategoryName(it.name) } ?: notSelected
    val toName = workspace.allocations.find { it.categoryId == to }?.let { localizedCategoryName(it.name) } ?: notSelected
    Text(stringResource(R.string.budget_transfer_from_to, fromName, toName))
    AmountField(stringResource(R.string.budget_transfer_amount_label), value, currency) { value = it }
    Button(
        onClick = {
            runCatching {
                onTransfer(from ?: error(selectSourceError), to ?: error(selectTargetError), amount(value))
            }.onFailure { error ->
                val text = when (error) {
                    is AmountRangeException -> resources.getString(R.string.budget_amount_range_error, error.maxAmount)
                    else -> error.message ?: resources.getString(R.string.budget_invalid_data)
                }
                onError(text)
            }
        },
        enabled = !busy,
    ) { Text(stringResource(R.string.budget_transfer_action)) }
    Text(stringResource(R.string.budget_history_title), style = MaterialTheme.typography.titleMedium)
    workspace.history.asReversed().forEach { row ->
        val historyFrom = workspace.allocations.find { it.categoryId == row.from }?.let { localizedCategoryName(it.name) }.orEmpty()
        val historyTo = workspace.allocations.find { it.categoryId == row.to }?.let { localizedCategoryName(it.name) }.orEmpty()
        Text("${row.date}: $historyFrom → $historyTo: ${money(row.amount)}")
    }
}

@Composable
internal fun SpendingCharts(
    budgetPeriod: BudgetPeriod,
    expenses: List<Spending>,
    today: LocalDate,
    currency: CurrencyOption,
    categories: Map<Long, Category>,
) {
    fun money(value: Long) = MoneyFormatter.format(value, currency)
    var mode by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.from(today)
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val period = when (mode) {
        1 -> BudgetPeriod(monday, monday.plusDays(6))
        2 -> BudgetPeriod(month.atDay(1), month.atEndOfMonth())
        3 -> BudgetPeriod(today.withDayOfYear(1), today.withDayOfYear(today.lengthOfYear()))
        else -> budgetPeriod
    }
    val spending = remember(expenses, period, today) {
        expenses.filter { period.contains(it.date) && !it.date.isAfter(today) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            stringResource(R.string.budget_chart_mode_period),
            stringResource(R.string.budget_chart_mode_week),
            stringResource(R.string.budget_chart_mode_month),
            stringResource(R.string.budget_chart_mode_year),
        ).forEachIndexed { index, label ->
            FilterChip(selected = mode == index, onClick = { mode = index }, label = { Text(label) })
        }
    }
    var selected by rememberSaveable { mutableStateOf<Long?>(null) }
    val totals = remember(spending) { BudgetEngine.categoryTotals(spending).entries.filter { it.value > 0 } }
    val activeCategory = selected?.takeIf { id -> totals.any { it.key == id } }
    LaunchedEffect(activeCategory) { selected = activeCategory }
    val names = remember(spending) { spending.associate { it.categoryId to it.name } }
    @Composable
    fun categoryName(id: Long): String = localizedCategoryName(categories[id]?.name ?: names[id].orEmpty())
    val financeColors = MaterialTheme.financeColors
    val chartColors = listOf(
        financeColors.budgetOk,
        financeColors.budgetWarn,
        MaterialTheme.colorScheme.tertiary,
        financeColors.budgetBad,
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.primary,
    )
    val tints = totals.mapIndexed { index, (id, _) ->
        categories[id]?.let { Color(it.colorHex) } ?: chartColors[index % chartColors.size]
    }
    val total = totals.sumOf { it.value }
    BudgetHero(stringResource(R.string.budget_total_spending_period, period.start.toString(), period.end.toString()), money(total))
    val filtered = spending.filter { activeCategory == null || it.categoryId == activeCategory }
    val dailyTotals = BudgetEngine.dailyTotals(period, filtered)
    val accessibleCategory = activeCategory?.let { categoryName(it) }
        ?: stringResource(R.string.budget_accessible_all_categories)
    val accessibleTotal = money(filtered.sumOf { it.amount })
    val accessibleSummary = stringResource(
        if (total == 0L) R.string.budget_accessible_summary_empty else R.string.budget_accessible_summary,
        period.start,
        period.end,
        accessibleCategory,
        accessibleTotal,
    )
    val expandedAnnouncement = stringResource(R.string.budget_accessible_expanded)
    val collapsedAnnouncement = stringResource(R.string.budget_accessible_collapsed)
    var dailyExpanded by rememberSaveable(mode, activeCategory, period.start, period.end) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = accessibleSummary },
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.budget_accessible_summary_title), style = MaterialTheme.typography.titleMedium)
            Text("${period.start} – ${period.end} · $accessibleCategory")
            Text(if (total == 0L) stringResource(R.string.budget_accessible_empty_period) else accessibleTotal)
            TextButton(
                onClick = { dailyExpanded = !dailyExpanded },
                modifier = Modifier.heightIn(min = 48.dp).semantics {
                    role = Role.Button
                    stateDescription = if (dailyExpanded) expandedAnnouncement else collapsedAnnouncement
                },
            ) { Text(stringResource(if (dailyExpanded) R.string.budget_accessible_collapse else R.string.budget_accessible_expand)) }
            val disclosureAnimationsEnabled = ValueAnimator.areAnimatorsEnabled()
            val disclosureEnter = if (disclosureAnimationsEnabled) {
                fadeIn(tween(WalletMotion.DURATION_SHORT)) + expandVertically(tween(WalletMotion.DURATION_SHORT))
            } else EnterTransition.None
            val disclosureExit = if (disclosureAnimationsEnabled) {
                fadeOut(tween(WalletMotion.DURATION_SHORT)) + shrinkVertically(tween(WalletMotion.DURATION_SHORT))
            } else ExitTransition.None
            androidx.compose.animation.AnimatedVisibility(
                visible = dailyExpanded,
                enter = disclosureEnter,
                exit = disclosureExit,
            ) {
                if (total == 0L) {
                    Text(stringResource(R.string.budget_accessible_empty_daily))
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(dailyTotals, key = { it.first.toString() }) { (date, value) ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                    .semantics { contentDescription = "$date, ${money(value)}" },
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(date.toString())
                                Text(money(value), fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
    if (total == 0L) return
    Text(stringResource(R.string.budget_spending_breakdown), style = MaterialTheme.typography.titleMedium)
    Canvas(Modifier.fillMaxWidth().height(220.dp).pointerInput(totals) {
        detectTapGestures { point ->
            val center = Offset(size.width / 2f, size.height / 2f)
            val distance = (point - center).getDistance()
            val radius = minOf(size.width, size.height) * .37f
            if (distance in radius * .70f..radius * 1.30f) {
                val degrees = ((Math.toDegrees(atan2((point.y - center.y).toDouble(), (point.x - center.x).toDouble())) + 450) % 360).toFloat()
                var boundary = 0f
                (totals.firstOrNull { boundary += it.value.toFloat() / total * 360f; degrees < boundary } ?: totals.lastOrNull())
                    ?.let { selected = if (selected == it.key) null else it.key }
            }
        }
    }) {
        val diameter = size.minDimension * .74f
        val topLeft = Offset((size.width - diameter) / 2, (size.height - diameter) / 2)
        var start = -90f
        totals.forEachIndexed { index, entry ->
            val sweep = entry.value.toFloat() / total * 360
            drawArc(tints[index], start, sweep, false, topLeft, androidx.compose.ui.geometry.Size(diameter, diameter), style = Stroke(width = diameter * .22f))
            start += sweep
        }
    }
    totals.forEachIndexed { index, entry -> Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).background(tints[index], RoundedCornerShape(3.dp)))
        FilterChip(activeCategory == entry.key, { selected = if (activeCategory == entry.key) null else entry.key }, label = { Text("${categoryName(entry.key)}: ${money(entry.value)}") }, modifier = Modifier.padding(start = 8.dp))
    } }
    Text("$accessibleCategory • ${money(filtered.sumOf { it.amount })}")
    Text(stringResource(R.string.budget_spending_over_time), style = MaterialTheme.typography.titleMedium)
    val bars = remember(mode, dailyTotals) {
        when (mode) {
            1 -> dailyTotals.chunked(1)
            3 -> dailyTotals.groupBy { YearMonth.from(it.first) }.values.toList()
            else -> dailyTotals.chunked(7)
        }
    }
    val stackedBars = remember(bars, totals, filtered) {
        val byDateAndCat = HashMap<LocalDate, HashMap<Long, Long>>()
        for (item in filtered) {
            val catMap = byDateAndCat.getOrPut(item.date) { HashMap() }
            catMap[item.categoryId] = (catMap[item.categoryId] ?: 0L) + item.amount
        }
        bars.map { week ->
            totals.mapIndexedNotNull { colorIndex, entry ->
                var sum = 0L
                for ((date, _) in week) {
                    sum += byDateAndCat[date]?.get(entry.key) ?: 0L
                }
                if (sum > 0L) colorIndex to sum else null
            }
        }
    }
    val maxWeek = remember(bars) { bars.maxOfOrNull { week -> week.sumOf { it.second } }?.coerceAtLeast(1L) ?: 1L }
    if (bars.isNotEmpty()) {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val bar = size.width / stackedBars.size
            stackedBars.forEachIndexed { index, segments ->
                var bottom = size.height
                segments.forEach { (colorIndex, sum) ->
                    val height = sum.toFloat() / maxWeek * size.height
                    drawRect(tints[colorIndex], Offset(index * bar + 2, bottom - height), androidx.compose.ui.geometry.Size((bar - 4).coerceAtLeast(1f), height))
                    bottom -= height
                }
            }
        }
    }
    Text(stringResource(R.string.budget_highest_bar, money(maxWeek)), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.budget_daily_spending_trend))
    val days = dailyTotals
    val maxDay = days.maxOfOrNull { it.second }?.coerceAtLeast(1L) ?: 1L
    val trendColor = tints.getOrNull(totals.indexOfFirst { it.key == activeCategory }) ?: chartColors.first()
    if (days.isNotEmpty()) {
        Canvas(Modifier.fillMaxWidth().height(150.dp)) {
            val path = Path()
            days.forEachIndexed { index, day ->
                val x = index.toFloat() / (days.size - 1).coerceAtLeast(1) * size.width
                val y = size.height - day.second.toFloat() / maxDay * (size.height - 4)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                drawCircle(trendColor, 3f, Offset(x, y))
            }
            drawPath(path, trendColor, style = Stroke(3f))
        }
    }
    Text(stringResource(R.string.budget_trend_peak, period.start.toString(), period.end.toString(), money(maxDay)), style = MaterialTheme.typography.bodySmall)
    Text(stringResource(R.string.budget_detailed_transactions), style = MaterialTheme.typography.titleMedium)
    filtered.sortedByDescending { it.date }.take(50).forEach { Text("${it.date} • ${categoryName(it.categoryId)} • ${money(it.amount)}") }
    if (filtered.size > 50) Text(stringResource(R.string.budget_showing_partial_transactions, filtered.size))
}
