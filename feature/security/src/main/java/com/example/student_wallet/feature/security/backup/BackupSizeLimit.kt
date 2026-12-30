package com.example.student_wallet.feature.security.backup

import java.io.OutputStream

internal class BackupSizeLimitOutputStream(
    private val output: OutputStream,
    maxBytes: Long,
    private val sizeErrorMessage: String,
) : OutputStream() {
    private var remainingBytes = maxBytes

    override fun write(value: Int) {
        checkCapacity(1)
        output.write(value)
        remainingBytes--
    }

    override fun write(buffer: ByteArray, offset: Int, length: Int) {
        if (offset < 0 || length < 0 || offset > buffer.size - length) {
            throw IndexOutOfBoundsException()
        }
        checkCapacity(length)
        output.write(buffer, offset, length)
        remainingBytes -= length
    }

    override fun flush() = output.flush()

    private fun checkCapacity(length: Int) {
        if (length > remainingBytes) {
            throw WalletBackupException(WalletBackupErrorReason.INVALID_FORMAT, sizeErrorMessage)
        }
    }
}
