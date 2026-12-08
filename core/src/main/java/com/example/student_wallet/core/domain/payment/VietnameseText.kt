package com.example.student_wallet.core.domain.payment

import java.text.Normalizer

object VietnameseText {

    private val combiningMarks = Regex("\\p{Mn}+")

    /** "Đi chợ" -> "Di cho". */
    fun removeDiacritics(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(combiningMarks, "")
            .replace('đ', 'd')
            .replace('Đ', 'D')

    /** Printable ASCII with single spaces, cut to [maxLength]; safe to embed in a payment QR. */
    fun toQrSafeText(text: String, maxLength: Int): String =
        removeDiacritics(text)
            .map { if (it in ' '..'~') it else ' ' }
            .joinToString("")
            .replace(Regex(" +"), " ")
            .trim()
            .take(maxLength)
            .trim()
}
