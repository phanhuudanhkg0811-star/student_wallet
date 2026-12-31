package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.account.BankProfile

/**
 * Validated destination identity for VietQR equality checks (ADR-008).
 * Compares validated bank BIN and normalized account number strings preserving leading zeroes.
 * Holder names and display labels do not participate in destination equality.
 */
data class ReceivingDestination(
    val bankBin: String,
    val accountNumber: String,
)

enum class ReceivingAccountSource {
    SCANNER,
    SETTINGS,
}

enum class AccountConfirmationAction {
    USE_ONCE,
    REPLACE_SCANNER_ACCOUNT,
}

sealed interface SavedAccountStatus {
    data object Absent : SavedAccountStatus

    data class Valid(val account: ReceivingAccount) : SavedAccountStatus {
        val destination: ReceivingDestination
            get() = ReceivingDestination(account.bankBin, account.accountNumber)
    }

    data class Invalid(val error: AccountError) : SavedAccountStatus
}

sealed interface ProfileAccountLookup {
    data object Pending : ProfileAccountLookup
    data class Ready(val status: SavedAccountStatus) : ProfileAccountLookup
    data object Failed : ProfileAccountLookup
}

/** Receiving-account review state displayed on the request form before submission. */
sealed interface RequestAccountReview {
    data object CheckingProfile : RequestAccountReview

    data class ProfileLookupFailed(
        val scannerAccount: ReceivingAccount?,
        val scannerInvalid: AccountError? = null,
    ) : RequestAccountReview

    data class SetupRequired(
        val scannerInvalid: AccountError? = null,
        val settingsInvalid: AccountError? = null,
    ) : RequestAccountReview

    data class Ready(
        val source: ReceivingAccountSource,
        val account: ReceivingAccount,
        val scannerInvalid: AccountError? = null,
        val settingsInvalid: AccountError? = null,
    ) : RequestAccountReview

    data class Mismatch(
        val scannerAccount: ReceivingAccount,
        val settingsAccount: ReceivingAccount,
    ) : RequestAccountReview
}

/** Resolution outcome when attempting to submit a new VietQR request or batch. */
sealed interface AccountResolution {
    data object Pending : AccountResolution
    data object LookupFailed : AccountResolution

    data class SetupRequired(
        val scannerInvalid: AccountError? = null,
        val settingsInvalid: AccountError? = null,
    ) : AccountResolution

    data class UseAccount(
        val source: ReceivingAccountSource,
        val account: ReceivingAccount,
    ) : AccountResolution

    data class NeedsConfirmation(
        val scannerAccount: ReceivingAccount,
        val settingsAccount: ReceivingAccount,
    ) : AccountResolution
}

/** Pending creation bound to a reviewed destination pair until confirmed or discarded. */
sealed interface PendingRequestSubmission {
    val requestCount: Int

    data class FromForm(
        val form: RequestForm,
        override val requestCount: Int,
    ) : PendingRequestSubmission

    data class AddToGroup(
        val groupKey: String,
        val names: String,
        val amount: Long,
        override val requestCount: Int,
    ) : PendingRequestSubmission
}

/**
 * Explicit destination confirmation for mismatched valid scanner and Settings accounts (QR-05..QR-07).
 * Neither account is preselected ([selected] starts as null).
 */
data class AccountConfirmation(
    val submission: PendingRequestSubmission,
    val scannerAccount: ReceivingAccount,
    val settingsAccount: ReceivingAccount,
    val selected: ReceivingAccountSource? = null,
    val refreshedNotice: Boolean = false,
) {
    val requestCount: Int get() = submission.requestCount
}

internal object ReceivingAccountResolver {

    fun evaluate(account: ReceivingAccount?): SavedAccountStatus {
        if (account == null) return SavedAccountStatus.Absent
        if (account.bankBin.isBlank() && account.accountNumber.isBlank() && account.holderName.isBlank()) {
            return SavedAccountStatus.Absent
        }
        return validateNormalized(
            rawBin = account.bankBin,
            rawNumber = account.accountNumber,
            rawHolder = account.holderName,
        )
    }

    fun evaluate(profile: BankProfile?): SavedAccountStatus {
        if (profile == null) return SavedAccountStatus.Absent
        if (
            profile.bankBin.isBlank() &&
            profile.bankName.isBlank() &&
            profile.accountNumber.isBlank() &&
            profile.accountName.isBlank()
        ) {
            return SavedAccountStatus.Absent
        }
        return validateNormalized(
            rawBin = profile.bankBin,
            rawNumber = profile.accountNumber,
            rawHolder = profile.accountName,
        )
    }

    private fun validateNormalized(
        rawBin: String,
        rawNumber: String,
        rawHolder: String,
    ): SavedAccountStatus {
        val normalizedBin = rawBin.trim()
        val normalizedNumber = DebtForms.sanitizeAccountNumber(rawNumber)
        val normalizedHolder = rawHolder.trim()
        val form = AccountForm(
            bankBin = normalizedBin,
            accountNumber = normalizedNumber,
            holderName = normalizedHolder,
        )
        val error = DebtForms.validate(form)
        if (error != null) return SavedAccountStatus.Invalid(error)
        return SavedAccountStatus.Valid(
            ReceivingAccount(
                bankBin = normalizedBin,
                accountNumber = normalizedNumber,
                holderName = normalizedHolder,
            ),
        )
    }

