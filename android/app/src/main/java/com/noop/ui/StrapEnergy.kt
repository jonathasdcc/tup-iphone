package com.noop.ui

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.noop.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// The picture of the strap, with its charger while it charges, the particles in the battery bar, and the
// opening of the app, where the two pieces of the T swing in and lock.

/** The opening is on black, whatever the theme. */
private val Night = Color.Black

// MARK: - The strap

private val boltPath by lazy { PathParser().parsePathString("M13.4 1.6L4.6 13.8H11.3L10.2 22.4L19.4 10H12.6z").toPath() }

/** The bolt, lying on the face of the charger: its two axes are the projected width and height of that face. */
private fun DrawScope.chargerBolt() {
    val w = size.width
    val k = w / 32f
    val m = Matrix()
    m.values[Matrix.ScaleX] = 0.2069f * k
    m.values[Matrix.SkewY] = 0.0385f * k
    m.values[Matrix.SkewX] = 0.0068f * k
    m.values[Matrix.ScaleY] = 0.3120f * k
    m.values[Matrix.TranslateX] = 0.155f * w - 12f * (0.2069f + 0.0068f) * k
    m.values[Matrix.TranslateY] = 0.538f * w - 12f * (0.0385f + 0.3120f) * k
    withTransform({ transform(m) }) { drawPath(boltPath, TupGreen) }
}

/** Illustration of the strap (our own 3D render, not a product photo). While [charging] the charger is on it,
 *  with a green bolt; the strap, its size and what is behind it never change. */
@Composable
fun StrapPicture(modifier: Modifier = Modifier, charging: Boolean = false) {
    val on by animateFloatAsState(if (charging) 1f else 0f, tween(250), label = "charger")
    Box(modifier.aspectRatio(1.2f, matchHeightConstraintsFirst = false).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().aspectRatio(1f)) {
            Image(painterResource(R.drawable.strap_band), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            if (charging || on > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = on }) {
                Image(painterResource(R.drawable.strap_battery), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                Canvas(Modifier.fillMaxSize()) { chargerBolt() }
            }
        }
    }
}

// MARK: - The battery bar

/**
 * Milliseconds since the bar started charging. It counts frames, so battery saver and a zero animator scale
 * do not stop it: that is when a strap on its charger is most often looked at, and a frozen bar reads as
 * broken. Only the app's own quiet-motion switch holds it still.
 */
@Composable
internal fun rememberChargeClock(running: Boolean): State<Float> {
    val quiet = rememberQuietMotion()
    val t = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running, quiet) {
        if (!running || quiet) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) withFrameNanos { t.floatValue = (it - start) / 1e6f }
    }
    return t
}

/** A fixed 0..1 that looks random from one [i] to the next. */
private fun scatter(i: Int, seed: Float): Float = (sin((i + 1) * seed) * 437.585f).let { it - floor(it) }

/** Light particles running to the end of the charged part of [BatteryCapsule], [filled] px wide. */
internal fun DrawScope.chargeParticles(t: Float, filled: Float) {
    val dp = 1.dp.toPx()
    val count = (filled / (13f * dp)).toInt().coerceIn(4, 26)
    for (i in 0 until count) {
        // Each one keeps its own row, size and speed, so they never march in step.
        val a = scatter(i, 12.99f)
        val b = scatter(i, 78.23f)
        val r = (1f + 1.3f * b) * dp
        val x = ((t / 1000f * (46f + 44f * a) * dp + (i + 0.8f * scatter(i, 37.72f)) / count * filled) % filled)
        val y = size.height * (0.16f + 0.68f * a)
        val seen = (x / (14f * dp)).coerceIn(0f, 1f) * ((filled - x) / (10f * dp)).coerceIn(0f, 1f)
        val tail = (9f + 9f * b) * dp
        drawLine(
            Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0f), Color.White.copy(alpha = 0.45f * seen)), x - tail, x),
            Offset(x - tail, y), Offset(x, y), r * 1.2f, StrokeCap.Round,
        )
        drawCircle(Color.White.copy(alpha = 0.95f * seen), r, Offset(x, y))
    }
}

// MARK: - Opening

/** Frames of the opening in assets/opening, 60 a second. The first [WIDE] cover the screen's width (390 units); the rest are the middle [CLOSE] units, sharper. */
private const val FRAMES = 32
private const val WIDE = 10
private const val CLOSE = 174.5f
private const val AHEAD = 10

/** Frames being decoded ahead of the one on screen; those already shown are let go, so few are in memory at once. */
private class Reel(private val assets: AssetManager) {
    private val frames = arrayOfNulls<ImageBitmap>(FRAMES)
    private val next = AtomicInteger(0)
    @Volatile private var shown = 0
    val ready = CompletableDeferred<Unit>()

    /** One of the decoders: takes the next frame until there are none, never more than [AHEAD] in front. */
    suspend fun decode() {
        while (true) {
            val i = next.getAndIncrement()
            if (i >= FRAMES) break
            while (i > shown + AHEAD) delay(4)
            // Late on a slow phone: skip what has already gone by, but always keep the last one.
            if (i < shown && i != FRAMES - 1) continue
            frames[i] = runCatching { assets.open("opening/%02d.webp".format(Locale.ROOT, i)).use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull()
            if (i >= AHEAD - 2) ready.complete(Unit)
        }
        ready.complete(Unit)
    }

    /** Frame [i], or the closest one before it that is ready, with its number. */
    fun at(i: Int): Pair<Int, ImageBitmap>? {
        for (k in i downTo 0) frames[k]?.let { image ->
            for (old in 0 until k) frames[old] = null
            shown = i
            return k to image
        }
        shown = i
        return null
    }
}

/** Opening: the bar of the T swings in, the leg lands under it, the app fades in. */
@Composable
fun SplashOverlay(onDone: () -> Unit) {
    val still = rememberReduceMotion()
    val assets = LocalContext.current.assets
    var gone by remember { mutableStateOf(false) }
    val fade by animateFloatAsState(if (gone) 0f else 1f, tween(if (still) 0 else 180), label = "splash") { if (it == 0f) onDone() }
    val frame = remember { mutableIntStateOf(if (still) FRAMES - 1 else -1) }
    val reel = remember { Reel(assets) }
    val end by produceState<ImageBitmap?>(null, still) {
        if (still) value = withContext(Dispatchers.IO) { runCatching { assets.open("opening/${FRAMES - 1}.webp").use { BitmapFactory.decodeStream(it) }?.asImageBitmap() }.getOrNull() }
    }
    LaunchedEffect(Unit) {
        if (still) { delay(400L); gone = true; return@LaunchedEffect }
        val decoders = List(2) { launch(Dispatchers.IO) { reel.decode() } }
        withTimeoutOrNull(600L) { reel.ready.await() }
        val start = withFrameNanos { it }
        do {
            val i = withFrameNanos { ((it - start) * 60 / 1_000_000_000L).toInt() }
            frame.intValue = min(i, FRAMES - 1)
        } while (i < FRAMES + 14)
        decoders.forEach { it.cancel() }
        gone = true
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade }
            .background(Night)
            // Swallows touches so nothing underneath is pressed blind.
            .clickable(remember { MutableInteractionSource() }, null) {}
            .clearAndSetSemantics {},
    ) {
        val i = frame.intValue
        val (k, image) = (if (still) end?.let { FRAMES - 1 to it } else if (i >= 0) reel.at(i) else null) ?: return@Canvas
        val unit = min(size.width / 390f, size.height / 700f)
        val w = (if (k < WIDE) 390f else CLOSE) * unit
        val h = w * image.height / image.width
        drawImage(
            image, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.Medium,
        )
    }
}
