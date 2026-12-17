package com.example.student_wallet.feature.group.domain

import com.example.student_wallet.core.domain.model.AmountPolicy
import com.example.student_wallet.core.domain.model.ExpenseLineItem
import com.example.student_wallet.core.domain.model.ExpenseSplitShare
import com.example.student_wallet.core.domain.model.SplitMode

data class LineItemDraftInput(
    val id: Long = 0L,
    val itemName: String,
    val itemAmount: Long,
    val assignedMemberIds: List<Long>,
)

sealed interface SplitCalculationResult {
    data class Valid(
        val shares: List<ExpenseSplitShare>,
        val items: List<ExpenseLineItem> = emptyList(),
    ) : SplitCalculationResult

    data class Invalid(
        val discrepancyAmount: Long,
        val remainingBps: Int = 0,
        val reason: String,
    ) : SplitCalculationResult
}

/**
 * Exact-integer 4-mode expense splitting engine (`0 VND` discrepancy guarantee).
 * Remainder distribution (`+1 VND`) deterministically prioritizes [payerMemberId] first
 * (if participating), then remaining participating members in list order.
 */
object ExpenseSplitCalculator {

    const val MIN_AMOUNT = 1L
    const val MAX_AMOUNT = AmountPolicy.MAX_AMOUNT
    const val TOTAL_PERCENTAGE_BPS = 10_000

