package com.example.student_wallet.feature.scanner.common.form

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Keep the draft numeric while allowing the cursor to move through grouped VND digits. */
internal object AmountTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (text.any { it !in '0'..'9' }) return TransformedText(text, OffsetMapping.Identity)
        val grouped = text.text.reversed().chunked(3).joinToString(".").reversed()
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                if (offset == 0) 0 else grouped.length - (text.length - offset) - (text.length - offset) / 3

            override fun transformedToOriginal(offset: Int): Int =
                grouped.take(offset).count { it.isDigit() }
        }
        val display = if (grouped.isEmpty()) "" else "$grouped đ"
        return TransformedText(AnnotatedString(display), mapping)
    }
}
