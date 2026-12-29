package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.domain.payment.PaymentInboxState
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
    MY_CODE,
    DETAIL,

    /** Codes that were just created together, to send one by one. */
    BATCH,
}

/** How the receiving account is being entered. */
enum class AccountStep { CHOOSE, SCAN, FORM }

/** What reading a code gave. [NOT_AN_ACCOUNT] stays on screen while the camera keeps looking. */
enum class AccountNote { READ, NAME_MISSING, NOT_AN_ACCOUNT }

data class DebtUiState(
    val inbox: PaymentInboxState = PaymentInboxState(),
    val loadFailed: Boolean = false,
    val serverAvailable: Boolean = false,
    val serverHost: String? = null,
    val serverError: String? = null,
    /** Only set while an unpaid request is open and a server is paired. */
    val serverCheck: ServerCheck? = null,
    val isLoading: Boolean = true,
    val account: ReceivingAccount? = null,
    val unpaid: List<RepaymentRequest> = emptyList(),
    val paid: List<RepaymentRequest> = emptyList(),
    /** Ids in the order they were made. */
    val order: List<String> = emptyList(),
    val tab: DebtTab = DebtTab.UNPAID,
    val accountForm: AccountForm? = null,
    val accountError: AccountError? = null,
    val accountStep: AccountStep = AccountStep.FORM,
    val accountNote: AccountNote? = null,
    /** Goes up each time a code or the profile fills in the form. */
    val accountFill: Int = 0,
    val profileAccount: ReceivingAccount? = null,
    val requestForm: RequestForm? = null,
    val requestError: RequestError? = null,
    val requestAccountReview: RequestAccountReview? = null,
    val accountConfirmation: AccountConfirmation? = null,
    /** What the form was opened with from another screen, until it is created or left. */
    val prefill: RequestForm? = null,
    /** The form before the user touched it. */
    val formStart: RequestForm = RequestForm(),
    val isSaving: Boolean = false,
    val selected: RepaymentRequest? = null,
    val linkedTransaction: Transaction? = null,
    val isAttaching: Boolean = false,
    val pendingDelete: RepaymentRequest? = null,
    val pendingGroupDelete: DebtGroup? = null,
    /** Waits for a second yes before it is marked as received, or as unpaid again. */
    val pendingReceive: RepaymentRequest? = null,
    val receiveRecords: Boolean = true,
    val askBeforeReceive: Boolean = true,
    val pendingReceiptRemoval: RepaymentRequest? = null,
    val myCode: MyCode? = null,
    val batch: List<RepaymentRequest> = emptyList(),
    /** Names used lately, newest first. */
    val recentNames: List<String> = emptyList(),
) {
    val edited: Boolean
        get() = accountForm?.let { it != (account?.let(DebtForms::toForm) ?: AccountForm()) }
            ?: (requestForm != null && requestForm.typed() != formStart.typed())

    /** Choosing how to share is no reason to ask before leaving. */
    private fun RequestForm.typed() = copy(split = false, includeMe = true)

    /** Back leaves to the screen that asked for this form instead of the list, which the user never opened. */
    val leavesOnBack: Boolean
        get() = page == DebtPage.LIST ||
            prefill != null && page != DebtPage.DETAIL && !innerAccountStep && !(page == DebtPage.ACCOUNT_FORM && requestForm != null)

    /** Back returns to the ways of entering an account first. */
    private val innerAccountStep get() = accountForm != null && accountStep != firstAccountStep
    val firstAccountStep: AccountStep
        get() = if (ReceivingAccountResolver.evaluate(account) !is SavedAccountStatus.Valid) {
            AccountStep.CHOOSE
        } else {
            AccountStep.FORM
        }

    val groups: List<DebtGroup> by lazy {
        val place = order.withIndex().associate { (index, id) -> id to index }
        (unpaid + paid).sortedBy { place[it.id] ?: Int.MAX_VALUE }.groups()
    }
    val openGroups: List<DebtGroup> get() = groups.filter { it.isOpen }
    val doneGroups: List<DebtGroup> get() = groups.filterNot { it.isOpen }

    val unpaidTotal: Long get() = unpaid.sumOf { it.amount }
    val paidTotal: Long get() = paid.sumOf { it.amount }

    val page: DebtPage
        get() = when {
            accountForm != null -> DebtPage.ACCOUNT_FORM
            requestForm != null -> DebtPage.REQUEST_FORM
            myCode != null -> DebtPage.MY_CODE
            selected != null -> DebtPage.DETAIL
            batch.isNotEmpty() -> DebtPage.BATCH
            else -> DebtPage.LIST
        }
}

