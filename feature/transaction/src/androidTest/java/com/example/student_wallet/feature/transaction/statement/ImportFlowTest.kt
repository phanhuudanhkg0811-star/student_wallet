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
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.Transaction
import com.example.student_wallet.core.domain.repository.TransactionRepository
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
            val vm = ImportViewModel(
                ContentResolverStatementReader(context.contentResolver),
                RoomStatementImportStore(db, repository),
            )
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

    @Test fun malformedAndUnavailableFilesShowDistinctSafeRecoveryMessages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(DatabaseSeedCallback()).build()
        val malformed = File.createTempFile("bad-statement", ".csv", context.cacheDir).apply { writeText("malformed") }
        val unavailable = File(context.cacheDir, "revoked-statement-${System.nanoTime()}.csv")
        try {
            val repository = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
            val vm = ImportViewModel(ContentResolverStatementReader(context.contentResolver), RoomStatementImportStore(db, repository))
            compose.setContent {
                Student_walletTheme {
                    ImportContent(vm.state.collectAsState().value, CurrencyOption.VND, {}, {}, vm::change, vm::save)
                }
            }
            compose.runOnIdle { vm.open(Uri.fromFile(malformed)) }
            compose.waitUntil(15000) { !vm.state.value.busy }
            compose.onNodeWithText("Tệp sao kê không hợp lệ hoặc không được hỗ trợ. Kiểm tra nội dung rồi chọn lại.").assertExists()

            compose.runOnIdle { vm.open(Uri.fromFile(unavailable)) }
            compose.waitUntil(15000) { !vm.state.value.busy }
            compose.onNodeWithText("Không thể mở tệp sao kê. Hãy chọn lại tệp và cấp quyền truy cập.").assertExists()
            assertEquals(0, runBlocking { repository.observeTransactions().first().size })
        } finally {
            db.close()
            malformed.delete()
        }
    }

    @Test fun failedRoomSaveRollsBackAllRowsAndRetryKeepsMapping() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).addCallback(DatabaseSeedCallback()).build()
        val file = File.createTempFile("statement-atomic", ".csv", context.cacheDir).apply {
            writeText("Date,Amount,Note\n2026-01-01,-5000,Coffee\n2026-01-02,-8000,Books")
        }
        try {
            val base = OfflineTransactionRepository(db.transactionDao(), db.categoryDao())
            var failOnSecondInsert = true
            var attempted = 0
            val failingRepository = object : TransactionRepository {
                override fun observeTransactions() = base.observeTransactions()
                override fun observeCategories() = base.observeCategories()
                override suspend fun addTransaction(transaction: Transaction): Long {
                    attempted++
                    if (failOnSecondInsert && attempted == 2) throw IllegalStateException("private database detail")
                    return base.addTransaction(transaction)
                }
            }
            val vm = ImportViewModel(
                ContentResolverStatementReader(context.contentResolver),
                RoomStatementImportStore(db, failingRepository),
            )
            compose.setContent {
                Student_walletTheme {
                    ImportContent(vm.state.collectAsState().value, CurrencyOption.VND, {}, {}, vm::change, vm::save)
                }
            }
            compose.runOnIdle { vm.open(Uri.fromFile(file)) }
            compose.waitUntil(15000) { !vm.state.value.busy }
            val mapping = vm.state.value.mapping
            compose.onNodeWithText("Xác nhận nhập (2)").performClick()
            compose.waitUntil(15000) { !vm.state.value.busy }

            compose.onNodeWithText("Không lưu được thay đổi. Vui lòng thử lại.").assertExists()
            compose.onNodeWithText("Thử lưu lại (2)").assertExists()
            assertEquals(mapping, vm.state.value.mapping)
            assertEquals(0, runBlocking { base.observeTransactions().first().size })

            failOnSecondInsert = false
            compose.onNodeWithText("Thử lưu lại (2)").performClick()
            compose.waitUntil(15000) { !vm.state.value.busy }
            assertEquals(2, runBlocking { base.observeTransactions().first().size })
        } finally {
            db.close()
            file.delete()
        }
    }
}
