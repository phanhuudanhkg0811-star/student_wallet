package com.example.student_wallet.core.ui.components

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.student_wallet.core.domain.model.CurrencyOption

/**
 * Stateless Compose [VisualTransformation] that groups raw digit strings with currency-specific
 * thousands separators (`.` for VND, `,` for USD/EUR) while preserving exact raw input state.
 */
data class ThousandsGroupingVisualTransformation(
    val currency: CurrencyOption = CurrencyOption.VND,
) : VisualTransformation {

    private val separator: Char
        get() = when (currency) {
            CurrencyOption.VND -> '.'
            CurrencyOption.USD, CurrencyOption.EUR -> ','
        }

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.length <= 3 || raw.any { it !in '0'..'9' }) {
            return TransformedText(text, OffsetMapping.Identity)
        }

        val length = raw.length
        val separatorCount = (length - 1) / 3
        val formattedLength = length + separatorCount
        val origToTrans = IntArray(length + 1)
        val transToOrig = IntArray(formattedLength + 1)
        val sb = StringBuilder(formattedLength)

        for (i in 0 until length) {
            val remaining = length - i
            if (i > 0 && remaining % 3 == 0) {
                transToOrig[sb.length] = i
                sb.append(separator)
            }
            origToTrans[i] = sb.length
            transToOrig[sb.length] = i
            sb.append(raw[i])
        }
        origToTrans[length] = sb.length
        transToOrig[sb.length] = length

        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                origToTrans[offset.coerceIn(0, length)]

            override fun transformedToOriginal(offset: Int): Int =
                transToOrig[offset.coerceIn(0, formattedLength)]
        }

        return TransformedText(AnnotatedString(sb.toString()), offsetMapping)
    }
}
