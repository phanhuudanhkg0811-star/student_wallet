package com.example.student_wallet.feature.security.ui

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.CategoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CategoryColorsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `createCategory trims input uses type emoji invokes onCreated and clears isCreating`() = runTest(testDispatcher) {
        val repo = FakeCategoryRepository()
        val viewModel = CategoryColorsViewModel(repo)
        var createdCount = 0

        viewModel.createCategory(
            name = "  Freelance  ",
            type = TransactionType.INCOME,
            colorHex = 0xFF00654CL,
            onCreated = { createdCount++ },
        )
        advanceUntilIdle()

        viewModel.createCategory(
            name = "  Snacks  ",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF3A7495L,
            onCreated = { createdCount++ },
        )
        advanceUntilIdle()

        assertEquals(2, createdCount)
        assertFalse(viewModel.isCreating)
        assertFalse(viewModel.hasCreateError)
        assertEquals(
            listOf(
                CreateCall("Freelance", "💸", TransactionType.INCOME, 0xFF00654CL),
                CreateCall("Snacks", "🏷️", TransactionType.EXPENSE, 0xFF3A7495L),
            ),
            repo.createCalls,
        )
    }

    @Test
    fun `createCategory sets hasCreateError and skips onCreated when repository fails`() = runTest(testDispatcher) {
        val repo = FakeCategoryRepository(createResult = Result.failure(IllegalStateException("db error")))
        val viewModel = CategoryColorsViewModel(repo)
        var created = false

        viewModel.createCategory(
            name = "Bills",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF9B731FL,
            onCreated = { created = true },
        )
        advanceUntilIdle()

        assertFalse(created)
        assertTrue(viewModel.hasCreateError)
        assertFalse(viewModel.isCreating)
    }

    @Test
    fun `createCategory ignores blank names`() = runTest(testDispatcher) {
        val repo = FakeCategoryRepository()
        val viewModel = CategoryColorsViewModel(repo)
        var created = false

        viewModel.createCategory(
            name = "   ",
            type = TransactionType.EXPENSE,
            colorHex = 0xFF00654CL,
            onCreated = { created = true },
        )
        advanceUntilIdle()

        assertFalse(created)
        assertFalse(viewModel.isCreating)
        assertFalse(viewModel.hasCreateError)
        assertTrue(repo.createCalls.isEmpty())
    }

    @Test
    fun `selectColor updates hasSaveError from repository result`() = runTest(testDispatcher) {
        val repo = FakeCategoryRepository(updateColorResult = false)
        val viewModel = CategoryColorsViewModel(repo)

        viewModel.selectColor(categoryId = 4L, colorHex = 0xFFA35E48L)
        advanceUntilIdle()
        assertTrue(viewModel.hasSaveError.value)

        repo.updateColorResult = true
        viewModel.selectColor(categoryId = 4L, colorHex = 0xFF00654CL)
        advanceUntilIdle()
        assertFalse(viewModel.hasSaveError.value)
    }

    private data class CreateCall(
        val name: String,
        val emoji: String,
        val type: TransactionType,
        val colorHex: Long,
    )

    private class FakeCategoryRepository(
        var createResult: Result<Long> = Result.success(1L),
        var updateColorResult: Boolean = true,
    ) : CategoryRepository {
        val categoriesFlow = MutableStateFlow<List<Category>>(emptyList())
        val createCalls = mutableListOf<CreateCall>()

        override fun observeCategories(): Flow<List<Category>> = categoriesFlow

        override suspend fun createCategory(
            name: String,
            emoji: String,
            type: TransactionType,
            colorHex: Long,
        ): Result<Long> {
            createCalls += CreateCall(name, emoji, type, colorHex)
            return createResult
        }

        override suspend fun updateCategoryColor(categoryId: Long, colorHex: Long): Boolean = updateColorResult
    }
}
