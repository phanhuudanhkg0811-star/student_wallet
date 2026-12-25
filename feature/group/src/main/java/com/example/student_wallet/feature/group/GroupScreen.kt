package com.example.student_wallet.feature.group

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.ui.theme.Student_walletTheme
import com.example.student_wallet.feature.group.sync.GroupSyncEffect
import com.example.student_wallet.feature.group.sync.GroupSyncViewModel
import com.example.student_wallet.feature.group.sync.LinkedGroupWorkspace
import com.example.student_wallet.feature.group.ui.AddGroupExpenseSheet
import com.example.student_wallet.feature.group.ui.AddMemberSheet
import com.example.student_wallet.feature.group.ui.GroupDetailScreen
import com.example.student_wallet.feature.group.ui.GroupExportSheet
import com.example.student_wallet.feature.group.ui.GroupFormSheet
import com.example.student_wallet.feature.group.ui.GroupHubScreen
import com.example.student_wallet.feature.group.ui.SafeRevertConfirmDialog
import com.example.student_wallet.feature.group.ui.SettlementConfirmSheet
import com.example.student_wallet.feature.group.ui.TimelineDetailSheet
import com.example.student_wallet.feature.group.ui.components.GroupBottomFadeScrim
import com.example.student_wallet.feature.group.ui.components.SlidingSegmentedPill
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.ui.previewHubUiState
import java.io.File
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel

/**
 * Stateful `:feature:group` entry point wired with [GroupViewModel], MVI one-shot effects
 * (Snackbar, VietQR navigation handoff, FileProvider export sharing), and App-Lock overlay protection.
 */
@Composable
fun GroupScreen(
    modifier: Modifier = Modifier,
    isAppLocked: Boolean = false,
    returnToRootRequest: Int = 0,
    pendingLinkedGroupId: Long = -1L,
    pendingLinkedGroupNonce: Long = 0L,
    onConsumePendingLinkedGroup: () -> Unit = {},
    onDetailVisibilityChanged: (Boolean) -> Unit = {},
    onOpenVietQrPayment: () -> Unit = {},
    onOpenAccountSettings: () -> Unit = {},
    viewModel: GroupViewModel = koinViewModel(),
    syncViewModel: GroupSyncViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val syncUiState by syncViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val resources = LocalResources.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // 0 = Offline-First (default, zero login/internet required), 1 = Linked Online Groups
    var groupMode by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(viewModel) {
        viewModel.effects.collect { effect ->
            when (effect) {
                is GroupEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                is GroupEffect.HapticConfirm -> haptic.performHapticFeedback(
                    if (effect.celebratory) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove,
                )
                GroupEffect.OpenVietQrPayment -> onOpenVietQrPayment()
                is GroupEffect.ShareExportFile -> {
                    shareExportFile(
                        file = effect.file,
                        mimeType = effect.mimeType,
                        title = effect.title,
                        context = context,
                        onError = { msg -> snackbarHostState.showSnackbar(msg) },
                    )
                }
            }
        }
    }

    LaunchedEffect(groupMode, uiState.selectedGroupId, uiState.selectedGroup, syncUiState.selectedDetail) {
        val detailVisible = if (groupMode == 0) {
            uiState.selectedGroupId != null && uiState.selectedGroup != null
        } else {
            syncUiState.selectedDetail != null
        }
        onDetailVisibilityChanged(detailVisible)
    }

    LaunchedEffect(pendingLinkedGroupNonce, isAppLocked) {
        if (pendingLinkedGroupNonce > 0L && !isAppLocked) {
            groupMode = 1
            if (pendingLinkedGroupId > 0L) {
                syncViewModel.openGroupDetail(pendingLinkedGroupId)
            } else {
                syncViewModel.refreshGroups()
            }
            onConsumePendingLinkedGroup()
        }
    }

    LaunchedEffect(returnToRootRequest) {
        if (returnToRootRequest > 0) {
            if (groupMode == 0 && uiState.selectedGroupId != null) {
                viewModel.onIntent(GroupIntent.NavigateBackToHub)
            } else if (groupMode == 1 && syncUiState.selectedDetail != null) {
                syncViewModel.closeGroupDetail()
            }
        }
    }

    LaunchedEffect(syncViewModel) {
        syncViewModel.effects.collect { effect ->
            when (effect) {
                is GroupSyncEffect.ShowMessage -> snackbarHostState.showSnackbar(effect.message)
                is GroupSyncEffect.OpenMailFallback -> {
                    openMailFallback(
                        recipientEmail = effect.recipientEmail,
                        subject = effect.subject,
                        body = effect.body,
                        context = context,
                        onError = { msg -> snackbarHostState.showSnackbar(msg) },
                    )
                }
            }
        }
    }

    BackHandler(enabled = !isAppLocked && groupMode == 0 && uiState.selectedGroupId != null) {
        viewModel.onIntent(GroupIntent.NavigateBackToHub)
    }
    BackHandler(enabled = !isAppLocked && groupMode == 1 && syncUiState.selectedDetail != null) {
        syncViewModel.closeGroupDetail()
    }

    val pendingLinkedCount = remember(syncUiState.groups) {
        syncUiState.groups.sumOf { it.pendingConfirmationsForMe }
    }

    GroupScreenContent(
        uiState = uiState,
            isAppLocked = isAppLocked,
            onDetailVisibilityChanged = onDetailVisibilityChanged,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        modifier = modifier,
        groupMode = groupMode,
        onSelectGroupMode = { groupMode = it },
        showModeSwitcher = (groupMode == 0 && uiState.selectedGroupId == null) ||
            (groupMode == 1 && syncUiState.selectedDetail == null),
        pendingLinkedCount = pendingLinkedCount,
        onNotifyOfflineEmail = { settle, email ->
            val groupName = uiState.selectedGroup?.name
                ?: uiState.hubGroups.firstOrNull { it.group.id == settle.groupId }?.group?.name
                ?: resources.getString(R.string.group_tab_title)
            val parsedAmount = settle.amountInput.filter(Char::isDigit).toLongOrNull() ?: 0L
            if (parsedAmount > 0L) {
                syncViewModel.notifyOfflineSettlementByEmail(
                    recipientEmail = email,
                    groupName = groupName,
                    fromName = settle.fromMember.displayName,
                    toName = settle.toMember.displayName,
                    amount = parsedAmount,
                    currency = uiState.currency,
                    note = settle.note,
                )
            }
        },
        linkedContent = {
            LinkedGroupWorkspace(
                uiState = syncUiState,
                viewModel = syncViewModel,
                isAppLocked = isAppLocked,
                onOpenAccountSettings = onOpenAccountSettings,
                onShowLocalMessage = { message ->
                    scope.launch { snackbarHostState.showSnackbar(message) }
                },
            )
        },
    )
}

