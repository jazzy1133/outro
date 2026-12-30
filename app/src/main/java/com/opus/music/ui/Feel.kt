package com.opus.music.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.sin

/** Motion tokens (audit Q12): one easing/duration vocabulary, Emil values. */
object MotionTokens {
    val EaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
    val EaseInOut = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)
    const val PRESS_MS = 130
    const val SMALL_MS = 180
    const val STANDARD_MS = 220
    const val SHEET_MS = 320
    fun <T> press() = tween<T>(PRESS_MS, easing = EaseOut)
    fun <T> small() = tween<T>(SMALL_MS, easing = EaseOut)
    fun <T> standard() = tween<T>(STANDARD_MS, easing = EaseOut)
}

/** Shared press feedback (Q5): 0.97 scale, draw-phase, reduce-motion aware. */
@Composable
fun Modifier.pressScale(
    interaction: MutableInteractionSource,
    pressedScale: Float = 0.97f
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val reduce = rememberReduceMotion()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduce) pressedScale else 1f,
        animationSpec = MotionTokens.press(),
        label = "pressScale"
    )
    return this.graphicsLayer { scaleX = scale; scaleY = scale }
}

/**
 * Lit hero surface (skill §3, option-2 toned): gradient fill, top-edge
 * highlight + bottom edge (halved alphas for dark), contact shadow +
 * own-colour glow, press flips lighting with Emil press. Hero spots only.
 */
@Composable
fun Modifier.litSurface(
    base: Color,
    shape: RoundedCornerShape,
    interaction: MutableInteractionSource,
    glow: Boolean = true,
    // 1.4.7-test4: the original recipe (10% top lerp, 0.18 highlight
    // over 2.5dp, 0.55-alpha glow) was invisible on device — the play
    // circle read flat matte. intensity scales gradient/highlight/
    // glow; pills stay 1, the big play circle uses 1.6.
    intensity: Float = 1f
): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val hiAlpha by animateFloatAsState(
        if (pressed) 0f else if (dark) 0.18f + 0.10f * intensity else 0.35f,
        MotionTokens.press(), label = "litHi"
    )
    val loAlpha by animateFloatAsState(
        if (pressed) (if (dark) 0.28f else 0.35f) else (if (dark) 0.12f + 0.05f * intensity else 0.20f),
        MotionTokens.press(), label = "litLo"
    )
    val top = base.lerp(Color.White, 0.10f + 0.07f * intensity)
    val bottom = base.lerp(Color.Black, 0.06f + 0.05f * intensity)
    return this
        .shadow(
            elevation = (8f + 4f * intensity).dp, shape = shape, clip = false,
            spotColor = if (glow) base.copy(alpha = (0.55f + 0.20f * intensity).coerceAtMost(0.9f))
                else Color.Black.copy(alpha = 0.35f),
            ambientColor = Color.Black.copy(alpha = 0.30f)
        )
        .clip(shape)
        .background(Brush.verticalGradient(listOf(top, base, bottom)))
        .drawWithContent {
            drawContent()
            val edge = (1f + 0.5f * intensity).dp.toPx()
            // Top highlight line inside the shape.
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = hiAlpha), Color.Transparent),
                    startY = 0f, endY = edge * 2.5f
                ),
                size = Size(size.width, edge * 2.5f)
            )
            // Bottom edge, away from the light.
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black.copy(alpha = loAlpha)),
                    startY = size.height - edge * 2.5f, endY = size.height
                ),
                topLeft = Offset(0f, size.height - edge * 2.5f),
                size = Size(size.width, edge * 2.5f)
            )
        }
}

private fun Color.luminance(): Float =
    0.2126f * red + 0.7152f * green + 0.0722f * blue

private fun Color.lerp(other: Color, f: Float): Color = Color(
    red = red + (other.red - red) * f,
    green = green + (other.green - green) * f,
    blue = blue + (other.blue - blue) * f,
    alpha = alpha
)

/** Lit pill button for hero Play/Shuffle spots. */
@Composable
fun LitPillButton(
    label: String,
    icon: ImageVector,
    base: Color,
    contentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .pressScale(interaction)
            .litSurface(base, shape, interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, null, tint = contentColor, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = contentColor, fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.labelLarge)
    }
}

