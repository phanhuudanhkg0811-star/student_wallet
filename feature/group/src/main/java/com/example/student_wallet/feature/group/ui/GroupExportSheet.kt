package com.example.student_wallet.feature.group.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.domain.export.ExportFormat
import com.example.student_wallet.core.ui.components.FinoraCard
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.group.ExportSheetState
import com.example.student_wallet.feature.group.GroupIntent
import com.example.student_wallet.feature.group.R
import com.example.student_wallet.feature.group.ui.components.GroupErrorBanner

/**
 * Offline settlement report export sheet (Feature 23):
 * lets the user choose PDF, Excel (.xlsx), or CSV generated via `:core`'s shared `ReportExporter`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupExportSheet(
    state: ExportSheetState,
    onIntent: (GroupIntent) -> Unit,
) {
    val isExporting by rememberUpdatedState(state.isExporting)
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            !(target == SheetValue.Hidden && isExporting)
        },
    )
    ModalBottomSheet(
        onDismissRequest = { if (!state.isExporting) onIntent(GroupIntent.DismissExportSheet) },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        GroupExportSheetContent(state = state, onIntent = onIntent)
    }
}

@Composable
internal fun GroupExportSheetContent(
    state: ExportSheetState,
    onIntent: (GroupIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.group_action_export),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.group_export_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        GroupErrorBanner(
            message = state.errorMessage,
            errorTrigger = state.errorTrigger,
        )

        ExportFormat.entries.forEach { format ->
            val selected = format == state.selectedFormat
            val icon: ImageVector
            val subtitle: String
            when (format) {
                ExportFormat.PDF -> {
                    icon = Icons.Rounded.PictureAsPdf
                    subtitle = stringResource(R.string.group_export_pdf_desc)
                }
                ExportFormat.XLSX -> {
                    icon = Icons.Rounded.TableChart
                    subtitle = stringResource(R.string.group_export_xlsx_desc)
                }
                ExportFormat.CSV -> {
                    icon = Icons.Rounded.Description
                    subtitle = stringResource(R.string.group_export_csv_desc)
                }
            }
            FinoraCard(
                modifier = Modifier.semantics { this.selected = selected },
                cornerRadius = 20.dp,
                contentPadding = PaddingValues(14.dp),
                borderColor = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.financeColors.cardBorder
                },
                onClick = if (state.isExporting) null else {
                    { onIntent(GroupIntent.SelectExportFormat(format)) }
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = format.displayLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }

        Button(
            onClick = { onIntent(GroupIntent.TriggerExportReport) },
            enabled = !state.isExporting,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp),
            shape = RoundedCornerShape(22.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ),
        ) {
            if (state.isExporting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = MaterialTheme.colorScheme.onPrimary,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.group_export_loading, state.selectedFormat.displayLabel))
            } else {
                Icon(Icons.Rounded.IosShare, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.group_export_submit, state.selectedFormat.displayLabel),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupExportSheetLightPreview() {
    Student_walletTheme(darkTheme = false) {
        Surface {
            GroupExportSheetContent(
                state = ExportSheetState(groupId = 1L, selectedFormat = ExportFormat.PDF),
                onIntent = {},
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupExportSheetDarkPreview() {
    Student_walletTheme(darkTheme = true) {
        Surface {
            GroupExportSheetContent(
                state = ExportSheetState(groupId = 1L, selectedFormat = ExportFormat.XLSX),
                onIntent = {},
            )
        }
    }
}
