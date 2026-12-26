package com.example.student_wallet.core.domain.repository

import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow

interface CategoryRepository {
    fun observeCategories(): Flow<List<Category>>
    suspend fun createCategory(
        name: String,
        emoji: String,
        type: TransactionType,
        colorHex: Long,
    ): Result<Long>
    suspend fun updateCategoryColor(categoryId: Long, colorHex: Long): Boolean
}
