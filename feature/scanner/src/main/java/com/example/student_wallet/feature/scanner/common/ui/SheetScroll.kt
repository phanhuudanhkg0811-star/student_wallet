package com.example.student_wallet.feature.scanner.common.ui

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity

/** Keeps leftover movement inside the content, so a swipe never makes the bottom sheet around it bounce or close. */
@Composable
internal fun Modifier.sheetScroll(): Modifier = nestedScroll(KeepLeftover).verticalScroll(rememberScrollState())

private object KeepLeftover : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity) = available
}
