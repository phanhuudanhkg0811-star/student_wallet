package com.example.student_wallet.feature.scanner.qr.pay

import androidx.room.withTransaction
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.BankImportEntity
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.domain.model.Transaction

internal data class Recorded(val transactionId: Long, val source: RecordSource)

internal sealed interface WriteResult {
    data class Saved(val recorded: Recorded) : WriteResult

    /** The debit behind this evidence is already in the wallet through another path. */
    data object Duplicate : WriteResult
}

/** The only way the bank flow adds an expense. */
internal interface ExpenseWriter {
    /** Repeating a session returns the first entry, even after the user deleted it. */
    suspend fun write(sessionId: String, expense: Transaction, source: RecordSource, claims: List<String>): WriteResult

    suspend fun recorded(sessionId: String): Recorded?

    /** Blocks a later import of a debit that this recorded session already covers. */
    suspend fun absorb(claims: List<String>)
}

/**
 * Room is the source of truth. The expense, its link to the session and the evidence claims are
 * committed together, so the DataStore copy can be rebuilt after the process dies at any point.
 */
internal class RoomExpenseWriter(private val db: AppDatabase) : ExpenseWriter {

    override suspend fun write(
        sessionId: String,
        expense: Transaction,
        source: RecordSource,
        claims: List<String>,
    ): WriteResult = try {
        db.withTransaction {
            recorded(sessionId)?.let { return@withTransaction WriteResult.Saved(it) }
            if ((claims + "qrpay:$sessionId").any { !claim(it) }) throw AlreadyClaimed()
            val id = db.transactionDao().insert(expense.toEntity().copy(walletId = db.walletDao().defaultId() ?: 1L))
            check(claim("${linkPrefix(sessionId)}$id:${source.name}"))
            WriteResult.Saved(Recorded(id, source))
        }
    } catch (_: AlreadyClaimed) {
        // Rolled back, so claims made before the conflict are released again.
        WriteResult.Duplicate
    }

    override suspend fun recorded(sessionId: String): Recorded? {
        val prefix = linkPrefix(sessionId)
        val link = db.budgetDao().bankImportsStartingWith(prefix).singleOrNull() ?: return null
        val (id, source) = link.removePrefix(prefix).split(':')
        return Recorded(id.toLong(), RecordSource.valueOf(source))
    }

    override suspend fun absorb(claims: List<String>) = db.withTransaction { claims.forEach { claim(it) } }

    private suspend fun claim(key: String) = db.budgetDao().claimBankImport(BankImportEntity(key)) != -1L

    private fun linkPrefix(sessionId: String) = "qrpay-tx:$sessionId:"

    private class AlreadyClaimed : Exception()
}
