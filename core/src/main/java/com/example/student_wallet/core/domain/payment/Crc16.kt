package com.example.student_wallet.core.domain.payment

/**
 * CRC-16/CCITT-FALSE (polynomial 0x1021, initial value 0xFFFF, no reflection, no final XOR),
 * the checksum required by the EMVCo QR specification.
 */
object Crc16 {

    private const val POLYNOMIAL = 0x1021
    private const val INITIAL_VALUE = 0xFFFF

    fun ccittFalse(data: String): Int {
        var crc = INITIAL_VALUE
        data.toByteArray(Charsets.UTF_8).forEach { byte ->
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) (crc shl 1) xor POLYNOMIAL else crc shl 1
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    /** Four upper-case hex digits, as written into EMVCo tag 63. */
    fun ccittFalseHex(data: String): String =
        ccittFalse(data).toString(16).uppercase().padStart(4, '0')
}
