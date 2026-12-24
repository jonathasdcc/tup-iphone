package com.noop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.SwitchColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.noop.R

// The visual vocabulary of the app: plain rounded cards on a flat canvas, and the few signature
// animations (opening mark, heartbeat, strap charging). Drawing only; no health value is computed here.

// MARK: - Surfaces

/** The one card outline. */
class CardShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        RoundedCornerShape(radius).createOutline(size, layoutDirection, density)

    override fun equals(other: Any?) = other is CardShape && other.radius == radius
    override fun hashCode() = radius.hashCode()
}

/** The canvas behind a screen: one flat colour. */
@Composable
fun FlatBackdrop(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Palette.surfaceBase))
}

/** Opaque card fill. [strength] is the user's card opacity, which only matters over a chosen photo. */
internal fun Modifier.flatSurface(radius: Dp, strength: Float = 1f): Modifier =
    this.drawBehind {
        val r = androidx.compose.ui.geometry.CornerRadius(radius.toPx())
        drawRoundRect(Palette.surfaceRaised.copy(alpha = strength), cornerRadius = r)
        if (Palette.isLight) {
            val w = 1.dp.toPx()
            drawRoundRect(
                Palette.hairline.copy(alpha = strength), Offset(w / 2, w / 2),
                Size(size.width - w, size.height - w), r, style = Stroke(w),
            )
        }
    }

// MARK: - Switch

/**
 * The app's switch. Same call shape as Material's, so existing screens only drop their import.
 * [colors] is accepted for that reason and ignored: every switch in the app looks the same.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors? = null,
) {
    val still = rememberReduceMotion()
    val x by animateFloatAsState(
        if (checked) 1f else 0f,
        if (still) tween(0) else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "switch",
    )
    val on = if (Palette.isLight) Color(0xFF00A83D) else if (Palette.isBlack) Palette.accent else Palette.chargeColor
    val off = if (Palette.isLight) Color(0x29787880) else Palette.hairlineStrong
    val track by animateColorAsState(if (checked) on else off, tween(if (still) 0 else 180), label = "track")
    val knob by animateColorAsState(if (checked && Palette.isBlack) Palette.surfaceBase else Color.White, tween(if (still) 0 else 180), label = "knob")
    Box(
        modifier
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked, enabled = enabled, role = Role.Switch,
                        interactionSource = remember { MutableInteractionSource() }, indication = null,
                        onValueChange = onCheckedChange,
                    )
                } else {
                    Modifier
                },
            )
            .padding(vertical = 8.dp)
            .size(width = 52.dp, height = 32.dp)
            .alpha(if (enabled) 1f else Palette.disabledOpacity)
            .clip(CircleShape)
            .drawBehind {
                drawRect(track)
                val r = size.height / 2f
                drawCircle(knob, r - 2.dp.toPx(), Offset(r + (size.width - size.height) * x, r))
            },
    )
}

// MARK: - Info button

/** Explanations stay off the screen until asked for: a small circle that opens or closes them. */
@Composable
fun InfoButton(open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Outlined.Info,
            contentDescription = uiString(R.string.apple_more_info),
            tint = if (open) Palette.accent else Palette.textSecondary,
            modifier = Modifier.size(21.dp),
        )
    }
}

/** Coloured glyph on a dark tile of the same hue: the list icon. */
@Composable
fun TileIcon(icon: ImageVector, color: Color, modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.28f)).background(color.copy(alpha = if (Palette.isLight) 0.14f else 0.20f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(size * 0.56f))
    }
}

/** The filled action of a full-screen moment: white on dark, ink on light, unless [fill] says otherwise. */
@Composable
fun PrimaryPill(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    fill: Color = if (Palette.isLight) Palette.textPrimary else Color.White, enabled: Boolean = true,
) {
    val press = remember { MutableInteractionSource() }
    Box(
        modifier
            .fillMaxWidth()
            .height(52.dp)
            .liquidPress(press)
            .alpha(if (enabled) 1f else Palette.disabledOpacity)
            .clip(RoundedCornerShape(14.dp))
            .background(fill)
            .clickable(press, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = NoopType.headline, color = if (fill.luminance() > 0.35f) Color(0xFF0B0C0F) else Color(0xFFF5F6F8), maxLines = 1)
    }
}

// MARK: - Heartbeat

