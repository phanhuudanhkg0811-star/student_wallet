package com.example.student_wallet.feature.scanner.qr.pay

import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.repository.SavingGoalRepository
import com.example.student_wallet.core.domain.repository.WalletSavingGoal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PayViewModelTest {
    private val transactions = FakeTransactions()
    private val writer = FakeWriter(transactions)
    private val evidence = FakeEvidence()
    private val store = FakePayStore(PayData(listOf(waitingSession()), lastBank = "icb"))
    private val payments = BankPayments(
        store, writer, FakeLauncher(), evidence, PayConfig(verifiedBanks = setOf("mb")), transactions, { START + 1_000 },
    )

    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(id: String = "s1") = PayViewModel(id, payments, transactions, NoSavings, { START + 1_000 })

    @Test
    fun `coming back checks a few times and then stops`() = runTest {
        val vm = viewModel()
        vm.resume()
        advanceTimeBy(1)
        assertEquals(1, evidence.questions)
        advanceTimeBy(30 * 60_000)
        assertEquals(5, evidence.questions)
        vm.onIntent(PayIntent.CheckAgain)
        advanceTimeBy(1)
        assertEquals(6, evidence.questions)
    }

    @Test
    fun `leaving the screen stops the checks`() = runTest {
        val vm = viewModel()
        vm.resume()
        advanceTimeBy(1)
        vm.pause()
        advanceTimeBy(30 * 60_000)
        assertEquals(1, evidence.questions)
    }

    @Test
    fun `a match ends the checks and waits for the user`() = runTest {
        evidence.signals = listOf(sepay(at = START))
        val vm = viewModel()
        vm.resume()
        advanceUntilIdle()
        assertEquals(1, evidence.questions)
        assertTrue(vm.uiState.value.found!!.sure)
        assertTrue(transactions.rows.value.isEmpty())
        repeat(3) { vm.onIntent(PayIntent.RecordFound) }
        advanceUntilIdle()
        assertEquals(1, transactions.rows.value.size)
        assertEquals(-35_000L, vm.uiState.value.balance)
        assertEquals(35_000L, vm.uiState.value.transaction?.amount)
    }

    @Test
    fun `manual entry and unpaid both ask first`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(PayIntent.Ask(PayQuestion.Manual))
        vm.onIntent(PayIntent.Dismiss)
        advanceUntilIdle()
        assertTrue(transactions.rows.value.isEmpty())
        vm.onIntent(PayIntent.Ask(PayQuestion.NotPaid))
        assertEquals(PayStatus.WAITING, store.data.value.find("s1")?.status)
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertEquals(PayStatus.NOT_PAID, vm.uiState.value.session?.status)
    }

    @Test
    fun `changing how to pay asks about the first app`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(PayIntent.Ask(PayQuestion.Switch("vcb")))
        vm.onIntent(PayIntent.Dismiss)
        advanceUntilIdle()
        assertEquals("mb", vm.uiState.value.session?.bankId)
        vm.onIntent(PayIntent.Ask(PayQuestion.Switch("vcb")))
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertEquals("vcb", vm.uiState.value.session?.bankId)
        assertEquals("vcb", vm.uiState.value.bank?.id)
        assertTrue(transactions.rows.value.isEmpty())

        // An equal expense is asked about, and the answer still means cash.
        transactions.addTransaction(expense())
        vm.onIntent(PayIntent.Ask(PayQuestion.Switch(null)))
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.question is PayQuestion.Similar)
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertEquals(PaymentMethod.CASH, transactions.rows.value.last().paymentMethod)
    }

    @Test
    fun `one answer after coming back is enough`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        repeat(3) { vm.onIntent(PayIntent.Paid) }
        advanceUntilIdle()
        assertEquals(1, transactions.rows.value.size)
        assertEquals(RecordSource.MANUAL, vm.uiState.value.session?.recordedBy)
    }

    @Test
    fun `an equal expense is still asked about and not paid records nothing`() = runTest {
        transactions.addTransaction(expense())
        val vm = viewModel()
        advanceUntilIdle()
        vm.onIntent(PayIntent.Paid)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.question is PayQuestion.Similar)
        vm.onIntent(PayIntent.Dismiss)
        vm.onIntent(PayIntent.NotPaid)
        advanceUntilIdle()
        assertEquals(PayStatus.NOT_PAID, vm.uiState.value.session?.status)
        assertEquals(1, transactions.rows.value.size)
    }

    @Test
    fun `the last bank is selected and a repeated payment asks before opening`() = runTest {
        val draft = payments.create(staticQr, expense())
        val vm = viewModel(draft)
        advanceUntilIdle()
        assertEquals("icb", vm.uiState.value.bank?.id)
        vm.onIntent(PayIntent.OpenBank)
        advanceUntilIdle()
        assertEquals("s1", (vm.uiState.value.question as PayQuestion.Repeat).otherId)
        assertEquals(PayStatus.DRAFT, vm.uiState.value.session?.status)
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertEquals(PayStatus.WAITING, vm.uiState.value.session?.status)
        assertNull(vm.uiState.value.question)
    }

    @Test
    fun `a code without content starts with the wallet code on`() = runTest {
        store.data.value = PayData()
        val open = viewModel(payments.create(staticQr, expense()))
        advanceUntilIdle()
        assertTrue(open.uiState.value.addCode)
        val merchant = viewModel(payments.create(staticQr.copy(content = "DH 001", hasReference = true), expense()))
        advanceUntilIdle()
        assertFalse(merchant.uiState.value.addCode)
    }

    @Test
    fun `the only app on the phone is chosen the first time`() = runTest {
        store.data.value = PayData()
        val launcher = object : BankLauncher by FakeLauncher() {
            override fun installed() = setOf("vcb", PayBanks.demo.id)
        }
        val service = BankPayments(store, writer, launcher, evidence, PayConfig(), transactions, { START })
        val vm = PayViewModel(service.create(staticQr, expense()), service, transactions, NoSavings, { START })
        advanceUntilIdle()
        assertEquals("vcb", vm.uiState.value.bank?.id)
    }

    @Test
    fun `evidence is judged for the bank that paid`() = runTest {
        evidence.state.value = EvidenceState(banks = setOf("mb"))
        val vm = viewModel()
        advanceUntilIdle()
        assertTrue(vm.uiState.value.hasEvidence)
        store.data.value = PayData(listOf(waitingSession().copy(bankId = "vcb")))
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasEvidence)
        vm.resume()
        advanceUntilIdle()
        assertEquals(0, evidence.questions)
    }

    @Test
    fun `a storage error is shown and nothing is recorded`() = runTest {
        val vm = viewModel()
        advanceUntilIdle()
        store.failing = true
        vm.onIntent(PayIntent.Ask(PayQuestion.NotPaid))
        vm.onIntent(PayIntent.Accept)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.failed)
        assertEquals(PayStatus.WAITING, payments.data.first().find("s1")?.status)
    }

    @Test
    fun `the list puts waiting payments first and looks once`() = runTest {
        store.data.value = PayData(
            listOf(
                waitingSession().copy(id = "old", status = PayStatus.NOT_PAID, createdAt = START + 5),
                waitingSession(), waitingSession().copy(id = "draft", status = PayStatus.DRAFT),
            ),
        )
        val vm = PayListViewModel(payments)
        vm.resume()
        advanceUntilIdle()
        assertEquals(listOf("s1", "old"), vm.uiState.value.sessions.map { it.id })
        assertEquals(1, evidence.questions)
    }

    private object NoSavings : SavingGoalRepository {
        override fun observeGoals() = flowOf(emptyList<WalletSavingGoal>())
        override fun observeTotalSavedAmount() = flowOf(0L)
        override suspend fun createGoal(name: String, target: Long, daily: Long) = Unit
        override suspend fun updateGoal(id: Long, name: String, target: Long, daily: Long) = Unit
        override suspend fun contribute(id: Long, amount: Long, note: String) = Unit
    }
}
