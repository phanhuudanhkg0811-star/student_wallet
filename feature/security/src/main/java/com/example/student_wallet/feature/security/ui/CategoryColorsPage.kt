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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.data.local.dao.CategoryDao
import com.example.student_wallet.core.data.local.entity.CategoryEntity
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.locale.localizedCategoryName
import com.example.student_wallet.feature.security.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

internal class CategoryColorsViewModel(private val categoryDao: CategoryDao) : ViewModel() {
    val categories = categoryDao.observeAll()
    private val _hasSaveError = MutableStateFlow(false)
    val hasSaveError = _hasSaveError.asStateFlow()
    var isCreating by mutableStateOf(false)
        private set
    var hasCreateError by mutableStateOf(false)
        private set

    fun createCategory(name: String, type: TransactionType, colorHex: Long, onCreated: () -> Unit) {
        val trimmedName = name.trim()
        if (trimmedName.isEmpty() || isCreating) return
        isCreating = true
        hasCreateError = false
        viewModelScope.launch {
            try {
                categoryDao.insert(
                    CategoryEntity(
                        name = trimmedName,
                        emoji = if (type == TransactionType.INCOME) "💸" else "🏷️",
                        type = type.name,
                        colorHex = colorHex,
                    ),
                )
                onCreated()
            } catch (_: SQLException) {
                hasCreateError = true
            } finally {
                isCreating = false
            }
        }
    }

    fun resetCreateError() {
        hasCreateError = false
    }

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

private enum class CategorySwatch(val labelRes: Int, val colorHex: Long) {
    JADE(R.string.security_cat_swatch_jade, 0xFF00654CL),
    BLUE(R.string.security_cat_swatch_blue, 0xFF3A7495L),
    AMBER(R.string.security_cat_swatch_amber, 0xFF9B731FL),
    CLAY(R.string.security_cat_swatch_clay, 0xFFA35E48L),
}

@Composable
internal fun CategoryColorsPage(viewModel: CategoryColorsViewModel = koinViewModel()) {
    val categories by viewModel.categories.collectAsStateWithLifecycle(initialValue = emptyList())
    val hasSaveError by viewModel.hasSaveError.collectAsStateWithLifecycle()
    val colors = MaterialTheme.colorScheme
    var showCreateForm by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        if (showCreateForm) {
            CategoryCreateForm(viewModel, onClose = { showCreateForm = false })
        } else {
            OutlinedButton(onClick = {
                viewModel.resetCreateError()
                showCreateForm = true
            }) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 6.dp))
                Text(stringResource(R.string.security_cat_add_btn))
            }
        }
        if (hasSaveError) {
            Text(stringResource(R.string.security_cat_save_error), color = colors.error)
        }
        if (categories.isNotEmpty()) {
            WalletSettingsPanel {
                Column {
                    categories.forEachIndexed { index, category ->
                        if (index > 0) HorizontalDivider(color = colors.outlineVariant)
                        val displayName = localizedCategoryName(category.name)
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
                                    text = displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            CategorySwatches(
                                colorHex = category.colorHex,
                                label = stringResource(R.string.security_cat_color_for, displayName),
                                modifier = Modifier.align(Alignment.CenterVertically),
                            ) { colorHex ->
                                viewModel.selectColor(category.id, colorHex)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryCreateForm(viewModel: CategoryColorsViewModel, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(TransactionType.EXPENSE) }
    var colorHex by rememberSaveable { mutableStateOf(CategorySwatch.JADE.colorHex) }
    val enabled = !viewModel.isCreating
    WalletSettingsPanel {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.security_cat_name_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = enabled,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(type == TransactionType.EXPENSE, { type = TransactionType.EXPENSE },
                    label = { Text(stringResource(R.string.security_cat_type_expense)) }, enabled = enabled)
                FilterChip(type == TransactionType.INCOME, { type = TransactionType.INCOME },
                    label = { Text(stringResource(R.string.security_cat_type_income)) }, enabled = enabled)
            }
            CategorySwatches(colorHex, stringResource(R.string.security_cat_new_color_label), enabled = enabled) { colorHex = it }
            if (viewModel.hasCreateError) {
                Text(stringResource(R.string.security_cat_create_error), color = MaterialTheme.colorScheme.error)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.createCategory(name, type, colorHex, onClose) },
                    enabled = enabled && name.isNotBlank(),
                ) { Text(stringResource(R.string.security_cat_save_btn)) }
                TextButton(onClick = onClose, enabled = enabled) { Text(stringResource(R.string.security_cancel)) }
            }
        }
    }
}

@Composable
private fun CategorySwatches(
    colorHex: Long,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Long) -> Unit,
) {
    Row(modifier.selectableGroup().semantics { contentDescription = label }) {
        CategorySwatch.entries.forEach { swatch ->
            val selected = colorHex == swatch.colorHex
            val swatchLabel = stringResource(swatch.labelRes)
            Box(
                modifier = Modifier.size(48.dp).clip(CircleShape)
                    .semantics { contentDescription = swatchLabel }
                    .selectable(selected, enabled = enabled, role = Role.RadioButton) { onSelect(swatch.colorHex) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier.size(23.dp).background(Color(swatch.colorHex), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) {
                        Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
