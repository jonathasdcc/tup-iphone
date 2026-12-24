package com.noop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.noop.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// The pictures of the way in: the three opening photos and the strap being found and connected.

private class IntroSlide(val photo: Int, val line: Int, val icon: ImageVector, val tint: Color, val value: String, val unit: String)

private val slides = listOf(
    IntroSlide(R.drawable.intro_focus, R.string.tuup_intro_body, Icons.Filled.Favorite, Color(0xFFFF5D6C), "62", "bpm"),
    IntroSlide(R.drawable.intro_run, R.string.tuup_intro_train, Icons.Filled.Favorite, Color(0xFFFFC24B), "148", "bpm"),
    IntroSlide(R.drawable.intro_swim, R.string.tuup_intro_rest, Icons.Filled.Bedtime, Color(0xFF7D9BFF), "7h24", ""),
)

private const val SLIDE_MS = 4_000

/** Three photos that follow each other, told by the bars on top. Tapping a side moves by hand. */
@Composable
internal fun IntroPhotos(onBegin: () -> Unit) {
    val still = rememberPoseStill()
    var index by rememberSaveable { mutableIntStateOf(0) }
    val time = remember { Animatable(0f) }
    LaunchedEffect(index, still) {
        time.snapTo(0f)
        if (still) return@LaunchedEffect
        time.animateTo(1f, tween(SLIDE_MS, easing = LinearEasing))
        index = (index + 1) % slides.size
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clipToBounds().pointerInput(Unit) {
            detectTapGestures { at -> index = (index + if (at.x < size.width / 3) slides.size - 1 else 1) % slides.size }
        },
    ) {
        androidx.compose.animation.Crossfade(index, animationSpec = tween(700), label = "photo") { i ->
            val zoom = remember { Animatable(1f) }
            LaunchedEffect(Unit) { if (!still) zoom.animateTo(1.09f, tween(SLIDE_MS + 900, easing = LinearEasing)) }
            Image(
                painterResource(slides[i].photo), null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.55f), 0.20f to Color.Transparent,
                    0.46f to Color.Transparent, 0.78f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.94f),
                ),
            ),
        )
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = Metrics.screenPadding).padding(top = 14.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                slides.indices.forEach { i ->
                    val part = if (i < index) 1f else if (i > index) 0f else if (still) 1f else time.value
                    Box(Modifier.weight(1f).height(3.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                        Box(Modifier.fillMaxWidth(part).fillMaxHeight().background(Color.White))
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            androidx.compose.animation.AnimatedContent(
                index, label = "line",
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(tween(450, 150)) + androidx.compose.animation.slideInVertically(tween(500, 150)) { it / 8 })
                        .togetherWithFade()
                },
            ) { i ->
                val s = slides[i]
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF0C0D0F)).padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val beat = if (s.unit.isEmpty()) 1f else beatScale(rememberBeat(s.value.toInt()))
                        Icon(s.icon, null, tint = s.tint, modifier = Modifier.size(17.dp).graphicsLayer { scaleX = beat; scaleY = beat })
                        Spacer(Modifier.width(9.dp))
                        Text(s.value, style = NoopType.number(19f), color = Color.White)
                        if (s.unit.isNotEmpty()) {
                            Spacer(Modifier.width(5.dp))
                            Text(s.unit, style = NoopType.subhead, color = Color(0xFFA0A5B0))
                        }
                    }
                    Text(uiString(s.line), style = NoopType.display(36f), color = Color.White, modifier = Modifier.padding(top = 16.dp, bottom = 24.dp))
                }
            }
            PrimaryPill(uiString(R.string.tuup_start), onBegin, fill = Color.White)
        }
    }
}

private fun androidx.compose.animation.EnterTransition.togetherWithFade() =
    androidx.compose.animation.ContentTransform(this, androidx.compose.animation.fadeOut(tween(250)))

/** The strap inside two orbits. While searching, points circle it and an arc sweeps round; once it is
 *  found the orbits turn green. */
@Composable
internal fun StrapFinder(searching: Boolean, found: Boolean, modifier: Modifier = Modifier) {
    val turn = if (searching) rememberPulse(6_000) else 0f
    val ring = if (found) Palette.chargeColor.copy(alpha = 0.45f) else Palette.hairlineStrong
    Box(modifier, contentAlignment = Alignment.Center) {
        val green = Palette.chargeColor
        val blue = Palette.restColor
        Canvas(Modifier.fillMaxSize()) {
            val r = minOf(size.width, size.height) / 2f * 0.94f
            fun at(radius: Float, turns: Float) = Offset(
                center.x + radius * cos(turns * 2 * PI).toFloat(), center.y + radius * sin(turns * 2 * PI).toFloat(),
            )
            drawCircle(ring, r, style = Stroke(1.5.dp.toPx()))
            drawCircle(ring, r * 0.7f, style = Stroke(1.5.dp.toPx()))
            if (searching) {
                drawArc(
                    green, turn * 360f * 2 - 70f, 70f, false, Offset(center.x - r, center.y - r), Size(r * 2, r * 2),
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round),
                )
                drawCircle(green, 6.dp.toPx(), at(r, turn * 2))
                drawCircle(blue, 4.dp.toPx(), at(r * 0.7f, 0.15f - turn))
                drawCircle(blue, 3.dp.toPx(), at(r * 0.7f, 0.62f - turn))
            }
        }
        StrapPicture(Modifier.fillMaxWidth(0.42f))
    }
}

/** The ring closes round the strap, then the check lands on it. */
@Composable
internal fun StrapConnected(modifier: Modifier = Modifier) {
    val still = rememberPoseStill()
    val t = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { t.animateTo(1f, tween(1_300, easing = LinearEasing)) }
    val ring = FastOutSlowInEasing.transform((t.value / 0.65f).coerceAtMost(1f))
    val check = ((t.value - 0.6f) / 0.4f).coerceIn(0f, 1f).let { if (it < 0.7f) it / 0.7f * 1.15f else 1.15f - (it - 0.7f) / 0.3f * 0.15f }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val r = minOf(maxWidth, maxHeight) / 2 * 0.86f
        val green = Palette.chargeColor
        val track = Palette.surfaceInset
        Canvas(Modifier.size(r * 2)) {
            drawCircle(track, style = Stroke(5.dp.toPx()))
            drawArc(green, -90f, 360f * ring, false, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
        }
        StrapPicture(Modifier.width(r * 0.98f))
        Box(
            Modifier.offset(y = r).size(46.dp).graphicsLayer { scaleX = check; scaleY = check }.clip(CircleShape).background(green),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Filled.Check, null, tint = Color(0xFF0B0C0F), modifier = Modifier.size(26.dp)) }
    }
}
