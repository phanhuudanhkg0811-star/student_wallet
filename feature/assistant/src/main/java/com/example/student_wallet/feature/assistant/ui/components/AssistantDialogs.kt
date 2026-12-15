package com.example.student_wallet.feature.assistant.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudQueue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.assistant.ui.DraftEditorState

@Composable
fun CloudConsentDialog(onAnswer: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        icon = { Icon(Icons.Outlined.CloudQueue, contentDescription = null) },
        title = { Text("Dùng Gemini cho câu khó?") },
        text = {
            Text(
                "Khi trợ lý trên máy chưa hiểu rõ câu hỏi, ứng dụng có thể gửi riêng nội dung câu hỏi " +
                    "tới Google Gemini để phân tích. Giao dịch và số dư của bạn không bao giờ rời khỏi thiết bị; " +
                    "mọi con số vẫn được tính trên máy. Bạn có đồng ý không?",
            )
        },
        confirmButton = { Button(onClick = { onAnswer(true) }) { Text("Đồng ý") } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text("Chỉ dùng trên máy") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftTransactionSheet(
    draft: DraftEditorState,
    categories: List<Category>,
    currency: CurrencyOption,
    onAmountChange: (String) -> Unit,
    onTypeChange: (TransactionType) -> Unit,
    onCategoryChange: (Long) -> Unit,
    onNoteChange: (String) -> Unit,
    onPaymentMethodChange: (PaymentMethod) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (draft.transactionId == null) "Xác nhận giao dịch" else "Sửa giao dịch",
                style = MaterialTheme.typography.titleLarge,
            )

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val types = listOf(TransactionType.EXPENSE to "Chi", TransactionType.INCOME to "Thu")
                types.forEachIndexed { index, (type, label) ->
                    SegmentedButton(
                        selected = draft.type == type,
                        onClick = { onTypeChange(type) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = types.size),
                    ) { Text(label) }
                }
            }

            val amount = draft.amountText.toLongOrNull()
            OutlinedTextField(
                value = draft.amountText,
                onValueChange = onAmountChange,
                label = { Text("Số tiền") },
                singleLine = true,
                isError = draft.error != null && (amount == null || amount <= 0),
                supportingText = amount?.takeIf { it > 0 }?.let { { Text(MoneyFormatter.format(it, currency)) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )

            CategoryDropdown(
                categories = categories.filter { it.type == draft.type },
                selectedId = draft.categoryId,
                onSelect = onCategoryChange,
            )

            OutlinedTextField(
                value = draft.note,
                onValueChange = onNoteChange,
                label = { Text("Ghi chú") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Phương thức thanh toán", style = MaterialTheme.typography.labelLarge)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaymentMethod.entries.forEach { method ->
                    FilterChip(
                        selected = draft.paymentMethod == method,
                        onClick = { onPaymentMethodChange(method) },
                        label = { Text(paymentLabel(method)) },
                    )
                }
            }

            Text(
                text = "Ngày: ${formatDate(draft.timestampEpochMillis)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            draft.error?.let {
                Text(text = it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onDismiss, enabled = !draft.isSaving, modifier = Modifier.weight(1f)) { Text("Hủy") }
                Button(
                    onClick = onConfirm,
                    enabled = !draft.isSaving,
                    modifier = Modifier.weight(1f),
                ) { Text(if (draft.transactionId == null) "Lưu" else "Lưu thay đổi") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDropdown(
    categories: List<Category>,
    selectedId: Long?,
    onSelect: (Long) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val selected = categories.firstOrNull { it.id == selectedId }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = selected?.let { "${it.emoji} ${it.name}" } ?: "",
            onValueChange = {},
            readOnly = true,
            label = { Text("Danh mục") },
            placeholder = { Text("Chọn danh mục") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (categories.isEmpty()) {
                DropdownMenuItem(text = { Text("Chưa có danh mục") }, onClick = { expanded = false }, enabled = false)
            }
            categories.forEach { category ->
                DropdownMenuItem(
                    text = { Text("${category.emoji} ${category.name}") },
                    onClick = {
                        onSelect(category.id)
                        expanded = false
                    },
                )
            }
        }
    }
}
