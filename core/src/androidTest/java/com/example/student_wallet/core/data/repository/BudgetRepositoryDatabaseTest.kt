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
import com.example.student_wallet.core.domain.repository.BudgetPlan
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
        val january = BudgetPlan(LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), 1_000)
        val february = BudgetPlan(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 2, 28), 1_000)
        budgets.savePlan(january)
        budgets.savePlan(february)
        val selected = BudgetLimit(
            january.key, categoryId = 1, name = "Ăn uống", amount = 300,
            alerts = false, lastNotifiedTier = 90,
        )
        val otherCategory = BudgetLimit(january.key, categoryId = 2, name = "Di chuyển", amount = 200)
        val otherPeriod = BudgetLimit(february.key, categoryId = 1, name = "Ăn uống", amount = 400)
        listOf(selected, otherCategory, otherPeriod).forEach { budgets.setLimit(it) }

        database.transactionDao().insert(
            Transaction(
                amount = 50_000,
                type = TransactionType.EXPENSE,
                categoryId = 1,
                categoryName = "Ăn uống",
                categoryEmoji = "🍜",
                note = "Cơm trưa",
                paymentMethod = PaymentMethod.CASH,
                timestampEpochMillis = 1_000,
            ).toEntity(),
        )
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
}