/** Lit circular hero button (player Play). Long-press preserved. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LitCircleButton(
    base: Color,
    contentColor: Color,
    size: Dp,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.size(size)
            .pressScale(interaction)
            .litSurface(base, RoundedCornerShape(50), interaction, intensity = 1.6f)
            .combinedClickable(
                interactionSource = interaction, indication = null,
                onClick = onClick, onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) { content() }
}

/** Play/pause glyph morph (Q2): 150 ms crossfade + scale, state flips now. */
@Composable
fun PlayPauseIcon(isPlaying: Boolean, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    val reduce = rememberReduceMotion()
    AnimatedContent(
        targetState = isPlaying,
        transitionSpec = {
            if (reduce) fadeIn(tween(1)) togetherWith fadeOut(tween(1))
            else (fadeIn(tween(150, easing = MotionTokens.EaseOut)) +
                scaleIn(tween(150, easing = MotionTokens.EaseOut), initialScale = 0.85f)) togetherWith
                (fadeOut(tween(110, easing = MotionTokens.EaseOut)) +
                    scaleOut(tween(110, easing = MotionTokens.EaseOut), targetScale = 0.85f))
        },
        label = "playPauseMorph"
    ) { playing ->
        Icon(
            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (playing) "Pause" else "Play",
            modifier = modifier,
            tint = tint
        )
    }
}

/** Now-playing EQ bars (Q1): draw-phase, static when paused/reduce-motion. */
@Composable
fun EqBars(isPlaying: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val reduce = rememberReduceMotion()
    val transition = rememberInfiniteTransition(label = "eq")
    val phase by transition.animateFloat(
        initialValue = 0f, targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "eqPhase"
    )
    Canvas(modifier.size(width = 18.dp, height = 16.dp)
        .semantics { contentDescription = if (isPlaying) "Now playing" else "Paused here" }) {
        val barW = size.width / 5f
        for (i in 0..2) {
            val frac = if (isPlaying && !reduce)
                0.35f + 0.65f * (0.5f + 0.5f * sin(phase + i * 2.1f))
            else if (i == 1) 0.55f else 0.35f
            val h = size.height * frac
            drawRoundRect(
                color = color,
                topLeft = Offset(i * barW * 1.8f, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/** Marquee title (Q6): player/mini only, never lists; static under reduce-motion. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    color: Color = Color.Unspecified,
    modifier: Modifier = Modifier,
    textAlign: androidx.compose.ui.text.style.TextAlign? = null
) {
    val reduce = rememberReduceMotion()
    if (reduce) {
        Text(text, style = style, color = color, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = modifier, textAlign = textAlign)
    } else {
        Text(
            text, style = style, color = color, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = textAlign,
            modifier = modifier.basicMarquee(
                iterations = Int.MAX_VALUE, initialDelayMillis = 1800,
                repeatDelayMillis = 2500, velocity = 28.dp
            )
        )
    }
}

/** Tabular numbers for times/durations (Q6). */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Skeleton loading (Q7): rows matching list layout, shown only after a
 * 300 ms delay so fast loads flash nothing.
 */
@Composable
fun SkeletonRows(rows: Int = 8) {
    var show by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(300); show = true }
    if (!show) {
        Box(Modifier.fillMaxSize())
        return
    }
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f, targetValue = 0.7f,
        animationSpec = infiniteRepeatable(
            animation = tween(800, easing = MotionTokens.EaseInOut),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonPulse"
    )
    val block = MaterialTheme.colorScheme.surfaceVariant
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)
            .semantics { contentDescription = "Loading" },
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        repeat(rows) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))
                    .graphicsLayer { this.alpha = alpha }.background(block))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.fillMaxWidth(0.62f).height(14.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .graphicsLayer { this.alpha = alpha }.background(block))
                    Box(Modifier.fillMaxWidth(0.38f).height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .graphicsLayer { this.alpha = alpha }.background(block))
                }
            }
        }
    }
}

/* ------------------------------------------------------------------ */
/* 1.4.8-test motion picks (Uiverse + Motion Ui Interface rounds).    */
/* Shared primitives only; screens wire them to real state.           */
/* Emil values throughout: ease-out, no bounce, reduce-motion aware.  */
/* ------------------------------------------------------------------ */

/**
 * Success tick (motion round 1): circle draws first (~300 ms), then
 * the tick (~170 ms), 470 ms total. [playKey] retriggers; reduce-
 * motion shows the finished tick instantly.
 */
@Composable
fun SuccessTick(
    playKey: Any?,
    modifier: Modifier = Modifier,
    color: Color = Color(0xFF34D399),
    size: Dp = 54.dp
) {
    val reduce = rememberReduceMotion()
    val progress = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(playKey) {
        if (reduce) progress.snapTo(1f)
        else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(470, easing = MotionTokens.EaseOut))
        }
    }
    Canvas(modifier.size(size).semantics { contentDescription = "Done" }) {
        val stroke = 3.5.dp.toPx()
        val p = progress.value
        val circleFrac = (p / 0.64f).coerceIn(0f, 1f)
        drawArc(
            color = color, startAngle = -90f, sweepAngle = 360f * circleFrac,
            useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.toPx() - stroke, size.toPx() - stroke),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
        val tickFrac = ((p - 0.64f) / 0.36f).coerceIn(0f, 1f)
        if (tickFrac > 0f) {
            val w = size.toPx(); val h = size.toPx()
            val a = Offset(w * 0.31f, h * 0.52f)
            val b = Offset(w * 0.45f, h * 0.66f)
            val c = Offset(w * 0.71f, h * 0.37f)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(a.x, a.y)
                if (tickFrac <= 0.45f) {
                    val f = tickFrac / 0.45f
                    lineTo(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
                } else {
                    lineTo(b.x, b.y)
                    val f = (tickFrac - 0.45f) / 0.55f
                    lineTo(b.x + (c.x - b.x) * f, b.y + (c.y - b.y) * f)
                }
            }
            drawPath(
                path, color,
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 4.dp.toPx(),
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    join = androidx.compose.ui.graphics.StrokeJoin.Round
                )
            )
        }
    }
}

