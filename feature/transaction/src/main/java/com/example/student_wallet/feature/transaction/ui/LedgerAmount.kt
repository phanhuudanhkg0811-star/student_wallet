package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import com.example.student_wallet.core.domain.format.MoneyFormatter
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.motion.WalletMotion
import kotlin.math.roundToLong

/** Animate changes between known totals only. Never interpolate across currencies or loading states. */
@Composable
internal fun LedgerAmount(
    amount: Long,
    currency: CurrencyOption,
    style: TextStyle,
    color: Color,
    income: Boolean? = null,
) {
    fun format(value: Long) = if (income == null) MoneyFormatter.format(value, currency)
        else MoneyFormatter.formatSigned(value, income, currency)

    var shown by remember(currency, income) { mutableLongStateOf(amount) }
    val finalText = remember(amount, currency, income) { format(amount) }
    LaunchedEffect(amount, currency, income) {
        val start = shown
        if (start != amount) {
            animate(0f, 1f, animationSpec = tween(WalletMotion.DURATION_MEDIUM)) { fraction, _ ->
                shown = if (fraction >= 1f) amount else start + ((amount - start) * fraction.toDouble()).roundToLong()
            }
        }
    }
    // TalkBack should announce only the destination, even when the animation is interrupted.
    val label = if (shown == amount) finalText else format(shown)
    Text(
        label,
        Modifier.horizontalScroll(rememberScrollState()).then(
            if (shown == amount) Modifier else Modifier.clearAndSetSemantics { text = AnnotatedString(finalText) },
        ),
        maxLines = 1, softWrap = false, style = style, color = color,
    )
}
