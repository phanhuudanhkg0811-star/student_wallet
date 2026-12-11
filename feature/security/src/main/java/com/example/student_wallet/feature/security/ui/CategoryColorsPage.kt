package com.example.student_wallet.feature.security.ui

import android.database.SQLException
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.data.local.dao.CategoryDao
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

internal class CategoryColorsViewModel(private val categoryDao: CategoryDao) : ViewModel() {
    val categories = categoryDao.observeAll()
    private val _hasSaveError = MutableStateFlow(false)
    val hasSaveError = _hasSaveError.asStateFlow()

    fun selectColor(categoryId: Long, colorHex: Long) {
        viewModelScope.launch {
            _hasSaveError.value = try {
                categoryDao.updateColor(categoryId, colorHex) != 1
            } catch (_: SQLException) {
                true
            }
        }
    }
}

private enum class CategorySwatch(val label: String, val colorHex: Long) {
    JADE("Xanh ngọc", 0xFF00654CL),
    BLUE("Xanh lam", 0xFF3A7495L),
    AMBER("Hổ phách", 0xFF9B731FL),
    CLAY("Đất nung", 0xFFA35E48L),
}

@Composable
internal fun CategoryColorsPage(viewModel: CategoryColorsViewModel = koinViewModel()) {
    val categories by viewModel.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    val hasSaveError by viewModel.hasSaveError.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        Text(
            "Chọn một màu cho mỗi danh mục.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        if (hasSaveError) {
            Text("Không lưu được màu danh mục. Hãy thử lại.", color = colors.error)
        }
        if (categories.isNotEmpty()) {
            WalletSettingsPanel {
                Column {
                    categories.forEachIndexed { index, category ->
                        if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).widthIn(min = 132.dp).align(Alignment.CenterVertically),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier.size(30.dp)
                                        .background(colors.surfaceVariant, WalletSettingsControlShape),
                                ) {
                                    Text(category.emoji, modifier = Modifier.align(Alignment.Center))
                                    Box(
                                        Modifier.align(Alignment.BottomEnd).padding(2.dp)
                                            .size(7.dp).background(Color(category.colorHex), CircleShape),
                                    )
                                }
                                Text(
                                    text = category.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .align(Alignment.CenterVertically)
                                    .selectableGroup()
                                    .semantics { contentDescription = "Màu cho ${category.name}" },
                            ) {
                                CategorySwatch.entries.forEach { swatch ->
                                    val selected = category.colorHex == swatch.colorHex
                                    Box(
                                        modifier = Modifier.size(48.dp).clip(CircleShape)
                                            .semantics { contentDescription = swatch.label }
                                            .selectable(selected, role = Role.RadioButton) {
                                                viewModel.selectColor(category.id, swatch.colorHex)
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier.size(23.dp)
                                                .background(Color(swatch.colorHex), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(16.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
