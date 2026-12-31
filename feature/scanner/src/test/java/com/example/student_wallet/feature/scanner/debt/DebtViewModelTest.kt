package com.example.student_wallet.feature.scanner.debt

import android.net.Uri
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.payment.PaymentQrParser
import com.example.student_wallet.core.domain.payment.PaymentQrResult
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import com.example.student_wallet.core.domain.repository.ReceiptLinks
import com.example.student_wallet.feature.scanner.common.image.ReceiptDeletion
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import com.example.student_wallet.feature.scanner.common.image.ReceiptImageStore
import com.example.student_wallet.feature.scanner.common.image.StoredReceipt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class DebtViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = DebtFakeStore()
    private val wallet = FakeWallet()
    private val server = FakePaymentServer()
    private val payments = DebtPayments(store, wallet, server = server)
    private val images = DebtFakeImageStore()
    private val messages = mutableListOf<String>()
    private val received = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val undoable = mutableListOf<String>()
    private var picture = emptyList<String>()
    private var profile: ReceivingAccount? = null
    private var clock = 1_000L
    private var nextId = 0

    private val account = ReceivingAccount("970436", "0123456789", "Nguyễn Văn A")
    private val request = RepaymentRequest("r", "Bình", 50_000L, "Tiền ăn", account, 10L)
    private val temporary = File("capture_test.jpg")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.createViewModel(
        localBankProfile: LocalBankProfileRepository? = null,
        lookupProfile: suspend () -> ReceivingAccount? = { profile },
    ): DebtViewModel {
        val viewModel = DebtViewModel(
            store = store,
            payments = payments,
            imageStore = images,
            deleteOrphan = { images.delete(it) },
            readPicture = { picture },
            profileAccount = lookupProfile,
            localBankProfile = localBankProfile,
            now = { clock },
            newId = { "id${++nextId}" },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.uiState.collect {}
        }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.effects.collect { effect ->
                when (effect) {
                    is DebtEffect.ShowMessage -> messages.add(effect.message)
                    is DebtEffect.Received -> received.add(effect.id)
                    is DebtEffect.OpenSend -> opened.add(effect.id)
                    is DebtEffect.Undoable -> undoable.add(effect.message)
                }
            }
        }
        advanceUntilIdle()
        return viewModel
    }

    private fun decodeVietQr(request: RepaymentRequest): Pair<String?, String?> {
        val payload = requireNotNull(DebtForms.payload(request)) { "Expected valid VietQR payload" }
        val parsed = PaymentQrParser.parse(payload) as PaymentQrResult.Success
        return parsed.payment.bankBin to parsed.payment.accountNumber
    }

    private fun TestScope.send(viewModel: DebtViewModel, intent: DebtIntent) {
        viewModel.onIntent(intent)
        advanceUntilIdle()
    }

    @Test
    fun openingTheAccountFormPublishesItBeforeLookingUpTheProfile() = runTest(dispatcher) {
        var lookupCalls = 0
        val viewModel = createViewModel {
            lookupCalls++
            delay(1)
            account
        }

        viewModel.onIntent(DebtIntent.EditAccount)

        assertEquals("The lookup must not run synchronously", 0, lookupCalls)
        runCurrent()
        assertEquals(DebtPage.ACCOUNT_FORM, viewModel.uiState.value.page)
        assertNull(viewModel.uiState.value.profileAccount)

        advanceUntilIdle()

        assertEquals(1, lookupCalls)
        assertEquals(account, viewModel.uiState.value.profileAccount)
    }

    @Test
    fun savingTheAccountClosesTheFormAndCancelsThePendingProfileLookup() = runTest(dispatcher) {
        val profileResult = CompletableDeferred<ReceivingAccount?>()
        lateinit var lookupJob: Job
        val viewModel = createViewModel {
            lookupJob = currentCoroutineContext().job
            profileResult.await()
        }

        send(viewModel, DebtIntent.EditAccount)
        send(
            viewModel,
            DebtIntent.ChangeAccountForm(AccountForm("970436", "0123456789", "Nguyễn Văn A")),
        )
        send(viewModel, DebtIntent.SaveAccount)

        assertEquals(account, store.state.value.account)
        assertEquals(DebtPage.LIST, viewModel.uiState.value.page)
        assertTrue(lookupJob.isCancelled)
    }

    @Test
    fun aFailedAccountSaveKeepsThePendingProfileOffer() = runTest(dispatcher) {
        val profileResult = CompletableDeferred<ReceivingAccount?>()
        val viewModel = createViewModel { profileResult.await() }
        val typed = AccountForm("970415", "999999", "Trần B")
        store.failWrites = true

        send(viewModel, DebtIntent.EditAccount)
        send(viewModel, DebtIntent.ShowAccountStep(AccountStep.FORM))
        send(viewModel, DebtIntent.ChangeAccountForm(typed))
        send(viewModel, DebtIntent.SaveAccount)

        val failed = viewModel.uiState.value
        assertEquals(DebtPage.ACCOUNT_FORM, failed.page)
        assertEquals(typed, failed.accountForm)
        assertNull(failed.profileAccount)
        assertNull(store.state.value.account)

        profileResult.complete(account)
        advanceUntilIdle()

        assertEquals(failed.copy(profileAccount = account), viewModel.uiState.value)
    }

    @Test
    fun invalidAccountIsNotStored() = runTest(dispatcher) {
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.EditAccount)
        assertNull(viewModel.uiState.value.profileAccount)
        send(viewModel, DebtIntent.UseProfileAccount)
        assertEquals(AccountStep.CHOOSE, viewModel.uiState.value.accountStep)
        send(viewModel, DebtIntent.SaveAccount)

        assertNull(store.state.value.account)
        assertEquals(AccountError.MISSING_BANK, viewModel.uiState.value.accountError)
    }

    @Test
    fun newRequestAsksForTheAccountFirst() = runTest(dispatcher) {
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.NewRequest)

        assertEquals(DebtPage.ACCOUNT_FORM, viewModel.uiState.value.page)
        assertEquals(1, messages.size)
    }

    @Test
    fun aPrefilledRequestWaitsForTheUserAndIsCreatedOnce() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val viewModel = createViewModel()
        val prefill = requireNotNull(DebtForms.prefill("150000", "Tiền ăn tối"))

        send(viewModel, DebtIntent.StartRequest(prefill))

        val opened = viewModel.uiState.value
        assertEquals(DebtPage.REQUEST_FORM, opened.page)
        assertEquals(RequestForm(amountText = "150000", content = "Tiền ăn tối"), opened.requestForm)
        assertFalse(opened.edited)
        assertTrue(opened.leavesOnBack)
        assertTrue(store.state.value.requests.isEmpty())

        // The payer is never guessed, so the button alone creates nothing.
        send(viewModel, DebtIntent.CreateRequest)
        assertEquals(RequestError.MISSING_DEBTOR, viewModel.uiState.value.requestError)
        assertTrue(store.state.value.requests.isEmpty())

        send(viewModel, DebtIntent.ChangeRequestForm(prefill.copy(people = listOf(Payer("Bình")), amountText = "160000")))
        assertTrue(viewModel.uiState.value.edited)
        viewModel.onIntent(DebtIntent.CreateRequest)
        viewModel.onIntent(DebtIntent.CreateRequest)
        advanceUntilIdle()

        val created = store.state.value.requests.single()
        assertEquals(160_000L, created.amount)
        assertFalse(created.isPaid)
        assertEquals(DebtPage.DETAIL, viewModel.uiState.value.page)
        assertFalse(viewModel.uiState.value.leavesOnBack)
    }

    @Test
    fun aPrefilledRequestWaitsForTheAccount() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val prefill = requireNotNull(DebtForms.prefill("150000", null))

        send(viewModel, DebtIntent.StartRequest(prefill))
        assertEquals(DebtPage.ACCOUNT_FORM, viewModel.uiState.value.page)
        assertTrue(viewModel.uiState.value.leavesOnBack)

        send(viewModel, DebtIntent.ChangeAccountForm(AccountForm("970436", "0123456789", "Nguyễn Văn A")))
        send(viewModel, DebtIntent.SaveAccount)
        assertEquals(prefill, viewModel.uiState.value.requestForm)
        assertTrue(store.state.value.requests.isEmpty())
    }

    @Test
    fun aRequestStartedByHandAfterAPrefilledOneIsEmpty() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.StartRequest(requireNotNull(DebtForms.prefill("150000", "Tiền ăn"))))
        send(viewModel, DebtIntent.Close)
        send(viewModel, DebtIntent.NewRequest)

        assertEquals(DebtForms.newForm, viewModel.uiState.value.requestForm)
        assertFalse(viewModel.uiState.value.edited)
        assertFalse(viewModel.uiState.value.leavesOnBack)
    }

    @Test
    fun creatingARequestStoresItAndShowsItsCode() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.NewRequest)
        send(viewModel, DebtIntent.ChangeRequestForm(RequestForm("50000", "Tiền ăn", listOf(Payer("Bình")))))
        viewModel.onIntent(DebtIntent.CreateRequest)
        viewModel.onIntent(DebtIntent.CreateRequest)
        advanceUntilIdle()

        val created = store.state.value.requests.single()
        assertEquals(RepaymentRequest("id1", "Bình", 50_000L, "Tiền ăn", account, 1_000L, groupId = "id1"), created.copy(paymentCode = null))
        assertTrue(Regex("SW[A-F0-9]{8}").matches(created.paymentCode.orEmpty()))
        val state = viewModel.uiState.value
        assertEquals(DebtPage.DETAIL, state.page)
        assertEquals(created, state.selected)
        assertEquals(50_000L, state.unpaidTotal)
        assertEquals(listOf("id1"), opened)
    }

    @Test
    fun oneBillBecomesOneCodePerPerson() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val vm = createViewModel()
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(DebtForms.newForm.copy(people = listOf("An", "Bình", "Chi").map { Payer(it) }, amountText = "500000", content = "Lẩu")))
        vm.onIntent(DebtIntent.CreateRequest)
        vm.onIntent(DebtIntent.CreateRequest)
        advanceUntilIdle()

        val made = store.state.value.requests
        assertEquals(listOf("An" to 125_000L, "Bình" to 125_000L, "Chi" to 125_000L), made.map { it.debtorName to it.amount })
        assertEquals(3, made.map { it.paymentCode }.toSet().size)
        assertEquals(DebtPage.BATCH, vm.uiState.value.page)
        assertEquals(made, vm.uiState.value.batch)
        assertTrue(opened.isEmpty())

        send(vm, DebtIntent.OpenRequest("id2"))
        assertEquals(DebtPage.DETAIL, vm.uiState.value.page)
        send(vm, DebtIntent.Close)
        assertEquals(DebtPage.BATCH, vm.uiState.value.page)
        send(vm, DebtIntent.Close)
        assertEquals(DebtPage.LIST, vm.uiState.value.page)
        assertEquals(listOf("An", "Bình", "Chi"), vm.uiState.value.recentNames)
    }

    @Test
    fun oneTapRecordsOnceAndUndoTakesItBack() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded), askBeforeReceive = false)
        val vm = createViewModel()
        vm.onIntent(DebtIntent.Receive("r"))
        vm.onIntent(DebtIntent.Receive("r"))
        advanceUntilIdle()
        send(vm, DebtIntent.Receive("r"))
        assertEquals(1, wallet.count)
        assertEquals(listOf("r"), received)
        assertTrue(store.state.value.requests.single().isPaid)

        send(vm, DebtIntent.Undo("r"))
        assertNull(wallet.row.value)
        assertEquals(coded, store.state.value.requests.single())

        send(vm, DebtIntent.Receive("r", record = false))
        assertEquals(1, wallet.count)
        assertTrue(store.state.value.requests.single().isPaid)
    }

    @Test
    fun oneTapNeverAcceptsEvidenceThatDoesNotAddUp() = runTest(dispatcher) {
        val vm = openPaired(ServerPayment(ServerStatus.SHORT, 2, true, 20_000L))
        send(vm, DebtIntent.Receive("r"))
        assertEquals(0, wallet.count)
        assertFalse(store.state.value.requests.single().isPaid)
        assertEquals("r", vm.uiState.value.selected?.id)
    }

    @Test
    fun anAmountAboveTheWalletLimitIsReceivedWithoutAnEntry() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded.copy(amount = 1_000_000_000L)), askBeforeReceive = false)
        val vm = createViewModel()
        send(vm, DebtIntent.Receive("r"))
        assertTrue(store.state.value.requests.single().isPaid)
        assertEquals(0, wallet.count)
    }

    @Test
    fun myCodeRecordsAScanAndUndoLeavesNothingBehind() = runTest(dispatcher) {
        val vm = createViewModel()
        send(vm, DebtIntent.OpenMyCode)
        assertEquals(DebtPage.ACCOUNT_FORM, vm.uiState.value.page)
        send(vm, DebtIntent.Close)
        store.state.value = DebtData(account = account)
        advanceUntilIdle()

        send(vm, DebtIntent.OpenMyCode)
        assertEquals(DebtPage.MY_CODE, vm.uiState.value.page)
        send(vm, DebtIntent.ReceiveMyCode("Quét tại chỗ"))
        assertTrue(store.state.value.requests.isEmpty())

        send(vm, DebtIntent.ChangeMyCode(MyCode("50000")))
        send(vm, DebtIntent.ReceiveMyCode("Quét tại chỗ"))
        assertEquals(50_000L, wallet.row.value?.amount)
        assertEquals(MyCode(), vm.uiState.value.myCode)
        assertEquals(1, vm.uiState.value.paid.size)

        send(vm, DebtIntent.Undo(received.single()))
        assertNull(wallet.row.value)
        assertTrue(store.state.value.requests.isEmpty())
    }

    @Test
    fun aFailedScanEntryLeavesNoRequest() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val vm = createViewModel()
        send(vm, DebtIntent.OpenMyCode)
        send(vm, DebtIntent.ChangeMyCode(MyCode("50000")))
        wallet.failing = true
        send(vm, DebtIntent.ReceiveMyCode("Quét tại chỗ"))
        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(MyCode("50000"), vm.uiState.value.myCode)
    }

    @Test
    fun openingAChatAppIsRememberedButNeverCountsAsPaid() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded), askBeforeReceive = false)
        val vm = createViewModel()
        clock = 9_000L
        send(vm, DebtIntent.Asked("r", "Zalo"))
        assertEquals(coded.copy(askedAtEpochMillis = 9_000L, askedVia = "Zalo"), store.state.value.requests.single())
        send(vm, DebtIntent.Receive("r"))
        send(vm, DebtIntent.Undo("r"))
        assertEquals("Zalo", store.state.value.requests.single().askedVia)
    }

    @Test
    fun invalidRequestShowsTheError() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.NewRequest)
        send(viewModel, DebtIntent.ChangeRequestForm(RequestForm("", "", listOf(Payer("Bình")))))
        send(viewModel, DebtIntent.CreateRequest)

        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(RequestError.INVALID_AMOUNT, viewModel.uiState.value.requestError)
    }

    @Test
    fun editingTheAccountKeepsExistingRequestsUnchanged() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.EditAccount)
        send(
            viewModel,
            DebtIntent.ChangeAccountForm(AccountForm("970415", "999999", "Trần B")),
        )
        send(viewModel, DebtIntent.SaveAccount)

        assertEquals("970415", store.state.value.account?.bankBin)
        assertEquals(account, store.state.value.requests.single().account)
    }

    @Test
    fun markingPaidMovesTheRequestAndCanBeUndone() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()

        clock = 5_000L
        send(viewModel, DebtIntent.SetPaid("r", paid = true))

        assertEquals(DebtTab.UNPAID, viewModel.uiState.value.tab)
        assertEquals(5_000L, store.state.value.requests.single().paidAtEpochMillis)
        assertEquals(50_000L, viewModel.uiState.value.paidTotal)
        assertEquals(0L, viewModel.uiState.value.unpaidTotal)

        send(viewModel, DebtIntent.SetPaid("r", paid = false))

        assertEquals(DebtTab.UNPAID, viewModel.uiState.value.tab)
        assertNull(store.state.value.requests.single().paidAtEpochMillis)
        assertEquals(50_000L, viewModel.uiState.value.unpaidTotal)
        assertTrue(viewModel.uiState.value.paid.isEmpty())
    }

    @Test
    fun confirmingTwicePostsOneIncomeAndUndoOnlyRemovesThatIncome() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request.copy(receiptPath = "p.jpg")))
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest("r"))
        val pay = DebtIntent.SetPaid("r", paid = true, recordInWallet = true)
        vm.onIntent(pay)
        vm.onIntent(pay)
        advanceUntilIdle()
        send(vm, pay)

        val tx = requireNotNull(vm.uiState.value.linkedTransaction)
        assertEquals(1, wallet.count)
        assertEquals(50_000L, tx.amount)
        assertEquals("Thu hồi nợ", tx.categoryName)
        assertEquals("Bình · Tiền ăn", tx.note)
        assertEquals(TransactionType.INCOME, tx.type)
        assertEquals(PaymentMethod.BANK_TRANSFER, tx.paymentMethod)
        assertEquals(clock, tx.timestampEpochMillis)

        val reopened = createViewModel()
        send(reopened, DebtIntent.OpenRequest("r"))
        assertEquals(tx, reopened.uiState.value.linkedTransaction)
        send(reopened, DebtIntent.SetPaid("r", false, expectedTransactionId = tx.id + 1))
        assertEquals(tx, wallet.row.value)
        send(reopened, DebtIntent.SetPaid("r", false, expectedTransactionId = tx.id))
        assertNull(wallet.row.value)
        assertEquals(request.copy(receiptPath = "p.jpg"), store.state.value.requests.single())
        send(reopened, pay)
        assertEquals(2, wallet.count)
        assertEquals(2L, reopened.uiState.value.selected?.walletTransactionId)
    }

    @Test
    fun editingInWalletBlocksDeletionAndDeletingTheRequestKeepsIncome() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest("r"))
        send(vm, DebtIntent.SetPaid("r", true, recordInWallet = true))
        val edited = requireNotNull(wallet.row.value).copy(amount = 777L)
        wallet.row.value = edited
        send(vm, DebtIntent.SetPaid("r", false, expectedTransactionId = edited.id))
        assertEquals(edited, vm.uiState.value.linkedTransaction)
        assertTrue(store.state.value.requests.single().isPaid)
        send(vm, DebtIntent.AskDelete("r"))
        send(vm, DebtIntent.ConfirmDelete)
        assertEquals(edited, wallet.row.value)
        assertTrue(store.state.value.requests.isEmpty())
    }

    @Test
    fun interruptedUndoCanBeRetriedWithoutPostingAgain() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val vm = createViewModel()
        val confirm = DebtIntent.SetPaid("r", true, recordInWallet = true)
        send(vm, confirm)
        val undo = DebtIntent.SetPaid("r", false, expectedTransactionId = 1L)
        store.failWrites = true
        send(vm, undo)
        assertNull(wallet.row.value)
        assertTrue(store.state.value.requests.single().isPaid)
        store.failWrites = false
        val reopened = createViewModel()
        send(reopened, confirm)
        assertEquals(1, wallet.count)
        send(reopened, undo)
        assertEquals(request, store.state.value.requests.single())
        assertNull(wallet.row.value)
    }

    @Test
    fun failedLinkAndOversizedPaymentDoNotPostIncome() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val vm = createViewModel()
        store.failWrites = true
        send(vm, DebtIntent.SetPaid("r", true, recordInWallet = true))
        assertNull(wallet.row.value)
        assertEquals(request, store.state.value.requests.single())
        store.failWrites = false
        store.state.value = DebtData(account, listOf(request.copy(amount = 1_000_000_000L)))
        send(vm, DebtIntent.SetPaid("r", true, recordInWallet = true))
        assertNull(wallet.row.value)
        assertFalse(store.state.value.requests.single().isPaid)
        send(vm, DebtIntent.SetPaid("r", true))
        assertTrue(store.state.value.requests.single().isPaid)
        assertNull(wallet.row.value)
    }

    @Test
    fun attachingSavesThePictureAndDeletesTheTemporaryCopy() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()
        send(viewModel, DebtIntent.OpenRequest("r"))

        send(viewModel, DebtIntent.AttachReceipt("r") { temporary })

        assertEquals(listOf(temporary), images.sources)
        assertEquals("receipt_1.webp", store.state.value.requests.single().receiptPath)
        assertEquals(listOf(temporary.absolutePath), images.deleted)
        assertEquals(false, viewModel.uiState.value.isAttaching)
    }

    @Test
    fun replacingThePictureDeletesTheOldFile() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request.copy(receiptPath = "old.webp")))
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AttachReceipt("r") { temporary })

        assertEquals("receipt_1.webp", store.state.value.requests.single().receiptPath)
        assertEquals(listOf(temporary.absolutePath, "old.webp"), images.deleted)
    }

    @Test
    fun unreadablePictureLeavesTheRequestUnchanged() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request.copy(receiptPath = "old.webp")))
        images.failSave = true
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AttachReceipt("r") { temporary })

        assertEquals("old.webp", store.state.value.requests.single().receiptPath)
        assertEquals(listOf(temporary.absolutePath), images.deleted)
        assertEquals(1, messages.size)
    }

    @Test
    fun failedImportSavesNothing() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AttachReceipt("r") { null })

        assertTrue(images.sources.isEmpty())
        assertNull(store.state.value.requests.single().receiptPath)
        assertEquals(1, messages.size)
    }

    @Test
    fun failedWriteDiscardsTheNewPicture() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()
        store.failWrites = true

        send(viewModel, DebtIntent.AttachReceipt("r") { temporary })

        assertEquals(listOf(temporary.absolutePath, "receipt_1.webp"), images.deleted)
        assertEquals(1, messages.size)
    }

    @Test
    fun pictureForAMissingRequestIsDiscarded() = runTest(dispatcher) {
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AttachReceipt("gone") { temporary })

        assertEquals(listOf(temporary.absolutePath, "receipt_1.webp"), images.deleted)
    }

    @Test
    fun removingThePictureNeedsConfirmation() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request.copy(receiptPath = "old.webp")))
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AskRemoveReceipt("r"))
        assertTrue(images.deleted.isEmpty())

        send(viewModel, DebtIntent.ConfirmRemoveReceipt)

        assertNull(store.state.value.requests.single().receiptPath)
        assertEquals(listOf("old.webp"), images.deleted)
    }

    @Test
    fun dismissingTheDeleteDialogKeepsTheRequest() = runTest(dispatcher) {
        val request = request.copy(receiptPath = "old.webp")
        store.state.value = DebtData(account, listOf(request))
        val viewModel = createViewModel()

        send(viewModel, DebtIntent.AskDelete("r"))
        assertEquals(request, viewModel.uiState.value.pendingDelete)
        send(viewModel, DebtIntent.DismissDialog)
        send(viewModel, DebtIntent.ConfirmDelete)

        assertEquals(listOf(request), store.state.value.requests)
    }

    @Test
    fun deletingARequestAlsoDeletesItsPicture() = runTest(dispatcher) {
        val other = request.copy(id = "other", receiptPath = "other.webp")
        store.state.value = DebtData(
            account,
            listOf(request.copy(receiptPath = "old.webp"), other),
        )
        val viewModel = createViewModel()
        send(viewModel, DebtIntent.OpenRequest("r"))

        send(viewModel, DebtIntent.AskDelete("r"))
        send(viewModel, DebtIntent.ConfirmDelete)

        assertEquals(listOf(other), store.state.value.requests)
        assertEquals(listOf("old.webp"), images.deleted)
        assertEquals(DebtPage.LIST, viewModel.uiState.value.page)
    }

    private fun lunch() = DebtForms.newForm.copy(
        amountText = "500000", content = "Lẩu",
        people = listOf(Payer("An", 50_000, inCash = true), Payer("Bình"), Payer("Chi"), Payer("Huy")),
    )

    @Test
    fun cashIsRecordedOnItsOwnAndCreatingCanBeUndone() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val vm = createViewModel()
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(lunch()))
        send(vm, DebtIntent.CreateRequest)

        val made = store.state.value.requests
        assertEquals(listOf("An" to 50_000L, "An" to 50_000L, "Bình" to 100_000L, "Chi" to 100_000L, "Huy" to 100_000L), made.map { it.debtorName to it.amount })
        val cash = made.single { it.byCash }
        assertTrue(cash.isPaid)
        assertEquals(PaymentMethod.CASH, wallet.row.value?.paymentMethod)
        assertEquals(50_000L, wallet.row.value?.amount)
        // The cash is no code to send.
        assertEquals(4, vm.uiState.value.batch.size)
        val group = vm.uiState.value.openGroups.single()
        assertEquals(listOf(4, 0), listOf(group.people, group.paidPeople))
        assertEquals(50_000L, group.received)

        send(vm, DebtIntent.UndoLast)
        assertTrue(store.state.value.requests.isEmpty())
        assertNull(wallet.row.value)
        assertEquals(lunch(), vm.uiState.value.requestForm)
        // Undoing works once.
        send(vm, DebtIntent.CreateRequest)
        send(vm, DebtIntent.UndoLast)
        send(vm, DebtIntent.UndoLast)
        assertTrue(store.state.value.requests.isEmpty())
    }

    @Test
    fun cashThatCannotBeRecordedLeavesOnlyTheCodes() = runTest(dispatcher) {
        store.state.value = DebtData(account = account)
        val vm = createViewModel()
        wallet.failing = true
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(lunch()))
        send(vm, DebtIntent.CreateRequest)
        assertEquals(4, store.state.value.requests.size)
        assertTrue(store.state.value.requests.none { it.byCash || it.isPaid })
        assertEquals(1, messages.size)
    }

    @Test
    fun receivingAsksFirstUntilToldNotTo() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded, coded.copy(id = "2", paymentCode = "SW12AB34CE")))
        val vm = createViewModel()
        send(vm, DebtIntent.Receive("r"))
        assertEquals("r", vm.uiState.value.pendingReceive?.id)
        assertEquals(0, wallet.count)
        send(vm, DebtIntent.DismissDialog)
        send(vm, DebtIntent.ConfirmReceive(stopAsking = true))
        assertEquals(0, wallet.count)
        assertTrue(store.state.value.askBeforeReceive)

        send(vm, DebtIntent.Receive("r"))
        send(vm, DebtIntent.ConfirmReceive(stopAsking = true))
        assertNull(vm.uiState.value.pendingReceive)
        assertEquals(1, wallet.count)
        assertFalse(store.state.value.askBeforeReceive)
        send(vm, DebtIntent.TakeBack("r"))
        assertNull(wallet.row.value)
        send(vm, DebtIntent.Receive("2"))
        assertEquals(2, wallet.count)

        send(vm, DebtIntent.AskBeforeReceive(true))
        send(vm, DebtIntent.TakeBack("2"))
        assertEquals("2", vm.uiState.value.pendingReceive?.id)
        send(vm, DebtIntent.ConfirmReceive(stopAsking = false))
        assertTrue(store.state.value.requests.none { it.isPaid })
        assertTrue(store.state.value.askBeforeReceive)
    }

    @Test
    fun aChangedAmountGetsANewCodeAndHasToBeSentAgain() = runTest(dispatcher) {
        val sent = coded.copy(groupId = "g", askedAtEpochMillis = 5L, askedVia = "Zalo", receiptPath = "old.webp")
        store.state.value = DebtData(account, listOf(sent, coded.copy(id = "2", groupId = "g", paymentCode = "SW12AB34CE")))
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest("r"))
        send(vm, DebtIntent.Edit("r", "Bình", 30_000, cash = true))

        val (rest, cash, other) = store.state.value.requests
        assertEquals(30_000L to 20_000L, rest.amount to cash.amount)
        assertTrue(rest.changed && rest.paymentCode != "SW12AB34CD" && rest.id != "r" && rest.askedVia == null)
        assertTrue(cash.byCash && cash.isPaid)
        assertEquals(sent.receiptPath, rest.receiptPath)
        assertNull(cash.receiptPath)
        assertEquals(wallet.row.value?.id, cash.walletTransactionId)
        assertEquals(20_000L, wallet.row.value?.amount)
        assertEquals("2", other.id)
        assertEquals(rest.id, vm.uiState.value.selected?.id)
        send(vm, DebtIntent.Asked(rest.id, "Zalo"))
        assertFalse(store.state.value.requests.first().changed)

        send(vm, DebtIntent.UndoLast)
        assertEquals(listOf(sent, other), store.state.value.requests)
        assertNull(wallet.row.value)
        assertEquals("r", vm.uiState.value.selected?.id)
    }

    @Test
    fun aNewNameKeepsTheCodeAndEverythingInCashClosesTheRequest() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded))
        val vm = createViewModel()
        send(vm, DebtIntent.Edit("r", " Bình Tân ", 50_000, cash = false))
        assertEquals(coded.copy(debtorName = "Bình Tân"), store.state.value.requests.single())
        send(vm, DebtIntent.Edit("r", "Bình", 0, cash = false))
        assertEquals(50_000L, store.state.value.requests.single().amount)
        send(vm, DebtIntent.Edit("r", "Bình", 0, cash = true))
        assertTrue(store.state.value.requests.single().let { it.byCash && it.isPaid && it.amount == 50_000L })
        assertEquals(50_000L, wallet.row.value?.amount)
        assertTrue(vm.uiState.value.openGroups.isEmpty())
        send(vm, DebtIntent.UndoLast)
        assertEquals(coded.copy(debtorName = "Bình Tân"), store.state.value.requests.single())
        assertNull(wallet.row.value)
    }

    @Test
    fun failedPartialCashEditPreservesDebt() = runTest(dispatcher) {
        assertFailedCashEditPreservesDebt(30_000)
    }

    @Test
    fun failedFullCashEditPreservesDebt() = runTest(dispatcher) {
        assertFailedCashEditPreservesDebt(0)
    }

    private fun TestScope.assertFailedCashEditPreservesDebt(remaining: Long) {
        val original = coded.copy(groupId = "g", askedAtEpochMillis = 5L, askedVia = "Zalo", receiptPath = "old.webp")
        val before = coded.copy(id = "1", groupId = "g", paymentCode = "SW12AB34CE")
        val after = coded.copy(id = "2", groupId = "g", paymentCode = "SW12AB34CF")
        val rows = listOf(before, original, after)
        store.state.value = DebtData(account, rows)
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest(original.id))
        val selection = vm.uiState.value.selected
        val messageCount = messages.size
        val undoCount = undoable.size
        wallet.failing = true

        send(vm, DebtIntent.Edit(original.id, "Bình", remaining, cash = true))

        assertEquals(original, store.state.value.requests.firstOrNull { it.id == original.id })
        assertEquals(rows, store.state.value.requests)
        assertEquals(selection, vm.uiState.value.selected)
        assertEquals(messageCount + 1, messages.size)
        assertEquals(undoCount, undoable.size)
        assertTrue(received.isEmpty())
        assertNull(wallet.row.value)
    }

    @Test
    fun cashEditCommitFailureRestoresTheOriginalAndCanBeRetried() = runTest(dispatcher) {
        val original = coded.copy(groupId = "g", askedAtEpochMillis = 5L, askedVia = "Zalo", receiptPath = "old.webp")
        val before = coded.copy(id = "1", groupId = "g", paymentCode = "SW12AB34CE")
        val after = coded.copy(id = "2", groupId = "g", paymentCode = "SW12AB34CF")
        val updatedAfter = after.copy(debtorName = "Lan")
        val unrelated = coded.copy(id = "3", paymentCode = "SW12AB34C3")
        store.state.value = DebtData(account, listOf(before, original, after))
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest(original.id))
        val edit = DebtIntent.Edit(original.id, "Bình", 30_000, cash = true)
        wallet.afterLink = {
            store.state.value = store.state.value.updateRequest(after.id) { updatedAfter }.let {
                it.copy(requests = listOf(unrelated) + it.requests)
            }
            throw IOException("room commit failed")
        }

        send(vm, edit)

        val restored = listOf(unrelated, before, original, updatedAfter)
        assertEquals(restored, store.state.value.requests)
        assertEquals(original, vm.uiState.value.selected)
        assertEquals(listOf("Chưa cập nhật xong. Hãy kiểm tra Ví và thử lại."), messages)
        assertTrue(undoable.isEmpty())
        assertTrue(received.isEmpty())
        assertNull(wallet.row.value)

        wallet.afterLink = {}
        send(vm, edit)

        val cash = store.state.value.requests.single { it.byCash }
        assertEquals(20_000L, wallet.row.value?.amount)
        assertEquals(wallet.row.value?.id, cash.walletTransactionId)
        assertEquals(1, wallet.count)
        assertEquals(1, undoable.size)
        send(vm, DebtIntent.UndoLast)
        assertEquals(restored, store.state.value.requests)
        assertNull(wallet.row.value)
    }

    @Test
    fun cancelledFullCashEditRestoresTheOriginalAndPropagatesCancellation() = runTest(dispatcher) {
        val original = coded.copy(groupId = "g", receiptPath = "old.webp")
        val other = coded.copy(id = "other", groupId = "g", paymentCode = "SW12AB34CE")
        val rows = listOf(original, other)
        val cash = coded.copy(id = "cash", byCash = true, groupId = "g", paymentCode = "SW12AB34CF")
        store.state.value = DebtData(account, rows)
        val cancellation = CancellationException("cancelled after linking")
        wallet.afterLink = { throw cancellation }

        val error = runCatching { payments.editForCash(original, null, cash, at = clock) }.exceptionOrNull()

        assertTrue(error is CancellationException)
        assertEquals(cancellation.message, error?.message)
        assertEquals(rows, store.state.value.requests)
        assertNull(wallet.row.value)
    }

    @Test
    fun aCashEditReportsWhenRollbackWouldOverwriteANewerPayment() = runTest(dispatcher) {
        val original = coded.copy(receiptPath = "old.webp")
        val remainder = original.copy(id = "rest", amount = 30_000, paymentCode = "SW12AB34CE")
        val cash = original.copy(
            id = "cash", amount = 20_000, byCash = true, paymentCode = "SW12AB34CF", receiptPath = null,
        )
        val paidRemainder = remainder.copy(paidAtEpochMillis = clock + 1)
        store.state.value = DebtData(account, listOf(original))
        wallet.afterLink = {
            store.state.value = store.state.value.updateRequest(remainder.id) { paidRemainder }
            throw IOException("room commit failed")
        }

        val result = runCatching { payments.editForCash(original, remainder, cash, at = clock) }

        assertTrue(result.exceptionOrNull() is CashEditCompensationFailed)
        assertEquals(paidRemainder, store.state.value.requests.first())
        assertTrue(store.state.value.requests.none { it.id == original.id })
        assertNull(wallet.row.value)
    }

    @Test
    fun aCashEditDoesNotOverwriteAnOriginalPaidDuringPosting() = runTest(dispatcher) {
        val original = coded.copy(groupId = "g", receiptPath = "old.webp")
        val paid = original.copy(paidAtEpochMillis = 99)
        store.state.value = DebtData(account, listOf(original))
        val vm = createViewModel()
        send(vm, DebtIntent.OpenRequest(original.id))
        wallet.beforeLink = { store.state.value = DebtData(account, listOf(paid)) }

        send(vm, DebtIntent.Edit(original.id, "Bình", 30_000, cash = true))

        assertEquals(listOf(paid), store.state.value.requests)
        assertEquals(paid, vm.uiState.value.selected)
        assertEquals(listOf("Thông tin đã thay đổi. Hãy kiểm tra lại khoản thu."), messages)
        assertTrue(undoable.isEmpty())
        assertTrue(received.isEmpty())
        assertNull(wallet.row.value)
    }

    @Test
    fun aCashEditWithoutWalletRecordingStillMarksCashPaid() = runTest(dispatcher) {
        val original = coded.copy(recordInWallet = false, receiptPath = "old.webp")
        store.state.value = DebtData(account, listOf(original))
        val vm = createViewModel()
        wallet.failing = true

        send(vm, DebtIntent.Edit(original.id, "Bình", 30_000, cash = true))

        val (rest, cash) = store.state.value.requests
        assertEquals(30_000L, rest.amount)
        assertEquals(original.receiptPath, rest.receiptPath)
        assertEquals(20_000L, cash.amount)
        assertTrue(cash.byCash && cash.isPaid)
        assertNull(cash.receiptPath)
        assertNull(cash.walletTransactionId)
        assertNull(wallet.row.value)
        assertTrue(messages.isEmpty())
        send(vm, DebtIntent.UndoLast)
        assertEquals(listOf(original), store.state.value.requests)
    }

    @Test
    fun deletingComesBackInTheSamePlace() = runTest(dispatcher) {
        val rows = listOf("1", "2", "3").map { coded.copy(id = it, paymentCode = "SW12AB34C$it", groupId = "g") }
        store.state.value = DebtData(account, rows)
        val vm = createViewModel()
        send(vm, DebtIntent.AskDelete("2"))
        assertEquals(listOf("1", "3"), store.state.value.requests.map { it.id })
        send(vm, DebtIntent.UndoLast)
        assertEquals(rows, store.state.value.requests)

        // Paying one leaves every row where it was.
        store.state.value = store.state.value.updateRequest("1") { it.copy(paidAtEpochMillis = 9L) }
        advanceUntilIdle()
        assertEquals(listOf("1", "2", "3"), vm.uiState.value.groups.single().requests.map { it.id })
        store.state.value = DebtData(account, rows)
        advanceUntilIdle()

        send(vm, DebtIntent.AskDeleteGroup("g"))
        assertEquals("g", vm.uiState.value.pendingGroupDelete?.key)
        assertEquals(3, store.state.value.requests.size)
        send(vm, DebtIntent.ConfirmDelete)
        assertTrue(store.state.value.requests.isEmpty())
        send(vm, DebtIntent.UndoLast)
        assertEquals(rows, store.state.value.requests)
    }

    @Test
    fun peopleJoinAGroupAndAnOldOneToo() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded))
        val vm = createViewModel()
        send(vm, DebtIntent.AddPeople(vm.uiState.value.groups.single().key, "Lan, bình, Mai", 20_000))
        assertEquals(listOf("Bình", "Lan", "Mai"), store.state.value.requests.map { it.debtorName })
        assertEquals(listOf(50_000L, 20_000L, 20_000L), store.state.value.requests.map { it.amount })
        assertEquals(3, vm.uiState.value.groups.single().people)
        send(vm, DebtIntent.AddPeople(vm.uiState.value.groups.single().key, "Lan", 20_000))
        assertEquals(3, store.state.value.requests.size)
        send(vm, DebtIntent.UndoLast)
        assertEquals(listOf("Bình"), store.state.value.requests.map { it.debtorName })
    }

    @Test
    fun repeatingStartsFromTheLastTimeWithoutLeavingTheScreen() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded.copy(paidAtEpochMillis = 20L, groupId = "g")))
        val vm = createViewModel()
        send(vm, DebtIntent.Repeat("g"))
        val state = vm.uiState.value
        assertEquals(listOf(Payer("Bình", 50_000, before = 50_000)), state.requestForm?.people)
        assertFalse(state.edited)
        assertFalse(state.leavesOnBack)
    }

    @Test
    fun theAccountIsFilledFromTheFirstUsableCode() = runTest(dispatcher) {
        val good = requireNotNull(DebtForms.payload(account, MyCode()))
        val vm = createViewModel()
        send(vm, DebtIntent.EditAccount)
        assertEquals(AccountStep.CHOOSE, vm.uiState.value.accountStep)
        send(vm, DebtIntent.ReadAccountCodes(listOf(good)))
        assertEquals(AccountForm(), vm.uiState.value.accountForm)
        send(vm, DebtIntent.ShowAccountStep(AccountStep.SCAN))
        send(vm, DebtIntent.ReadAccountCodes(emptyList()))
        assertNull(vm.uiState.value.accountNote)
        send(vm, DebtIntent.ReadAccountCodes(listOf("https://example.com")))
        assertEquals(AccountNote.NOT_AN_ACCOUNT, vm.uiState.value.accountNote)
        send(vm, DebtIntent.ReadAccountCodes(listOf("https://example.com", good)))
        assertEquals(AccountStep.FORM to AccountNote.READ, vm.uiState.value.accountStep to vm.uiState.value.accountNote)
        assertNull(store.state.value.account)

        // Back goes to the other ways first, and nothing read stays behind.
        assertFalse(vm.uiState.value.leavesOnBack)
        send(vm, DebtIntent.Close)
        assertEquals(AccountStep.CHOOSE to AccountForm(), vm.uiState.value.accountStep to vm.uiState.value.accountForm)

        send(vm, DebtIntent.ReadAccountPicture("content://x"))
        assertEquals(1, messages.size)
        picture = listOf(good)
        send(vm, DebtIntent.ReadAccountPicture("content://x"))
        send(vm, DebtIntent.SaveAccount)
        assertEquals("0123456789", store.state.value.account?.accountNumber)
        assertEquals(DebtPage.LIST, vm.uiState.value.page)
    }

    @Test
    fun theProfileOffersItsAccount() = runTest(dispatcher) {
        profile = account
        val vm = createViewModel()
        send(vm, DebtIntent.EditAccount)
        assertEquals(account, vm.uiState.value.profileAccount)
        assertEquals(AccountForm(), vm.uiState.value.accountForm)
        assertNull(store.state.value.account)
        send(vm, DebtIntent.UseProfileAccount)
        assertEquals(DebtForms.toForm(account), vm.uiState.value.accountForm)
        send(vm, DebtIntent.SaveAccount)
        assertEquals(account, store.state.value.account)
    }

    @Test
    fun aLateProfileOnlyUpdatesTheOfferForTheCurrentAccountForm() = runTest(dispatcher) {
        val firstLookup = CompletableDeferred<ReceivingAccount?>()
        val secondLookup = CompletableDeferred<ReceivingAccount?>()
        lateinit var firstLookupJob: Job
        var lookupCalls = 0
        val vm = createViewModel {
            if (++lookupCalls == 1) {
                firstLookupJob = currentCoroutineContext().job
                // Simulate a read that still returns after its form is dismissed.
                withContext(NonCancellable) { firstLookup.await() }
            } else {
                secondLookup.await()
            }
        }
        val typed = AccountForm("970415", "999999", "Trần B")

        send(vm, DebtIntent.EditAccount)
        assertEquals(DebtPage.ACCOUNT_FORM, vm.uiState.value.page)
        assertNull(vm.uiState.value.profileAccount)
        send(vm, DebtIntent.ShowAccountStep(AccountStep.FORM))
        send(vm, DebtIntent.ChangeAccountForm(typed))
        assertEquals(typed, vm.uiState.value.accountForm)

        send(vm, DebtIntent.Close)
        assertEquals(AccountStep.CHOOSE, vm.uiState.value.accountStep)
        assertTrue(firstLookupJob.isActive)
        send(vm, DebtIntent.Close)
        assertEquals(DebtPage.LIST, vm.uiState.value.page)
        assertTrue(firstLookupJob.isCancelled)

        send(vm, DebtIntent.EditAccount)
        assertEquals(2, lookupCalls)
        assertNull(vm.uiState.value.profileAccount)
        send(vm, DebtIntent.ShowAccountStep(AccountStep.FORM))
        send(vm, DebtIntent.ChangeAccountForm(typed))
        val beforeProfile = vm.uiState.value

        secondLookup.complete(account)
        advanceUntilIdle()
        assertEquals(beforeProfile.copy(profileAccount = account), vm.uiState.value)

        firstLookup.complete(account.copy(accountNumber = "123456"))
        advanceUntilIdle()
        assertEquals(beforeProfile.copy(profileAccount = account), vm.uiState.value)
        assertNull(store.state.value.account)
    }

    @Test fun readFailureCanBeRetriedWithoutLosingRequests() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        store.failReads = true
        val vm = createViewModel()
        assertTrue(vm.uiState.value.loadFailed)
        store.failReads = false
        send(vm, DebtIntent.Retry)
        assertFalse(vm.uiState.value.loadFailed)
        assertEquals(listOf(request), vm.uiState.value.unpaid)
    }

    @Test fun onlyExplicitDeleteDetachesSharedPicturesAndRollsBackOnFailure() = runTest(dispatcher) {
        val path = "old.webp"
        val data = DebtData(account, listOf(request.copy(receiptPath = path), request.copy(id = "2", receiptPath = path)))
        store.state.value = data
        val links = object : ReceiptLinks {
            var active = listOf(5L)
            override suspend fun linkedIds(path: String) = active
            override suspend fun detach(path: String) = active.also { active = emptyList() }
            override suspend fun restoreLinks(path: String, ids: List<Long>) { active = ids }
        }
        val deletion = ReceiptDeletion(images, store, links)
        deletion.deleteOrphan(path)
        assertTrue(images.deleted.isEmpty())
        images.refuseDelete = true
        assertFalse(deletion.deleteEverywhere(path))
        assertEquals(data, store.state.value)
        assertEquals(listOf(5L), links.active)
        images.refuseDelete = false
        store.failWrites = true
        assertTrue(runCatching { deletion.deleteEverywhere(path) }.isFailure)
        assertEquals(listOf(5L), links.active)
        assertTrue(images.deleted.isEmpty())
        store.failWrites = false
        assertTrue(deletion.deleteEverywhere(path))
        assertEquals(listOf(path), images.deleted)
        assertTrue(links.active.isEmpty())
        assertEquals(data.requests.map { it.copy(receiptPath = null) }, store.state.value.requests)
    }

    private val coded = request.copy(paymentCode = "SW12AB34CD")
    private val pending = ServerPayment(ServerStatus.PENDING, 1, false)
    private val matched = ServerPayment(ServerStatus.MATCHED, 2, false, 50_000L)

    private fun TestScope.openPaired(answer: ServerPayment = pending): DebtViewModel {
        store.state.value = DebtData(account, listOf(coded), askBeforeReceive = false)
        server.answer = answer
        server.host.value = "f22.test"
        val viewModel = createViewModel()
        viewModel.onIntent(DebtIntent.OpenRequest("r"))
        runCurrent()
        return viewModel
    }

    private fun DebtViewModel.pay() = DebtIntent.SetPaid("r", true, true,
        seenServer = uiState.value.serverCheck?.payment)

    @Test fun nothingIsSentWithoutPairingOrOutsideAnOpenUnpaidCode() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(coded, request.copy(id = "old"),
            coded.copy(id = "paid", paidAtEpochMillis = 20)))
        val viewModel = createViewModel()
        send(viewModel, DebtIntent.OpenRequest("r"))
        server.host.value = "f22.test"
        send(viewModel, DebtIntent.OpenRequest("old"))
        send(viewModel, DebtIntent.OpenRequest("paid"))
        send(viewModel, DebtIntent.Close)
        assertEquals(0, server.times.size)
        assertNull(viewModel.uiState.value.serverCheck)
    }

    @Test fun checksSlowDownAndStopWithinThreeMinutes() = runTest(dispatcher) {
        server.time = { testScheduler.currentTime / 1_000 }
        openPaired()
        advanceUntilIdle()
        assertEquals(listOf(0L, 5L, 15L, 35L, 75L, 135L), server.times)
    }

    @Test fun checksStopWhenThePageClosesOrSePayReports() = runTest(dispatcher) {
        val viewModel = openPaired()
        send(viewModel, DebtIntent.Close)
        assertEquals(1, server.times.size)

        server.answer = matched
        send(viewModel, DebtIntent.OpenRequest("r"))
        assertEquals(2, server.times.size)
        assertEquals(matched, viewModel.uiState.value.serverCheck?.payment)
        assertTrue(store.state.value.requests.none { it.isPaid })
        assertEquals(0, wallet.count)
    }

    @Test fun failuresKeepTheLastResultAndOnlyRetryWhenUseful() = runTest(dispatcher) {
        val viewModel = openPaired()
        server.failure = ServerFailure.OFFLINE
        advanceUntilIdle()
        assertEquals(6, server.times.size)
        val check = requireNotNull(viewModel.uiState.value.serverCheck)
        assertEquals(pending, check.payment)
        assertEquals(ServerFailure.OFFLINE, check.failure)

        server.failure = ServerFailure.UNAUTHORIZED
        clock += 10_000
        send(viewModel, DebtIntent.CheckServer)
        assertEquals(7, server.times.size)
    }

    @Test fun repeatedTapsOnCheckAgainAreLimited() = runTest(dispatcher) {
        val viewModel = openPaired(matched)
        repeat(5) { send(viewModel, DebtIntent.CheckServer) }
        assertEquals(2, server.times.size)
        clock += 5_000
        send(viewModel, DebtIntent.CheckServer)
        assertEquals(3, server.times.size)
    }

    @Test fun confirmingAMatchRecordsOneIncomeAndItsSource() = runTest(dispatcher) {
        val viewModel = openPaired(matched)
        val pay = viewModel.pay()
        send(viewModel, pay)
        send(viewModel, pay)
        assertEquals(1, wallet.count)
        assertEquals(2, store.state.value.requests.single().serverVersion)

        send(viewModel, DebtIntent.SetPaid("r", false, expectedTransactionId = 1))
        assertNull(store.state.value.requests.single().serverVersion)
        assertNull(wallet.row.value)
    }

    @Test fun aNewSePayResultBlocksTheConfirmationAndIsShown() = runTest(dispatcher) {
        val viewModel = openPaired(matched)
        val pay = viewModel.pay()
        server.answer = ServerPayment(ServerStatus.REVIEW, 3, true)
        send(viewModel, pay)
        assertEquals(0, wallet.count)
        assertFalse(store.state.value.requests.single().isPaid)
        assertEquals(ServerStatus.REVIEW, viewModel.uiState.value.serverCheck?.payment?.status)
    }

    @Test fun manualConfirmationWorksOfflineAndIsNotCreditedToSePay() = runTest(dispatcher) {
        val viewModel = openPaired()
        server.failure = ServerFailure.OFFLINE
        send(viewModel, viewModel.pay())
        assertEquals(1, wallet.count)
        assertTrue(store.state.value.requests.single().isPaid)
        assertNull(store.state.value.requests.single().serverVersion)
    }

    @Test fun pairingNeedsAnAccountAValidAddressAndTheServersApproval() = runTest(dispatcher) {
        val viewModel = createViewModel()
        val connect = DebtIntent.ConnectServer("https://f22.test", "token")
        send(viewModel, connect)
        assertEquals("Hãy lưu tài khoản nhận tiền trước.", viewModel.uiState.value.serverError)
        store.state.value = DebtData(account = account)
        advanceUntilIdle()
        send(viewModel, DebtIntent.ConnectServer("http://f22.test", "token"))
        assertTrue(viewModel.uiState.value.serverError.orEmpty().contains("https://"))
        server.failure = ServerFailure.OTHER_ACCOUNT
        send(viewModel, connect)
        assertEquals(ServerFailure.OTHER_ACCOUNT.message, viewModel.uiState.value.serverError)
        assertNull(viewModel.uiState.value.serverHost)
        server.failure = null
        send(viewModel, connect)
        assertEquals("f22.test", viewModel.uiState.value.serverHost)
        assertNull(viewModel.uiState.value.serverError)
        send(viewModel, DebtIntent.DisconnectServer)
        assertNull(viewModel.uiState.value.serverHost)
    }

    @Test
    fun failedDeleteKeepsThePicture() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request.copy(receiptPath = "old.webp")))
        val viewModel = createViewModel()
        store.failWrites = true

        send(viewModel, DebtIntent.AskDelete("r"))
        send(viewModel, DebtIntent.ConfirmDelete)

        assertEquals(1, store.state.value.requests.size)
        assertTrue(images.deleted.isEmpty())
        assertEquals(1, messages.size)
    }

    @Test
    fun setPaid_roomFailureAfterLink_compensatesDataStoreToUnpaid() = runTest(dispatcher) {
        store.state.value = DebtData(account, listOf(request))
        val failingWallet = object : DebtWallet {
            override fun observe(id: Long) = MutableStateFlow<Transaction?>(null)
            override suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit) {
                link(42L)
                throw IOException("room commit failed")
            }
            override suspend fun reverse(request: RepaymentRequest) = Unit
        }
        val payments = DebtPayments(store, failingWallet, server = server)

        val thrown = runCatching {
            payments.setPaid(DebtIntent.SetPaid("r", paid = true, recordInWallet = true), at = 5_000L)
        }.exceptionOrNull()

        assertTrue(thrown is IOException)
        val saved = store.state.value.requests.single()
        assertFalse(saved.isPaid)
        assertNull(saved.paidAtEpochMillis)
        assertNull(saved.walletTransactionId)
    }

    @Test
    fun unpay_cancelledAfterWalletReverse_stillClearsDataStoreLink() = runTest(dispatcher) {
        val paid = request.copy(paidAtEpochMillis = 2_000L, walletTransactionId = 1L)
        val yieldingStore = object : DebtStore {
            val state = MutableStateFlow(DebtData(account, listOf(paid)))
            override val data = state
            override suspend fun update(transform: (DebtData) -> DebtData) {
                yield()
                state.value = transform(state.value)
            }
        }
        var targetJob: Job? = null
        val cancellingWallet = object : DebtWallet {
            val row = MutableStateFlow<Transaction?>(paid.income(2_000L, 8, "↩️").copy(id = 1L))
            override fun observe(id: Long) = row
            override suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit) = Unit
            override suspend fun reverse(request: RepaymentRequest) {
                row.value = null
                targetJob?.cancel()
            }
        }
        val payments = DebtPayments(yieldingStore, cancellingWallet, server = server)

        val job = launch {
            payments.setPaid(
                DebtIntent.SetPaid("r", paid = false, expectedTransactionId = 1L),
                at = 5_000L,
            )
        }
        targetJob = job
        job.join()

        assertNull(cancellingWallet.row.value)
        val saved = yieldingStore.state.value.requests.single()
        assertNull(saved.paidAtEpochMillis)
        assertNull(saved.walletTransactionId)
    }

    // --- ADR-008: Confirm mismatched VietQR receiving accounts (QR-01..QR-08) ---

    private val bankA = ReceivingAccount("970436", "00010042", "Nguyen Van A")
    private val bankB = ReceivingAccount("970407", "00020789", "Tran Thi B")
    private val bankC = ReceivingAccount("970422", "00039999", "Le Van C")

    private fun bankProfileOf(acc: ReceivingAccount) = BankProfile(
        bankBin = acc.bankBin,
        bankName = acc.bankName,
        accountNumber = acc.accountNumber,
        accountName = acc.holderName,
    )

    private fun twoPersonBatchForm(reason: String = "Lẩu tối") = DebtForms.newForm.copy(
        amountText = "300000",
        content = reason,
        people = listOf(Payer("An"), Payer("Bình")),
        includeMe = true,
    )

    @Test
    fun qr01_neitherAccountUsableRequiresManualSetupAndCreatesNothing() = runTest(dispatcher) {
        val localProfile = FakeLocalBankProfileRepository(BankProfile())
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.NewRequest)

        assertEquals(DebtPage.ACCOUNT_FORM, vm.uiState.value.page)
        assertNull(vm.uiState.value.accountConfirmation)
        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(0, localProfile.saveCalls)
    }

    @Test
    fun qr02_onlySettingsProfileUsableCreatesWithoutPopulatingScannerDefaultAndAllowsManualSetup() = runTest(dispatcher) {
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.NewRequest)

        assertEquals(DebtPage.REQUEST_FORM, vm.uiState.value.page)
        assertEquals(
            RequestAccountReview.Ready(ReceivingAccountSource.SETTINGS, bankB),
            vm.uiState.value.requestAccountReview,
        )

        // Draft survives explicit manual scanner setup and back-out.
        val draft = RequestForm("50000", "Tiền sách", listOf(Payer("An")))
        send(vm, DebtIntent.ChangeRequestForm(draft))
        send(vm, DebtIntent.EditAccount)
        assertEquals(DebtPage.ACCOUNT_FORM, vm.uiState.value.page)
        send(vm, DebtIntent.Close)
        assertEquals(DebtPage.REQUEST_FORM, vm.uiState.value.page)
        assertEquals(draft, vm.uiState.value.requestForm)

        // Submitting uses Settings profile directly with no mismatch prompt and does not populate scanner default.
        send(vm, DebtIntent.CreateRequest)

        assertNull(vm.uiState.value.accountConfirmation)
        assertNull(store.state.value.account)
        assertEquals(0, localProfile.saveCalls)
        val created = store.state.value.requests.single()
        assertEquals(bankB, created.account)
        assertEquals("970407" to "00020789", decodeVietQr(created))
    }

    @Test
    fun qr03_onlyScannerAccountUsableCreatesWithoutPromptAndNeverWritesSettings() = runTest(dispatcher) {
        store.state.value = DebtData(account = bankA)
        val localProfile = FakeLocalBankProfileRepository(BankProfile())
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.NewRequest)
        assertEquals(
            RequestAccountReview.Ready(ReceivingAccountSource.SCANNER, bankA),
            vm.uiState.value.requestAccountReview,
        )
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("75000", "Cà phê", listOf(Payer("Chi")))))
        send(vm, DebtIntent.CreateRequest)

        assertNull(vm.uiState.value.accountConfirmation)
        assertEquals(bankA, store.state.value.account)
        assertEquals(0, localProfile.saveCalls)
        val created = store.state.value.requests.single()
        assertEquals(bankA, created.account)
        assertEquals("970436" to "00010042", decodeVietQr(created))
    }

    @Test
    fun qr04_sameDestinationWithLeadingZeroesAndDifferentHolderNamesUsesScannerWithoutPrompt() = runTest(dispatcher) {
        val scannerAcc = ReceivingAccount("970436", "00010042", "Nguyễn Văn A")
        store.state.value = DebtData(account = scannerAcc)
        val localProfile = FakeLocalBankProfileRepository(
            BankProfile("970436", "Vietcombank", "0001-0042", "NGUYEN VAN KHAC"),
        )
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.NewRequest)
        assertEquals(
            RequestAccountReview.Ready(ReceivingAccountSource.SCANNER, scannerAcc),
            vm.uiState.value.requestAccountReview,
        )
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("60000", "Trà sữa", listOf(Payer("An")))))
        send(vm, DebtIntent.CreateRequest)

        assertNull(vm.uiState.value.accountConfirmation)
        val created = store.state.value.requests.single()
        assertEquals(scannerAcc, created.account)
        assertEquals("Nguyễn Văn A", created.account.holderName)
        assertEquals("970436" to "00010042", decodeVietQr(created))
        assertEquals(0, localProfile.saveCalls)

        // Removing leading zeroes makes it a DIFFERENT destination -> must prompt!
        localProfile.state.value = BankProfile("970436", "Vietcombank", "10042", "Nguyễn Văn A")
        advanceUntilIdle()
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("40000", "Bánh mì", listOf(Payer("Bình")))))
        send(vm, DebtIntent.CreateRequest)

        val conf = requireNotNull(vm.uiState.value.accountConfirmation)
        assertEquals("00010042", conf.scannerAccount.accountNumber)
        assertEquals("10042", conf.settingsAccount.accountNumber)
        assertNull(conf.selected)
    }

    @Test
    fun qr05_and_qr08_mismatchBatchWalkthroughUseOnceVsReplaceAndExistingUnchanged() = runTest(dispatcher) {
        store.state.value = DebtData(account = bankA)
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)

        // First create an earlier request to bankA via Scanner choice once.
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("50000", "Cũ", listOf(Payer("Duy")))))
        send(vm, DebtIntent.CreateRequest)

        val firstConf = requireNotNull(vm.uiState.value.accountConfirmation)
        assertNull("Neither option may be preselected", firstConf.selected)
        assertEquals(1, firstConf.requestCount)
        // Confirming without choosing does nothing.
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))
        assertTrue(store.state.value.requests.isEmpty())

        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SCANNER))
        // Replace-scanner is ignored when Scanner is selected.
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.REPLACE_SCANNER_ACCOUNT))
        assertTrue(store.state.value.requests.isEmpty())

        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))
        val earlier = store.state.value.requests.single()
        val earlierPayloadBefore = requireNotNull(DebtForms.payload(earlier))
        assertEquals("970436" to "00010042", decodeVietQr(earlier))
        assertEquals(bankA, store.state.value.account)

        // Now submit a two-person batch and choose Settings ONCE.
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(twoPersonBatchForm("Lẩu 1")))
        send(vm, DebtIntent.CreateRequest)

        val batchConf = requireNotNull(vm.uiState.value.accountConfirmation)
        assertEquals(2, batchConf.requestCount)
        assertNull(batchConf.selected)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))

        val afterUseOnce = store.state.value.requests
        assertEquals(3, afterUseOnce.size)
        val batch1 = afterUseOnce.drop(1)
        assertEquals(2, batch1.size)
        batch1.forEach { req ->
            assertEquals(bankB, req.account)
            assertEquals("970407" to "00020789", decodeVietQr(req))
        }
        // Scanner default still ends in 0042; Settings untouched.
        assertEquals(bankA, store.state.value.account)
        assertEquals(0, localProfile.saveCalls)

        // Failed creation with REPLACE_SCANNER_ACCOUNT writes neither requests nor scanner default.
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(twoPersonBatchForm("Lẩu lỗi")))
        send(vm, DebtIntent.CreateRequest)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        store.failWrites = true
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.REPLACE_SCANNER_ACCOUNT))
        assertEquals(3, store.state.value.requests.size)
        assertEquals(bankA, store.state.value.account)
        store.failWrites = false

        // Repeat with explicit REPLACE_SCANNER_ACCOUNT -> new requests AND scanner default update to bankB.
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.REPLACE_SCANNER_ACCOUNT))
        val afterReplace = store.state.value.requests
        assertEquals(5, afterReplace.size)
        assertEquals(bankB, store.state.value.account)
        assertEquals(0, localProfile.saveCalls)
        afterReplace.takeLast(2).forEach { req ->
            assertEquals(bankB, req.account)
            assertEquals("970407" to "00020789", decodeVietQr(req))
        }

        // QR-08: Earlier request keeps its embedded snapshot & exact decoded payload after profile change + replacement.
        localProfile.state.value = bankProfileOf(bankC)
        advanceUntilIdle()
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.OpenRequest(earlier.id))
        assertNull(vm.uiState.value.accountConfirmation)
        val reopenedEarlier = requireNotNull(vm.uiState.value.selected)
        assertEquals(bankA, reopenedEarlier.account)
        assertEquals(earlierPayloadBefore, DebtForms.payload(reopenedEarlier))
        assertEquals("970436" to "00010042", decodeVietQr(reopenedEarlier))
    }

    @Test
    fun qr06_changesWhileFormOrConfirmationOpenInvalidateStaleChoiceAndNeverSubmitSilently() = runTest(dispatcher) {
        store.state.value = DebtData(account = bankA)
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)

        // 1. Profile changes while confirmation is open to a third differing account -> resets choice & refreshes.
        val draft = RequestForm("90000", "Tiền điện", listOf(Payer("An")))
        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(draft))
        send(vm, DebtIntent.CreateRequest)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        assertEquals(ReceivingAccountSource.SETTINGS, vm.uiState.value.accountConfirmation?.selected)

        localProfile.state.value = bankProfileOf(bankC)
        advanceUntilIdle()

        val refreshed = requireNotNull(vm.uiState.value.accountConfirmation)
        assertNull("Stale selection must be discarded", refreshed.selected)
        assertTrue(refreshed.refreshedNotice)
        assertEquals(bankC, refreshed.settingsAccount)
        assertTrue(store.state.value.requests.isEmpty())

        // 2. Profile changes while confirmation is open to match scanner -> dismisses dialog, keeps draft, no write.
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        localProfile.state.value = bankProfileOf(bankA)
        advanceUntilIdle()

        assertNull(vm.uiState.value.accountConfirmation)
        assertEquals(draft, vm.uiState.value.requestForm)
        assertTrue(store.state.value.requests.isEmpty())

        // 3. Stale confirmation recheck on submit when profile mutates right as Confirm executes -> writes nothing.
        localProfile.state.value = bankProfileOf(bankB)
        advanceUntilIdle()
        send(vm, DebtIntent.CreateRequest)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        // Mutate getBankProfile() to return bankC without pushing to flow first (simulates race at submit time).
        localProfile.overrideNextRead = bankProfileOf(bankC)
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))

        assertTrue(store.state.value.requests.isEmpty())
        val raceRefreshed = requireNotNull(vm.uiState.value.accountConfirmation)
        assertNull(raceRefreshed.selected)
        assertTrue(raceRefreshed.refreshedNotice)
        assertEquals(bankC, raceRefreshed.settingsAccount)
    }

    @Test
    fun qr07_offlineMismatchCancelKeepsDraftAndWritesNothing() = runTest(dispatcher) {
        store.state.value = DebtData(account = bankA)
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)
        val draft = twoPersonBatchForm("Tiền phòng")

        send(vm, DebtIntent.NewRequest)
        send(vm, DebtIntent.ChangeRequestForm(draft))
        send(vm, DebtIntent.CreateRequest)
        assertNotNull(vm.uiState.value.accountConfirmation)

        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        send(vm, DebtIntent.CancelReceivingAccountConfirmation)

        assertNull(vm.uiState.value.accountConfirmation)
        assertEquals(DebtPage.REQUEST_FORM, vm.uiState.value.page)
        assertEquals(draft, vm.uiState.value.requestForm)
        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(bankA, store.state.value.account)
        assertEquals(0, localProfile.saveCalls)
    }

    @Test
    fun repeatPrefillAndAddPeopleFollowMismatchConfirmation() = runTest(dispatcher) {
        val existing = RepaymentRequest("old", "An", 80_000L, "Tiền mạng", bankA, 50L, paymentCode = "SW11AA22BB", groupId = "g1")
        store.state.value = DebtData(account = bankA, requests = listOf(existing))
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)

        // Repeat / reissue triggers confirmation and encodes chosen destination.
        send(vm, DebtIntent.Repeat("g1"))
        send(vm, DebtIntent.CreateRequest)
        assertNotNull(vm.uiState.value.accountConfirmation)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))
        val repeated = store.state.value.requests.last()
        assertEquals("970407" to "00020789", decodeVietQr(repeated))
        assertEquals("970436" to "00010042", decodeVietQr(existing))

        // Prefilled handoff follows the same confirmation flow.
        send(vm, DebtIntent.Close)
        val prefill = requireNotNull(DebtForms.prefill("120000", "Chia nhóm"))
        send(vm, DebtIntent.StartRequest(prefill))
        send(vm, DebtIntent.ChangeRequestForm(prefill.copy(people = listOf(Payer("Bình")))))
        send(vm, DebtIntent.CreateRequest)
        assertNotNull(vm.uiState.value.accountConfirmation)
        send(vm, DebtIntent.CancelReceivingAccountConfirmation)
        assertEquals(2, store.state.value.requests.size)

        // AddPeople to an existing group also confirms mismatch.
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.AddPeople("g1", "Chi, Duy", 40_000L))
        val addConf = requireNotNull(vm.uiState.value.accountConfirmation)
        assertEquals(2, addConf.requestCount)
        send(vm, DebtIntent.SelectConfirmationAccount(ReceivingAccountSource.SETTINGS))
        send(vm, DebtIntent.ConfirmReceivingAccount(AccountConfirmationAction.USE_ONCE))
        assertEquals(4, store.state.value.requests.size)
        store.state.value.requests.takeLast(2).forEach { req ->
            assertEquals("970407" to "00020789", decodeVietQr(req))
        }
    }

    @Test
    fun malformedAccountsAreUnavailableNeverEncodedAndNeverAutoRepaired() = runTest(dispatcher) {
        // Malformed Settings (blank holder name) + valid Scanner -> uses Scanner, identifies Settings needs attention.
        store.state.value = DebtData(account = bankA)
        val brokenProfile = BankProfile("970407", "Techcombank", "00020789", "")
        val localProfile = FakeLocalBankProfileRepository(brokenProfile)
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.NewRequest)
        assertEquals(
            RequestAccountReview.Ready(
                source = ReceivingAccountSource.SCANNER,
                account = bankA,
                settingsInvalid = AccountError.MISSING_HOLDER_NAME,
            ),
            vm.uiState.value.requestAccountReview,
        )
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("30000", "Nước", listOf(Payer("An")))))
        send(vm, DebtIntent.CreateRequest)
        assertNull(vm.uiState.value.accountConfirmation)
        assertEquals(bankA, store.state.value.requests.single().account)
        assertEquals(brokenProfile, localProfile.state.value)
        assertEquals(0, localProfile.saveCalls)

        // Malformed Scanner (invalid BIN) + valid Settings -> uses Settings, identifies Scanner needs attention, never overwrites Scanner.
        val brokenScanner = ReceivingAccount("111111", "00010042", "Broken")
        store.state.value = DebtData(account = brokenScanner)
        localProfile.state.value = bankProfileOf(bankB)
        advanceUntilIdle()
        send(vm, DebtIntent.Close)
        send(vm, DebtIntent.NewRequest)
        assertEquals(
            RequestAccountReview.Ready(
                source = ReceivingAccountSource.SETTINGS,
                account = bankB,
                scannerInvalid = AccountError.MISSING_BANK,
            ),
            vm.uiState.value.requestAccountReview,
        )
        send(vm, DebtIntent.ChangeRequestForm(RequestForm("45000", "Cơm", listOf(Payer("Bình")))))
        send(vm, DebtIntent.CreateRequest)
        assertEquals(bankB, store.state.value.requests.single().account)
        assertEquals(brokenScanner, store.state.value.account)
    }

    @Test
    fun pendingAndFailedProfileLookupStayDistinctFromAbsentRetainDraftAndAllowRetry() = runTest(dispatcher) {
        val gate = CompletableDeferred<BankProfile>()
        val localProfile = FakeLocalBankProfileRepository(
            initial = bankProfileOf(bankB),
            pendingGate = gate,
        )
        val vm = createViewModel(localBankProfile = localProfile)
        val draft = RequestForm("55000", "Gửi xe", listOf(Payer("An")))

        // Pending lookup retains draft and never proceeds silently as if absent.
        send(vm, DebtIntent.StartRequest(draft))
        assertEquals(DebtPage.REQUEST_FORM, vm.uiState.value.page)
        assertEquals(RequestAccountReview.CheckingProfile, vm.uiState.value.requestAccountReview)
        send(vm, DebtIntent.CreateRequest)
        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(draft, vm.uiState.value.requestForm)

        // Failed lookup stays distinct from absent, retains draft, and can be retried.
        localProfile.failReads = true
        gate.complete(bankProfileOf(bankB))
        advanceUntilIdle()
        assertEquals(DebtPage.REQUEST_FORM, vm.uiState.value.page)
        assertEquals(RequestAccountReview.ProfileLookupFailed(scannerAccount = null), vm.uiState.value.requestAccountReview)
        send(vm, DebtIntent.CreateRequest)
        assertTrue(store.state.value.requests.isEmpty())
        assertEquals(draft, vm.uiState.value.requestForm)

        // Retry recovers and enables QR-02 creation.
        localProfile.failReads = false
        send(vm, DebtIntent.RetryProfileLookup)
        assertEquals(
            RequestAccountReview.Ready(ReceivingAccountSource.SETTINGS, bankB),
            vm.uiState.value.requestAccountReview,
        )
        send(vm, DebtIntent.CreateRequest)
        assertEquals(bankB, store.state.value.requests.single().account)
    }

    @Test
    fun saveAccountNeverWritesSettingsBankProfile() = runTest(dispatcher) {
        val localProfile = FakeLocalBankProfileRepository(bankProfileOf(bankB))
        val vm = createViewModel(localBankProfile = localProfile)

        send(vm, DebtIntent.EditAccount)
        send(vm, DebtIntent.ChangeAccountForm(AccountForm("970436", "00010042", "Nguyen Van A")))
        send(vm, DebtIntent.SaveAccount)

        assertEquals(bankA, store.state.value.account)
        assertEquals(bankProfileOf(bankB), localProfile.state.value)
        assertEquals(0, localProfile.saveCalls)
    }
}

