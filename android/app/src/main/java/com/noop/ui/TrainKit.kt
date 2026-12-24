package com.noop.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.noop.R
import com.noop.train.Exercise
import com.noop.train.Exercises
import com.noop.train.MuscleGroup
import com.noop.train.MuscleSets
import com.noop.train.TrainMath
import com.noop.train.TrainText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

// The pieces of the Training tab: the body drawing, the exercise pictures and the small parts its pages share.

internal object TrainColors {
    /** The muscle an exercise is for. */
    val main get() = if (Palette.isLight) Color(0xFFE8622B) else Color(0xFFFF8552)
    /** The one that helps. */
    val helps get() = if (Palette.isLight) Color(0xFF4A6BE8) else Color(0xFF7D9BFF)
    val rest get() = if (Palette.isLight) Color(0xFF2B86C9) else Color(0xFF62B8F5)
    val idle get() = if (Palette.isLight) Color(0xFFC6CBD5) else if (Palette.isBlack) Color(0xFF36393F) else Color(0xFF3D434F)
    val body get() = if (Palette.isLight) Color(0xFFDFE3EA) else if (Palette.isBlack) Color(0xFF222529) else Color(0xFF2D313B)
    /** The pictures are drawn on this, in every theme. */
    val picture = Color(0xFFD6EEFA)

    /** How warm a muscle is with this many sets in the week. */
    fun heat(sets: Double): Color = when {
        sets <= 0 -> idle
        sets < 4 -> lerp(idle, main, 0.22f)
        sets < 7 -> lerp(idle, main, 0.45f)
        sets < TrainMath.WEEK_GOAL -> lerp(idle, main, 0.7f)
        else -> main
    }
}

internal object TrainIcons {
    val Dumbbell = TuupIcons.make("dumbbell", "M4 9.500v5M7 7v10M17 7v10M20 9.500v5M7 12h10")
    val Swap = TuupIcons.make("swap", "M5 9h12M14 5.500L17.500 9L14 12.500M19 15H7M10 11.500L6.500 15L10 18.500")
    val List = TuupIcons.make("list", "M9.500 7H19M9.500 12H19M9.500 17H19M5 7h.01M5 12h.01M5 17h.01")
    val Play = TuupIcons.make("play", "M8.500 6v12l10 -6z")
    val Bar = TuupIcons.make("bar", "M4 5h16M8 5v4l4 3l4 -3V5M12 12v4M12 16l-2.500 4M12 16l2.500 4")
    val Ask = TuupIcons.make("ask", "M6 5h12v14H6zM9 9.500l1.200 1.200L12.500 8.500M14.500 10h1M9 15l1.200 1.200l2.300 -2.200M14.500 15.500h1")
    val Check = TuupIcons.make("check", "M5.500 12.500L10 17l8.500 -9.500")
    val Up = TuupIcons.make("up", "M7 14l5 -5l5 5")
    val Down = TuupIcons.make("down", "M7 10l5 5l5 -5")
    val Like = TuupIcons.make("like", "M12 19.500C6 15.500 4 12.500 4 9.500a4 4 0 0 1 8 -1.500a4 4 0 0 1 8 1.500c0 3 -2 6 -8 10z")
    val Liked = androidx.compose.material.icons.Icons.Filled.Favorite
    val Close = TuupIcons.make("close", "M7 7l10 10M17 7L7 17")
    val Calendar = TuupIcons.make("calendar", "M5 6.500h14V19H5zM5 10.500h14M8.500 4v4M15.500 4v4")
}

// MARK: Body

internal class BodyPaths(val outline: Path, val regions: Map<String, Path>)

internal object BodyDrawing {
    private var both: Pair<BodyPaths, BodyPaths>? = null

    /** Front and back, drawn on a 100 by 200 box. */
    @Synchronized fun get(context: Context): Pair<BodyPaths, BodyPaths> = both ?: run {
        val o = JSONObject(context.assets.open("train/body.json").bufferedReader().use { it.readText() })
        fun side(name: String): BodyPaths {
            val s = o.getJSONObject(name)
            fun path(key: String) = PathParser().parsePathString(s.getString(key)).toPath()
            return BodyPaths(path("silhouette"), s.keys().asSequence().filter { it != "silhouette" }.associateWith { path(it) })
        }
        (side("front") to side("back")).also { both = it }
    }
}

