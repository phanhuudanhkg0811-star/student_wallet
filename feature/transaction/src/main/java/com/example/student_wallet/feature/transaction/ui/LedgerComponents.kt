package com.example.student_wallet.feature.transaction.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.student_wallet.core.domain.model.PaymentMethod
import com.example.student_wallet.core.ui.components.WalletOrnaments
import com.example.student_wallet.core.ui.motion.WalletMotion
import com.example.student_wallet.core.ui.theme.financeColors
import com.example.student_wallet.feature.transaction.R

internal object LedgerColors {
    val Ink = Color(0xFF073C38)
    val Mint = Color(0xFFA5F8D9)
    val Apricot = Color(0xFFFFD2A4)
}

@Composable
internal fun LedgerSegments(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val position by animateFloatAsState(selected.toFloat(), WalletMotion.SmoothSpring, label = "segment")
    Box(Modifier.fillMaxWidth().background(colors.surfaceVariant, MaterialTheme.shapes.small).padding(4.dp)) {
        Box(Modifier.matchParentSize()) {
            Surface(
                Modifier.fillMaxHeight().fillMaxWidth(1f / labels.size)
                    .graphicsLayer { translationX = position * size.width },
                color = colors.surface, shape = MaterialTheme.shapes.extraSmall, shadowElevation = 2.dp,
                border = BorderStroke(1.dp, colors.primary.copy(alpha = .28f)),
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
        FilledTonalIconButton(onClick = onBack, enabled = enabled) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.transaction_close))
        }
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun LedgerPanel(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.financeColors.cardBorder),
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
        Modifier.fillMaxWidth()
            .shadow(6.dp, MaterialTheme.shapes.medium, ambientColor = LedgerColors.Ink, spotColor = LedgerColors.Ink)
            .border(1.dp, palette.heroGlow.copy(alpha = .28f), MaterialTheme.shapes.medium)
            .ledgerBackdrop(palette.balanceGradientStart, palette.heroGlow, sweep.asState()),
    ) {
        WalletOrnaments(Color.White.copy(alpha = .11f), Modifier.matchParentSize(), palette.heroGlow, animate = true)
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

// Cache the curved paths and brushes. Only the highlight position changes during the entrance.
internal fun Modifier.ledgerBackdrop(base: Color, glow: Color, sweep: State<Float>? = null) =
    drawWithCache {
        val w = size.width
        val h = size.height
        val background = Brush.linearGradient(
            listOf(lerp(base, glow, .10f), LedgerColors.Ink, lerp(LedgerColors.Ink, glow, .16f)),
            end = Offset(w, h * .7f),
        )
        val waves = List(5) { index ->
            val y = h * (.74f + .075f * index)
            Path().apply {
                moveTo(0f, y)
                cubicTo(w * .38f, y - h * .52f, w * .61f, y + h * .55f, w, y - h * .46f)
                lineTo(w, h * 1.2f)
                lineTo(0f, h * 1.2f)
                close()
            }
        }
        val edge = Stroke(width = 1.dp.toPx())
        val shine = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = .085f), Color.Transparent),
            startX = 0f, endX = w * .38f,
        )
        onDrawBehind {
            drawRect(background)
            waves.forEachIndexed { index, path ->
                drawPath(path, glow.copy(alpha = .032f))
                if (index == 0) drawPath(path, glow.copy(alpha = .16f), style = edge)
            }
            if (sweep != null && sweep.value < 1f) {
                translate(left = (1.4f * sweep.value - .4f) * w) { drawRect(shine) }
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
        "📚" -> Icons.AutoMirrored.Outlined.MenuBook to colors.tertiary
        "🏠" -> Icons.Outlined.Home to colors.tertiary
        "🛒" -> Icons.Outlined.ShoppingBag to (if (dark) Color(0xFFE1A693) else Color(0xFFA35E48))
        "🎮" -> Icons.Outlined.SportsEsports to (if (dark) Color(0xFFCDB8F5) else Color(0xFF7355A3))
        "💸" -> Icons.Outlined.AccountBalanceWallet to colors.primary
        else -> null to colors.primary
    }
    val categoryColor = colorHex?.let { Color(it) }
    val tint = when {
        categoryColor == null -> defaultTint
        dark && categoryColor.luminance() < .35f -> lerp(categoryColor, Color.White, .56f)
        !dark && categoryColor.luminance() > .18f -> lerp(categoryColor, LedgerColors.Ink, .55f)
        else -> categoryColor
    }
    LedgerBadge(icon, tint, emoji, onHero, categoryColor)
}