/** A 0..1 clock over one beat at [bpm]; frozen when the system or the user asks for less motion. */
@Composable
internal fun rememberBeat(bpm: Int, beats: Int = 1): Float {
    if (rememberPoseStill()) return 0.25f
    val ms = (60_000 / bpm.coerceIn(35, 210)) * beats
    val t = rememberInfiniteTransition(label = "beat")
    val v by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(ms, easing = LinearEasing), RepeatMode.Restart), label = "beat$ms",
    )
    return v
}

/** The two-step squeeze of a real beat, as a scale. */
internal fun beatScale(t: Float): Float = when {
    t < 0.10f -> 1f + 0.16f * (t / 0.10f)
    t < 0.20f -> 1.16f - 0.14f * ((t - 0.10f) / 0.10f)
    t < 0.28f -> 1.02f + 0.08f * ((t - 0.20f) / 0.08f)
    t < 0.40f -> 1.10f - 0.10f * ((t - 0.28f) / 0.12f)
    else -> 1f
}

private val ecgShape = listOf(
    0f to 0f, 0.30f to 0f, 0.36f to -0.14f, 0.42f to 0f, 0.46f to 0.10f, 0.50f to -1f, 0.54f to 0.46f,
    0.58f to 0f, 0.68f to -0.24f, 0.76f to 0f, 1f to 0f,
)

/** The trace that scrolls with the pulse. Decorative: it follows the rate, it is not a recorded ECG. */
@Composable
fun PulseTrace(bpm: Int?, color: Color, modifier: Modifier = Modifier, height: Dp = 96.dp) {
    val shift = if (bpm == null) 0f else rememberBeat(bpm)
    val path = remember { Path() }
    Canvas(
        modifier
            .fillMaxWidth()
            .height(height)
            .clearAndSetSemantics {},
    ) {
        val mid = size.height * 0.62f
        path.reset()
        if (bpm == null) {
            path.moveTo(0f, mid)
            path.lineTo(size.width, mid)
        } else {
            val beat = 124.dp.toPx()
            val amp = size.height * 0.56f
            var x0 = -beat * shift
            path.moveTo(x0, mid)
            while (x0 < size.width + beat) {
                ecgShape.forEach { (x, y) -> path.lineTo(x0 + x * beat, mid + y * amp) }
                x0 += beat
            }
        }
        // Fades by colour, not by a mask: nothing outside the canvas is ever drawn at full strength.
        fun fade(a: Float) = Brush.horizontalGradient(
            0f to color.copy(alpha = 0f), 0.16f to color.copy(alpha = a), 0.84f to color.copy(alpha = a), 1f to color.copy(alpha = 0f),
        )
        drawPath(path, fade(0.22f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(path, fade(1f), style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

internal fun heartPath(size: Size): Path = Path().apply {
    val w = size.width
    val h = size.height
    moveTo(w * 0.5f, h * 0.94f)
    cubicTo(w * 0.18f, h * 0.70f, w * 0.02f, h * 0.50f, w * 0.02f, h * 0.31f)
    cubicTo(w * 0.02f, h * 0.15f, w * 0.14f, h * 0.05f, w * 0.27f, h * 0.05f)
    cubicTo(w * 0.37f, h * 0.05f, w * 0.45f, h * 0.10f, w * 0.5f, h * 0.19f)
    cubicTo(w * 0.55f, h * 0.10f, w * 0.63f, h * 0.05f, w * 0.73f, h * 0.05f)
    cubicTo(w * 0.86f, h * 0.05f, w * 0.98f, h * 0.15f, w * 0.98f, h * 0.31f)
    cubicTo(w * 0.98f, h * 0.50f, w * 0.82f, h * 0.70f, w * 0.5f, h * 0.94f)
    close()
}

// MARK: - The strap

/** Battery as a filling capsule; while charging, particles of light run along the filled part. */
@Composable
fun BatteryCapsule(percent: Double, charging: Boolean, modifier: Modifier = Modifier) {
    val clock = rememberChargeClock(charging)
    val color = when {
        percent < 15 -> Palette.statusCritical
        percent < 35 -> Palette.statusWarning
        else -> Palette.chargeColor
    }
    Canvas(modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(8.dp)).background(Palette.surfaceInset).clearAndSetSemantics {}) {
        val pad = 0f
        val h = size.height - pad * 2
        val w = ((size.width - pad * 2) * (percent / 100.0).coerceIn(0.0, 1.0)).toFloat().coerceAtLeast(h)
        val body = Path().apply {
            addRoundRect(androidx.compose.ui.geometry.RoundRect(Rect(pad, pad, pad + w, pad + h), 8.dp.toPx(), 8.dp.toPx()))
        }
        drawPath(body, color)
        if (charging) clipPath(body) { chargeParticles(clock.value, w) }
    }
}
