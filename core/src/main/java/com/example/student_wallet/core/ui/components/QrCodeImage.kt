package com.example.student_wallet.core.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.example.student_wallet.core.domain.payment.qr.QrEncoder
import com.example.student_wallet.core.domain.payment.qr.QrMatrix

private const val QUIET_ZONE_MODULES = 4

/**
 * Square QR code of [content]. The colours ignore the theme on purpose: scanners expect dark
 * modules on a light background. Content too long for a QR code leaves the square blank.
 */
@Composable
fun QrCodeImage(
    content: String,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
) {
    val matrix = remember(content) { encodeOrNull(content) }
    val semanticsModifier = if (contentDescription == null) {
        Modifier
    } else {
        Modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    }

    Canvas(modifier = modifier.aspectRatio(1f).then(semanticsModifier)) {
        drawRect(Color.White)
        if (matrix != null) drawModules(matrix)
    }
}

private fun encodeOrNull(content: String): QrMatrix? = try {
    QrEncoder.encode(content)
} catch (_: IllegalArgumentException) {
    null
}

/**
 * Draws with a whole number of pixels per module, so that neighbouring modules share exact edges.
 * Pixels that cannot be distributed evenly widen the quiet zone.
 */
private fun DrawScope.drawModules(matrix: QrMatrix) {
    val totalModules = matrix.size + 2 * QUIET_ZONE_MODULES
    val width = size.width.toInt()
    val height = size.height.toInt()
    val modulePixels = minOf(width, height) / totalModules
    if (modulePixels == 0) return

    val symbolPixels = matrix.size * modulePixels
    val left = (width - symbolPixels) / 2
    val top = (height - symbolPixels) / 2

    for (y in 0 until matrix.size) {
        var x = 0
        while (x < matrix.size) {
            if (!matrix.isDark(x, y)) {
                x++
                continue
            }
            val start = x
            while (matrix.isDark(x, y)) x++
            drawRect(
                color = Color.Black,
                topLeft = Offset(
                    (left + start * modulePixels).toFloat(),
                    (top + y * modulePixels).toFloat(),
                ),
                size = Size(((x - start) * modulePixels).toFloat(), modulePixels.toFloat()),
            )
        }
    }
}
