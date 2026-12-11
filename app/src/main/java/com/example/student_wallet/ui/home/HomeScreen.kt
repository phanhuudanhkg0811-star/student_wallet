package com.example.student_wallet.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.core.ui.components.BalanceCard
import com.example.student_wallet.core.ui.components.BudgetProgressBar
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.components.QuickActionTile
import com.example.student_wallet.core.ui.components.SectionHeader
import com.example.student_wallet.core.ui.components.TransactionRow
import com.example.student_wallet.core.ui.motion.AnimatedCircularScoreRing
import com.example.student_wallet.core.ui.motion.AnimatedEntrance
import com.example.student_wallet.core.ui.motion.pressScaleClickable
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private data class HomeTxItem(
    val emoji: String,
    val title: String,
    val subtitle: String,
    val amount: Long,
    val isIncome: Boolean,
)

private val shortDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM")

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
    onAddTransaction: () -> Unit = onOpenTransaction,
) {
    val transactionRepository: TransactionRepository = koinInject()
    val transactions by transactionRepository.observeTransactions()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    HomeScreenContent(
        transactions = transactions,
        currency = currency,
        onOpenScanner = onOpenScanner,
        onOpenQrScanner = onOpenQrScanner,
        onOpenGroup = onOpenGroup,
        onOpenBudget = onOpenBudget,
        onOpenTransaction = onOpenTransaction,
        onOpenSecurity = onOpenSecurity,
        onAddTransaction = onAddTransaction,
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
    onAddTransaction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val finance = MaterialTheme.financeColors
    val zoneId = remember { ZoneId.systemDefault() }
    val currentMonth = remember { YearMonth.now(zoneId) }
    val today = remember { LocalDate.now(zoneId) }

    val activeTransactions = remember(transactions) {
        transactions.filter { !it.isDeleted }.sortedByDescending { it.timestampEpochMillis }
    }

    val totalBalance = remember(activeTransactions) {
        activeTransactions.sumOf { tx ->
            if (tx.type == TransactionType.INCOME) tx.amount else -tx.amount
        }
    }

    val monthlyIncome = remember(activeTransactions, currentMonth) {
        activeTransactions
            .filter { tx ->
                tx.type == TransactionType.INCOME &&
                    YearMonth.from(Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zoneId)) == currentMonth
            }
            .sumOf { it.amount }
    }

    val monthlyExpense = remember(activeTransactions, currentMonth) {
        activeTransactions
            .filter { tx ->
                tx.type == TransactionType.EXPENSE &&
                    YearMonth.from(Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zoneId)) == currentMonth
            }
            .sumOf { it.amount }
    }

    val recentItems = remember(activeTransactions, today) {
        activeTransactions.take(5).map { tx ->
            val txDate = Instant.ofEpochMilli(tx.timestampEpochMillis).atZone(zoneId).toLocalDate()
            val dayLabel = when (txDate) {
                today -> "Hôm nay"
                today.minusDays(1) -> "Hôm qua"
                else -> txDate.format(shortDayFormatter)
            }
            val methodLabel = when (tx.paymentMethod) {
                PaymentMethod.CASH -> "Tiền mặt"
                PaymentMethod.MOMO -> "MoMo"
                PaymentMethod.BANK_TRANSFER -> "Chuyển khoản"
                PaymentMethod.OTHER -> "Khác"
            }
            HomeTxItem(
                emoji = tx.categoryEmoji.ifBlank { if (tx.type == TransactionType.INCOME) "💸" else "🧾" },
                title = tx.note.ifBlank { tx.categoryName },
                subtitle = "${tx.categoryName} · $methodLabel · $dayLabel",
                amount = tx.amount,
                isIncome = tx.type == TransactionType.INCOME,
            )
        }
    }

    val daysRemaining = (currentMonth.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)
    val safeDailySpend = if (totalBalance > 0L) totalBalance / daysRemaining else 118_000L

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            AnimatedEntrance(index = 0) {
                TopGreetingBar(
                    isHealthy = totalBalance >= 0L,
                    onAvatarClick = onOpenSecurity,
                )
            }
        }

        item {
            AnimatedEntrance(index = 1) {
                BalanceCard(
                    balance = totalBalance,
                    monthlyIncome = monthlyIncome,
                    monthlyExpense = monthlyExpense,
                    periodLabel = "Tổng số dư · Tháng ${currentMonth.monthValue}",
                    currency = currency,
                )
            }
        }

        item {
            AnimatedEntrance(index = 2) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(title = "Lối tắt nhanh")
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        QuickActionTile(
                            label = "Quét hóa đơn",
                            icon = Icons.Filled.DocumentScanner,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onClick = onOpenScanner,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            label = "Quét QR",
                            icon = Icons.Filled.QrCodeScanner,
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            onClick = onOpenQrScanner,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            label = "Chia nhóm",
                            icon = Icons.Filled.Groups,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = onOpenGroup,
                            modifier = Modifier.weight(1f),
                        )
                        QuickActionTile(
                            label = "Hũ tiết kiệm",
                            icon = Icons.Filled.Savings,
                            containerColor = finance.piggyActionContainer,
                            contentColor = finance.onPiggyActionContainer,
                            onClick = onOpenBudget,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        item {
            AnimatedEntrance(index = 3) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Giao dịch gần đây",
                        actionText = "Xem tất cả",
                        onActionClick = onOpenTransaction,
                    )
                    FinoraCard(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp),
                    ) {
                        if (recentItems.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                                Text(
                                    text = "Chưa có giao dịch nào",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "Ghi khoản thu/chi đầu tiên hoặc quét hóa đơn để theo dõi số dư tự động.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                FilledTonalButton(
                                    onClick = onAddTransaction,
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Thêm giao dịch")
                                }
                            }
                        } else {
                            recentItems.forEachIndexed { index, tx ->
                                TransactionRow(
                                    emoji = tx.emoji,
                                    title = tx.title,
                                    subtitle = tx.subtitle,
                                    amount = tx.amount,
                                    isIncome = tx.isIncome,
                                    currency = currency,
                                    onClick = onOpenTransaction,
                                )
                                if (index < recentItems.lastIndex) {
                                    HorizontalDivider(
                                        color = finance.cardBorder,
                                        thickness = 0.8.dp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            AnimatedEntrance(index = 4) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Ngân sách tháng này",
                        actionText = "Chi tiết",
                        onActionClick = onOpenBudget,
                    )
                    FinoraCard(onClick = onOpenBudget) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom,
                        ) {
                            Column {
                                Text(
                                    text = "Có thể chi an toàn mỗi ngày",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = MoneyFormatter.format(safeDailySpend, currency),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(99.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "Còn $daysRemaining ngày",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }

                        // TODO: gắn BudgetRepository khi teammate merge module :feature:budget
                        BudgetProgressBar(
                            title = "🍜 Ăn uống",
                            spentLabel = "1.100k / 2.000k",
                            spent = 1_100_000L,
                            limit = 2_000_000L,
                        )
                        BudgetProgressBar(
                            title = "🏠 Tiền trọ & điện nước",
                            spentLabel = "1.150k / 1.500k",
                            spent = 1_150_000L,
                            limit = 1_500_000L,
                        )
                        BudgetProgressBar(
                            title = "🎮 Giải trí",
                            spentLabel = "420k / 400k",
                            spent = 420_000L,
                            limit = 400_000L,
                        )
                    }
                }
            }
        }

        item {
            AnimatedEntrance(index = 5) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader(
                        title = "Mục tiêu tiết kiệm",
                        actionText = "Quản lý",
                        onActionClick = onOpenBudget,
                    )
                    FinoraCard(onClick = onOpenBudget) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AnimatedCircularScoreRing(
                                progress = 0.68f,
                                displayValue = 68,
                                size = 64.dp,
                                strokeWidth = 7.dp,
                                activeColor = MaterialTheme.colorScheme.primary,
                                activeAccentColor = finance.budgetOk,
                                valueTextStyle = MaterialTheme.typography.titleSmall.copy(
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = "💻 Mua laptop mới",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "${MoneyFormatter.format(6_800_000L, currency)} / ${MoneyFormatter.format(10_000_000L, currency)}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = "Dự kiến đạt mục tiêu: 15/02",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TopGreetingBar(
    isHealthy: Boolean,
    onAvatarClick: () -> Unit,
) {
    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Chào buổi sáng 👋"
            in 12..17 -> "Chào buổi chiều ☀️"
            else -> "Chào buổi tối 🌙"
        }
    }
    val finance = MaterialTheme.financeColors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Text(
                text = greeting,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = if (isHealthy) "StudentWallet · Kiểm soát tốt" else "StudentWallet · Cần cân đối",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(
                            finance.heroBannerStart,
                            finance.heroBannerEnd,
                        ),
                    ),
                )
                .border(2.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape)
                .pressScaleClickable(pressedScale = 0.90f, onClick = onAvatarClick),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "SW",
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 14.sp,
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    val now = System.currentTimeMillis()
    val sample = listOf(
        Transaction(
            id = 1L,
            amount = 45_000L,
            type = TransactionType.EXPENSE,
            categoryId = 1L,
            categoryName = "Ăn uống",
            categoryEmoji = "🍜",
            note = "Bún bò Huế",
            paymentMethod = PaymentMethod.MOMO,
            timestampEpochMillis = now,
        ),
        Transaction(
            id = 2L,
            amount = 5_000_000L,
            type = TransactionType.INCOME,
            categoryId = 2L,
            categoryName = "Trợ cấp",
            categoryEmoji = "💸",
            note = "Trợ cấp gia đình",
            paymentMethod = PaymentMethod.BANK_TRANSFER,
            timestampEpochMillis = now - 86_400_000L,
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
            onAddTransaction = {},
        )
    }
}