private class FakeLocalBankProfileRepository(
    initial: BankProfile = BankProfile(),
    private val pendingGate: CompletableDeferred<BankProfile>? = null,
) : LocalBankProfileRepository {
    val state = MutableStateFlow(initial)
    var failReads = false
    var overrideNextRead: BankProfile? = null
    var saveCalls = 0
    var clearCalls = 0

    override fun observeBankProfile() = flow {
        if (pendingGate != null) {
            pendingGate.await()
        }
        if (failReads) throw IOException("profile read failed")
        emitAll(state)
    }

    override suspend fun getBankProfile(): BankProfile {
        if (pendingGate != null && !pendingGate.isCompleted) {
            pendingGate.await()
        }
        if (failReads) throw IOException("profile read failed")
        val next = overrideNextRead
        if (next != null) {
            overrideNextRead = null
            return next
        }
        return state.value
    }

    override suspend fun saveBankProfile(profile: BankProfile) {
        saveCalls++
        state.value = profile
    }

    override suspend fun clearBankProfile() {
        clearCalls++
        state.value = BankProfile()
    }
}

private class FakePaymentServer : PaymentServer {
    override val available = true
    override val host = MutableStateFlow<String?>(null)
    override val bankBin = MutableStateFlow<String?>(null)
    override suspend fun expense(id: String, code: String, amount: Long, bankBin: String) = emptyList<ServerDebit>()
    var answer = ServerPayment(ServerStatus.PENDING, 1, false)
    var failure: ServerFailure? = null
    var time: () -> Long = { 0 }
    val times = mutableListOf<Long>()

