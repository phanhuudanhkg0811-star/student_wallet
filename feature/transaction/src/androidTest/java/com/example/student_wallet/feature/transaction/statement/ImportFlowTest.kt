package com.example.student_wallet.feature.transaction.statement

import android.net.Uri
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.example.student_wallet.core.data.local.AppDatabase
import com.example.student_wallet.core.data.local.DatabaseSeedCallback
import com.example.student_wallet.core.data.repository.OfflineTransactionRepository
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ImportFlowTest {
    @get:Rule val compose = createComposeRule()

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
