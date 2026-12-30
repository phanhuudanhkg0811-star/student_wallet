package com.example.student_wallet.core.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.entity.toEntity
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.BudgetLimit
import com.example.student_wallet.core.domain.repository.BudgetMove
import com.example.student_wallet.core.domain.repository.BudgetPlan
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BudgetRepositoryDatabaseTest {
    private lateinit var database: AppDatabase
    private lateinit var budgets: RoomBudgetRepository

    @Before
    fun setup() {
        database = Room.inMemoryDatabaseBuilder(
            InstrumentationRegistry.getInstrumentation().targetContext,
            AppDatabase::class.java,
        ).build()
        budgets = RoomBudgetRepository(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun removeLimitIsScopedAndReturnedLimitCanBeRestoredExactly() = runBlocking {
        val january = BudgetPlan(LocalDate.of(2020, 1, 1), LocalDate.of(2020, 1, 31), 1_000)
        val february = BudgetPlan(LocalDate.of(2020, 2, 1), LocalDate.of(2020, 2, 29), 1_000)
        budgets.savePlan(january)
        budgets.savePlan(february)
        val selected = BudgetLimit(
            january.key, categoryId = 1, name = "Ăn uống", amount = 300,
            alerts = false, lastNotifiedTier = 90,
        )
        val otherCategory = BudgetLimit(january.key, categoryId = 2, name = "Di chuyển", amount = 200)
        val otherPeriod = BudgetLimit(february.key, categoryId = 1, name = "Ăn uống", amount = 400)
        database.transactionDao().insert(
            Transaction(
                amount = 50_000,
                type = TransactionType.EXPENSE,
                categoryId = 1,
                categoryName = "Ăn uống",
                categoryEmoji = "🍜",
                note = "Cơm trưa",
                paymentMethod = PaymentMethod.CASH,
                timestampEpochMillis = january.start.plusDays(14).atTime(12, 0)
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            ).toEntity(),
        )
        listOf(selected, otherCategory, otherPeriod).forEach { budgets.setLimit(it) }
        val transactionsBefore = database.transactionDao().observeAll().first()

        val removed = budgets.removeLimit(january.key, categoryId = 1)

        assertEquals(selected, removed)
        assertEquals(setOf(otherCategory, otherPeriod), budgets.observeBudgets().first().toSet())
        assertEquals(transactionsBefore, database.transactionDao().observeAll().first())

        budgets.setLimit(requireNotNull(removed))

        assertEquals(setOf(selected, otherCategory, otherPeriod), budgets.observeBudgets().first().toSet())
    }

    @Test
    fun removingMissingLimitDoesNotCreateOrChangeABudget() = runBlocking {
        val plan = BudgetPlan(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), 1_000)
        budgets.savePlan(plan)

        assertNull(budgets.removeLimit(plan.key, categoryId = 42))
        assertEquals(emptyList<BudgetLimit>(), budgets.observeBudgets().first())
    }

    @Test
    fun transferReservesExpensesDatedLaterOnTheSameDay() = runBlocking {
        val today = LocalDate.of(2027, 1, 15)
        val zone = ZoneId.of("Asia/Ho_Chi_Minh")
        val noon = today.atTime(12, 0).atZone(zone).toInstant()
        val repository = RoomBudgetRepository(database) { Clock.fixed(noon, zone) }
        val plan = BudgetPlan(today.withDayOfMonth(1), today.withDayOfMonth(31), 200_000)
        val source = BudgetLimit(plan.key, categoryId = 1, name = "Ăn uống", amount = 100_000)
        val target = BudgetLimit(plan.key, categoryId = 2, name = "Di chuyển", amount = 50_000)
        repository.create(plan, listOf(source, target))
        val eveningExpense = Transaction(
            amount = 80_000,
            type = TransactionType.EXPENSE,
            categoryId = source.categoryId,
            categoryName = source.name,
            categoryEmoji = "🍜",
            note = "",
            paymentMethod = PaymentMethod.CASH,
            timestampEpochMillis = today.atTime(18, 0).atZone(zone).toInstant().toEpochMilli(),
        )
        val targetExpense = eveningExpense.copy(categoryId = target.categoryId, categoryName = target.name)
        listOf(
            eveningExpense,
            eveningExpense.copy(timestampEpochMillis = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()),
            eveningExpense.copy(isDeleted = true),
            eveningExpense.copy(type = TransactionType.INCOME),
            targetExpense.copy(amount = 63_000, timestampEpochMillis = noon.toEpochMilli()),
            targetExpense.copy(amount = 7_000),
        ).forEach { database.transactionDao().insert(it.toEntity()) }
        repository.markNotified(plan.key, source.categoryId, 100)
        repository.markNotified(plan.key, target.categoryId, 100)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.transfer(plan.key, source.categoryId, target.categoryId, 50_000) }
        }
        assertEquals(
            setOf(source.copy(lastNotifiedTier = 100), target.copy(lastNotifiedTier = 100)),
            repository.observeBudgets().first().toSet(),
        )
        assertEquals(emptyList<BudgetMove>(), repository.observeMoves().first())

        repository.transfer(plan.key, source.categoryId, target.categoryId, 20_000)
        val updated = repository.observeBudgets().first()
        assertEquals(
            setOf(source.copy(amount = 80_000, lastNotifiedTier = 0), target.copy(amount = 70_000, lastNotifiedTier = 90)),
            updated.toSet(),
        )
        assertEquals(source.amount + target.amount, updated.sumOf { it.amount })
        assertEquals(
            listOf(BudgetMove(plan.key, source.categoryId, target.categoryId, 20_000, noon.toEpochMilli())),
            repository.observeMoves().first(),
        )
    }
}
