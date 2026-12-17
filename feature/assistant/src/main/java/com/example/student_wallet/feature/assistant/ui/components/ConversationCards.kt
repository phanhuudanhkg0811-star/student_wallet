package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.domain.PlanPreview
import com.example.student_wallet.feature.assistant.domain.BudgetPlanner
import com.example.student_wallet.feature.assistant.domain.answer.AnswerCard
import com.example.student_wallet.feature.assistant.ui.AssistantUiIntent
import kotlin.math.abs

@Composable
internal fun BatchCard(
    id: String, rows: List<Transaction>, currency: CurrencyOption, busy: Boolean,
    motion: Boolean, modifier: Modifier, send: (AssistantUiIntent) -> Unit,
) {
    var review by rememberSaveable(id) { mutableStateOf(false) }
    val missing = rows.indexOfFirst { it.categoryId <= 0 || it.amount <= 0 }
    val money = { amount: Long -> MoneyFormatter.format(amount, currency) }
    val summary = TransactionType.entries.mapNotNull { type ->
        val total = rows.filter { it.type == type }.sumOf { it.amount }
        if (total == 0L) null else (if (type == TransactionType.INCOME) "Thu " else "Chi ") + money(total)
    }.joinToString(" · ")
    Text(summary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    rows.forEachIndexed { index, row ->
        var visible by remember { mutableStateOf(!motion) }
        LaunchedEffect(motion) {
            if (motion) kotlinx.coroutines.delay((index.coerceAtMost(5) * 45).toLong())
            visible = true
        }
        val alpha by animateFloatAsState(if (visible || !motion) 1f else 0f, label = "draft row")
        Row(Modifier.fillMaxWidth().graphicsLayer { this.alpha = alpha }, verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(!busy) { send(AssistantUiIntent.EditRow(id, index)) }
                    .heightIn(min = 56.dp).padding(vertical = 8.dp),
            ) {
                Text("${index + 1}. ${row.note.ifBlank { row.categoryName }}", fontWeight = FontWeight.Medium)
                Text((if (row.type == TransactionType.INCOME) "+ " else "− ") + money(row.amount),
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text(row.categoryName.ifBlank { "Chọn danh mục" } + " · " + paymentLabel(row.paymentMethod),
                    style = MaterialTheme.typography.bodySmall)
                Text(formatDate(row.timestampEpochMillis), style = MaterialTheme.typography.bodySmall)
            }
            IconButton(enabled = !busy, onClick = { send(AssistantUiIntent.RemoveRow(id, index)) }) {
                Icon(Icons.Filled.Close, "Bỏ dòng ${index + 1}")
            }
        }
        HorizontalDivider()
    }
    Button(
        onClick = { if (missing >= 0) send(AssistantUiIntent.EditRow(id, missing)) else review = true },
        enabled = !busy, modifier = modifier.fillMaxWidth(),
    ) { Text(if (missing >= 0) "Bổ sung dòng ${missing + 1}" else "Kiểm tra & lưu ${rows.size} khoản") }
    if (review) AlertDialog(
        onDismissRequest = { review = false },
        title = { Text("Ghi ${rows.size} khoản vào sổ?") },
        text = { Text(summary) },
        confirmButton = { Button(onClick = { review = false; send(AssistantUiIntent.SaveBatch(id)) }) { Text("Lưu tất cả") } },
        dismissButton = { TextButton(onClick = { review = false }) { Text("Xem lại") } },
    )
}

@Composable
internal fun EvidenceCard(card: AnswerCard.Evidence, currency: CurrencyOption) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
        Text(if (expanded) "Thu gọn" else "Đối chiếu ${card.total} giao dịch")
    }
    if (expanded) {
        card.rows.forEach {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(it.note.ifBlank { it.categoryName }, style = MaterialTheme.typography.bodyMedium)
                    Text(formatDate(it.timestampEpochMillis), style = MaterialTheme.typography.bodySmall)
                }
                Text(MoneyFormatter.format(it.amount, currency), fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider()
        }
        if (card.total > card.rows.size) Text("Đang hiện ${card.rows.size} / ${card.total} khoản.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun AnalysisCard(card: AnswerCard.Analysis, currency: CurrencyOption) {
    Text(card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    val largest = card.rows.maxOfOrNull { abs(it.amount) }?.coerceAtLeast(1) ?: 1
    card.rows.forEach { metric ->
        Column(Modifier.fillMaxWidth().padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(metric.label, style = MaterialTheme.typography.bodyMedium)
            Text(MoneyFormatter.format(metric.amount, currency), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                color = if (metric.amount < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            LinearProgressIndicator(progress = { abs(metric.amount).toFloat() / largest }, modifier = Modifier.fillMaxWidth())
            if (metric.caption.isNotEmpty()) Text(metric.caption, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun PlanCard(
    id: String, preview: PlanPreview, currency: CurrencyOption, busy: Boolean, send: (AssistantUiIntent) -> Unit,
) {
    var editing by rememberSaveable(id) { mutableStateOf(false) }
    val money = { amount: Long -> MoneyFormatter.format(amount, currency) }
    val available = preview.plan.income - preview.saving
    Text("Tháng ${preview.plan.start.monthValue}/${preview.plan.start.year}", style = MaterialTheme.typography.titleMedium)
    Text("Thu ${money(preview.plan.income)} · Để dành ${money(preview.saving)}", style = MaterialTheme.typography.bodyMedium)
    val free = available - preview.fixed.values.sum()
    val flexibleCount = preview.limits.count { it.categoryId !in preview.fixed }
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("Linh hoạt mỗi ngày", style = MaterialTheme.typography.labelLarge)
            Text(money(free / preview.plan.start.lengthOfMonth()), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text("${money(free)} trong ${preview.plan.start.lengthOfMonth()} ngày", style = MaterialTheme.typography.bodySmall)
        }
    }
    val dominant = preview.limits.firstOrNull { it.categoryId !in preview.fixed && it.amount > available / 2 }
    if (dominant != null && preview.limits.size > 1 && !preview.existing && !preview.applied) {
        Text("${dominant.name} chiếm hơn nửa ngân sách. Nếu có khoản mua một lần, bạn có thể chia đều khi điều chỉnh.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 6.dp))
    }
    preview.limits.forEach { limit ->
        Text("${limit.name} · ${money(limit.amount)}", modifier = Modifier.padding(top = 9.dp))
        LinearProgressIndicator(progress = { limit.amount.toFloat() / available }, modifier = Modifier.fillMaxWidth())
        if (limit.categoryId in preview.fixed) Text("Đã khóa · Chi cố định", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        if (limit.categoryId in preview.recurring) Text("Mức chi ổn định 3 tháng", style = MaterialTheme.typography.labelSmall)
    }
    when {
        preview.applied -> Text("Đã áp dụng", modifier = Modifier.padding(top = 8.dp))
        preview.existing -> Text("Đã có kế hoạch cho kỳ này. Vào Ngân sách để điều chỉnh.", modifier = Modifier.padding(top = 8.dp))
        else -> Button(onClick = { editing = true }, enabled = !busy && preview.limits.isNotEmpty(),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp)) { Text("Điều chỉnh & áp dụng") }
    }
    if (editing) {
        var values by rememberSaveable(id) { mutableStateOf(preview.limits.map { it.amount.toString() }) }
        val amounts = values.map { it.toLongOrNull()?.takeIf { n -> n in 0..available } }
        val left = available - amounts.filterNotNull().sum()
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text("Ngân sách tháng tới") },
            text = {
                Column {
                    Text(if (left < 0) "Vượt ${money(-left)}" else "Còn phân bổ ${money(left)}")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = flexibleCount > 0, onClick = {
                            val split = BudgetPlanner.splitEvenly(free, flexibleCount).iterator()
                            values = preview.limits.map { (preview.fixed[it.categoryId] ?: split.next()).toString() }
                        }) { Text("Chia đều") }
                        TextButton(onClick = {
                            values = preview.limits.map { it.amount.toString() }
                        }) { Text("Đặt lại") }
                    }
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        preview.limits.forEachIndexed { index, limit ->
                            OutlinedTextField(
                                value = values[index],
                                readOnly = limit.categoryId in preview.fixed,
                                onValueChange = { input ->
                                    values = values.mapIndexed { i, old -> if (index == i) input else old }
                                },
                                isError = amounts[index] == null, singleLine = true,
                                label = { Text(limit.name + if (limit.categoryId in preview.fixed) " · Cố định" else " (đ)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = !busy && left == 0L && null !in amounts, onClick = {
                    editing = false
                    send(AssistantUiIntent.ApplyPlan(id, amounts.filterNotNull()))
                }) { Text("Áp dụng") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Hủy") } },
        )
    }
}