    fun calculateEqual(
        totalAmount: Long,
        payerMemberId: Long,
        participantIds: List<Long>,
    ): SplitCalculationResult {
        validateTotalAmount(totalAmount)?.let { return it }
        val distinctParticipants = participantIds.distinct()
        if (distinctParticipants.isEmpty()) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Chọn ít nhất 1 thành viên tham gia chia tiền",
            )
        }

        val count = distinctParticipants.size.toLong()
        val base = totalAmount / count
        val remainder = (totalAmount % count).toInt()
        val priorityOrder = orderWithPayerFirst(distinctParticipants, payerMemberId)
        val remainderReceivers = priorityOrder.take(remainder).toSet()

        val shares = distinctParticipants.map { memberId ->
            val delta = if (memberId in remainderReceivers) 1L else 0L
            ExpenseSplitShare(
                memberId = memberId,
                shareAmount = base + delta,
                percentageBps = null,
                remainderDelta = delta,
            )
        }
        return SplitCalculationResult.Valid(shares = shares)
    }

    fun calculatePercentage(
        totalAmount: Long,
        payerMemberId: Long,
        percentageBpsByMember: List<Pair<Long, Int>>,
    ): SplitCalculationResult {
        validateTotalAmount(totalAmount)?.let { return it }
        if (percentageBpsByMember.isEmpty()) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                remainingBps = TOTAL_PERCENTAGE_BPS,
                reason = "Cần ít nhất 1 thành viên tham gia chia",
            )
        }
        if (percentageBpsByMember.any { it.second < 0 }) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                remainingBps = TOTAL_PERCENTAGE_BPS,
                reason = "Phần trăm không được âm",
            )
        }

        val totalBps = percentageBpsByMember.sumOf { it.second }
        if (totalBps != TOTAL_PERCENTAGE_BPS) {
            val remainingBps = TOTAL_PERCENTAGE_BPS - totalBps
            val approxMissing = (totalAmount * remainingBps.toLong()) / TOTAL_PERCENTAGE_BPS
            return SplitCalculationResult.Invalid(
                discrepancyAmount = approxMissing,
                remainingBps = remainingBps,
                reason = if (remainingBps > 0) {
                    "Còn thiếu ${formatBps(remainingBps)} để đủ 100%"
                } else {
                    "Vượt quá 100% (${formatBps(-remainingBps)})"
                },
            )
        }

        val baseShares = percentageBpsByMember.map { (memberId, bps) ->
            memberId to ((totalAmount * bps.toLong()) / TOTAL_PERCENTAGE_BPS.toLong())
        }
        val remainder = (totalAmount - baseShares.sumOf { it.second }).toInt()
        val eligibleIds = percentageBpsByMember.filter { it.second > 0 }.map { it.first }
        val remainderReceivers = orderWithPayerFirst(eligibleIds, payerMemberId).take(remainder).toSet()

        val bpsMap = percentageBpsByMember.toMap()
        val shares = baseShares.map { (memberId, base) ->
            val delta = if (memberId in remainderReceivers) 1L else 0L
            ExpenseSplitShare(
                memberId = memberId,
                shareAmount = base + delta,
                percentageBps = bpsMap[memberId],
                remainderDelta = delta,
            )
        }
        return SplitCalculationResult.Valid(shares = shares)
    }

    fun calculateFixed(
        totalAmount: Long,
        fixedAmountsByMember: List<Pair<Long, Long>>,
    ): SplitCalculationResult {
        validateTotalAmount(totalAmount)?.let { return it }
        if (fixedAmountsByMember.isEmpty()) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Chọn ít nhất 1 thành viên tham gia",
            )
        }
        if (fixedAmountsByMember.any { it.second < 0L }) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Số tiền chia không được âm",
            )
        }

        val assignedSum = fixedAmountsByMember.sumOf { it.second }
        val discrepancy = totalAmount - assignedSum
        if (discrepancy != 0L) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = discrepancy,
                reason = if (discrepancy > 0L) "Còn thiếu $discrepancy đ" else "Dư ${-discrepancy} đ",
            )
        }
        if (fixedAmountsByMember.none { it.second > 0L }) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Ít nhất một thành viên phải có số tiền lớn hơn 0",
            )
        }

        val shares = fixedAmountsByMember.map { (memberId, amount) ->
            ExpenseSplitShare(
                memberId = memberId,
                shareAmount = amount,
                percentageBps = null,
                remainderDelta = 0L,
            )
        }
        return SplitCalculationResult.Valid(shares = shares)
    }

    fun calculateByItem(
        totalAmount: Long,
        payerMemberId: Long,
        items: List<LineItemDraftInput>,
        participantOrder: List<Long>,
    ): SplitCalculationResult {
        validateTotalAmount(totalAmount)?.let { return it }
        if (items.isEmpty()) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Thêm ít nhất 1 món trong hóa đơn",
            )
        }

        items.forEach { item ->
            if (item.itemName.trim().isEmpty()) {
                return SplitCalculationResult.Invalid(
                    discrepancyAmount = totalAmount,
                    reason = "Tên món không được để trống",
                )
            }
            if (item.itemAmount <= 0L) {
                return SplitCalculationResult.Invalid(
                    discrepancyAmount = totalAmount,
                    reason = "Giá món '${item.itemName.trim()}' phải lớn hơn 0",
                )
            }
            if (item.assignedMemberIds.isEmpty()) {
                return SplitCalculationResult.Invalid(
                    discrepancyAmount = totalAmount,
                    reason = "Chọn ít nhất 1 người cho món '${item.itemName.trim()}'",
                )
            }
        }

        val itemsTotal = items.sumOf { it.itemAmount }
        val discrepancy = totalAmount - itemsTotal
        if (discrepancy != 0L) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = discrepancy,
                reason = if (discrepancy > 0L) {
                    "Tổng các món còn thiếu $discrepancy đ"
                } else {
                    "Tổng các món đang dư ${-discrepancy} đ"
                },
            )
        }

        val shareTotals = linkedMapOf<Long, Long>()
        val remainderTotals = linkedMapOf<Long, Long>()
        participantOrder.forEach { id ->
            shareTotals[id] = 0L
            remainderTotals[id] = 0L
        }

        val domainItems = mutableListOf<ExpenseLineItem>()
        items.forEach { item ->
            val orderedAssignees = participantOrder.filter { it in item.assignedMemberIds } +
                item.assignedMemberIds.filter { it !in participantOrder }.distinct()
            val itemEqual = calculateEqual(
                totalAmount = item.itemAmount,
                payerMemberId = payerMemberId,
                participantIds = orderedAssignees,
            )
            when (itemEqual) {
                is SplitCalculationResult.Invalid -> return itemEqual
                is SplitCalculationResult.Valid -> {
                    itemEqual.shares.forEach { part ->
                        shareTotals[part.memberId] = (shareTotals[part.memberId] ?: 0L) + part.shareAmount
                        remainderTotals[part.memberId] = (remainderTotals[part.memberId] ?: 0L) + part.remainderDelta
                    }
                    domainItems += ExpenseLineItem(
                        id = item.id,
                        itemName = item.itemName.trim(),
                        itemAmount = item.itemAmount,
                        assignedMemberIds = orderedAssignees,
                    )
                }
            }
        }

        val shares = shareTotals.entries
            .filter { it.value > 0L || it.key in participantOrder }
            .map { (memberId, amount) ->
                ExpenseSplitShare(
                    memberId = memberId,
                    shareAmount = amount,
                    percentageBps = null,
                    remainderDelta = remainderTotals[memberId] ?: 0L,
                )
            }

        return SplitCalculationResult.Valid(shares = shares, items = domainItems)
    }

    private fun validateTotalAmount(totalAmount: Long): SplitCalculationResult.Invalid? {
        if (totalAmount < MIN_AMOUNT || totalAmount > MAX_AMOUNT) {
            return SplitCalculationResult.Invalid(
                discrepancyAmount = totalAmount,
                reason = "Số tiền hợp lệ phải từ 1 đến 999.000.000 đ",
            )
        }
        return null
    }

    internal fun orderWithPayerFirst(
        participants: List<Long>,
        payerMemberId: Long,
    ): List<Long> {
        val distinct = participants.distinct()
        return if (payerMemberId in distinct) {
            listOf(payerMemberId) + distinct.filter { it != payerMemberId }
        } else {
            distinct
        }
    }

    private fun formatBps(bps: Int): String {
        val whole = bps / 100
        val frac = bps % 100
        return if (frac == 0) {
            "$whole%"
        } else {
            "$whole.${frac.toString().padStart(2, '0')}%"
        }
    }
}