/**
 * Buffering orbit ring (Uiverse round): a brass arc orbits OUTSIDE
 * the lit Play button while buffering; the play glyph stays visible
 * (the old in-button spinner replaced it). Fades in/out; static arc
 * under reduce-motion.
 */
@Composable
fun OrbitRing(active: Boolean, color: Color, modifier: Modifier = Modifier) {
    val reduce = rememberReduceMotion()
    val alpha by animateFloatAsState(
        if (active) 1f else 0f, MotionTokens.small(), label = "orbitAlpha"
    )
    val transition = rememberInfiniteTransition(label = "orbit")
    val angle by transition.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = androidx.compose.animation.core.LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbitAngle"
    )
    if (alpha <= 0.01f) return
    Canvas(modifier.graphicsLayer { this.alpha = alpha }) {
        val stroke = 3.5.dp.toPx()
        drawArc(
            color = color,
            startAngle = if (reduce) -90f else angle - 90f,
            sweepAngle = 110f, useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
    }
}

/**
 * Download ring button (Uiverse round): circular button, progress
 * ring draws around the download glyph while downloading
 * (determinate when [progress] is known, orbiting arc when not),
 * completes into the success tick when [justDone] flips true.
 */
@Composable
fun DownloadRingButton(
    downloaded: Boolean,
    downloading: Boolean,
    progress: Float?,
    justDone: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier.size(48.dp).pressScale(interaction)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics {
                contentDescription = when {
                    downloading -> "Downloading"
                    downloaded -> "Remove download"
                    else -> "Download"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (downloading) {
            if (progress != null) {
                Canvas(Modifier.size(40.dp)) {
                    val stroke = 3.dp.toPx()
                    drawArc(
                        color = scheme.surfaceVariant, startAngle = 0f, sweepAngle = 360f,
                        useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke)
                    )
                    drawArc(
                        color = scheme.primary, startAngle = -90f,
                        sweepAngle = 360f * progress.coerceIn(0f, 1f),
                        useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(
                            width = stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                    )
                }
            } else {
                OrbitRing(active = true, color = scheme.primary, modifier = Modifier.size(40.dp))
            }
        }
        if (justDone) SuccessTick(playKey = justDone, size = 34.dp)
        if (!justDone) {
            Icon(
                if (downloaded) Icons.Filled.Check
                else Icons.Filled.Download,
                null,
                tint = if (downloaded || downloading) scheme.primary
                    else scheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

/**
 * Stretching-thumb switch (Uiverse round): thumb stretches while
 * pressed (iOS feel), slides with the sheet curve, no bounce.
 * Whole 52x48dp target, proper Switch semantics.
 */
@Composable
fun StretchSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val interaction = remember { MutableInteractionSource() }
    val interactionPressed by interaction.collectIsPressedAsState()
    // Observe press without consuming, so the thumb still stretches
    // when a parent toggleable row owns the click (settings rows).
    var observedPressed by remember { mutableStateOf(false) }
    val pressed = interactionPressed || observedPressed
    val reduce = rememberReduceMotion()
    val scheme = MaterialTheme.colorScheme
    val offset by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = if (reduce) tween(1)
            else tween(260, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)),
        label = "switchOffset"
    )
    val stretch by animateFloatAsState(
        targetValue = if (pressed && !reduce) 1f else 0f,
        animationSpec = MotionTokens.press(), label = "switchStretch"
    )
    val trackColor = if (checked) scheme.primary else scheme.surfaceVariant
    Box(
        modifier.size(width = 52.dp, height = 48.dp)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(
                            androidx.compose.ui.input.pointer.PointerEventPass.Initial
                        )
                        observedPressed = event.changes.any { it.pressed }
                    }
                }
            }
            .then(
                if (onCheckedChange != null)
                    Modifier.clickable(
                        interactionSource = interaction, indication = null,
                        enabled = enabled
                    ) { onCheckedChange(!checked) }
                else Modifier
            )
            .semantics {
                contentDescription = if (checked) "On" else "Off"
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.size(width = 52.dp, height = 32.dp)
                .clip(RoundedCornerShape(50))
                .background(if (enabled) trackColor else trackColor.copy(alpha = 0.4f))
        ) {
            val thumbW = 26f + 8f * stretch
            val maxX = 52f - 3f - thumbW
            Box(
                Modifier
                    .graphicsLayer {
                        translationX = (3f + maxX * offset).dp.toPx()
                    }
                    .size(width = thumbW.dp, height = 26.dp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(50))
                    .background(if (checked) scheme.onPrimary else scheme.onSurfaceVariant)
            )
        }
    }
}

