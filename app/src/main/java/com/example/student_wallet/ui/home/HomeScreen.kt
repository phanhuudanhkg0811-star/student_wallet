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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.budget.MonthlyBudget
import com.example.student_wallet.core.domain.budget.WalletDay
import com.example.student_wallet.core.domain.budget.observeCurrentMonthlyBudget
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.repository.BudgetRepository
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.model.UserSettings
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.ui.components.BalanceCard
import com.example.student_wallet.core.ui.components.WalletLogo
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.security.widget.WidgetSummaryCalculator
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDate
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
) {
    val transactionRepository: TransactionRepository = koinInject()
    val budgetRepository: BudgetRepository = koinInject()
    val savingRepository: SavingGoalRepository = koinInject()
    val monthlyBudget by remember(budgetRepository) { budgetRepository.observeCurrentMonthlyBudget() }
        .collectAsStateWithLifecycle(MonthlyBudget(WalletDay(LocalDate.now(), ZoneId.systemDefault()), null))
    val goals by remember(savingRepository) { savingRepository.observeGoals() }
        .collectAsStateWithLifecycle(emptyList())
    val transactions by transactionRepository.observeTransactions()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    HomeScreenContent(
        transactions = transactions,
        monthlyBudget = monthlyBudget,
        goals = goals,
        currency = currency,
        onOpenScanner = onOpenScanner,
        onOpenQrScanner = onOpenQrScanner,
        onOpenGroup = onOpenGroup,
        onOpenBudget = onOpenBudget,
        onOpenTransaction = onOpenTransaction,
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
    monthlyBudget: MonthlyBudget = MonthlyBudget(WalletDay(LocalDate.now(), ZoneId.systemDefault()), null),
    goals: List<WalletSavingGoal> = emptyList(),
) {
    val colors = homeColors()
    val (today, zone) = monthlyBudget.day
    val totalSaved = goals.sumOf { it.saved }
    val summary = remember(transactions, currency, monthlyBudget, totalSaved) {
        WidgetSummaryCalculator.compute(
            transactions, UserSettings(currency = currency), monthlyBudgetOverride = monthlyBudget.limit,
            today = today, zoneId = zone, totalSaved = totalSaved,
        )
    }

    val recentItems = remember(transactions, today, zone) {
        transactions.asSequence()
            .filterNot { it.isDeleted }
            .sortedByDescending { it.timestampEpochMillis }
            .take(3)
            .map { transaction ->
                val dateTime = Instant.ofEpochMilli(transaction.timestampEpochMillis).atZone(zone)
                val timeLabel = if (dateTime.toLocalDate() == today) {
                    timeFormat.format(dateTime)
                } else {
                    shortDateFormat.format(dateTime)
                }
                HomeTxItem(
                    category = transaction.categoryName,
                    title = transaction.note.ifBlank { transaction.categoryName },
                    timeLabel = timeLabel,
                    amount = transaction.amount,
                    isIncome = transaction.type == TransactionType.INCOME,
                )
            }
            .toList()
    }
    val monthRemaining = (summary.budgetLimit - summary.monthExpense).coerceAtLeast(0L)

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
                monthlyIncome = summary.monthIncome,
                monthlyExpense = summary.monthExpense,
                periodLabel = "Số dư khả dụng · Tháng ${today.monthValue}",
                currency = currency,
            )
        }
        item {
            HomeShortcuts(colors, onOpenScanner, onOpenQrScanner, onOpenGroup, onOpenBudget)
        }
        item {
            Column {
                HomeSectionLabel("Giao dịch gần đây", "Xem tất cả", colors, onOpenTransaction)
                HomeRecentTransactions(recentItems, currency, colors, onOpenTransaction)
            }
        }
        item {
            Column {
                HomeSectionLabel("Ngân sách tháng", "Chi tiết", colors, onOpenBudget)
                HomeBudgetPanel(
                    remaining = monthRemaining,
                    limit = summary.budgetLimit,
                    isReferenceBudget = summary.isReferenceBudget,
                    progress = summary.budgetProgressFraction,
                    currency = currency,
                    colors = colors,
                )
            }
        }
        item {
            HomeSavingsGoal(goals.firstOrNull(), currency, colors, onOpenBudget)
        }
    }
}

@Composable
private fun HomeGreeting(today: LocalDate, colors: HomeColors, onOpenSecurity: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                headingDateFormat.format(today).replaceFirstChar { it.titlecase(vietLocale) },
                color = colors.muted,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Chào bạn!",
                modifier = Modifier.semantics { heading() },
                color = colors.ink,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.ExtraBold,
            )
        }
        IconButton(
            onClick = onOpenSecurity,
            modifier = Modifier.semantics { contentDescription = "Mở cài đặt" },
        ) { WalletLogo(Modifier.size(36.dp)) }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    val now = System.currentTimeMillis()
    val sample = listOf(
        Transaction(
            id = 1L, amount = 42_000L, type = TransactionType.EXPENSE, categoryId = 1L,
            categoryName = "Ăn uống", categoryEmoji = "🍜", note = "Cơm trưa căn tin",
            paymentMethod = PaymentMethod.CASH, timestampEpochMillis = now,
        ),
        Transaction(
            id = 2L, amount = 1_800_000L, type = TransactionType.INCOME, categoryId = 7L,
            categoryName = "Thu nhập", categoryEmoji = "💸", note = "Lương làm thêm",
            paymentMethod = PaymentMethod.BANK_TRANSFER, timestampEpochMillis = now - 8_400_000L,
        ),
    )
    Student_walletTheme {
        HomeScreenContent(
            transactions = sample,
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