/** One side of the body. [color] says how each part is painted. */
@Composable
internal fun BodySide(back: Boolean, height: Dp, modifier: Modifier = Modifier, color: (String) -> Color) {
    val context = LocalContext.current
    val paths = remember { BodyDrawing.get(context) }.let { if (back) it.second else it.first }
    val outline = TrainColors.body
    val painted = paths.regions.mapValues { color(it.key) }
    Canvas(modifier.width(height / 2).height(height)) {
        scale(size.width / 100f, size.height / 200f, androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(paths.outline, outline)
            paths.regions.forEach { (k, p) -> drawPath(p, painted.getValue(k)) }
        }
    }
}

/** Front and back side by side. */
@Composable
internal fun BodyPair(height: Dp, description: String, modifier: Modifier = Modifier, color: (String) -> Color) =
    Row(modifier.semantics { contentDescription = description }) {
        BodySide(false, height, color = color)
        BodySide(true, height, color = color)
    }

internal fun exerciseColor(main: Set<String>, helps: Set<String>): (String) -> Color =
    { if (it in main) TrainColors.main else if (it in helps) TrainColors.helps else TrainColors.idle }

/** Which side shows more of what is painted. */
internal fun showsBack(regions: Set<String>): Boolean {
    val behind = setOf("upperBack", "lowerBack", "glutes", "hamstrings", "traps")
    return regions.count { it in behind } * 2 > regions.size
}

// MARK: Exercise pictures

private object Pictures {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }

    fun cached(asset: String, small: Boolean): ImageBitmap? = cache.get(key(asset, small))
    private fun key(asset: String, small: Boolean) = if (small) "s$asset" else asset

    fun read(context: Context, asset: String, small: Boolean): ImageBitmap? = cached(asset, small) ?: runCatching {
        val options = BitmapFactory.Options().apply { if (small) inSampleSize = 2 }
        context.assets.open(asset).use { BitmapFactory.decodeStream(it, null, options) }?.asImageBitmap()
    }.getOrNull()?.also { cache.put(key(asset, small), it) }
}

@Composable
private fun rememberPicture(asset: String, small: Boolean): ImageBitmap? {
    val context = LocalContext.current
    return produceState(Pictures.cached(asset, small), asset, small) {
        if (Pictures.cached(asset, small) == null) value = null
        value = withContext(Dispatchers.IO) { Pictures.read(context, asset, small) }
    }.value
}

/** The small square picture of a list row. */
@Composable
internal fun ExerciseThumb(e: Exercise?, size: Dp = 60.dp) = Box(
    Modifier.size(size).clip(RoundedCornerShape(size * 0.23f)).background(if (e?.own == true) Palette.surfaceInset else TrainColors.picture),
    contentAlignment = Alignment.Center,
) {
    if (e?.own == true) Text(e.name.take(1).uppercase(), style = NoopType.title2, color = Palette.textPrimary)
    else if (e != null) rememberPicture(e.asset(end = true), small = true)?.let { Image(it, null, Modifier.fillMaxSize()) }
}

/** Start and end position taking turns, which is all it takes to see the movement. */
@Composable
internal fun ExerciseMotion(e: Exercise, size: Dp) {
    var end by remember(e.id) { mutableStateOf(false) }
    val still = rememberReduceMotion()
    LaunchedEffect(e.id, still) { if (e.moves && !still) while (true) { delay(1_100); end = !end } }
    val fade by animateFloatAsState(if (end) 1f else 0f, tween(350), label = "pose")
    val how = uiString(R.string.tuup_gym_picture_of, e.name)
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Metrics.cardRadius)).background(TrainColors.picture)
            .semantics { contentDescription = how },
        contentAlignment = Alignment.Center,
    ) {
        if (e.moves && still) {
            Row { listOf(false, true).forEach { Frame(e.asset(it), Modifier.weight(1f).aspectRatio(1f)) } }
        } else {
            Box(Modifier.size(size)) {
                Frame(e.asset(false), Modifier.fillMaxSize())
                if (e.moves) Frame(e.asset(true), Modifier.fillMaxSize().graphicsLayer { alpha = fade })
            }
        }
    }
}

@Composable
private fun Frame(asset: String, modifier: Modifier) = Box(modifier) {
    rememberPicture(asset, small = false)?.let { Image(it, null, Modifier.fillMaxSize()) }
}

// MARK: Words