/**
 * Sliding segmented pill (Uiverse round): brass pill slides under
 * the selected label with the sheet curve; labels cross-fade colour.
 */
@Composable
fun SlidingSegmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val reduce = rememberReduceMotion()
    val scheme = MaterialTheme.colorScheme
    val pos by animateFloatAsState(
        targetValue = selected.toFloat(),
        animationSpec = if (reduce) tween(1)
            else tween(280, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)),
        label = "segmentedPill"
    )
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.fillMaxWidth().clip(RoundedCornerShape(50))
            .background(scheme.surfaceVariant).padding(4.dp)
    ) {
        val segW = maxWidth / options.size
        Box(
            Modifier.graphicsLayer { translationX = (segW * pos).toPx() }
                .size(width = segW, height = 36.dp)
                .clip(RoundedCornerShape(50)).background(scheme.primary)
        )
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier.weight(1f).height(36.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelect(i) }
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (i == selected) scheme.onPrimary
                            else scheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * List cascade (motion round 2): first-load stagger, 70 ms apart,
 * capped by the caller (index < 8), fade + 14dp rise, draw-phase.
 * [key] identifies the load so it never replays on scroll/recompose.
 */
@Composable
fun Modifier.cascadeItem(index: Int, key: Any?): Modifier {
    val reduce = rememberReduceMotion()
    val playedKey = "$key-$index"
    if (reduce || index >= 8 || playedKey in cascadePlayed) return this
    val anim = remember(key, index) { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(key, index) {
        delay(index * 45L)
        anim.animateTo(1f, tween(300, easing = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)))
        cascadePlayed.add(playedKey)
    }
    return this.graphicsLayer {
        alpha = anim.value
        translationY = (1f - anim.value) * 14.dp.toPx()
    }
}

/** One stacked toast (motion round 2). */
data class StackedToast(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

/**
 * Toast stack: newest at the bottom, older ones shrink to 92% and
 * rise behind it (max 3 kept by the caller). Action + dismiss kept.
 */
@Composable
fun StackedToastHost(
    toasts: List<StackedToast>,
    onDismiss: (StackedToast) -> Unit,
    modifier: Modifier = Modifier
) {
    if (toasts.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.BottomCenter) {
        toasts.forEachIndexed { i, toast ->
            val depth = toasts.lastIndex - i
            Row(
                Modifier.fillMaxWidth()
                    .graphicsLayer {
                        val s = 1f - depth * 0.08f
                        scaleX = s; scaleY = s
                        translationY = -depth * 14.dp.toPx()
                        alpha = if (depth == 0) 1f else 0.75f
                    }
                    .shadow(10.dp, RoundedCornerShape(14.dp), clip = false)
                    .clip(RoundedCornerShape(14.dp))
                    .background(scheme.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    toast.text, style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface, modifier = Modifier.weight(1f)
                )
                if (toast.actionLabel != null && depth == 0) {
                    Text(
                        toast.actionLabel, color = scheme.primary,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clickable {
                            toast.onAction?.invoke(); onDismiss(toast)
                        }.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                Text(
                    "✕", color = scheme.onSurfaceVariant,
                    modifier = Modifier.clickable { onDismiss(toast) }
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .semantics { contentDescription = "Dismiss" }
                )
            }
        }
    }
}

private val cascadePlayed = mutableSetOf<String>()

/**
 * Large title shrinks on scroll (motion round 2): 34sp headline
 * scales toward ~18sp tied to the list offset, origin left, draw
 * phase only. Header item recomposes on scroll; the list doesn't.
 */
@Composable
fun ShrinkingLargeTitle(
    text: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
    style: TextStyle? = null,
    maxLines: Int = 1
) {
    val reduce = rememberReduceMotion()
    Text(
        text,
        style = style ?: MaterialTheme.typography.headlineLarge,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.graphicsLayer {
            // Read scroll state in the DRAW phase (1.5.1): reading it
            // in composition recomposed the header every scroll frame.
            val offset = if (listState.firstVisibleItemIndex == 0)
                listState.firstVisibleItemScrollOffset else 400
            val frac = if (reduce) 0f else (offset / 160f).coerceIn(0f, 1f)
            val s = 1f - 0.45f * frac
            scaleX = s; scaleY = s
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
            alpha = 1f - 0.2f * frac
        }
    )
}
