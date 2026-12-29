package com.example.student_wallet.feature.security.widget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.student_wallet.core.data.local.LedgerRecoveryPendingException
import com.example.student_wallet.core.data.locale.AppLocaleRuntime
import com.example.student_wallet.core.domain.model.AppLanguage
import com.example.student_wallet.core.domain.model.Category
import com.example.student_wallet.core.domain.model.CurrencyOption
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.domain.model.TransactionType
import com.example.student_wallet.core.domain.repository.SettingsRepository
import com.example.student_wallet.core.domain.repository.TransactionRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class QuickAddUiState(
    val amountDigits: String = "",
    val type: TransactionType = TransactionType.EXPENSE,
    val availableCategories: List<Category> = emptyList(),
    val selectedCategoryId: Long? = null,
    val note: String = "",
    val paymentMethod: PaymentMethod = PaymentMethod.CASH,
    val currency: CurrencyOption = CurrencyOption.VND,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
)

class QuickAddWidgetViewModel(
    private val transactionRepository: TransactionRepository,
    settingsRepository: SettingsRepository,
) : ViewModel() {

    private val localState = MutableStateFlow(LocalQuickAddInput())

    val uiState: StateFlow<QuickAddUiState> = combine(
        transactionRepository.observeCategories(),
        settingsRepository.observeSettings(),
        localState,
    ) { allCategories, settings, local ->
        val filtered = allCategories.filter { it.type == local.type }
        val resolvedSelectedId = local.selectedCategoryId
            ?.takeIf { id -> filtered.any { it.id == id } }
            ?: filtered.firstOrNull()?.id

        QuickAddUiState(
            amountDigits = local.amountDigits,
            type = local.type,
            availableCategories = filtered,
            selectedCategoryId = resolvedSelectedId,
            note = local.note,
            paymentMethod = local.paymentMethod,
            currency = settings.currency,
            isSaving = local.isSaving,
            errorMessage = local.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QuickAddUiState(),
    )

    fun onAmountInputChange(raw: String) {
        localState.update {
            it.copy(
                amountDigits = QuickAddValidator.sanitizeDigits(raw),
                errorMessage = null,
            )
        }
    }

    fun onAddQuickPreset(deltaAmount: Long) {
        localState.update { current ->
            val currentAmount = current.amountDigits.toLongOrNull() ?: 0L
            val next = (currentAmount + deltaAmount).coerceAtMost(QuickAddValidator.MAX_AMOUNT)
            current.copy(
                amountDigits = next.toString(),
                errorMessage = null,
            )
        }
    }

    fun onTypeChange(type: TransactionType) {
        localState.update {
            it.copy(
                type = type,
                selectedCategoryId = null,
                errorMessage = null,
            )
        }
    }

    fun onCategorySelected(categoryId: Long) {
        localState.update { it.copy(selectedCategoryId = categoryId, errorMessage = null) }
    }

    fun onNoteChange(note: String) {
        localState.update { it.copy(note = note.take(80)) }
    }

    fun onPaymentMethodSelected(method: PaymentMethod) {
        localState.update { it.copy(paymentMethod = method) }
    }

    fun submit(onSaved: suspend (savedAmount: Long, currency: CurrencyOption) -> Unit) {
        if (localState.value.isSaving) return
        val state = uiState.value
        val validAmount = QuickAddValidator.parseAndValidateAmount(state.amountDigits)
        if (validAmount == null) {
            localState.update {
                it.copy(errorMessage = "Nhập số tiền hợp lệ (từ 1 đến 999.000.000).")
            }
            return
        }

        val selectedCategory = state.availableCategories.firstOrNull { it.id == state.selectedCategoryId }
        val tx = QuickAddValidator.buildTransaction(
            amount = validAmount,
            type = state.type,
            category = selectedCategory,
            note = state.note,
            paymentMethod = state.paymentMethod,
        )

        localState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launch {
            try {
                transactionRepository.addTransaction(tx)
                onSaved(validAmount, state.currency)
            } catch (_: LedgerRecoveryPendingException) {
                localState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = recoveryBlockedMessage(AppLocaleRuntime.currentLanguage),
                    )
                }
            } catch (e: Exception) {
                localState.update {
                    it.copy(
                        isSaving = false,
                        errorMessage = "Không thể lưu giao dịch: ${e.message ?: "Lỗi DB"}",
                    )
                }
            }
        }
    }

    private data class LocalQuickAddInput(
        val amountDigits: String = "",
        val type: TransactionType = TransactionType.EXPENSE,
        val selectedCategoryId: Long? = null,
        val note: String = "",
        val paymentMethod: PaymentMethod = PaymentMethod.CASH,
        val isSaving: Boolean = false,
        val errorMessage: String? = null,
    )
}

private fun recoveryBlockedMessage(language: AppLanguage): String = when (language) {
    AppLanguage.SYSTEM, AppLanguage.VI ->
        "Không thể lưu giao dịch vì ví đang chờ khôi phục. Bản nháp vẫn được giữ; hãy vào Cài đặt → Sao lưu & Khôi phục để khôi phục ví trước."
    AppLanguage.EN ->
        "Couldn't save this transaction because the wallet is waiting for recovery. Your draft is kept; go to Settings → Backup to recover the wallet first."
    AppLanguage.JA ->
        "ウォレットの復元待ちのため取引を保存できません。入力内容は保持されています。先に「設定 → バックアップ」からウォレットを復元してください。"
    AppLanguage.KO ->
        "지갑 복원이 필요해 거래를 저장할 수 없습니다. 입력한 내용은 유지됩니다. 먼저 설정 → 백업에서 지갑을 복원하세요."
    AppLanguage.ZH_CN ->
        "钱包等待恢复，暂时无法保存交易。已保留输入内容；请先前往“设置 → 备份”恢复钱包。"
    AppLanguage.TH ->
        "ไม่สามารถบันทึกธุรกรรมได้เนื่องจากกระเป๋ากำลังรอการกู้คืน ข้อมูลที่กรอกยังถูกเก็บไว้ โปรดไปที่ การตั้งค่า → สำรองข้อมูล เพื่อกู้คืนกระเป๋าก่อน"
    AppLanguage.FR ->
        "Impossible d'enregistrer cette transaction car le portefeuille attend une restauration. Ton brouillon est conservé ; va dans Paramètres → Sauvegarde pour restaurer le portefeuille d'abord."
    AppLanguage.DE ->
        "Die Transaktion konnte nicht gespeichert werden, weil das Wallet auf eine Wiederherstellung wartet. Dein Entwurf bleibt erhalten; gehe zuerst zu Einstellungen → Backup, um das Wallet wiederherzustellen."
    AppLanguage.ES ->
        "No se pudo guardar la transacción porque la billetera está esperando una recuperación. Tu borrador se conserva; ve a Ajustes → Copia de seguridad para recuperar la billetera primero."
    AppLanguage.PT ->
        "Não foi possível salvar a transação porque a carteira está aguardando uma recuperação. O rascunho foi mantido; acesse Ajustes → Backup para recuperar a carteira primeiro."
}
