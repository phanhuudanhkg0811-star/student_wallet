package com.example.student_wallet.core.domain.backup

/**
 * Count-only preview of how restoring a `.wallet` backup will affect local recurring bills (ADR-010).
 *
 * Intentionally excludes schedule names, amounts, category names, and device-local pending IDs.
 */
sealed interface RecurringRestorePreview {
    /** `recurring_schedules.json` is absent; existing local schedules will be kept. */
    data object Retain : RecurringRestorePreview

    /**
     * `recurring_schedules.json` is present and valid, and at least one deduplicated schedule
     * matches an `EXPENSE` category in the staged database.
     */
    data class Replace(
        val validCount: Int,
        val skippedCount: Int,
    ) : RecurringRestorePreview {
        init {
            require(validCount > 0) { "Replace requires validCount > 0; use DestructiveZero for zero valid schedules" }
            require(skippedCount >= 0) { "skippedCount must be non-negative" }
        }
    }

    /**
     * `recurring_schedules.json` is present and valid, but restoring will replace local schedules
     * with zero bills (either `schedules: []` or every deduplicated schedule was orphaned).
     */
    data class DestructiveZero(
        val reason: Reason,
        val skippedCount: Int,
    ) : RecurringRestorePreview {
        enum class Reason {
            PRESENT_EMPTY,
            ALL_ORPHANED,
        }

        init {
            when (reason) {
                Reason.PRESENT_EMPTY -> require(skippedCount == 0) { "PRESENT_EMPTY must have skippedCount == 0" }
                Reason.ALL_ORPHANED -> require(skippedCount > 0) { "ALL_ORPHANED must have skippedCount > 0" }
            }
        }
    }

    /**
     * `recurring_schedules.json` is present and valid, but staged `EXPENSE` categories could not be
     * inspected (older schema lacking `categories` or `type`, or read-only query failure).
     * Never infers zero valid or zero skipped schedules.
     */
    data object Unavailable : RecurringRestorePreview

    /**
     * `recurring_schedules.json` is present but failed decoding or validation.
     * Hard-blocks restore confirmation before any destructive write.
     */
    data object InvalidPayload : RecurringRestorePreview

    val requiresAcknowledgment: Boolean
        get() = this is DestructiveZero || this is Unavailable

    val isConfirmBlocked: Boolean
        get() = this is InvalidPayload

    companion object {
        fun compute(
            recurringSchedulesJson: String?,
            readStagedExpenseCategoryIds: () -> Set<Long>?,
        ): RecurringRestorePreview {
            if (recurringSchedulesJson == null) return Retain
            val decoded = RecurringScheduleBackupCodec.decode(recurringSchedulesJson)
                .getOrElse { return InvalidPayload }
            val stagedExpenseCategoryIds = runCatching { readStagedExpenseCategoryIds() }.getOrNull()
                ?: return Unavailable
            return fromRestorePlan(
                RecurringScheduleBackupCodec.reconcileAgainstCategories(decoded, stagedExpenseCategoryIds),
            )
        }

        fun fromRestorePlan(plan: RecurringRestorePlan): RecurringRestorePreview {
            val validCount = plan.validSchedules.size
            val skippedCount = plan.skippedCount
            return when {
                validCount > 0 -> Replace(validCount = validCount, skippedCount = skippedCount)
                skippedCount > 0 -> DestructiveZero(
                    reason = DestructiveZero.Reason.ALL_ORPHANED,
                    skippedCount = skippedCount,
                )
                else -> DestructiveZero(
                    reason = DestructiveZero.Reason.PRESENT_EMPTY,
                    skippedCount = 0,
                )
            }
        }

        fun matchesLiveOutcome(
            previewed: RecurringRestorePreview,
            actual: RecurringRestorePreview,
        ): Boolean = when (previewed) {
            Unavailable -> actual !is InvalidPayload
            InvalidPayload -> false
            Retain -> actual == Retain
            is Replace -> actual == previewed
            is DestructiveZero -> actual == previewed
        }
    }
}
