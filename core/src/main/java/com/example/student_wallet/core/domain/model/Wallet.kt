package com.example.student_wallet.core.domain.model

/** A wallet is a source of funds, independent of the payment method. */
data class Wallet(
    val id: Long = 0,
    val name: String = "",
    val kind: WalletKind = WalletKind.CASH,
    val color: Int = 0,
    val opening: Long = 0,
    val position: Int = 0,
    val isDefault: Boolean = false,
    val archived: Boolean = false,
)

enum class WalletKind { CASH, BANK, DIGITAL, OTHER }

data class WalletBalance(val wallet: Wallet, val income: Long, val expense: Long, val movement: Long) {
    val balance: Long get() = wallet.opening + income - expense + movement
}

/** A null target means a signed correction. Only the fee appears in the expense ledger. */
data class WalletMovement(
    val id: Long = 0,
    val source: Long,
    val target: Long?,
    val amount: Long,
    val fee: Long,
    val feeTransactionId: Long?,
    val note: String,
    val timestamp: Long,
    val previous: Long,
    val reversedAt: Long? = null,
)

enum class WalletProblem { INSUFFICIENT, CHANGED, DUPLICATE, IN_USE, INVALID }
class WalletException(val problem: WalletProblem) : IllegalStateException(problem.name)

object WalletRules {
    const val MAX_BALANCE = 999_999_999_999L

    fun checkTransfer(source: Long, target: Long, balance: Long, amount: Long, fee: Long) {
        if (source == target || amount !in 1..AmountPolicy.MAX_AMOUNT || fee !in 0..AmountPolicy.MAX_AMOUNT) {
            throw WalletException(WalletProblem.INVALID)
        }
        if (balance < amount + fee) throw WalletException(WalletProblem.INSUFFICIENT)
    }

    fun adjustment(previous: Long, expected: Long, actual: Long, reason: String): Long {
        if (previous != expected) throw WalletException(WalletProblem.CHANGED)
        if (actual !in 0..MAX_BALANCE || actual == previous || reason.isBlank()) {
            throw WalletException(WalletProblem.INVALID)
        }
        return Math.subtractExact(actual, previous)
    }

    fun checkUndo(event: WalletMovement, destinationBalance: Long) {
        if (event.reversedAt != null || event.target == null) throw WalletException(WalletProblem.CHANGED)
        if (destinationBalance < event.amount) throw WalletException(WalletProblem.INSUFFICIENT)
    }
}
