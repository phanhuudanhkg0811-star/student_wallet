package com.example.student_wallet.feature.scanner.common.ui

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.student_wallet.feature.scanner.R

/**
 * Screen frame used inside the scanner module. Window insets are zero because the app level
 * scaffold already pads for the system bars.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannerScaffold(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    /** Fills the bar with a deep color and white text, for a page that continues it below. */
    barColor: Color = Color.Unspecified,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        modifier = modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.scanner_cd_back),
                        )
                    }
                },
                actions = actions,
                colors = if (barColor.isSpecified) {
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = barColor, scrolledContainerColor = barColor, titleContentColor = Color.White,
                        navigationIconContentColor = Color.White, actionIconContentColor = Color.White,
                    )
                } else TopAppBarDefaults.topAppBarColors(),
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
        bottomBar = bottomBar,
        snackbarHost = {
            val viewImageLabel = stringResource(R.string.scanner_action_view_image)
            SnackbarHost(snackbarHostState) { data ->
                if (data.visuals.actionLabel == viewImageLabel) {
                    Snackbar(
                        modifier = Modifier.padding(12.dp),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        action = {
                            TextButton(onClick = data::performAction) {
                                Text(viewImageLabel, color = MaterialTheme.colorScheme.onPrimary)
                            }
                        },
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SuccessIcon(MaterialTheme.colorScheme.onPrimary)
                            Text(data.visuals.message, Modifier.padding(start = 10.dp))
                        }
                    }
                } else Snackbar(data, actionColor = MaterialTheme.colorScheme.primaryContainer)
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        content = content,
    )
}
