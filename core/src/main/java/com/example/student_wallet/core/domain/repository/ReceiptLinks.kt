package com.example.student_wallet.core.domain.repository

/** Includes transactions that can still be restored by undo. */
interface ReceiptLinks {
    suspend fun linkedIds(path: String): List<Long>
    suspend fun detach(path: String): List<Long>
    suspend fun restoreLinks(path: String, ids: List<Long>)
}
