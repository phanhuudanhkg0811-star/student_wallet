package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.Transaction

/** Mutations of existing transactions. False means the row no longer has the expected state. */
interface TransactionEditor {
    /** Updates editable fields of an active row, preserving its attached receipt. */
    suspend fun update(transaction: Transaction): Boolean
    suspend fun softDelete(id: Long): Boolean
    suspend fun restore(id: Long): Boolean
    /** Only removes a row which is still soft-deleted. */
    suspend fun deletePermanently(id: Long): Boolean
}