@Composable
internal fun GroupScreenContent(
    uiState: GroupUiState,
    isAppLocked: Boolean,
    snackbarHostState: SnackbarHostState,
    onIntent: (GroupIntent) -> Unit,
    onDetailVisibilityChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    groupMode: Int = 0,
    onSelectGroupMode: (Int) -> Unit = {},
    showModeSwitcher: Boolean = uiState.selectedGroupId == null,
    pendingLinkedCount: Int = 0,
    onNotifyOfflineEmail: (SettlementConfirmState, String) -> Unit = { _, _ -> },
    linkedContent: (@Composable () -> Unit)? = null,
) {
    val detailVisible = groupMode == 0 && uiState.selectedGroupId != null && uiState.selectedGroup != null
    val reducedMotion = rememberReducedMotionEnabled()
    LaunchedEffect(groupMode, detailVisible) {
        if (groupMode == 0) onDetailVisibilityChanged(detailVisible)
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(bottom = 84.dp),
            )
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (showModeSwitcher && linkedContent != null) {
                    Box(
                        modifier = Modifier.padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 4.dp,
                        ),
                    ) {
                        SlidingSegmentedPill(
                            items = listOf(0, 1),
                            selectedItem = groupMode,
                            labelProvider = { idx ->
                                stringResource(
                                    if (idx == 0) R.string.group_mode_offline else R.string.group_mode_online,
                                )
                            },
                            onSelect = onSelectGroupMode,
                            badgeDotProvider = { idx -> idx == 1 && pendingLinkedCount > 0 },
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    if (groupMode == 1 && linkedContent != null) {
                        linkedContent()
                    } else {
                        AnimatedContent(
                            targetState = uiState.selectedGroupId != null && uiState.selectedGroup != null,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(90)) togetherWith fadeOut(tween(90))
                                } else if (targetState) {
                                    (slideInHorizontally(tween(220)) { it / 6 } + fadeIn(tween(220))) togetherWith
                                        (slideOutHorizontally(tween(180)) { -it / 8 } + fadeOut(tween(180)))
                                } else {
                                    (slideInHorizontally(tween(220)) { -it / 6 } + fadeIn(tween(220))) togetherWith
                                        (slideOutHorizontally(tween(180)) { it / 8 } + fadeOut(tween(180)))
                                }
                            },
                            label = "group_hub_detail_transition",
                        ) { inDetail ->
                            if (inDetail) {
                                GroupDetailScreen(
                                    uiState = uiState,
                                    isAppLocked = isAppLocked,
                                    onIntent = onIntent,
                                )
                            } else {
                                GroupHubScreen(uiState = uiState, onIntent = onIntent)
                            }
                        }
                    }
                }
            }

            GroupBottomFadeScrim(
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    // Suppress modal overlays while App Lock covers the screen so drafts stay intact in ViewModel.
    if (!isAppLocked && groupMode == 0) {
        uiState.groupForm?.let { formState ->
            GroupFormSheet(formState = formState, onIntent = onIntent)
        }
        uiState.addMemberSheet?.let { addMember ->
            AddMemberSheet(sheetStateData = addMember, onIntent = onIntent)
        }
        uiState.expenseComposer?.let { composer ->
            val members = uiState.selectedGroup?.members
                ?.filter { it.status == GroupMemberStatus.ACTIVE }
                ?.map { it.member }
                ?: uiState.allMembers
            AddGroupExpenseSheet(
                state = composer,
                members = members,
                currency = uiState.currency,
                onIntent = onIntent,
            )
        }
        uiState.settlementConfirm?.let { settle ->
            SettlementConfirmSheet(
                state = settle,
                currency = uiState.currency,
                onIntent = onIntent,
                onNotifyOfflineEmail = { email -> onNotifyOfflineEmail(settle, email) },
            )
        }
        uiState.timelineDetail?.let { detail ->
            val memberNames = buildMap {
                uiState.allMembers.forEach { put(it.id, it.displayName) }
                uiState.selectedGroup?.members?.forEach { put(it.member.id, it.member.displayName) }
            }
            TimelineDetailSheet(
                state = detail,
                currency = uiState.currency,
                memberNames = memberNames,
                onIntent = onIntent,
            )
        }
        uiState.safeRevertConfirm?.let { revert ->
            SafeRevertConfirmDialog(
                state = revert,
                currency = uiState.currency,
                onIntent = onIntent,
            )
        }
        uiState.exportSheet?.let { export ->
            GroupExportSheet(state = export, onIntent = onIntent)
        }
    }
}

