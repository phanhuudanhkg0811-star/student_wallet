package com.example.student_wallet.feature.budget.banklistener

import com.example.student_wallet.core.domain.payment.PaymentCodes
import com.example.student_wallet.core.domain.payment.PaymentCodeDirectory
import kotlinx.coroutines.flow.catch
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BankTransactionWriter
import com.example.student_wallet.core.domain.repository.TransactionRepository
import com.example.student_wallet.feature.budget.BudgetEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.abs

@Composable
internal fun BankReview(message: (String) -> Unit) {
    val context = LocalContext.current
    val inbox = remember(context) { BankInbox(context) }
    val enabled by inbox.enabled.collectAsStateWithLifecycle(emptySet())
    val pending by inbox.pending.collectAsStateWithLifecycle(emptyList())
    val directory: PaymentCodeDirectory = koinInject()
    val references by remember(directory) {
        directory.observe().catch { message("Chưa đọc được danh sách thu tiền bằng QR.") }
    }.collectAsStateWithLifecycle(null)
    val repository: TransactionRepository = koinInject()
    val writer: BankTransactionWriter = koinInject()
    val categories by remember(repository) {
        repository.observeCategories()
    }.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var confirmDuplicate by remember { mutableStateOf<(() -> Unit)?>(null) }
    val apps = remember(context) {
        val manager = context.packageManager
        manager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
            .filterNot { it.packageName == context.packageName }
            .associate { it.packageName to manager.getApplicationLabel(it).toString() }
    }

    fun change(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                operation()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message(error.message ?: "Không lưu được thay đổi")
            } finally {
                busy = false
            }
        }
    }

    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.secondaryContainer,
    ) {
        Text(
            "Chọn ứng dụng ngân hàng được phép phân tích. Giao dịch chỉ được lưu sau khi xác nhận.",
            modifier = Modifier.padding(14.dp),
            color = colors.onSecondaryContainer,
        )
    }
    FilledTonalButton(
        onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text("Quản lý quyền đọc thông báo")
    }
    OutlinedTextField(search, { search = it }, label = { Text("Tìm ứng dụng ngân hàng đã cài") }, modifier = Modifier.fillMaxWidth())
    val matches = apps.filter { (id, name) ->
        id in enabled || (search.isNotBlank() && (name.contains(search, true) || id.contains(search, true)))
    }
    (matches.keys + enabled).sortedBy { apps[it] ?: it }.forEach { id ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(apps[id] ?: id, Modifier.weight(1f))
            Switch(id in enabled, { checked -> change { inbox.select(id, checked) } }, enabled = !busy)
        }
    }
    if (matches.isEmpty()) {
        Text(
            if (apps.isEmpty()) "Chưa có ứng dụng nguồn nào được tìm thấy trên thiết bị."
            else "Nhập tên ứng dụng đã cài để chọn nguồn thông báo.",
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    Text("Chờ kiểm tra (${pending.size})", style = MaterialTheme.typography.titleMedium)
    if (pending.isEmpty()) Text("Chưa có giao dịch nhận diện được.")
    val (qrCredits, otherItems) = pending.partition { item ->
        val reference = PaymentCodes.extract(item.draft.note)
        item.draft.direction == BankDirection.INCOME && reference != null &&
            (references == null || reference in references.orEmpty())
    }
    qrCredits.forEach { item ->
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Thu tiền bằng QR · ${PaymentCodes.extract(item.draft.note)}", style = MaterialTheme.typography.titleMedium)
                Text("Mở Scanner → Thu tiền bằng QR để kiểm tra. Chỉ ghi vào Ví một lần tại đó.")
                TextButton(onClick = { change { inbox.finish(item.draft.fingerprint) } }, enabled = !busy) {
                    Text("Bỏ qua thông báo")
                }
            }
        }
    }
    otherItems.forEach { item -> key(item.draft.fingerprint) {
        var input by remember { mutableStateOf(item.draft.amount.toString()) }
        var note by remember { mutableStateOf(item.draft.note) }
        var type by remember { mutableStateOf(TransactionType.valueOf(item.draft.direction.name)) }
        var categoryId by remember { mutableStateOf<Long?>(null) }
        val amount = input.toLongOrNull()?.takeIf { it in 1..BudgetEngine.MAX_AMOUNT }
        val category = categories.find { it.id == categoryId && it.type == type }
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = colors.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(apps[item.source] ?: item.source, style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(input, { input = it.filter(Char::isDigit).take(9) }, label = { Text("Số tiền (VND)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it.take(500) }, label = { Text("Nội dung") }, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransactionType.entries.forEach { option ->
                        val selected = type == option
                        val selectedContainer = if (option == TransactionType.INCOME) colors.secondaryContainer else colors.errorContainer
                        val selectedContent = if (option == TransactionType.INCOME) colors.onSecondaryContainer else colors.onErrorContainer
                        FilterChip(
                            selected = selected,
                            onClick = { type = option; categoryId = null },
                            label = { Text(if (option == TransactionType.INCOME) "Thu" else "Chi") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = selectedContainer,
                                selectedLabelColor = selectedContent,
                            ),
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    categories.filter { it.type == type }.forEach { option ->
                        FilterChip(
                            selected = categoryId == option.id,
                            onClick = { categoryId = option.id },
                            label = { Text(option.name) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.primaryContainer,
                                selectedLabelColor = colors.onPrimaryContainer,
                            ),
                        )
                    }
                }
                if (category == null) {
                    Text(
                        "Chọn danh mục để bật xác nhận và lưu.",
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { change { inbox.finish(item.draft.fingerprint) } },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text("Bỏ qua", maxLines = 1) }
                    Button(
                        enabled = !busy && category != null && amount != null,
                        modifier = Modifier.weight(1.45f),
                        colors = ButtonDefaults.buttonColors(
                            disabledContainerColor = colors.primaryContainer,
                            disabledContentColor = colors.onPrimaryContainer,
                        ),
                        onClick = {
                        if (amount == null || category == null) return@Button
                        val transaction = Transaction(
                            amount = amount, type = type, categoryId = category.id, categoryName = category.name,
                            categoryEmoji = category.emoji, note = note.trim(), paymentMethod = PaymentMethod.BANK_TRANSFER,
                            timestampEpochMillis = item.at,
                        )
                        suspend fun save() {
                            val added = writer.saveOnce(item.draft.fingerprint, transaction)
                            inbox.finish(item.draft.fingerprint)
                            message(if (added) "Đã lưu giao dịch" else "Thông báo này đã được lưu")
                        }
                        change {
                            val similar = repository.observeTransactions().first().any {
                                !it.isDeleted && it.type == transaction.type && it.amount == transaction.amount &&
                                    abs(it.timestampEpochMillis - transaction.timestampEpochMillis) <= 300_000
                            }
                            if (similar) confirmDuplicate = { change { save() } } else save()
                        }
                    }) { Text("Xác nhận và lưu", maxLines = 1) }
                }
            }
        }
    } }
    confirmDuplicate?.let { confirm ->
        AlertDialog(
            onDismissRequest = { confirmDuplicate = null },
            title = { Text("Giao dịch có thể trùng") },
            text = { Text("Đã có giao dịch cùng số tiền và loại thu/chi trong vòng 5 phút.") },
            confirmButton = { TextButton(onClick = { confirmDuplicate = null; confirm() }) { Text("Vẫn lưu") } },
            dismissButton = { TextButton(onClick = { confirmDuplicate = null }) { Text("Kiểm tra lại") } },
        )
    }
}
