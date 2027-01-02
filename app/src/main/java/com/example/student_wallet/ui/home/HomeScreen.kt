package com.example.student_wallet.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.R
import com.example.student_wallet.core.domain.budget.MonthlyBudget
import com.example.student_wallet.core.domain.budget.WalletDay
import com.example.student_wallet.core.domain.budget.observeCurrentMonthlyBudget
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.domain.budget.observePostedTransactions
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import com.example.student_wallet.core.ui.components.BalanceCard
import com.example.student_wallet.core.ui.components.WalletLogo
import com.example.student_wallet.core.ui.locale.LocalAppLanguage
import com.example.student_wallet.core.ui.locale.LocalAppLocale
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.security.widget.WidgetSummaryCalculator
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val vietLocale = Locale.forLanguageTag("vi-VN")
private val headingDateFormat = DateTimeFormatter.ofPattern("EEEE, d 'tháng' M", vietLocale)
private val shortDateFormat = DateTimeFormatter.ofPattern("dd/MM")
private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun HomeScreen(
    onOpenScanner: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenGroup: () -> Unit,
    onOpenBudget: () -> Unit,
    onOpenTransaction: () -> Unit,
    modifier: Modifier = Modifier,
    currency: CurrencyOption = CurrencyOption.VND,
    onOpenSecurity: () -> Unit = {},
    onWallets: () -> Unit = {},
    onOpenTransactionDetail: (Long) -> Unit = { onOpenTransaction() },
) {
    val transactionRepository: TransactionRepository = koinInject()
    val budgetRepository: BudgetRepository = koinInject()
    val savingRepository: SavingGoalRepository = koinInject()
    val monthlyBudget by remember(budgetRepository) { budgetRepository.observeCurrentMonthlyBudget() }
        .collectAsStateWithLifecycle(MonthlyBudget(WalletDay(LocalDate.now(), ZoneId.systemDefault()), null))
    val goals by remember(savingRepository) { savingRepository.observeGoals() }
        .collectAsStateWithLifecycle(emptyList())
    val transactions by remember(transactionRepository) { transactionRepository.observePostedTransactions() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val categories by remember(transactionRepository) { transactionRepository.observeCategories() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val categoryColors = remember(categories) { categories.associate { it.id to it.colorHex } }

    val balanceOffset by remember(transactionRepository) { transactionRepository.observeBalanceOffset() }
        .collectAsStateWithLifecycle(0L)
    HomeScreenContent(
        onWallets = onWallets,
        balanceOffset = balanceOffset,
        transactions = transactions,
        monthlyBudget = monthlyBudget,
        goals = goals,
        categoryColors = categoryColors,
        currency = currency,
        onOpenScanner = onOpenScanner,
        onOpenQrScanner = onOpenQrScanner,
        onOpenGroup = onOpenGroup,
        onOpenBudget = onOpenBudget,
        onOpenTransaction = onOpenTransaction,
        onOpenTransactionDetail = onOpenTransactionDetail,
        onOpenSecurity = onOpenSecurity,
        modifier = modifier,
    )
}

@Composable
private fun HomeScreenContent(
    transactions: List<Transaction>,
    currency: CurrencyOption,
    onOpenScanner: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenGroup: () -> Unit,
    onOpenBudget: () -> Unit,
    onOpenTransaction: () -> Unit,
    onOpenSecurity: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenTransactionDetail: (Long) -> Unit = { onOpenTransaction() },
    categoryColors: Map<Long, Long> = emptyMap(),
    monthlyBudget: MonthlyBudget = MonthlyBudget(WalletDay(LocalDate.now(), ZoneId.systemDefault()), null),
    goals: List<WalletSavingGoal> = emptyList(),
    balanceOffset: Long = 0,
    onWallets: (() -> Unit)? = null,
) {
    val colors = homeColors()
    val (today, zone) = monthlyBudget.day
    val uncategorizedLabel = stringResource(R.string.home_category_uncategorized)
    val otherCategoriesLabel = stringResource(R.string.home_category_other)
    val totalSaved = remember(goals) { goals.sumOf { it.saved } }
    val computed by produceState(
        initialValue = HomeComputedState(
            summary = WidgetSummaryCalculator.compute(
                transactions = emptyList(),
                settings = UserSettings(currency = currency),
                monthlyBudgetOverride = monthlyBudget.limit,
                today = today,
                zoneId = zone,
                totalSaved = totalSaved,
                balanceOffset = balanceOffset,
            ),
            spending = emptyList(),
            recentItems = emptyList(),
        ),
        transactions,
        currency,
        monthlyBudget,
        totalSaved,
        balanceOffset,
        categoryColors,
        today,
        zone,
        uncategorizedLabel,
        otherCategoriesLabel,
    ) {
        value = withContext(Dispatchers.Default) {
            val summary = WidgetSummaryCalculator.compute(
                transactions = transactions,
                settings = UserSettings(currency = currency),
                monthlyBudgetOverride = monthlyBudget.limit,
                today = today,
                zoneId = zone,
                totalSaved = totalSaved,
                balanceOffset = balanceOffset,
            )
            val spending = monthlyHomeSpending(transactions, today, zone, uncategorizedLabel, otherCategoriesLabel)
            val recentItems = recentHomeTransactions(transactions, today, zone)
                .map { transaction ->
                    val dateTime = Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(zone)
                    val timeLabel = if (dateTime.toLocalDate() == today) {
                        timeFormat.format(dateTime)
                    } else {
                        shortDateFormat.format(dateTime)
                    }
                    HomeTxItem(
                        id = transaction.id,
                        category = transaction.categoryName,
                        title = transaction.note.ifBlank { transaction.categoryName },
                        timeLabel = timeLabel,
                        amount = transaction.amount,
                        isIncome = transaction.type == TransactionType.INCOME,
                        categoryColorHex = categoryColors[transaction.categoryId],
                    )
                }
            HomeComputedState(summary, spending, recentItems)
        }
    }
    val hidden = androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
    val summary = computed.summary
    val spending = computed.spending
    val recentItems = computed.recentItems
    LazyColumn(
        modifier = modifier.fillMaxSize().background(colors.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 76.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            HomeGreeting(today, colors, onOpenSecurity)
        }
        item {
            BalanceCard(
                balance = summary.currentBalance,
                initialHidden = hidden.value,
                onHiddenChange = { hidden.value = it },
                monthlyIncome = summary.monthIncome,
                monthlyExpense = summary.monthExpense,
                periodLabel = stringResource(R.string.home_balance_period, today.monthValue),
                currency = currency,
            )
        }
        if (onWallets != null) item {
            com.example.student_wallet.feature.transaction.wallet.HomeWallets(currency, hidden.value, onWallets)
        }
        item {
            HomeShortcuts(colors, onOpenScanner, onOpenQrScanner, onOpenGroup, onOpenBudget)
        }
        item {
            Column {
                HomeSectionLabel(
                    stringResource(R.string.home_recent_transactions),
                    stringResource(R.string.home_see_all),
                    colors,
                    onOpenTransaction,
                )
                HomeRecentTransactions(recentItems, currency, colors, onOpenTransaction, onOpenTransactionDetail)
            }
        }
        item {
            Column {
                HomeSectionLabel(
                    stringResource(R.string.home_monthly_budget),
                    stringResource(R.string.home_details),
                    colors,
                    onOpenBudget,
                )
                HomeBudgetPanel(
                    spent = summary.monthExpense,
                    limit = summary.budgetLimit,
                    isReferenceBudget = summary.isReferenceBudget,
                    spending = spending,
                    categoryColors = categoryColors,
                    currency = currency,
                    colors = colors,
                )
            }
        }
        item {
            HomeSavingsGoal(
                goal = goals.firstOrNull(),
                currency = currency,
                colors = colors,
                onOpenBudget = onOpenBudget,
            )
        }
    }
}

private data class HomeComputedState(
    val summary: com.example.student_wallet.feature.security.widget.WidgetSummary,
    val spending: List<HomeSpendingCategory>,
    val recentItems: List<HomeTxItem>,
)

internal data class HomeSpendingCategory(val id: Long?, val label: String, val amount: Long)

internal fun recentHomeTransactions(
    transactions: List<Transaction>,
    today: LocalDate,
    zone: ZoneId,
    limit: Int = 3,
): List<Transaction> {
    if (limit <= 0) return emptyList()
    val endOfTodayExclusive = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val top = ArrayList<Transaction>(limit)
    for (tx in transactions) {
        if (tx.isDeleted || tx.timestampEpochMillis >= endOfTodayExclusive) continue
        var insertAt = top.size
        for (i in top.indices) {
            if (tx.timestampEpochMillis > top[i].timestampEpochMillis) {
                insertAt = i
                break
            }
        }
        if (insertAt < limit) {
            if (top.size == limit) top.removeAt(limit - 1)
            top.add(insertAt, tx)
        }
    }
    return top
}

internal fun monthlyHomeSpending(
    transactions: List<Transaction>,
    today: LocalDate,
    zone: ZoneId,
    uncategorizedLabel: String = "Chưa phân loại",
    otherCategoriesLabel: String = "Danh mục khác",
): List<HomeSpendingCategory> {
    val month = YearMonth.from(today)
    val start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val ranked = transactions.asSequence()
        .filter { !it.isDeleted && it.type == TransactionType.EXPENSE && it.timestampEpochMillis in start..<end }
        .groupBy { it.categoryId }
        .map { (id, entries) ->
            HomeSpendingCategory(id, entries.first().categoryName.ifBlank { uncategorizedLabel }, entries.sumOf { it.amount })
        }
        .filter { it.amount > 0L }
        .sortedWith(compareByDescending<HomeSpendingCategory> { it.amount }.thenBy { it.id })

    return if (ranked.size <= 4) ranked else ranked.take(3) +
        HomeSpendingCategory(null, otherCategoriesLabel, ranked.drop(3).sumOf { it.amount })
}

@Composable
private fun HomeGreeting(today: LocalDate, colors: HomeColors, onOpenSecurity: () -> Unit) {
    val activeLocale = LocalAppLocale.current
    val activeLanguage = LocalAppLanguage.current
    val formattedDate = remember(today, activeLocale, activeLanguage) {
        val formatter = when (activeLanguage) {
            AppLanguage.VI -> headingDateFormat
            AppLanguage.JA, AppLanguage.ZH_CN -> DateTimeFormatter.ofPattern("M月d日 (E)", activeLocale)
            AppLanguage.KO -> DateTimeFormatter.ofPattern("M월 d일 (E)", activeLocale)
            else -> DateTimeFormatter.ofPattern("EEEE, d MMM", activeLocale)
        }
        formatter.format(today).replaceFirstChar { it.titlecase(activeLocale) }
    }
    val openSettingsDesc = stringResource(R.string.home_open_settings)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                formattedDate,
                color = colors.muted,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                stringResource(R.string.home_greeting),
                modifier = Modifier.semantics { heading() },
                color = colors.ink,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        IconButton(
            onClick = onOpenSecurity,
            modifier = Modifier.semantics { contentDescription = openSettingsDesc },
        ) { WalletLogo(Modifier.size(36.dp)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    val now = LocalDate.now().atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val sample = listOf(
        Transaction(
            id = 1L, amount = 172_000L, type = TransactionType.EXPENSE, categoryId = 1L,
            categoryName = "Ăn uống", categoryEmoji = "🍜", note = "Cơm trưa căn tin",
            paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now,
        ),
        Transaction(
            id = 2L, amount = 1_800_000L, type = TransactionType.INCOME, categoryId = 7L,
            categoryName = "Thu nhập", categoryEmoji = "💸", note = "Lương làm thêm",
            paymentMethod = PaymentMethod.BANK_TRANSFER, timestampEpochMillis = now - 8_400_000L,
        ),
        Transaction(
            id = 3L, amount = 87_000L, type = TransactionType.EXPENSE, categoryId = 3L,
            categoryName = "Di chuyển", categoryEmoji = "🚌", note = "Vé xe buýt",
            paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now - 3_600_000L,
        ),
        Transaction(
            id = 4L, amount = 38_000L, type = TransactionType.EXPENSE, categoryId = 4L,
            categoryName = "Cà phê", categoryEmoji = "☕", note = "Cà phê cùng bạn",
            paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now - 7_200_000L,
        ),
    )
    Student_walletTheme {
        HomeScreenContent(
            transactions = sample,
            categoryColors = mapOf(1L to 0xFF00654CL, 3L to 0xFF3A7495L, 4L to 0xFF9B731FL),
            currency = CurrencyOption.VND,
            onOpenScanner = {},
            onOpenQrScanner = {},
            onOpenGroup = {},
            onOpenBudget = {},
            onOpenTransaction = {},
            onOpenSecurity = {},
        )
    }
}