private suspend fun openMailFallback(
    recipientEmail: String,
    subject: String,
    body: String,
    context: android.content.Context,
    onError: suspend (String) -> Unit,
) {
    val mailtoUri = Uri.parse(
        "mailto:${Uri.encode(recipientEmail)}" +
            "?subject=${Uri.encode(subject)}" +
            "&body=${Uri.encode(body)}",
    )
    val intent = Intent(Intent.ACTION_SENDTO, mailtoUri)
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        onError(context.getString(R.string.group_no_share_app_error))
    }
}

private suspend fun shareExportFile(
    file: File,
    mimeType: String,
    title: String,
    context: android.content.Context,
    onError: suspend (String) -> Unit,
) {
    val authority = "${context.packageName}.fileprovider"
    val uri = FileProvider.getUriForFile(context, authority, file)
    val shareIntent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(shareIntent, title))
    } catch (_: ActivityNotFoundException) {
        onError(context.getString(R.string.group_no_share_app_error))
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupScreenLightPreview() {
    Student_walletTheme(darkTheme = false) {
        GroupScreenContent(
            uiState = previewHubUiState(),
            isAppLocked = false,
            snackbarHostState = remember { SnackbarHostState() },
            onIntent = {},
            onDetailVisibilityChanged = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun GroupScreenDarkPreview() {
    Student_walletTheme(darkTheme = true) {
        GroupScreenContent(
            uiState = previewHubUiState(),
            isAppLocked = false,
            snackbarHostState = remember { SnackbarHostState() },
            onIntent = {},
            onDetailVisibilityChanged = {},
        )
    }
}
