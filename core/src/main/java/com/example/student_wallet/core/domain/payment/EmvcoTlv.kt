package com.example.student_wallet.core.domain.payment

/** One EMVCo data object: a two-digit tag and its value. */
data class TlvField(
    val tag: String,
    val value: String,
)

/**
 * Codec for the EMVCo QR "ID + length + value" format, where both the ID and the length are
 * two decimal digits. Templates (such as tag 38 or 62) are nested payloads of the same format.
 */
object EmvcoTlv {

    private const val HEADER_LENGTH = 4
    private const val MAX_VALUE_LENGTH = 99

    /** Returns null when [payload] is empty or is not well-formed TLV data. */
    fun decode(payload: String): List<TlvField>? {
        if (payload.isEmpty()) return null
        val fields = mutableListOf<TlvField>()
        var index = 0
        while (index < payload.length) {
            if (index + HEADER_LENGTH > payload.length) return null
            val tag = payload.substring(index, index + 2)
            val lengthText = payload.substring(index + 2, index + HEADER_LENGTH)
            if (!tag.isAsciiDigits() || !lengthText.isAsciiDigits()) return null
            val start = index + HEADER_LENGTH
            val end = start + lengthText.toInt()
            if (end > payload.length) return null
            fields += TlvField(tag, payload.substring(start, end))
            index = end
        }
        return fields
    }

    fun encode(fields: List<TlvField>): String = buildString {
        fields.forEach { field ->
            require(field.tag.length == 2 && field.tag.isAsciiDigits()) {
                "Invalid EMVCo tag: ${field.tag}"
            }
            require(field.value.length <= MAX_VALUE_LENGTH) {
                "Value of tag ${field.tag} is longer than $MAX_VALUE_LENGTH characters"
            }
            append(field.tag)
            append(field.value.length.toString().padStart(2, '0'))
            append(field.value)
        }
    }

    private fun String.isAsciiDigits(): Boolean = all { it in '0'..'9' }
}

fun List<TlvField>.valueOf(tag: String): String? = firstOrNull { it.tag == tag }?.value
