package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.student_wallet.core.ui.components.WalletOrnaments
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R

@Composable
internal fun LedgerSegments(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(selected.toFloat(), WalletMotion.SmoothSpring, label = "segment")
    Box(Modifier.fillMaxWidth().background(colors.surfaceVariant, MaterialTheme.shapes.small).padding(4.dp)) {
        Box(Modifier.matchParentSize()) {
            Surface(
                Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size)
                    .graphicsLayer { translationX = position * size.width },
                color = colors.surface, shape = MaterialTheme.shapes.extraSmall, shadowElevation = 1.dp,
            ) {}
        }
        Row(Modifier.selectableGroup()) {
            labels.forEachIndexed { index, label ->
                val active = selected == index
                val ink by animateColorAsState(
                    if (active) colors.primary else colors.onSurfaceVariant, tween(180), label = "segmentInk",
                )
                Box(
                    Modifier.weight(1f).heightIn(min = 48.dp).clip(MaterialTheme.shapes.extraSmall)
                        .selectable(active, enabled = enabled, role = Role.Tab) { onSelect(index) }.padding(3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = ink, style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
internal fun SheetHeading(title: String, enabled: Boolean = true, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        IconButton(onClick = onBack, enabled = enabled) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.transaction_close))
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun LedgerPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
internal fun LedgerHero(content: @Composable ColumnScope.() -> Unit) {
    val palette = MaterialTheme.financeColors
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(Unit) { sweep.animateTo(1f, tween(880)) }
    Box(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(Brush.linearGradient(listOf(palette.balanceGradientMid, palette.balanceGradientStart)))
            .drawBehind {
                val x = (sweep.value * 1.8f - .4f) * size.width
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(palette.heroGlow.copy(alpha = .26f), Color.Transparent),
                        center = Offset(size.width, 0f), radius = size.width * .68f,
                    ),
                    radius = size.width, center = Offset(size.width, 0f),
                )
                drawRect(Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = .09f), Color.Transparent),
                    start = Offset(x - size.width * .24f, 0f), end = Offset(x + size.width * .24f, size.height * .25f),
                ))
            },
    ) {
        WalletOrnaments(Color.White.copy(alpha = .15f), Modifier.matchParentSize(), palette.heroGlow, animate = true)
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
internal fun CategoryBadge(emoji: String, onHero: Boolean = false, colorHex: Long? = null) {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < .5f
    val amber = if (dark) Color(0xFFE3C581) else Color(0xFF946617)
    val (icon, defaultTint) = when (emoji) {
        "🍜", "🍴" -> Icons.Outlined.Restaurant to colors.primary
        "☕" -> Icons.Outlined.LocalCafe to amber
        "🚌" -> Icons.Outlined.DirectionsBus to amber
        "📚" -> Icons.Outlined.MenuBook to colors.tertiary
        "🏠" -> Icons.Outlined.Home to colors.tertiary
        "🛒" -> Icons.Outlined.ShoppingBag to (if (dark) Color(0xFFE1A693) else Color(0xFFA35E48))
        "🎮" -> Icons.Outlined.SportsEsports to (if (dark) Color(0xFFCDB8F5) else Color(0xFF7355A3))
        "💸" -> Icons.Outlined.AccountBalanceWallet to colors.primary
        else -> null to colors.primary
    }
    val categoryColor = colorHex?.let { Color(it) }
    val tint = categoryColor?.let { if (dark) lerp(it, Color.White, .36f) else it } ?: defaultTint
    val motion = if (onHero && !LocalInspectionMode.current) {
        val pop = remember(emoji) { Animatable(.55f) }
        LaunchedEffect(pop) { pop.animateTo(1f, WalletMotion.GentleSpring) }
        Modifier.graphicsLayer {
            scaleX = pop.value
            scaleY = pop.value
            rotationZ = (pop.value - 1f) * 32f
        }
    } else Modifier
    Box(
        Modifier.size(if (onHero) 50.dp else 38.dp).then(motion)
            .background(if (onHero) Color.White.copy(alpha = .17f) else tint.copy(alpha = .12f), MaterialTheme.shapes.extraSmall),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null) Text(emoji) else Icon(icon, null, Modifier.size(22.dp), tint = if (onHero) Color.White else tint)
        if (categoryColor != null && (onHero || icon == null)) {
            Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(8.dp).background(categoryColor, CircleShape))
        }
    }
}

@Composable
internal fun <T> LedgerPicker(
    label: String,
    value: String,
    options: List<T>,
    optionText: @Composable (T) -> String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedColorHex: Long? = null,
    optionColorHex: ((T) -> Long?)? = null,
    onPick: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(
            onClick = { expanded = true }, enabled = enabled && options.isNotEmpty(),
            shape = MaterialTheme.shapes.extraSmall, color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        selectedColorHex?.let { Box(Modifier.size(8.dp).background(Color(it), CircleShape)) }
                        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                Icon(Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surface) {
            options.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            optionColorHex?.invoke(item)?.let { Box(Modifier.size(8.dp).background(Color(it), CircleShape)) }
                            Text(optionText(item))
                        }
                    },
                    onClick = {
                        expanded = false
                        onPick(item)
                    },
                )
            }
        }
    }
}