internal fun PaymentMethod.icon(): ImageVector = when (this) {
    PaymentMethod.CASH -> Icons.Outlined.Payments
    PaymentMethod.BANK_TRANSFER -> Icons.Outlined.AccountBalance
    PaymentMethod.MOMO -> Icons.Outlined.AccountBalanceWallet
    PaymentMethod.OTHER -> Icons.Outlined.MoreHoriz
}

@Composable
internal fun PaymentBadge(method: PaymentMethod) {
    val colors = MaterialTheme.colorScheme
    val tint = when (method) {
        PaymentMethod.CASH -> colors.primary
        PaymentMethod.BANK_TRANSFER -> colors.tertiary
        PaymentMethod.MOMO -> if (colors.surface.luminance() < .5f) Color(0xFFFFACD5) else Color(0xFFA71663)
        PaymentMethod.OTHER -> colors.onSurfaceVariant
    }
    LedgerBadge(method.icon(), tint)
}

@Composable
internal fun LedgerBadge(
    icon: ImageVector?,
    tint: Color = MaterialTheme.colorScheme.primary,
    emoji: String = "",
    onHero: Boolean = false,
    categoryColor: Color? = null,
) {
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
            .background(Brush.linearGradient(if (onHero) {
                listOf(Color.White.copy(alpha = .25f), Color.White.copy(alpha = .10f))
            } else listOf(tint.copy(alpha = .18f), tint.copy(alpha = .07f))), MaterialTheme.shapes.small)
            .border(1.dp, (if (onHero) Color.White else tint).copy(alpha = .18f), MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null && emoji.isNotBlank()) Text(emoji)
        else Icon(icon ?: Icons.Outlined.Category, null, Modifier.size(22.dp), tint = if (onHero) Color.White else tint)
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
    selected: T?,
    dayGrid: Boolean = false,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selectedColorHex: Long? = null,
    optionIcon: (@Composable (T) -> Unit)? = null,
    onPick: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val available = enabled && options.isNotEmpty()
    Box(modifier) {
        Surface(
            onClick = { focus.clearFocus(); expanded = true }, enabled = available,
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
    }
    if (expanded && available) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            val colors = MaterialTheme.colorScheme
            val index = options.indexOfFirst { it == selected }
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = index.coerceAtLeast(0))
            Surface(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                    .widthIn(max = 440.dp).fillMaxWidth().heightIn(max = 520.dp),
                shape = MaterialTheme.shapes.extraLarge, color = colors.surface,
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (dayGrid) {
                            Icon(Icons.Outlined.CalendarToday, null, tint = colors.primary)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(label, Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { expanded = false }) {
                            Icon(Icons.Outlined.Close, stringResource(R.string.transaction_close))
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = colors.outlineVariant)
                    val cell = maxOf(48.dp, 32.dp * LocalDensity.current.fontScale)
                    LazyVerticalGrid(
                        columns = if (dayGrid) GridCells.Adaptive(cell) else GridCells.Fixed(1),
                        state = grid, modifier = Modifier.weight(1f, fill = false).selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(options.size) { i ->
                            val item = options[i]
                            val active = i == index
                            val shape = MaterialTheme.shapes.medium
                            val background = when {
                                !active -> Color.Transparent
                                dayGrid -> colors.primary
                                else -> colors.primaryContainer
                            }
                            val foreground = when {
                                !active -> colors.onSurface
                                dayGrid -> colors.onPrimary
                                else -> colors.onPrimaryContainer
                            }
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(shape).background(background)
                                    .selectable(selected = active, role = Role.RadioButton) {
                                        expanded = false
                                        onPick(item)
                                    }.padding(horizontal = if (dayGrid) 2.dp else 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                optionIcon?.invoke(item)
                                Text(optionText(item), Modifier.weight(1f), color = foreground,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    textAlign = if (dayGrid) TextAlign.Center else TextAlign.Start)
                                if (active && !dayGrid) Icon(Icons.Outlined.Check, null, tint = foreground)
                            }
                        }
                    }
                }
            }
        }
    }
}
