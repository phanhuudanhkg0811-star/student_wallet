package com.example.student_wallet.feature.transaction.statement

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ImportFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pagingAndReviewKeepWholeFileTotals() {
        val data = buildString {
            append("Date,Amount,Note\n")
            repeat(4998) { append("1/1/2026,1000,Mục $it\n") }
            append("1/1/2026,1000,Mục 1\ninvalid,1,Test")
        }
        val file = readStatement(data.byteInputStream())
        val categories = listOf(Category(1, "Lương", "💸", TransactionType.INCOME, 0))
        val map = file.mapping(categories)
        val rows = file.preview(map, categories, emptyList(), java.time.ZoneId.systemDefault())
        val state = mutableStateOf(ImportState(file, categories, map, rows))
        compose.setContent {
            Student_walletTheme {
                ImportContent(state.value, CurrencyOption.VND, {}, {}, {}, {}, toggle = { number ->
                    val selected = state.value.overrides
                    state.value = state.value.copy(overrides = if (number in selected) selected - number else selected + number)
                })
            }
        }
        compose.onNodeWithText("Toàn tệp · 5000 dòng").assertExists()
        compose.onNodeWithText("4.998.000 đ").assertExists()
        compose.onNodeWithText("Trang 1 / 1000").assertExists()
        compose.onNodeWithContentDescription("Trang sau").performClick()
        compose.onNodeWithText("Mục 5").assertExists()
        compose.onNodeWithText("Trang 2 / 1000").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("1001")
        compose.onNodeWithText("Chọn").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("1000")
        compose.onNodeWithText("Chọn").performClick()
        compose.onNodeWithText("Trang 1000 / 1000").assertExists()
        compose.onNodeWithContentDescription("Trang sau").assertIsNotEnabled()
        compose.onNodeWithText("Nghi trùng").performClick()
        compose.onNodeWithText("Dòng 5000").assertExists()
        val keep = compose.onNodeWithText("Vẫn nhập dòng này")
        keep.performScrollTo().performClick()
        compose.onNodeWithText("Xác nhận nhập (4999)").assertExists()
        compose.onNodeWithText("4.999.000 đ").assertExists()
        keep.performScrollTo().performClick()
        compose.onNodeWithText("Lỗi").performClick()
        compose.onNodeWithText("Dòng 5001").assertExists()
        compose.onNodeWithText("Xác nhận nhập (4998)").assertExists()
        compose.onNodeWithText("Tất cả").performClick()
        compose.onNodeWithText("Trang 1 / 1000").assertExists()
    }

    @Test fun previewDoesNotWriteAndConfirmationChecksLedgerAgain() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .addCallback(DatabaseSeedCallback()).build()
        val file = File.createTempFile("statement", ".csv", context.cacheDir)
        try {
            file.writeText("Date,Amount,Note\n1/1/2026,-5000,Cà phê\n2/1/2026,8000,Lương\n2/1/2026,8000,Lương\ninvalid,1,Test")
            val repository = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
            val vm = ImportViewModel(context.contentResolver, db, repository)
            compose.setContent {
                Student_walletTheme {
                    ImportContent(vm.state.collectAsState().value, CurrencyOption.VND, {}, {}, vm::change, vm::save)
                }
            }
            compose.runOnIdle { vm.open(Uri.fromFile(file)) }
            compose.waitUntil(15000) { compose.runOnIdle { !vm.state.value.busy } }
            compose.onNodeWithText("Hợp lệ 2 · Trùng 1 · Lỗi 1").assertExists()
            val id = runBlocking {
                assertEquals(0, repository.observeTransactions().first().size)
                repository.addTransaction(vm.state.value.rows.first().transaction!!)
            }
            runBlocking { check(repository.softDelete(id)) }
            compose.onNodeWithText("Xác nhận nhập (2)").performClick()
            compose.waitUntil(15000) { compose.runOnIdle { !vm.state.value.busy } }
            compose.onNodeWithText("Chờ hết thời gian hoàn tác để nhập sao kê.").assertExists()
            runBlocking {
                assertEquals(0, repository.observeTransactions().first().size)
                check(repository.restore(id))
            }
            compose.onNodeWithText("Xác nhận nhập (2)").performClick()
            compose.waitUntil(15000) { compose.runOnIdle { !vm.state.value.busy } }
            compose.onNodeWithText("Đã nhập thành công · 1 giao dịch").assertExists()
            runBlocking { assertEquals(2, repository.observeTransactions().first().size) }
        } finally {
            db.close()
            file.delete()
        }
    }
}
