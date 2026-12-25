package com.example.student_wallet.core.data.export

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.student_wallet.core.domain.export.ReportBarChart
import com.example.student_wallet.core.domain.export.ReportDocument
import com.example.student_wallet.core.domain.export.ReportKpiCard
import com.example.student_wallet.core.domain.export.ReportTableSection
import java.io.OutputStream
import kotlin.math.max

/** Renders a [ReportDocument] onto multi-page A4 PDF sheets using Android's native [PdfDocument]. */
object PdfReportWriter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_H = 34f
    private const val MARGIN_TOP = 36f
    private const val MARGIN_BOTTOM = 42f
    private const val USABLE_WIDTH = PAGE_WIDTH - MARGIN_H * 2
    private const val MAX_Y = PAGE_HEIGHT - MARGIN_BOTTOM
    private const val CELL_PAD_H = 6f
    private const val CELL_PAD_V = 5f

    /** Pure-Kotlin proportional column width math (JVM-testable without Android Canvas). */
    internal fun computeProportionalWidths(
        usableWidth: Float,
        columnCount: Int,
        weights: List<Float>,
    ): FloatArray {
        if (columnCount <= 0) return floatArrayOf()
        val effective = FloatArray(columnCount) { idx ->
            val w = weights.getOrNull(idx) ?: 1f
            if (w > 0f && w.isFinite()) w else 1f
        }
        val total = effective.sum().coerceAtLeast(1f)
        return FloatArray(columnCount) { idx -> usableWidth * (effective[idx] / total) }
    }

    /** Zero-safe horizontal bar fill ratios in [0f, 1f] (JVM-testable without Android Canvas). */
    internal fun computeBarFillRatios(values: List<Long>): List<Float> {
        if (values.isEmpty()) return emptyList()
        val maxVal = values.maxOf { it.coerceAtLeast(0L) }
        if (maxVal <= 0L) return values.map { 0f }
        return values.map { (it.coerceAtLeast(0L).toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) }
    }

    /** Returns true when placing [blockHeight] at [currentY] would overflow [maxY]. */
    internal fun needsPageBreak(currentY: Float, blockHeight: Float, maxY: Float = MAX_Y): Boolean =
        currentY + blockHeight > maxY

    fun write(document: ReportDocument, outputStream: OutputStream) {
        val pdf = PdfDocument()
        try {
            val paints = PdfPaints()
            val ctx = PdfContext(pdf, paints)

            ctx.y = drawDocumentHeader(ctx.page.canvas, document, paints)

            if (document.kpiCards.isNotEmpty()) {
                val kpiHeight = measureKpiRowHeight(document.kpiCards, paints)
                ctx.ensureSpace(kpiHeight + 12f)
                ctx.y = drawKpiRow(ctx.page.canvas, document.kpiCards, ctx.y, paints) + 12f
            }

            document.chart?.let { chart ->
                val chartHeight = measureBarChartHeight(chart, paints)
                ctx.ensureSpace(chartHeight + 12f)
                ctx.y = drawBarChart(ctx.page.canvas, chart, ctx.y, paints) + 12f
            }

            if (document.sections.isNotEmpty()) {
                document.sections.forEach { section ->
                    ctx.renderSection(section)
                }
            } else {
                val colCount = maxOf(document.headers.size, document.rows.maxOfOrNull { it.size } ?: 0, 1)
                val flatSection = ReportTableSection(
                    title = "",
                    headers = document.headers,
                    rows = document.rows,
                    columnWeights = List(colCount) { 1f },
                )
                ctx.renderSection(flatSection)

                if (document.summaryRows.isNotEmpty()) {
                    val summaryHeight = 16f + document.summaryRows.size * 20f + 12f
                    ctx.ensureSpace(summaryHeight)
                    ctx.y = drawSummaryBox(ctx.page.canvas, document, ctx.y + 8f, paints)
                }
            }

            ctx.finish()

            pdf.writeTo(outputStream)
            outputStream.flush()
        } finally {
            pdf.close()
        }
    }

    private class PdfContext(
        private val pdf: PdfDocument,
        val paints: PdfPaints,
    ) {
        var pageNumber: Int = 1
        var page: PdfDocument.Page = pdf.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
        )
        var y: Float = MARGIN_TOP

        fun ensureSpace(neededHeight: Float, onNewPage: (() -> Unit)? = null) {
            if (needsPageBreak(y, neededHeight, MAX_Y)) {
                newPage()
                onNewPage?.invoke()
            }
        }

        fun newPage() {
            drawFooter(page.canvas, pageNumber, paints)
            pdf.finishPage(page)
            pageNumber++
            page = pdf.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
            )
            y = MARGIN_TOP
        }

        fun renderSection(section: ReportTableSection) {
            val colCount = maxOf(section.headers.size, section.rows.maxOfOrNull { it.size } ?: 0, 1)
            val colWidths = computeProportionalWidths(USABLE_WIDTH, colCount, section.columnWeights)
            val headerHeight = if (section.headers.isNotEmpty()) {
                measureRowHeight(section.headers, colWidths, paints.headerText, minHeight = 20f)
            } else {
                0f
            }
            val titleHeight = if (section.title.isNotBlank()) 20f else 0f

            // Ensure section heading + header + at least one row (or empty message) start together.
            val firstContentHeight = if (section.rows.isNotEmpty()) {
                measureRowHeight(section.rows.first(), colWidths, paints.cellText, minHeight = 18f)
            } else {
                22f
            }
            ensureSpace(titleHeight + headerHeight + firstContentHeight)

            if (section.title.isNotBlank()) {
                y = drawSectionTitle(page.canvas, section.title, y, paints)
            }
            if (section.headers.isNotEmpty()) {
                y = drawTableHeader(page.canvas, section.headers, colWidths, section.numericColumns, y, paints)
            }

            if (section.rows.isEmpty()) {
                val msg = section.emptyMessage ?: "Không có dữ liệu"
                val layout = buildStaticLayout(msg, paints.subtitle, USABLE_WIDTH - CELL_PAD_H * 2)
                val rowH = max(22f, layout.height + CELL_PAD_V * 2)
                ensureSpace(rowH)
                page.canvas.save()
                page.canvas.translate(MARGIN_H + CELL_PAD_H, y + CELL_PAD_V)
                layout.draw(page.canvas)
                page.canvas.restore()
                page.canvas.drawLine(MARGIN_H, y + rowH, PAGE_WIDTH - MARGIN_H, y + rowH, paints.rowDivider)
                y += rowH
            } else {
                section.rows.forEachIndexed { index, row ->
                    val rowH = measureRowHeight(row, colWidths, paints.cellText, minHeight = 18f)
                    if (needsPageBreak(y, rowH, MAX_Y)) {
                        newPage()
                        if (section.title.isNotBlank()) {
                            y = drawSectionTitle(page.canvas, "${section.title} (tiếp)", y, paints)
                        }
                        if (section.headers.isNotEmpty()) {
                            y = drawTableHeader(page.canvas, section.headers, colWidths, section.numericColumns, y, paints)
                        }
                    }
                    drawDataRow(
                        canvas = page.canvas,
                        row = row,
                        colWidths = colWidths,
                        numericColumns = section.numericColumns,
                        startY = y,
                        rowHeight = rowH,
                        isAlternate = index % 2 == 1,
                        paints = paints,
                    )
                    y += rowH
                }
            }
            y += 12f
        }

        fun finish() {
            drawFooter(page.canvas, pageNumber, paints)
            pdf.finishPage(page)
        }
    }

    private fun buildStaticLayout(
        text: String,
        paint: TextPaint,
        maxWidth: Float,
        alignment: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL,
    ): StaticLayout {
        val safeWidth = maxWidth.toInt().coerceAtLeast(1)
        return StaticLayout.Builder
            .obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(alignment)
            .setIncludePad(false)
            .build()
    }

    private fun drawDocumentHeader(
        canvas: Canvas,
        document: ReportDocument,
        paints: PdfPaints,
    ): Float {
        var y = MARGIN_TOP
        val titleLayout = buildStaticLayout(document.title, paints.title, USABLE_WIDTH)
        canvas.save()
        canvas.translate(MARGIN_H, y)
        titleLayout.draw(canvas)
        canvas.restore()
        y += titleLayout.height + 6f

        if (document.subtitle.isNotBlank()) {
            val subtitleLayout = buildStaticLayout(document.subtitle, paints.subtitle, USABLE_WIDTH)
            canvas.save()
            canvas.translate(MARGIN_H, y)
            subtitleLayout.draw(canvas)
            canvas.restore()
            y += subtitleLayout.height + 8f
        }
        canvas.drawLine(MARGIN_H, y, PAGE_WIDTH - MARGIN_H, y, paints.divider)
        return y + 12f
    }

    private fun measureKpiRowHeight(cards: List<ReportKpiCard>, paints: PdfPaints): Float {
        val gap = 8f
        val count = cards.size.coerceAtLeast(1)
        val cardWidth = (USABLE_WIDTH - gap * (count - 1)) / count
        val innerWidth = cardWidth - 14f
        return cards.maxOfOrNull { card ->
            val labelH = buildStaticLayout(card.label, paints.kpiLabel, innerWidth).height
            val valH = buildStaticLayout(card.value, paints.kpiValue, innerWidth).height
            val detailH = if (card.detail.isNotBlank()) {
                buildStaticLayout(card.detail, paints.kpiDetail, innerWidth).height + 2f
            } else {
                0f
            }
            max(54f, 12f + labelH + 3f + valH + detailH + 8f)
        } ?: 54f
    }

    private fun drawKpiRow(
        canvas: Canvas,
        cards: List<ReportKpiCard>,
        startY: Float,
        paints: PdfPaints,
    ): Float {
        val gap = 8f
        val count = cards.size.coerceAtLeast(1)
        val cardWidth = (USABLE_WIDTH - gap * (count - 1)) / count
        val cardHeight = measureKpiRowHeight(cards, paints)

        cards.forEachIndexed { idx, card ->
            val left = MARGIN_H + idx * (cardWidth + gap)
            val rect = RectF(left, startY, left + cardWidth, startY + cardHeight)
            canvas.drawRoundRect(rect, 8f, 8f, paints.kpiFill)
            canvas.drawRoundRect(rect, 8f, 8f, paints.kpiBorder)

            val innerWidth = cardWidth - 14f
            var ty = startY + 8f
            val labelLayout = buildStaticLayout(card.label, paints.kpiLabel, innerWidth)
            canvas.save()
            canvas.translate(left + 7f, ty)
            labelLayout.draw(canvas)
            canvas.restore()
            ty += labelLayout.height + 3f

            val valLayout = buildStaticLayout(card.value, paints.kpiValue, innerWidth)
            canvas.save()
            canvas.translate(left + 7f, ty)
            valLayout.draw(canvas)
            canvas.restore()
            ty += valLayout.height + 2f

            if (card.detail.isNotBlank()) {
                val detailLayout = buildStaticLayout(card.detail, paints.kpiDetail, innerWidth)
                canvas.save()
                canvas.translate(left + 7f, ty)
                detailLayout.draw(canvas)
                canvas.restore()
            }
        }
        return startY + cardHeight
    }

    private fun measureBarChartHeight(chart: ReportBarChart, paints: PdfPaints): Float {
        if (chart.items.isEmpty()) return 36f
        val labelWidth = USABLE_WIDTH * 0.28f
        val rowsHeight = chart.items.sumOf { item ->
            max(20f, buildStaticLayout(item.label, paints.cellText, labelWidth).height + 6f).toDouble()
        }.toFloat()
        return 18f + rowsHeight + 4f
    }

    private fun drawBarChart(
        canvas: Canvas,
        chart: ReportBarChart,
        startY: Float,
        paints: PdfPaints,
    ): Float {
        var y = startY
        canvas.drawText(chart.title, MARGIN_H, y + 11f, paints.sectionTitle)
        y += 18f

        if (chart.items.isEmpty()) {
            canvas.drawText("Chưa có dữ liệu đóng góp", MARGIN_H, y + 11f, paints.subtitle)
            return y + 18f
        }

        val ratios = computeBarFillRatios(chart.items.map { it.value })
        val labelWidth = USABLE_WIDTH * 0.28f
        val valueWidth = USABLE_WIDTH * 0.20f
        val barAreaLeft = MARGIN_H + labelWidth + 8f
        val barAreaWidth = USABLE_WIDTH - labelWidth - valueWidth - 16f
        val barHeight = 10f

        chart.items.forEachIndexed { idx, item ->
            val ratio = ratios[idx]
            val nameLayout = buildStaticLayout(item.label, paints.cellText, labelWidth)
            val lineH = max(20f, nameLayout.height + 6f)
            val barTop = y + (lineH - barHeight) / 2f

            canvas.save()
            canvas.translate(MARGIN_H, y + 3f)
            nameLayout.draw(canvas)
            canvas.restore()

            val trackRect = RectF(barAreaLeft, barTop, barAreaLeft + barAreaWidth, barTop + barHeight)
            canvas.drawRoundRect(trackRect, 4f, 4f, paints.chartTrack)

            if (ratio > 0f) {
                val fillW = (barAreaWidth * ratio).coerceAtLeast(4f)
                val fillRect = RectF(barAreaLeft, barTop, barAreaLeft + fillW, barTop + barHeight)
                canvas.drawRoundRect(fillRect, 4f, 4f, paints.chartFill)
            }

            val valLayout = buildStaticLayout(
                item.formattedValue,
                paints.cellBoldText,
                valueWidth,
                alignment = Layout.Alignment.ALIGN_OPPOSITE,
            )
            canvas.save()
            canvas.translate(PAGE_WIDTH - MARGIN_H - valueWidth, y + 3f)
            valLayout.draw(canvas)
            canvas.restore()

            y += lineH
        }
        return y + 4f
    }

    private fun drawSectionTitle(
        canvas: Canvas,
        title: String,
        startY: Float,
        paints: PdfPaints,
    ): Float {
        canvas.drawText(title, MARGIN_H, startY + 12f, paints.sectionTitle)
        return startY + 18f
    }

    private fun measureRowHeight(
        cells: List<String>,
        colWidths: FloatArray,
        paint: TextPaint,
        minHeight: Float,
    ): Float {
        var maxH = minHeight
        colWidths.forEachIndexed { idx, width ->
            val cell = cells.getOrNull(idx).orEmpty()
            if (cell.isEmpty()) return@forEachIndexed
            val layout = buildStaticLayout(cell, paint, width - CELL_PAD_H * 2)
            val h = layout.height + CELL_PAD_V * 2
            if (h > maxH) maxH = h
        }
        return maxH
    }

    private fun drawTableHeader(
        canvas: Canvas,
        headers: List<String>,
        colWidths: FloatArray,
        numericColumns: Set<Int>,
        startY: Float,
        paints: PdfPaints,
    ): Float {
        if (headers.isEmpty()) return startY
        val rowH = measureRowHeight(headers, colWidths, paints.headerText, minHeight = 20f)
        canvas.drawRect(MARGIN_H, startY, PAGE_WIDTH - MARGIN_H, startY + rowH, paints.headerFill)
        var x = MARGIN_H
        headers.forEachIndexed { idx, header ->
            val width = colWidths[idx]
            val align = if (idx in numericColumns) {
                Layout.Alignment.ALIGN_OPPOSITE
            } else {
                Layout.Alignment.ALIGN_NORMAL
            }
            val layout = buildStaticLayout(header, paints.headerText, width - CELL_PAD_H * 2, align)
            canvas.save()
            canvas.translate(x + CELL_PAD_H, startY + CELL_PAD_V)
            layout.draw(canvas)
            canvas.restore()
            x += width
        }
        canvas.drawLine(MARGIN_H, startY + rowH, PAGE_WIDTH - MARGIN_H, startY + rowH, paints.rowDivider)
        return startY + rowH
    }

    private fun drawDataRow(
        canvas: Canvas,
        row: List<String>,
        colWidths: FloatArray,
        numericColumns: Set<Int>,
        startY: Float,
        rowHeight: Float,
        isAlternate: Boolean,
        paints: PdfPaints,
    ) {
        if (isAlternate) {
            canvas.drawRect(MARGIN_H, startY, PAGE_WIDTH - MARGIN_H, startY + rowHeight, paints.zebraFill)
        }
        var x = MARGIN_H
        colWidths.forEachIndexed { idx, width ->
            val cell = row.getOrNull(idx).orEmpty()
            if (cell.isNotEmpty()) {
                val align = if (idx in numericColumns) {
                    Layout.Alignment.ALIGN_OPPOSITE
                } else {
                    Layout.Alignment.ALIGN_NORMAL
                }
                val layout = buildStaticLayout(cell, paints.cellText, width - CELL_PAD_H * 2, align)
                canvas.save()
                canvas.translate(x + CELL_PAD_H, startY + CELL_PAD_V)
                layout.draw(canvas)
                canvas.restore()
            }
            x += width
        }
        canvas.drawLine(MARGIN_H, startY + rowHeight, PAGE_WIDTH - MARGIN_H, startY + rowHeight, paints.rowDivider)
    }

    private fun drawSummaryBox(
        canvas: Canvas,
        document: ReportDocument,
        startY: Float,
        paints: PdfPaints,
    ): Float {
        val boxHeight = 16f + document.summaryRows.size * 20f
        val box = RectF(MARGIN_H, startY, PAGE_WIDTH - MARGIN_H, startY + boxHeight)
        canvas.drawRoundRect(box, 8f, 8f, paints.headerFill)

        var y = startY + 20f
        document.summaryRows.forEach { summary ->
            canvas.drawText(summary.label, MARGIN_H + 12f, y, paints.headerText)
            val valWidth = paints.headerText.measureText(summary.value)
            canvas.drawText(summary.value, PAGE_WIDTH - MARGIN_H - 12f - valWidth, y, paints.headerText)
            y += 20f
        }
        return startY + boxHeight
    }

    private fun drawFooter(canvas: Canvas, pageNumber: Int, paints: PdfPaints) {
        val text = "StudentWallet · Trang $pageNumber"
        val width = paints.subtitle.measureText(text)
        canvas.drawText(text, PAGE_WIDTH - MARGIN_H - width, PAGE_HEIGHT - 18f, paints.subtitle)
    }

    private class PdfPaints {
        val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF006C51.toInt()
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitle = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF404944.toInt()
            textSize = 9f
        }
        val sectionTitle = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF006C51.toInt()
            textSize = 10.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val headerText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF002117.toInt()
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF171D1A.toInt()
            textSize = 8.5f
        }
        val cellBoldText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF171D1A.toInt()
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val kpiLabel = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF404944.toInt()
            textSize = 7.5f
        }
        val kpiValue = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF004D39.toInt()
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val kpiDetail = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5A655F.toInt()
            textSize = 7f
        }
        val kpiFill = Paint().apply {
            color = 0xFFF3FAF6.toInt()
            style = Paint.Style.FILL
        }
        val kpiBorder = Paint().apply {
            color = 0xFFCBE3D8.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val chartTrack = Paint().apply {
            color = 0xFFE5EEE9.toInt()
            style = Paint.Style.FILL
        }
        val chartFill = Paint().apply {
            color = 0xFF006C51.toInt()
            style = Paint.Style.FILL
        }
        val headerFill = Paint().apply {
            color = 0xFFE0F2EC.toInt()
            style = Paint.Style.FILL
        }
        val zebraFill = Paint().apply {
            color = 0xFFF5FBF7.toInt()
            style = Paint.Style.FILL
        }
        val divider = Paint().apply {
            color = 0xFF006C51.toInt()
            strokeWidth = 1.2f
        }
        val rowDivider = Paint().apply {
            color = 0xFFDCE5DF.toInt()
            strokeWidth = 0.6f
        }
    }
}
