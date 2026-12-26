package com.example.student_wallet.feature.scanner.debt

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextPaint
import android.text.StaticLayout
import android.text.TextUtils
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.payment.qr.QrEncoder
import com.example.student_wallet.core.ui.components.QrCodeImage
import com.example.student_wallet.feature.scanner.R
import java.io.OutputStream

/** Everything a payer needs, on screen and in the image that is sent. */
internal data class PayCard(
    val title: String,
    val caption: String,
    val payload: String,
    val holder: String,
    val bank: String,
    val content: String?,
    /** A few words to the payer, printed above the code. */
    val message: String? = null,
)

@Composable
internal fun RepaymentRequest.payCard(payload: String) = PayCard(
    title = MoneyFormatter.format(amount),
    caption = listOf(content, debtorName).filter { it.isNotBlank() }.joinToString(" · "),
    payload = payload,
    holder = account.holderName,
    bank = "${account.localizedBankName()} · ${account.accountNumber}",
    content = transferContent.takeIf { it.isNotBlank() }?.let { stringResource(R.string.scanner_ask_card_content, it) },
)

@Composable
internal fun ReceivingAccount.payCard(code: MyCode, payload: String) = PayCard(
    title = DebtForms.parseAmount(code.amountText)?.let(MoneyFormatter::format) ?: stringResource(R.string.scanner_ask_card_any),
    caption = "",
    payload = payload,
    holder = holderName,
    bank = "${localizedBankName()} · $accountNumber",
    content = null,
)

// The card leaves the app as an image, so it looks the same in dark mode.
private val Brand = Color(0xFF0A6847)
private val Ink = Color(0xFF10201A)
private val Quiet = Color(0xFF53665E)
private val Bubble = Color(0xFFE3F2EC)

@Composable
internal fun PayCardView(card: PayCard, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        contentColor = Ink,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.fillMaxWidth().background(Brand).padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(card.title, color = Color.White, style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (card.caption.isNotEmpty()) {
                    Text(card.caption, color = Color.White, style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                card.message?.let {
                    Surface(Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = MaterialTheme.shapes.small, color = Bubble, contentColor = Ink) {
                        Text(it, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                QrCodeImage(
                    content = card.payload,
                    modifier = Modifier.widthIn(max = 220.dp).fillMaxWidth(.72f),
                    contentDescription = stringResource(R.string.scanner_debt_cd_vietqr_receive),
                )
                Text(card.holder, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(card.bank, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                card.content?.let { Text(it, color = Quiet, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            }
        }
    }
}

/** Integer scaling and a four-module quiet zone keep the code scannable after another app shrinks the image. */
internal fun writeCardPng(card: PayCard, stream: OutputStream) {
    val matrix = QrEncoder.encode(card.payload)
    val scale = QR_WIDTH / (matrix.size + 8)
    val qr = scale * (matrix.size + 8)
    val header = if (card.caption.isEmpty()) 210 else 290
    val message = card.message?.let(::messageLayout)
    val bubble = if (message == null) 0 else message.height + 2 * BUBBLE_PAD + 40
    val footer = if (card.content == null) 210 else 270
    val bitmap = createBitmap(CARD_WIDTH, header + bubble + 30 + qr + footer)
    try {
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        canvas.drawRect(0f, 0f, CARD_WIDTH.toFloat(), header.toFloat(), Paint().apply { color = Brand.toArgb() })
        canvas.line(card.title, 132f, 100f, Color.White, bold = true)
        if (card.caption.isNotEmpty()) canvas.line(card.caption, 220f, 48f, Color.White)
        if (message != null) {
            val top = header + 40f
            canvas.drawRoundRect(60f, top, CARD_WIDTH - 60f, top + message.height + 2 * BUBBLE_PAD, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Bubble.toArgb() })
            canvas.withTranslation(60f + BUBBLE_PAD, top + BUBBLE_PAD) { message.draw(this) }
        }
        val ink = Paint().apply { color = Ink.toArgb() }
        val startX = (CARD_WIDTH - qr) / 2 + 4 * scale
        val startY = header + bubble + 30 + 4 * scale
        for (y in 0 until matrix.size) for (x in 0 until matrix.size) {
            if (!matrix.isDark(x, y)) continue
            val left = (startX + x * scale).toFloat()
            val top = (startY + y * scale).toFloat()
            canvas.drawRect(left, top, left + scale, top + scale, ink)
        }
        val below = (header + bubble + 30 + qr).toFloat()
        canvas.line(card.holder, below + 50, 52f, Ink, bold = true)
        canvas.line(card.bank, below + 122, 48f, Ink)
        card.content?.let { canvas.line(it, below + 190, 42f, Quiet) }
        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
    } finally {
        bitmap.recycle()
    }
}

private fun Canvas.line(text: String, baseline: Float, size: Float, ink: Color, bold: Boolean = false) {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink.toArgb()
        textSize = size
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }
    val shown = TextUtils.ellipsize(text, paint, CARD_WIDTH - 100f, TextUtils.TruncateAt.END)
    drawText(shown.toString(), CARD_WIDTH / 2f, baseline, paint)
}

private fun messageLayout(text: String): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Ink.toArgb(); textSize = 46f }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, CARD_WIDTH - 120 - 2 * BUBBLE_PAD)
        .setLineSpacing(8f, 1f).setMaxLines(6).setEllipsize(TextUtils.TruncateAt.END).build()
}

private const val CARD_WIDTH = 1080
private const val BUBBLE_PAD = 34
private const val QR_WIDTH = 860