internal fun groupNames(groups: List<MuscleGroup>): String = groups.joinToString(", ") { uiString(it.label) }

/** Finer than the group: "front of the shoulder" and not only "shoulder". */
internal fun mainNames(e: Exercise): String = e.primary.map { it.label }.distinct().joinToString(", ") { uiString(it) }
internal fun helpNames(e: Exercise): String =
    (e.secondary.map { it.label }.distinct() - e.primary.map { it.label }.toSet()).joinToString(", ") { uiString(it) }

@Composable
internal fun Dot(color: Color, size: Dp = 8.dp) = Box(Modifier.size(size).clip(CircleShape).background(color))

/** Main muscles in orange, helpers in blue, in one line. */
@Composable
internal fun MuscleLine(e: Exercise, modifier: Modifier = Modifier) {
    val helps = helpNames(e)
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = TrainColors.main)) { append(mainNames(e)) }
            if (helps.isNotEmpty()) withStyle(SpanStyle(color = TrainColors.helps)) { append(" \u00b7 $helps") }
        },
        modifier, style = NoopType.caption.copy(fontSize = NoopType.overline.fontSize), maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}

// MARK: Small parts

/** A card title with something to tap or read on the right. */
@Composable
internal fun Head(title: String, trailing: @Composable RowScope.() -> Unit = {}) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
) {
    Text(title, Modifier.weight(1f).semantics { heading() }, style = NoopType.headline, color = Palette.textPrimary)
    trailing()
}

@Composable
internal fun TextLink(text: String, color: Color = Palette.textSecondary, icon: ImageVector? = null, onClick: () -> Unit) = Row(
    Modifier.heightIn(min = 44.dp).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
) {
    if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(18.dp))
    Text(text, style = NoopType.headline.copy(fontWeight = FontWeight.Medium), color = color, maxLines = 1)
}

/** A choice in a row of choices. */
@Composable
internal fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) = Box(
    modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
        .background(if (on) Palette.textPrimary else Palette.surfaceInset)
        .clickable(role = Role.Button, onClick = onClick).semantics { selected = on }.padding(horizontal = 14.dp),
    contentAlignment = Alignment.Center,
) {
    Text(text, style = NoopType.body.copy(fontWeight = FontWeight.Medium), color = if (on) Palette.surfaceBase else Palette.textPrimary, maxLines = 1)
}

/** A square button with an icon or a sign on it, big enough for a sweaty finger. */
@Composable
internal fun SquareButton(icon: ImageVector, label: String, size: Dp = 48.dp, tint: Color = Palette.textPrimary, enabled: Boolean = true, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.size(size).liquidPress(press).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset)
            .clickable(press, null, enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (enabled) tint else Palette.textTertiary, modifier = Modifier.size(22.dp)) }
}

@Composable
internal fun QuietButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = Palette.textPrimary, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Row(
        modifier.heightIn(min = 48.dp).liquidPress(press).clip(RoundedCornerShape(14.dp)).background(Palette.surfaceInset)
            .clickable(press, null, role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) Icon(icon, null, tint = color, modifier = Modifier.size(20.dp))
        Text(text, style = NoopType.headline, color = color, maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** Sets per muscle against the week's ten. */
@Composable
internal fun SetsBar(name: String, sets: Double, nameWidth: Dp = 118.dp) = Row(
    Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    Text(name, Modifier.width(nameWidth), style = NoopType.subhead.copy(fontWeight = FontWeight.Medium), color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    FillBar((sets / TrainMath.WEEK_GOAL).toFloat(), TrainColors.main, Modifier.weight(1f), height = 8.dp)
    Text(TrainText.number(sets), Modifier.widthIn(min = 34.dp), style = NoopType.number(15f), color = Palette.textPrimary, textAlign = TextAlign.End, maxLines = 1)
}

internal fun Map<MuscleGroup, MuscleSets>.of(g: MuscleGroup): Double = this[g]?.total ?: 0.0

/** The exercise list, once it is read from the app's files. */
@Composable
internal fun rememberCatalog(): Exercises.Catalog? {
    val context = LocalContext.current
    return produceState(Exercises.catalog) { if (value == null) value = withContext(Dispatchers.IO) { Exercises.load(context) } }.value
}

@Composable
internal fun Words(@StringRes id: Int, color: Color = Palette.textSecondary) = Text(uiString(id), style = NoopType.subhead, color = color)