    fun destinationsEqual(first: ReceivingAccount, second: ReceivingAccount): Boolean {
        val evaluatedFirst = evaluate(first) as? SavedAccountStatus.Valid ?: return false
        val evaluatedSecond = evaluate(second) as? SavedAccountStatus.Valid ?: return false
        return evaluatedFirst.destination == evaluatedSecond.destination
    }

    fun resolve(
        scanner: SavedAccountStatus,
        settings: ProfileAccountLookup,
    ): AccountResolution = when (settings) {
        ProfileAccountLookup.Pending -> AccountResolution.Pending
        ProfileAccountLookup.Failed -> AccountResolution.LookupFailed
        is ProfileAccountLookup.Ready -> resolveReady(scanner, settings.status)
    }

    private fun resolveReady(
        scanner: SavedAccountStatus,
        settings: SavedAccountStatus,
    ): AccountResolution = when {
        scanner is SavedAccountStatus.Valid && settings is SavedAccountStatus.Valid -> {
            if (scanner.destination == settings.destination) {
                // QR-04: same destination -> use saved scanner account including its holder name.
                AccountResolution.UseAccount(ReceivingAccountSource.SCANNER, scanner.account)
            } else {
                // QR-05: different valid destinations -> require explicit confirmation.
                AccountResolution.NeedsConfirmation(scanner.account, settings.account)
            }
        }
        // QR-03: only scanner account is usable.
        scanner is SavedAccountStatus.Valid -> AccountResolution.UseAccount(
            ReceivingAccountSource.SCANNER,
            scanner.account,
        )
        // QR-02: only Settings profile is usable (do not populate scanner default).
        settings is SavedAccountStatus.Valid -> AccountResolution.UseAccount(
            ReceivingAccountSource.SETTINGS,
            settings.account,
        )
        // QR-01: neither account is usable -> manual setup required.
        else -> AccountResolution.SetupRequired(
            scannerInvalid = (scanner as? SavedAccountStatus.Invalid)?.error,
            settingsInvalid = (settings as? SavedAccountStatus.Invalid)?.error,
        )
    }

    fun review(
        scanner: SavedAccountStatus,
        settings: ProfileAccountLookup,
    ): RequestAccountReview {
        val scannerInvalid = (scanner as? SavedAccountStatus.Invalid)?.error
        return when (settings) {
            ProfileAccountLookup.Pending -> RequestAccountReview.CheckingProfile
            ProfileAccountLookup.Failed -> RequestAccountReview.ProfileLookupFailed(
                scannerAccount = (scanner as? SavedAccountStatus.Valid)?.account,
                scannerInvalid = scannerInvalid,
            )
            is ProfileAccountLookup.Ready -> {
                val settingsInvalid = (settings.status as? SavedAccountStatus.Invalid)?.error
                when (val resolution = resolveReady(scanner, settings.status)) {
                    is AccountResolution.SetupRequired -> RequestAccountReview.SetupRequired(
                        scannerInvalid = resolution.scannerInvalid,
                        settingsInvalid = resolution.settingsInvalid,
                    )
                    is AccountResolution.UseAccount -> RequestAccountReview.Ready(
                        source = resolution.source,
                        account = resolution.account,
                        scannerInvalid = scannerInvalid,
                        settingsInvalid = settingsInvalid,
                    )
                    is AccountResolution.NeedsConfirmation -> RequestAccountReview.Mismatch(
                        scannerAccount = resolution.scannerAccount,
                        settingsAccount = resolution.settingsAccount,
                    )
                    AccountResolution.Pending -> RequestAccountReview.CheckingProfile
                    AccountResolution.LookupFailed -> RequestAccountReview.ProfileLookupFailed(
                        scannerAccount = (scanner as? SavedAccountStatus.Valid)?.account,
                        scannerInvalid = scannerInvalid,
                    )
                }
            }
        }
    }

    /**
     * Returns only the final digits for masked display, never exposing the full account number.
     * For 5+ character numbers, returns the last 4 characters; for 4-character numbers, returns the last 2.
     */
    fun finalDigits(accountNumber: String): String {
        val normalized = DebtForms.sanitizeAccountNumber(accountNumber)
        return when {
            normalized.length > 4 -> normalized.takeLast(4)
            normalized.length >= 2 -> normalized.takeLast(2)
            else -> ""
        }
    }

    /** Spaces each character of [finalDigits] so TalkBack announces leading zeroes individually. */
    fun spokenFinalDigits(accountNumber: String): String =
        finalDigits(accountNumber).toCharArray().joinToString(" ")
}

internal fun BankProfile.hasAnyField(): Boolean =
    bankBin.isNotBlank() || bankName.isNotBlank() || accountNumber.isNotBlank() || accountName.isNotBlank()
