package com.example.student_wallet.core.ui.locale

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.core.R

/**
 * Maps seeded default Vietnamese category names to localized string resources at display time
 * while keeping Room database values stable for queries, backups, and NLP matching.
 */
object CategoryLocalizer {

    @StringRes
    fun stringResFor(rawName: String): Int? = when (rawName.trim()) {
        "Phí chuyển tiền" -> R.string.core_transfer_fee
        "Ăn uống" -> R.string.core_category_food
        "Tiền trọ & điện nước" -> R.string.core_category_housing
        "Di chuyển" -> R.string.core_category_transport
        "Đi chợ / Mua sắm", "Mua sắm" -> R.string.core_category_shopping
        "Giải trí" -> R.string.core_category_entertainment
        "Học tập" -> R.string.core_category_study
        "Trợ cấp / Lương" -> R.string.core_category_allowance
        "Cà phê" -> R.string.core_category_coffee
        "Thu nhập" -> R.string.core_category_income
        "Chưa phân loại" -> R.string.core_category_uncategorized
        "Danh mục khác" -> R.string.core_category_other
        else -> null
    }

    fun localize(context: Context, rawName: String): String {
        val resId = stringResFor(rawName) ?: return rawName
        return context.getString(resId)
    }
}

@Composable
fun localizedCategoryName(rawName: String): String {
    val resId = CategoryLocalizer.stringResFor(rawName) ?: return rawName
    return stringResource(resId)
}