    override suspend fun connect(address: String, token: String, account: ReceivingAccount) {
        failure?.let { throw ServerException(it) }
        host.value = "f22.test"
    }

    override suspend fun disconnect() {
        host.value = null
    }

    override suspend fun check(request: RepaymentRequest): ServerPayment {
        times += time()
        failure?.let { throw ServerException(it) }
        return answer
    }
}

private class DebtFakeStore : DebtStore {
    val state = MutableStateFlow(DebtData())
    var failWrites = false

    var failReads = false
    override val data = flow {
        if (failReads) throw IOException("read failed")
        emitAll(state)
    }

    override suspend fun update(transform: (DebtData) -> DebtData) {
        if (failWrites) throw IOException("write failed")
        state.value = transform(state.value)
    }
}

private class DebtFakeImageStore : ReceiptImageStore {
    val sources = mutableListOf<File>()
    val deleted = mutableListOf<String>()
    var refuseDelete = false
    var failSave = false

    override fun newCaptureFile(): File = File("capture_new.jpg")

    override suspend fun importFromUri(uri: Uri): File? = null

    override suspend fun saveAsReceipt(source: File): String {
        if (failSave) throw IOException("not an image")
        sources += source
        return "receipt_${sources.size}.webp"
    }

    override suspend fun listReceipts(): List<StoredReceipt> = emptyList()

    override suspend fun delete(path: String): Boolean {
        if (refuseDelete) return false
        deleted += path
        return true
    }
}

private class FakeWallet : DebtWallet {
    val row = MutableStateFlow<Transaction?>(null)
    var count = 0
    var failing = false
    var beforeLink: () -> Unit = {}
    var afterLink: () -> Unit = {}

    override fun observe(id: Long) = row

    override suspend fun post(request: RepaymentRequest, at: Long, link: suspend (Long) -> Unit) {
        if (failing) throw IOException("room")
        val id = count + 1L
        beforeLink()
        link(id)
        afterLink()
        count++
        row.value = request.income(at, 8, "↩️").copy(id = id)
    }

    override suspend fun reverse(request: RepaymentRequest) {
        val current = row.value ?: return
        if (!request.matchesIncome(current)) throw IncomeChanged()
        row.value = null
    }
}
