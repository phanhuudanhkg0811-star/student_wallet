package com.example.student_wallet.feature.scanner.debt

import com.example.student_wallet.core.account.AccountSessionStore
import com.example.student_wallet.core.domain.payment.PaymentCodeDirectory
import com.example.student_wallet.core.domain.repository.LocalBankProfileRepository
import kotlinx.coroutines.CancellationException
import com.example.student_wallet.feature.scanner.qr.pay.PayStore
import kotlinx.coroutines.flow.combine
import com.example.student_wallet.feature.scanner.common.image.ReceiptDeletion
import com.example.student_wallet.feature.scanner.qr.QrImageDecoder
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/** Needs the shared scanner module for the receipt picture store. */
val debtModule = module {
    single<DebtStore> { DataStoreDebtStore(context = androidContext()) }
    single { paymentServer(androidContext()) }
    single { ReceiptDeletion(get(), get(), get()) }
    single<PaymentCodeDirectory> {
        val debts = get<DebtStore>()
        val payments = get<PayStore>()
        PaymentCodeDirectory {
            combine(debts.data, payments.data) { debt, paid ->
                (debt.requests.mapNotNull { it.paymentCode } + paid.sessions.mapNotNull { it.code }).toSet()
            }
        }
    }
    single { DebtPayments(get(), RoomDebtWallet(get()), get(), get()) }
    viewModel {
        val deletion = get<ReceiptDeletion>()
        val localBankProfile = get<LocalBankProfileRepository>()
        val accountSession = get<AccountSessionStore>()
        val readEffectiveProfile: suspend () -> com.example.student_wallet.core.account.BankProfile = {
            val local = localBankProfile.getBankProfile()
            if (local.hasAnyField()) local
            else accountSession.session.value.user?.bankProfile ?: local
        }
        DebtViewModel(
            store = get(),
            payments = get(),
            imageStore = get(),
            deleteOrphan = deletion::deleteOrphan,
            readPicture = get<QrImageDecoder>()::decode,
            profileAccount = {
                val effective = try {
                    readEffectiveProfile()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                (ReceivingAccountResolver.evaluate(effective) as? SavedAccountStatus.Valid)?.account
            },
            localBankProfile = localBankProfile,
            observeSettingsProfile = {
                combine(
                    localBankProfile.observeBankProfile(),
                    accountSession.session,
                ) { local, session ->
                    if (local.hasAnyField()) local
                    else session.user?.bankProfile ?: local
                }
            },
            readSettingsProfile = readEffectiveProfile,
        )
    }
}
