package com.example.student_wallet.feature.security.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.security.R

@Composable
internal fun BackupRestoreCard(
    transactionCount: Int,
    isBusy: Boolean,
    recoveryPending: Boolean = false,
    onCreateBackupClick: () -> Unit,
    onRestoreBackupClick: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        WalletFeatureHero(
            label = stringResource(R.string.security_backup_hero_label),
            title = stringResource(R.string.security_backup_hero_title),
            description = stringResource(R.string.security_backup_hero_desc),
        ) {
            WalletHeroIcon(Icons.Outlined.Shield)
        }
        WalletSettingsCard {
            Text(stringResource(R.string.security_backup_wallet_data_title), style = MaterialTheme.typography.titleMedium)
            Text(
                text = stringResource(R.string.security_backup_wallet_data_desc, transactionCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Button(
            onClick = onCreateBackupClick,
            enabled = !isBusy,
            shape = WalletSettingsControlShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(Icons.Outlined.FileUpload, null, Modifier.size(20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(stringResource(if (isBusy) R.string.security_backup_processing else R.string.security_backup_create_btn))
        }
        OutlinedButton(
            onClick = onRestoreBackupClick,
            enabled = !isBusy && !recoveryPending,
            shape = WalletSettingsControlShape,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) {
            Icon(Icons.Outlined.Restore, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.security_backup_restore_btn))
        }
    }
}
