package com.example.student_wallet.ui.welcome

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.student_wallet.R
import com.example.student_wallet.core.ui.components.WalletLogo
import com.example.student_wallet.core.ui.theme.Student_walletTheme

@Composable
internal fun WelcomeScreen(onContinue: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(entrance) {
        entrance.animateTo(1f, tween(durationMillis = 1_450, easing = LinearEasing))
    }
    val progress = entrance.asState()

    Box(
        modifier = modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0f to colors.primaryContainer,
                0.45f to colors.background,
                1f to colors.surfaceVariant,
            ),
        ),
    ) {
        WelcomeBackdrop(progress, Modifier.matchParentSize())

        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            contentAlignment = Alignment.Center,
        ) {
            val artworkHeight = (maxHeight * 0.45f).coerceIn(168.dp, 410.dp)
            Column(
                modifier = Modifier
                    .widthIn(max = 510.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                WelcomeWordmark(progress)
                WelcomeArtwork(artworkHeight, progress)
                WelcomeMessage(progress)
                WelcomeAction(onContinue, progress)
            }
        }
    }
}

@Composable
private fun WelcomeWordmark(progress: State<Float>) {
    val primary = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth().welcomeReveal(progress, start = 0f, end = 0.34f),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WalletLogo(Modifier.size(44.dp))
        Text(
            text = stringResource(R.string.app_name),
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            fontWeight = FontWeight.Bold,
        )
        Canvas(Modifier.size(width = 54.dp, height = 24.dp)) {
            val centerY = size.height / 2f
            drawLine(
                color = primary.copy(alpha = 0.34f),
                start = Offset(0f, centerY),
                end = Offset(size.width * 0.68f, centerY),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawWelcomeSparkle(Offset(size.width * 0.60f, centerY), 3.dp.toPx(), primary.copy(alpha = 0.6f))
            drawWelcomeSparkle(Offset(size.width * 0.84f, centerY), 7.dp.toPx(), primary)
        }
    }
}

@Composable
private fun WelcomeMessage(progress: State<Float>) {
    val colors = MaterialTheme.colorScheme
    val titleStyle = MaterialTheme.typography.headlineLarge.copy(
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-1.3).sp,
    )
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Column {
            Text(
                stringResource(R.string.welcome_title),
                modifier = Modifier.welcomeReveal(progress, start = 0.22f, end = 0.58f),
                color = colors.onBackground,
                style = titleStyle,
            )
            Text(
                stringResource(R.string.welcome_title_accent),
                modifier = Modifier.welcomeReveal(progress, start = 0.30f, end = 0.66f),
                color = colors.primary,
                style = titleStyle,
            )
            Canvas(
                Modifier.size(width = 111.dp, height = 9.dp).graphicsLayer {
                    val reveal = welcomeProgress(progress.value, 0.45f, 0.78f)
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    alpha = reveal
                    scaleX = reveal
                },
            ) {
                val underline = Path().apply {
                    moveTo(2.dp.toPx(), size.height * 0.62f)
                    quadraticTo(size.width * 0.6f, -size.height * 0.15f, size.width * 0.88f, size.height * 0.39f)
                }
                drawPath(underline, colors.primary.copy(alpha = 0.69f), style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
                drawCircle(colors.primary.copy(alpha = 0.64f), 1.6.dp.toPx(), Offset(size.width * 0.96f, size.height * 0.52f))
            }
        }
        Text(
            stringResource(R.string.welcome_description),
            modifier = Modifier.welcomeReveal(progress, start = 0.40f, end = 0.76f),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun WelcomeAction(onContinue: () -> Unit, progress: State<Float>) {
    val buttonShape = RoundedCornerShape(20.dp)
    val mint = Color(0xFFCEF3DD)
    val interactionSource = remember { MutableInteractionSource() }
    val pressed = interactionSource.collectIsPressedAsState()
    val pressScale = animateFloatAsState(
        targetValue = if (pressed.value) 0.97f else 1f,
        animationSpec = tween(durationMillis = if (pressed.value) 90 else 160),
        label = "Welcome button press",
    )
    val idleSweep = rememberInfiniteTransition(label = "Welcome button sheen").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = 1_050, delayMillis = 2_300, easing = LinearEasing),
        ),
        label = "Welcome sheen position",
    )
    Column(
        modifier = Modifier.fillMaxWidth().welcomeReveal(progress, start = 0.48f, end = 0.86f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pressScale.value
                    scaleY = pressScale.value
                }
                .shadow(8.dp, buttonShape)
                .clip(buttonShape)
                .background(Brush.horizontalGradient(listOf(Color(0xFF064A37), Color(0xFF087455)))),
        ) {
            Canvas(Modifier.matchParentSize()) {
                val entrance = progress.value
                val sweep = if (entrance < 1f) welcomeProgress(entrance, 0.63f, 1f) else idleSweep.value
                if (sweep <= 0f || sweep >= 1f) return@Canvas
                val halfBeam = 46.dp.toPx()
                val centerX = (size.width + 2f * halfBeam) * sweep - halfBeam
                drawRect(
                    Brush.linearGradient(
                        0f to Color.Transparent,
                        0.42f to mint.copy(alpha = 0.20f),
                        0.56f to Color.White.copy(alpha = 0.36f),
                        1f to Color.Transparent,
                        start = Offset(centerX - halfBeam, size.height),
                        end = Offset(centerX + halfBeam, 0f),
                    ),
                )
            }
            Button(
                onClick = onContinue,
                interactionSource = interactionSource,
                modifier = Modifier.fillMaxWidth().heightIn(min = 58.dp),
                shape = buttonShape,
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = Color.White),
                contentPadding = PaddingValues(start = 20.dp, end = 9.dp, top = 8.dp, bottom = 8.dp),
            ) {
                Text(
                    stringResource(R.string.welcome_continue),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                Box(
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(mint),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Color(0xFF084A37),
                        modifier = Modifier.size(20.dp).graphicsLayer {
                            translationX = -6.dp.toPx() * (1f - welcomeProgress(progress.value, 0.61f, 0.94f))
                        },
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Shield, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                stringResource(R.string.welcome_privacy),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

internal fun welcomeProgress(progress: Float, start: Float, end: Float): Float =
    FastOutSlowInEasing.transform(((progress - start) / (end - start)).coerceIn(0f, 1f))

internal fun Modifier.welcomeReveal(progress: State<Float>, start: Float, end: Float): Modifier =
    graphicsLayer {
        val reveal = welcomeProgress(progress.value, start, end)
        alpha = reveal
        translationY = 19.dp.toPx() * (1f - reveal)
    }

@Preview(showBackground = true, widthDp = 390, heightDp = 820)
@Composable
private fun WelcomePreview() {
    Student_walletTheme { WelcomeScreen(onContinue = {}) }
}
