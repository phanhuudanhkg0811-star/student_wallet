package com.example.student_wallet.feature.transaction

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.transaction.search.SwipeActions
import com.example.student_wallet.feature.transaction.search.SearchBar
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.feature.transaction.statement.*
import com.example.student_wallet.feature.transaction.trends.ForecastCard
import com.example.student_wallet.feature.transaction.trends.Projection
import java.time.LocalDate
import java.time.ZoneId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.transaction.search.LedgerSearch
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "vi-rVN-w320dp-h640dp")
class LedgerUiHostTest {
    @get:Rule val compose = createComposeRule()

    @Test fun swipeEditsOrRequestsDeletionOnceAndResets() {
        var edits = 0
        var requests = 0
        compose.setContent {
            Student_walletTheme {
                SwipeActions(Modifier.fillMaxWidth(), true, { edits++ }, { requests++ }) {
                    Text("Coffee", Modifier.fillMaxWidth().height(70.dp))
                }
            }
        }
        compose.onNodeWithText("Coffee").performTouchInput { swipeRight() }
        compose.runOnIdle { Assert.assertEquals(1, edits); Assert.assertEquals(0, requests) }
        compose.onNodeWithText("Coffee").performTouchInput { swipeLeft() }
        compose.runOnIdle { Assert.assertEquals(1, edits); Assert.assertEquals(1, requests) }
    }

    @Test fun recentQueryCanBeReappliedAndCleared() {
        var query by mutableStateOf(LedgerSearch(minimum = 20000))
        var history by mutableStateOf(listOf("lunch"))
        compose.setContent {
            Student_walletTheme {
                Column {
                    SearchBar(query, { query = it }, {}, history = history, clear = { history = emptyList() })
                }
            }
        }
        compose.onNode(hasSetTextAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.onNodeWithText("lunch").performClick()
        compose.runOnIdle { Assert.assertEquals(LedgerSearch(text = "lunch", minimum = 20000), query) }
        compose.onNode(hasSetTextAction()).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.onNodeWithContentDescription("Xóa từ khóa").performClick()
        compose.onNodeWithText("Xóa lịch sử").performClick()
        compose.runOnIdle { Assert.assertTrue(history.isEmpty()) }
    }

    @Test fun forecastShowsFirstShortageAndMinimumInLargeType() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                Student_walletTheme(darkTheme = true) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        ForecastCard(Projection(10000, 0, 12000, 0, LocalDate.of(2027, 1, 5),
                            listOf(10000L, 5000L, -2000L), LocalDate.of(2027, 1, 4)), CurrencyOption.VND)
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Số dư dự kiến theo ngày").performScrollTo().performTouchInput { click(center) }
        compose.onNodeWithText("04/01/2027").assertExists()
        compose.onNodeWithText("Số dư có thể không đủ · 05/01/2027").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Số dư thấp nhất", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun unbalancedStatementRequiresExplicitConfirmation() {
        val file = readStatement("Số dư đầu kỳ;9000\nDate;Amount\n2027-01-01;-3000\nSố dư cuối kỳ;5000".byteInputStream())
        val categories = listOf(Category(1, "Nhà", "A", TransactionType.EXPENSE, 0))
        val mapping = file.mapping(categories)
        val state = ImportState(statement = file, categories = categories, mapping = mapping,
            rows = file.preview(mapping, categories, emptyList(), ZoneId.of("Asia/Ho_Chi_Minh")))
        var saves = 0
        compose.setContent {
            Student_walletTheme {
                ImportContent(state, CurrencyOption.VND, {}, {}, {}, { saves++ })
            }
        }
        compose.onNodeWithText("Cột dữ liệu và danh mục").performScrollTo().performClick()
        compose.onNodeWithText("Xác nhận nhập (1)").assertDoesNotExist()
        compose.onNodeWithText("Kiểm tra giao dịch").performClick()
        compose.onNodeWithText("Xác nhận nhập (1)").performClick()
        compose.onNodeWithText("Vẫn nhập").assertIsDisplayed()
        compose.runOnIdle { Assert.assertEquals(0, saves) }
        compose.onNodeWithText("Vẫn nhập").performClick()
        compose.runOnIdle { Assert.assertEquals(1, saves) }
    }

    @Test fun compactDarkLedgerExposesWalletAndFilters() {
        var wallets = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                Student_walletTheme(darkTheme = true) {
                    TransactionContent(TransactionUiState(isLoading = false, currency = CurrencyOption.VND),
                        {}, {}, LedgerSearch(), {}, {}, {}, {}, onWallets = { wallets = true })
                }
            }
        }
        compose.onNodeWithContentDescription("Ví của tôi").performClick()
        compose.runOnIdle { Assert.assertTrue(wallets) }
        compose.onNodeWithContentDescription("Bộ lọc giao dịch").performScrollTo().assertIsDisplayed()
    }
}