sealed interface DebtIntent {
    data object Retry : DebtIntent
    data class SelectTab(val tab: DebtTab) : DebtIntent

    data object EditAccount : DebtIntent
    data class ChangeAccountForm(val form: AccountForm) : DebtIntent
    data object SaveAccount : DebtIntent
    data class ShowAccountStep(val step: AccountStep) : DebtIntent

    /** Codes the camera sees in one frame. */
    data class ReadAccountCodes(val codes: List<String>) : DebtIntent
    data class ReadAccountPicture(val uri: String) : DebtIntent
    data object UseProfileAccount : DebtIntent

    data object NewRequest : DebtIntent
    data class StartRequest(val form: RequestForm) : DebtIntent
    data class ChangeRequestForm(val form: RequestForm) : DebtIntent
    data object CreateRequest : DebtIntent
    data object RetryProfileLookup : DebtIntent
    data class SelectConfirmationAccount(val source: ReceivingAccountSource) : DebtIntent
    data class ConfirmReceivingAccount(val action: AccountConfirmationAction) : DebtIntent
    data object CancelReceivingAccountConfirmation : DebtIntent

    /** Opens the form with the people and amounts of an earlier collection. */
    data class Repeat(val groupKey: String) : DebtIntent
    data class AddPeople(val groupKey: String, val names: String, val amount: Long) : DebtIntent

    /** [cash] records what was taken off as handed over in cash. */
    data class Edit(val id: String, val name: String, val amount: Long, val cash: Boolean) : DebtIntent

    data class OpenRequest(val id: String) : DebtIntent

    data object OpenMyCode : DebtIntent
    data class ChangeMyCode(val code: MyCode) : DebtIntent

    /** Records what was just paid by scanning the user's own code. [label] stands in for the unknown payer. */
    data class ReceiveMyCode(val label: String) : DebtIntent

    /** Marks a request as received. Evidence that does not add up opens the request instead. */
    data class Receive(val id: String, val record: Boolean = true) : DebtIntent
    data class Undo(val id: String) : DebtIntent

    /** Marks a received payment as unpaid again. */
    data class TakeBack(val id: String) : DebtIntent
    data class ConfirmReceive(val stopAsking: Boolean) : DebtIntent
    data class AskBeforeReceive(val enabled: Boolean) : DebtIntent

    /** Takes back the last creation, change or deletion. */
    data object UndoLast : DebtIntent

    /** Another app was opened to send the code. */
    data class Asked(val id: String, val via: String) : DebtIntent

    /** Leaves the current form or detail page. */
    data object Close : DebtIntent

    data class SetPaid(
        val id: String,
        val paid: Boolean,
        val recordInWallet: Boolean = false,
        val expectedTransactionId: Long? = null,
        val notificationId: String? = null,
        val manuallyReviewed: Set<String> = emptySet(),
        /** The SePay result on screen when the user confirmed. */
        val seenServer: ServerPayment? = null,
    ) : DebtIntent

    /** A plain class, so the token cannot leak through a generated toString. */
    class ConnectServer(val address: String, val token: String) : DebtIntent
    data object DisconnectServer : DebtIntent
    data object CheckServer : DebtIntent

    /** [importCopy] makes a temporary copy of the chosen picture, or returns null on failure. */
    data class AttachReceipt(
        val requestId: String,
        val importCopy: suspend (ReceiptImageStore) -> File?,
    ) : DebtIntent

    data class AskRemoveReceipt(val id: String) : DebtIntent
    data object ConfirmRemoveReceipt : DebtIntent
    data class AskDelete(val id: String) : DebtIntent
    data class AskDeleteGroup(val key: String) : DebtIntent
    data object ConfirmDelete : DebtIntent
    data object DismissDialog : DebtIntent
}

sealed interface DebtEffect {
    data class ShowMessage(val message: String) : DebtEffect

    /** The payment was recorded and can still be taken back. */
    data class Received(val id: String, val message: String) : DebtEffect

    /** Something else changed and [DebtIntent.UndoLast] can take it back. */
    data class Undoable(val message: String) : DebtEffect
    data class OpenSend(val id: String) : DebtEffect
}
