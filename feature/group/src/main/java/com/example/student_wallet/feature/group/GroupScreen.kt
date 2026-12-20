package com.example.student_wallet.feature.group

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.student_wallet.core.domain.model.GroupMemberStatus
import com.example.student_wallet.core.ui.theme.Student_walletTheme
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
import com.example.student_wallet.feature.group.ui.components.rememberReducedMotionEnabled
import com.example.student_wallet.feature.group.ui.previewHubUiState
import java.io.File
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
    onDetailVisibilityChanged: (Boolean) -> Unit = {},
    onOpenVietQrPayment: () -> Unit = {},
    viewModel: GroupViewModel = koinViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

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

    LaunchedEffect(uiState.selectedGroupId, uiState.selectedGroup) {
        onDetailVisibilityChanged(uiState.selectedGroupId != null && uiState.selectedGroup != null)
    }

    LaunchedEffect(returnToRootRequest) {
        if (returnToRootRequest > 0 && uiState.selectedGroupId != null) {
            viewModel.onIntent(GroupIntent.NavigateBackToHub)
        }
    }

    BackHandler(enabled = !isAppLocked && uiState.selectedGroupId != null) {
        viewModel.onIntent(GroupIntent.NavigateBackToHub)
    }

    GroupScreenContent(
        uiState = uiState,
            isAppLocked = isAppLocked,
            onDetailVisibilityChanged = onDetailVisibilityChanged,
        snackbarHostState = snackbarHostState,
        onIntent = viewModel::onIntent,
        modifier = modifier,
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
) {
    val detailVisible = uiState.selectedGroupId != null && uiState.selectedGroup != null
    val reducedMotion = rememberReducedMotionEnabled()
    LaunchedEffect(detailVisible) { onDetailVisibilityChanged(detailVisible) }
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

            GroupBottomFadeScrim(
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    // Suppress modal overlays while App Lock covers the screen so drafts stay intact in ViewModel.
    if (!isAppLocked) {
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
