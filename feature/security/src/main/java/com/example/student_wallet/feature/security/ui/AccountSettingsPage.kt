package com.example.student_wallet.feature.security.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.student_wallet.core.account.BankProfile
import com.example.student_wallet.core.account.GoogleOidcResult
import com.example.student_wallet.core.account.GoogleOidcSignInHelper
import com.example.student_wallet.core.account.LinkedAccountUser
import com.example.student_wallet.core.account.PersonalProfile
import com.example.student_wallet.core.domain.payment.VietnamBanks
import com.example.student_wallet.feature.security.R
import kotlinx.coroutines.launch

@Composable
internal fun AccountSettingsPage(
    uiState: AccountSettingsUiState,
    viewModel: AccountSettingsViewModel,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()

    Column(verticalArrangement = Arrangement.spacedBy(WalletSettingsSpacing)) {
        if (uiState.isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        uiState.errorMessage?.let { err ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = err.resolve(resources),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    TextButton(onClick = viewModel::clearError) {
                        Text(stringResource(R.string.security_account_close))
                    }
                }
            }
        }

        val currentUser = uiState.session.user
        if (!uiState.session.isLoggedIn || currentUser == null) {
            AccountSignInSection(
                uiState = uiState,
                onTestServer = viewModel::testConnection,
                onGoogleOidcClick = { url ->
                    scope.launch {
                        val webClientId = if (url.trim() == uiState.session.serverUrl && uiState.authConfig.googleWebClientId.isNotBlank()) {
                            uiState.authConfig.googleWebClientId
                        } else {
                            viewModel.resolveGoogleWebClientId(url).orEmpty()
                        }
                        if (webClientId.isBlank()) {
                            viewModel.reportError(resources.getString(R.string.security_account_google_not_configured))
                            return@launch
                        }
                        when (val res = GoogleOidcSignInHelper.requestGoogleIdToken(context, webClientId)) {
                            is GoogleOidcResult.Success -> viewModel.loginWithGoogle(url, res.idToken)
                            GoogleOidcResult.Cancelled -> Unit
                            is GoogleOidcResult.Error -> viewModel.reportError(res.message)
                        }
                    }
                },
                onLogin = viewModel::login,
                onRegister = viewModel::register,
            )
        } else {
            AccountProfileSection(
                user = currentUser,
                uiState = uiState,
                onSaveProfile = viewModel::saveProfile,
                onEnablePush = viewModel::onNotificationPermissionGranted,
                onSendTestPush = viewModel::sendTestPush,
                onRefreshPushStatus = viewModel::refreshPushStatus,
                onLogout = viewModel::logout,
            )
        }
    }
}

