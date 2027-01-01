package com.example.student_wallet.feature.transaction.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.example.student_wallet.core.domain.model.Wallet
import com.example.student_wallet.core.domain.model.WalletKind
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R

internal val LocalWallets = staticCompositionLocalOf<List<Wallet>> { emptyList() }

@Composable
internal fun Wallet.label() = name.ifBlank { stringResource(R.string.transaction_wallet_primary) }

@Composable
internal fun WalletKind.label() = stringResource(when (this) {
    WalletKind.CASH -> R.string.transaction_wallet_cash
    WalletKind.BANK -> R.string.transaction_wallet_bank
    WalletKind.DIGITAL -> R.string.transaction_wallet_digital
    WalletKind.OTHER -> R.string.transaction_wallet_other
})

internal fun WalletKind.icon() = when (this) {
    WalletKind.CASH -> Icons.Outlined.Payments
    WalletKind.BANK -> Icons.Outlined.AccountBalance
    WalletKind.DIGITAL -> Icons.Outlined.PhoneAndroid
    WalletKind.OTHER -> Icons.Outlined.AccountBalanceWallet
}

@Composable
internal fun walletPalette() = with(MaterialTheme.colorScheme) {
    listOf(primary, secondary, tertiary, MaterialTheme.financeColors.budgetWarn, error, onSurfaceVariant)
}

@Composable
internal fun WalletPicker(
    id: Long,
    enabled: Boolean = true,
    title: String = stringResource(R.string.transaction_wallet),
    options: List<Wallet> = LocalWallets.current.filterNot { it.archived },
    onPick: (Long) -> Unit,
) {
    val current = if (id == 0L) options.find { it.isDefault }
    else options.find { it.id == id } ?: LocalWallets.current.find { it.id == id }
    if (options.isNotEmpty()) LedgerPicker(
        label = title, value = current?.label() ?: stringResource(R.string.transaction_confirm), options = options, optionText = { it.label() },
        selected = current, enabled = enabled, optionIcon = { Icon(it.kind.icon(), null) },
    ) { onPick(it.id) }
}

@Composable
internal fun WalletFilter(id: Long?, onPick: (Long?) -> Unit) {
    val wallets = LocalWallets.current
    if (wallets.isEmpty()) return
    val all = stringResource(R.string.transaction_all)
    val selected = wallets.find { it.id == id }
    LedgerPicker(
        label = stringResource(R.string.transaction_wallet), value = selected?.label() ?: all,
        options = listOf(null) + wallets, optionText = { it?.label() ?: all }, selected = selected,
    ) { onPick(it?.id) }
}
