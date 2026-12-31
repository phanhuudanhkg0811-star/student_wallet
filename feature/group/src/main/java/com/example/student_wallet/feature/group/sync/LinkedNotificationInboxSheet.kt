package com.example.student_wallet.feature.group.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.account.LinkedNotificationItem
import com.example.student_wallet.feature.group.R

internal fun unseenOlderUnreadCount(
    unreadCount: Int,
    notifications: List<LinkedNotificationItem>,
): Int = (unreadCount - notifications.count { it.isUnread }).coerceAtLeast(0)

internal fun shouldConfirmMarkAllRead(
    unreadCount: Int,
    notifications: List<LinkedNotificationItem>,
): Boolean = unseenOlderUnreadCount(unreadCount, notifications) > 0

internal fun shouldShowNoOlderNotificationsFooter(
    nextCursor: String?,
    hasLoadedOlderPages: Boolean,
    isLoadingOlder: Boolean,
    loadOlderError: GroupSyncMessage?,
): Boolean = hasLoadedOlderPages && nextCursor == null && !isLoadingOlder && loadOlderError == null

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LinkedNotificationInboxSheet(
    notifications: List<LinkedNotificationItem>,
    unreadCount: Int,
    nextCursor: String?,
    isLoadingOlder: Boolean,
    loadOlderError: GroupSyncMessage?,
    hasLoadedOlderPages: Boolean,
    onDismiss: () -> Unit,
    onMarkAllRead: () -> Unit,
    onClickItem: (LinkedNotificationItem) -> Unit,
    onLoadOlder: () -> Unit,
    onRetryLoadOlder: () -> Unit,
) {
    val resources = LocalResources.current
    val unseenOlderUnread = remember(unreadCount, notifications) {
        unseenOlderUnreadCount(unreadCount, notifications)
    }
    var showMarkAllConfirmDialog by remember { mutableStateOf(false) }

    var wasLoadingOlder by remember { mutableStateOf(false) }
    var previousCountBeforeLoad by remember { mutableIntStateOf(notifications.size) }
    var accessibilityAnnouncement by remember { mutableStateOf("") }

    LaunchedEffect(unseenOlderUnread) {
        if (unseenOlderUnread <= 0) {
            showMarkAllConfirmDialog = false
        }
    }

    LaunchedEffect(isLoadingOlder, notifications.size, nextCursor, loadOlderError) {
        if (isLoadingOlder && !wasLoadingOlder) {
            previousCountBeforeLoad = notifications.size
            wasLoadingOlder = true
        } else if (!isLoadingOlder && wasLoadingOlder) {
            wasLoadingOlder = false
            if (loadOlderError == null) {
                val added = (notifications.size - previousCountBeforeLoad).coerceAtLeast(0)
                accessibilityAnnouncement = when {
                    added > 0 -> resources.getString(R.string.group_sync_inbox_loaded_older_announcement, added)
                    nextCursor == null -> resources.getString(R.string.group_sync_inbox_no_older)
                    else -> ""
                }
            }
        }
    }

    val unreadStateLabel = stringResource(R.string.group_sync_inbox_unread_state)
    val readStateLabel = stringResource(R.string.group_sync_inbox_read_state)
    val showEndFooter = shouldShowNoOlderNotificationsFooter(
        nextCursor = nextCursor,
        hasLoadedOlderPages = hasLoadedOlderPages,
        isLoadingOlder = isLoadingOlder,
        loadOlderError = loadOlderError,
    )

    if (showMarkAllConfirmDialog && unseenOlderUnread > 0) {
        AlertDialog(
            onDismissRequest = { showMarkAllConfirmDialog = false },
            title = {
                Text(stringResource(R.string.group_sync_inbox_mark_all_confirm_title))
            },
            text = {
                Text(
                    stringResource(
                        R.string.group_sync_inbox_mark_all_confirm_body,
                        unreadCount,
                        unseenOlderUnread,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMarkAllConfirmDialog = false
                        onMarkAllRead()
                    },
                ) {
                    Text(stringResource(R.string.group_sync_inbox_mark_all_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showMarkAllConfirmDialog = false }) {
                    Text(stringResource(R.string.group_sync_inbox_mark_all_cancel))
                }
            },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (accessibilityAnnouncement.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .size(1.dp)
                        .semantics {
                            liveRegion = LiveRegionMode.Polite
                            contentDescription = accessibilityAnnouncement
                        },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.group_sync_inbox_title),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
                TextButton(
                    onClick = {
                        if (shouldConfirmMarkAllRead(unreadCount, notifications)) {
                            showMarkAllConfirmDialog = true
                        } else {
                            onMarkAllRead()
                        }
                    },
                    enabled = unreadCount > 0,
                ) {
                    Text(stringResource(R.string.group_sync_inbox_mark_all_read))
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            if (notifications.isEmpty() && nextCursor == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.group_sync_inbox_empty_title),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Text(
                        text = stringResource(R.string.group_sync_inbox_empty_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(notifications, key = { it.id }) { item ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics {
                                    stateDescription = if (item.isUnread) unreadStateLabel else readStateLabel
                                }
                                .clickable {
                                    onClickItem(item)
                                    onDismiss()
                                },
                            color = if (item.isUnread) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            shape = RoundedCornerShape(0.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 6.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (item.isUnread) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant,
                                        ),
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = if (item.isUnread) FontWeight.Bold else FontWeight.Medium,
                                        ),
                                    )
                                    Text(
                                        text = item.body,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = formatSyncTimestamp(item.createdAt),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }

                    if (nextCursor != null || showEndFooter) {
                        item(key = "inbox_pagination_footer") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (nextCursor != null && loadOlderError != null) {
                                    Text(
                                        text = loadOlderError.resolve(resources),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        textAlign = TextAlign.Center,
                                    )
                                    OutlinedButton(
                                        onClick = onRetryLoadOlder,
                                        enabled = !isLoadingOlder,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                    ) {
                                        Text(stringResource(R.string.group_sync_inbox_retry_load_older))
                                    }
                                } else if (nextCursor != null) {
                                    OutlinedButton(
                                        onClick = onLoadOlder,
                                        enabled = !isLoadingOlder,
                                        shape = RoundedCornerShape(16.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp),
                                    ) {
                                        if (isLoadingOlder) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.group_sync_inbox_loading_older))
                                        } else {
                                            Text(stringResource(R.string.group_sync_inbox_load_older))
                                        }
                                    }
                                } else if (showEndFooter) {
                                    Text(
                                        text = stringResource(R.string.group_sync_inbox_no_older),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
