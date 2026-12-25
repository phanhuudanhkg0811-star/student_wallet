package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import java.io.File

enum class DebtTab {
    UNPAID,
    PAID,
}

enum class DebtPage {
    LIST,
    ACCOUNT_FORM,
    REQUEST_FORM,
    DETAIL,
}

data class DebtUiState(
    val loadFailed: Boolean = false,
    val isLoading: Boolean = true,
    val account: ReceivingAccount? = null,
    val unpaid: List<RepaymentRequest> = emptyList(),
    val paid: List<RepaymentRequest> = emptyList(),
    val tab: DebtTab = DebtTab.UNPAID,
    val accountForm: AccountForm? = null,
    val accountError: AccountError? = null,
    val requestForm: RequestForm? = null,
    val requestError: RequestError? = null,
    /** What the form was opened with from another screen, until it is created or left. */
    val prefill: RequestForm? = null,
    val isSaving: Boolean = false,
    val selected: RepaymentRequest? = null,
    val linkedTransaction: Transaction? = null,
    val isAttaching: Boolean = false,
    val pendingDelete: RepaymentRequest? = null,
    val pendingReceiptRemoval: RepaymentRequest? = null,
) {
    val edited: Boolean
        get() = accountForm?.let { it != (account?.let(DebtForms::toForm) ?: AccountForm()) }
            ?: (requestForm != null && requestForm != (prefill ?: RequestForm()))

    /** Back leaves to the screen that asked for this form instead of the list, which the user never opened. */
    val leavesOnBack: Boolean
        get() = page == DebtPage.LIST || prefill != null && page != DebtPage.DETAIL

    val unpaidTotal: Long get() = unpaid.sumOf { it.amount }
    val paidTotal: Long get() = paid.sumOf { it.amount }

    val page: DebtPage
        get() = when {
            accountForm != null -> DebtPage.ACCOUNT_FORM
            requestForm != null -> DebtPage.REQUEST_FORM
            selected != null -> DebtPage.DETAIL
            else -> DebtPage.LIST
        }
}

sealed interface DebtIntent {
    data object Retry : DebtIntent
    data class SelectTab(val tab: DebtTab) : DebtIntent

    data object EditAccount : DebtIntent
    data class ChangeAccountForm(val form: AccountForm) : DebtIntent
    data object SaveAccount : DebtIntent

    data object NewRequest : DebtIntent
    data class StartRequest(val form: RequestForm) : DebtIntent
    data class ChangeRequestForm(val form: RequestForm) : DebtIntent
    data object CreateRequest : DebtIntent

    data class OpenRequest(val id: String) : DebtIntent

    /** Leaves the current form or detail page. */
    data object Close : DebtIntent

    data class SetPaid(
        val id: String,
        val paid: Boolean,
        val recordInWallet: Boolean = false,
        val expectedTransactionId: Long? = null,
    ) : DebtIntent

    /** [importCopy] makes a temporary copy of the chosen picture, or returns null on failure. */
    data class AttachReceipt(
        val requestId: String,
        val importCopy: suspend (ReceiptImageStore) -> File?,
    ) : DebtIntent

    data class AskRemoveReceipt(val id: String) : DebtIntent
    data object ConfirmRemoveReceipt : DebtIntent
    data class AskDelete(val id: String) : DebtIntent
    data object ConfirmDelete : DebtIntent
    data object DismissDialog : DebtIntent
}

sealed interface DebtEffect {
    data class ShowMessage(val message: String) : DebtEffect
}
