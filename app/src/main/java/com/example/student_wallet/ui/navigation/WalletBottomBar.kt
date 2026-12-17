package com.example.student_wallet.ui.navigation

import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.motion.WalletMotion

internal data class WalletTab(val route: String, val label: String, @DrawableRes val icon: Int)

@Composable
internal fun WalletBottomBar(
    tabs: List<WalletTab>,
    selectedRoute: String?,
    onSelect: (WalletTab) -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.35f
    val background by animateColorAsState(
        if (dark) Color(0xFF155841) else Color(0xFF00654C),
        tween(280),
        label = "walletNavigationColor",
    )
    val highlight = if (dark) Color(0xFFDFF3E7) else Color(0xFFF0FAF2)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        // Leave every unselected tab a 48 dp touch target on a 320 dp phone.
        val density = LocalDensity.current
        val tabWidth = (maxWidth.coerceAtMost(520.dp) - 8.dp) / (tabs.size + 1)
        val available = tabWidth * 2 - 8.dp
        val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
        val measurer = rememberTextMeasurer()
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
            shape = CircleShape,
            color = background,
            shadowElevation = 7.dp,
        ) {
            Row(
                modifier = Modifier.selectableGroup().padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                tabs.forEach { tab ->
                    val selected = tab.route == selectedRoute
                    val labelSize = remember(measurer, tab.label, labelStyle) {
                        measurer.measure(tab.label, labelStyle, softWrap = false).size
                    }
                    val labelWidth = with(density) { labelSize.width.toDp() }
                    val labelHeight = with(density) { labelSize.height.toDp() }
                    val labelFits = labelWidth <= available && labelHeight <= 48.dp
                    val widthWeight by animateFloatAsState(
                        targetValue = if (selected) 2f else 1f,
                        animationSpec = tween(300),
                        label = "walletTabWidth",
                    )
                    WalletTabButton(
                        tab = tab,
                        selected = selected,
                        showLabel = labelFits,
                        showIcon = !selected || !labelFits || labelWidth + 25.dp <= available,
                        highlight = highlight,
                        mutedColor = if (dark) Color(0xFFB6DCC9) else Color(0xFFB9E1D2),
                        onClick = { onSelect(tab) },
                        modifier = Modifier.weight(widthWeight),
                    )
                }
            }
        }
    }
}

@Composable
private fun WalletTabButton(
    tab: WalletTab,
    selected: Boolean,
    showLabel: Boolean,
    showIcon: Boolean,
    highlight: Color,
    mutedColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pill by animateColorAsState(
        targetValue = if (selected) highlight else highlight.copy(alpha = 0f),
        animationSpec = tween(220),
        label = "walletTabHighlight",
    )
    val content by animateColorAsState(
        targetValue = if (selected) Color(0xFF10503B) else mutedColor,
        animationSpec = tween(220),
        label = "walletTabIconColor",
    )
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val iconScale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = WalletMotion.SnappySpring,
        label = "walletTabPress",
    )
    val labelAlpha by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = tween(durationMillis = 150, delayMillis = if (selected) 95 else 0),
        label = "walletTabLabelAlpha",
    )

    Surface(color = pill, shape = CircleShape, modifier = modifier.height(48.dp)) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .semantics { contentDescription = tab.label }
                .selectable(
                    selected = selected,
                    interactionSource = interactionSource,
                    indication = ripple(),
                    role = Role.Tab,
                    onClick = onClick,
                )
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Keep the icon visible until the selected label has faded in.
            val drawIcon = showIcon || labelAlpha < 0.5f
            if (drawIcon) Icon(
                painter = painterResource(tab.icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(20.dp).graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                },
            )
            if (showLabel && (selected || labelAlpha > 0f)) {
                Text(
                    text = tab.label,
                    modifier = Modifier.padding(start = if (drawIcon) 5.dp else 0.dp)
                        .graphicsLayer { alpha = labelAlpha }
                        .clearAndSetSemantics {},
                    color = content,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
        }
    }
}
