package com.example.student_wallet.core.domain.export

/** Supported document formats for shared report exports (Personal & Group). */
enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val displayLabel: String,
) {
    PDF(
        extension = "pdf",
        mimeType = "application/pdf",
        displayLabel = "PDF",
    ),
    XLSX(
        extension = "xlsx",
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        displayLabel = "Excel (.xlsx)",
    ),
    CSV(
        extension = "csv",
        mimeType = "text/csv",
        displayLabel = "CSV",
    ),
}

/** Key-value summary row rendered below the main report table. */
data class ReportSummaryRow(
    val label: String,
    val value: String,
)

/** High-level KPI summary card rendered near the top of rich PDF reports. */
data class ReportKpiCard(
    val label: String,
    val value: String,
    val detail: String = "",
)

/** Single bar entry in a horizontal [ReportBarChart]. */
data class ReportBarChartItem(
    val label: String,
    val value: Long,
    val formattedValue: String,
)

/** Single-direction horizontal bar chart payload rendered in PDF reports. */
data class ReportBarChart(
    val title: String,
    val items: List<ReportBarChartItem>,
)

/** Named tabular section with optional column weights, right-aligned numeric indices, and empty copy. */
data class ReportTableSection(
    val title: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val columnWeights: List<Float> = emptyList(),
    val numericColumns: Set<Int> = emptySet(),
    val emptyMessage: String? = null,
)

/** Tabular report payload shared between `:feature:security` (30) and `:feature:group` (23). */
data class ReportDocument(
    val title: String,
    val subtitle: String,
    val headers: List<String>,
    val rows: List<List<String>>,
    val summaryRows: List<ReportSummaryRow> = emptyList(),
    val generatedAtMillis: Long = System.currentTimeMillis(),
    val kpiCards: List<ReportKpiCard> = emptyList(),
    val chart: ReportBarChart? = null,
    val sections: List<ReportTableSection> = emptyList(),
)