@Composable
private fun AccountSignInSection(
    uiState: AccountSettingsUiState,
    onTestServer: (String) -> Unit,
    onGoogleOidcClick: (String) -> Unit,
    onLogin: (serverUrl: String, email: String, password: String) -> Unit,
    onRegister: (serverUrl: String, email: String, password: String, displayName: String) -> Unit,
) {
    var serverUrl by rememberSaveable(uiState.session.serverUrl) { mutableStateOf(uiState.session.serverUrl) }
    var serverExpanded by rememberSaveable { mutableStateOf(false) }
    var isRegister by rememberSaveable { mutableStateOf(false) }
    var displayName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    LaunchedEffect(uiState.serverOnline) {
        if (uiState.serverOnline == false) serverExpanded = true
    }

    WalletFeatureHero(
        label = stringResource(R.string.security_account_hero_label),
        title = stringResource(R.string.security_account_hero_title),
        description = stringResource(R.string.security_account_hero_desc),
    ) {
        WalletHeroIcon(Icons.Rounded.Person)
    }

    WalletSettingsCard {
        Button(
            onClick = { onGoogleOidcClick(serverUrl) },
            enabled = !uiState.isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(Icons.Rounded.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.security_account_google_btn),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            )
        }
        Text(
            text = stringResource(
                if (uiState.authConfig.googleOidcEnabled) {
                    R.string.security_account_google_ready_hint
                } else {
                    R.string.security_account_google_setup_hint
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.security_account_or_email),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }

    WalletSettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AccountModeTabButton(
                label = stringResource(R.string.security_account_login_tab),
                selected = !isRegister,
                onClick = { isRegister = false },
                modifier = Modifier.weight(1f),
            )
            AccountModeTabButton(
                label = stringResource(R.string.security_account_register_tab),
                selected = isRegister,
                onClick = { isRegister = true },
                modifier = Modifier.weight(1f),
            )
        }

        if (isRegister) {
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(60) },
                label = { Text(stringResource(R.string.security_account_display_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
            )
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it.take(120) },
            label = { Text(stringResource(R.string.security_account_email_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = password,
            onValueChange = { password = it.take(100) },
            label = { Text(stringResource(R.string.security_account_password_label)) },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        Button(
            onClick = {
                if (isRegister) {
                    onRegister(serverUrl, email, password, displayName)
                } else {
                    onLogin(serverUrl, email, password)
                }
            },
            enabled = !uiState.isLoading && email.isNotBlank() && password.length >= 6 &&
                (!isRegister || displayName.isNotBlank()),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text(
                stringResource(
                    if (isRegister) R.string.security_account_register_tab else R.string.security_account_login_tab,
                ),
            )
        }
    }

    // Collapsible server configuration so the login UI stays uncluttered
    WalletSettingsCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { serverExpanded = !serverExpanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.CloudDone, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.security_account_server_section),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                )
                Text(
                    text = when (uiState.serverOnline) {
                        true -> "${stringResource(R.string.security_account_server_online)} · $serverUrl"
                        false -> stringResource(R.string.security_account_server_offline)
                        null -> serverUrl
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when (uiState.serverOnline) {
                        true -> MaterialTheme.colorScheme.primary
                        false -> MaterialTheme.colorScheme.error
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Icon(
                imageVector = if (serverExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        AnimatedVisibility(visible = serverExpanded) {
            Column(
                modifier = Modifier.padding(top = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text(stringResource(R.string.security_account_server_url_label)) },
                    placeholder = { Text("http://192.168.1.x:3000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.security_account_server_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onTestServer(serverUrl) }, enabled = !uiState.isLoading) {
                        Text(stringResource(R.string.security_account_test_server))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountProfileSection(
    user: LinkedAccountUser,
    uiState: AccountSettingsUiState,
    onSaveProfile: (displayName: String, personalProfile: PersonalProfile, bankProfile: BankProfile) -> Unit,
    onEnablePush: () -> Unit,
    onSendTestPush: () -> Unit,
    onRefreshPushStatus: () -> Unit,
    onLogout: () -> Unit,
) {
    val serverUrl = uiState.session.serverUrl
    val isLoading = uiState.isLoading
    val context = LocalContext.current
    LaunchedEffect(user.id) {
        onRefreshPushStatus()
    }
    var displayName by remember(user.id, user.displayName) { mutableStateOf(user.displayName) }
    var phoneNumber by remember(user.id, user.personalProfile.phoneNumber) {
        mutableStateOf(user.personalProfile.phoneNumber)
    }
    var schoolName by remember(user.id, user.personalProfile.schoolName) {
        mutableStateOf(user.personalProfile.schoolName)
    }
    var studentId by remember(user.id, user.personalProfile.studentId) {
        mutableStateOf(user.personalProfile.studentId)
    }
    var bio by remember(user.id, user.personalProfile.bio) {
        mutableStateOf(user.personalProfile.bio)
    }

    var selectedBank by remember(user.id, user.bankProfile.bankBin) {
        mutableStateOf(VietnamBanks.findByBin(user.bankProfile.bankBin) ?: VietnamBanks.all.first())
    }
    var bankMenuExpanded by remember { mutableStateOf(false) }
    var accountNumber by remember(user.id, user.bankProfile.accountNumber) {
        mutableStateOf(user.bankProfile.accountNumber)
    }
    var accountName by remember(user.id, user.bankProfile.accountName) {
        mutableStateOf(user.bankProfile.accountName.ifBlank { user.displayName.uppercase() })
    }

    var pushGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED,
        )
    }
    val pushPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        pushGranted = granted
        if (granted) onEnablePush()
    }

    // Profile Identity Summary Header
    WalletSettingsCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = user.displayName.trim().take(1).uppercase().ifBlank { "U" },
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = user.displayName,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    )
                    if (user.authProvider == "google") {
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "Google",
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }
                Text(
                    text = user.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = serverUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        if (!pushGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        pushPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.NotificationsActive, null, modifier = Modifier.size(18.dp))
                    Text(
                        text = stringResource(R.string.security_account_enable_push_prompt),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = stringResource(R.string.security_account_enable_short),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }

    // Remote Push Notification Status & 1-Tap Test Card
    WalletSettingsCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.NotificationsActive, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.security_account_push_section_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
        val liveReady = uiState.isLiveStreamConnected
        val fcmReady = uiState.isFirebaseConfigured && uiState.pushStatus.fcmConfigured
        Text(
            text = stringResource(
                if (liveReady) {
                    R.string.security_account_push_live_connected
                } else {
                    R.string.security_account_push_live_disconnected
                },
            ),
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = if (liveReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = stringResource(
                when {
                    fcmReady -> R.string.security_account_push_fcm_active
                    !uiState.isFirebaseConfigured -> R.string.security_account_push_fcm_needs_app_config
                    else -> R.string.security_account_push_fcm_needs_server_key
                },
            ),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                if (!pushGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pushPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onSendTestPush()
                }
            },
            enabled = !isLoading,
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.security_account_push_test_btn))
        }
    }

    // Personal Information Card
    WalletSettingsCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Badge, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.security_account_personal_info_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
        OutlinedTextField(
            value = displayName,
            onValueChange = { displayName = it.take(60) },
            label = { Text(stringResource(R.string.security_account_display_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = phoneNumber,
            onValueChange = { phoneNumber = it.filter { ch -> ch.isDigit() || ch == '+' || ch == ' ' }.take(20) },
            label = { Text(stringResource(R.string.security_account_phone_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = schoolName,
            onValueChange = { schoolName = it.take(120) },
            label = { Text(stringResource(R.string.security_account_school_label)) },
            placeholder = { Text(stringResource(R.string.security_account_school_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = studentId,
            onValueChange = { studentId = it.take(40) },
            label = { Text(stringResource(R.string.security_account_student_id_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = bio,
            onValueChange = { bio = it.take(200) },
            label = { Text(stringResource(R.string.security_account_bio_label)) },
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
    }

    // VietQR Payout Profile Card
    WalletSettingsCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.AccountBalance, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(
                text = stringResource(R.string.security_account_bank_section_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            )
        }
        Text(
            text = stringResource(R.string.security_account_bank_section_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ExposedDropdownMenuBox(
            expanded = bankMenuExpanded,
            onExpandedChange = { bankMenuExpanded = !bankMenuExpanded },
        ) {
            OutlinedTextField(
                value = "${selectedBank.shortName} (${selectedBank.bin})",
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.security_account_bank_label)) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = bankMenuExpanded) },
                modifier = Modifier
                    .fillMaxWidth()
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
                shape = RoundedCornerShape(14.dp),
            )
            ExposedDropdownMenu(
                expanded = bankMenuExpanded,
                onDismissRequest = { bankMenuExpanded = false },
            ) {
                VietnamBanks.all.forEach { bank ->
                    DropdownMenuItem(
                        text = { Text("${bank.shortName} (${bank.bin})") },
                        onClick = {
                            selectedBank = bank
                            bankMenuExpanded = false
                        },
                    )
                }
            }
        }
        OutlinedTextField(
            value = accountNumber,
            onValueChange = { accountNumber = it.filter { ch -> ch.isLetterOrDigit() }.take(19) },
            label = { Text(stringResource(R.string.security_account_bank_number_label)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
        OutlinedTextField(
            value = accountName,
            onValueChange = { accountName = it.take(60) },
            label = { Text(stringResource(R.string.security_account_bank_holder_label)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
        )
    }

    val cleanedAcc = accountNumber.trim()
    val bankProfileToSave = if (cleanedAcc.length >= 4) {
        BankProfile(
            bankBin = selectedBank.bin,
            bankName = selectedBank.shortName,
            accountNumber = cleanedAcc,
            accountName = accountName.trim(),
        )
    } else {
        BankProfile()
    }

    Button(
        onClick = {
            onSaveProfile(
                displayName.trim(),
                PersonalProfile(
                    phoneNumber = phoneNumber.trim(),
                    schoolName = schoolName.trim(),
                    studentId = studentId.trim(),
                    bio = bio.trim(),
                ),
                bankProfileToSave,
            )
        },
        enabled = !isLoading && displayName.isNotBlank() && (cleanedAcc.isEmpty() || cleanedAcc.length >= 4),
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Text(
            text = stringResource(R.string.security_account_save_profile_btn),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        )
    }

    OutlinedButton(
        onClick = onLogout,
        enabled = !isLoading,
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.security_account_logout_btn))
    }
}

@Composable
private fun AccountModeTabButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(42.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant,
        onClick = onClick,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            )
        }
    }
}
