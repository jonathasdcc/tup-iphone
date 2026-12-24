package com.noop.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.PathParser
import com.noop.R
import com.noop.ui.BlackTokens
import com.noop.ui.DarkTokens
import com.noop.ui.LightTokens
import com.noop.ui.PaletteTokens
import com.noop.ui.clockOf
import com.noop.ui.dayLetter
import com.noop.ui.spanText
import com.noop.ui.uiString
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws one widget as a picture. The home screen cannot draw arcs, curves or our typeface by itself, so
 * every widget reaches it as a bitmap made here, from [WidgetDay] alone.
 *
 * A layout is written for its design size and scaled to the space the launcher really gives, stretching in
 * the direction that has room to spare.
 */
internal class WidgetPainter(private val context: Context, private val t: PaletteTokens, private val nowSec: Long = System.currentTimeMillis() / 1000) {

    private enum class Shape { SMALL, STRIP, SQUARE, WIDE, LARGE }

    private val dark = t !== LightTokens
    private val black = t === BlackTokens
    private val card = t.surfaceRaised.toArgb()
    private val track = if (black) 0xFF202227.toInt() else if (dark) 0xFF2A2E38.toInt() else t.surfaceInset.toArgb()
    private val ink = t.textPrimary.toArgb()
    private val mute = t.textSecondary.toArgb()
    private val green = t.chargeColor.toArgb()
    private val orange = t.effortColor.toArgb()
    private val blue = t.restColor.toArgb()
    private val estimate = t.metricCyan.toArgb()
    private val amber = t.statusWarning.toArgb()
    private val red = t.metricRose.toArgb()
    private val stageColors = listOf(t.sleepAwake, t.sleepREM, t.sleepLight, t.sleepDeep).map { it.toArgb() }

    private val faces = HashMap<Int, Typeface>()
    private fun face(weight: Int) = faces.getOrPut(weight) {
        val id = when (weight) { 700 -> R.font.figtree_bold; 600 -> R.font.figtree_semibold; else -> R.font.figtree_medium }
        runCatching { ResourcesCompat.getFont(context, id) }.getOrNull() ?: if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private lateinit var c: Canvas
    private var w = 0f
    private var h = 0f

    /** [widthDp] by [heightDp] is the space the launcher gives; [scale] is pixels per dp. */
    fun draw(kind: WidgetKind, day: WidgetDay, widthDp: Float, heightDp: Float, scale: Float, radiusDp: Float = 24f): Bitmap {
        val bitmap = Bitmap.createBitmap((widthDp * scale).roundToInt().coerceAtLeast(1), (heightDp * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        c = Canvas(bitmap)
        c.scale(scale, scale)
        val shape = shapeOf(kind, widthDp, heightDp)
        val round = Path().apply { addRoundRect(RectF(0f, 0f, widthDp, heightDp), radiusDp, radiusDp, Path.Direction.CW) }
        c.drawPath(round, fill(background(kind, day, shape)))
        c.clipPath(round)
        val fit = when (shape) {
            Shape.SMALL -> min(widthDp, heightDp) / 78f
            Shape.STRIP -> min(heightDp / 78f, widthDp / (if (widthDp >= WIDE_DP || kind == WidgetKind.DAY) 330f else 158f)).coerceAtMost(1.35f)
            Shape.SQUARE -> min(widthDp, heightDp) / 170f
            Shape.WIDE -> min(widthDp / 340f, heightDp / 166f)
            Shape.LARGE -> min(widthDp / 340f, heightDp / 330f)
        }
        c.scale(fit, fit)
        w = widthDp / fit
        h = heightDp / fit
        // Nothing to chart yet: the square's sentence and picture fill a bigger card better than an empty chart.
        val waiting = when (kind) { WidgetKind.SLEEP -> day.asleepMin == null; WidgetKind.STRESS -> day.stress == null; WidgetKind.ENERGY -> day.energy == null; else -> false }
        when (shape) {
            Shape.WIDE, Shape.LARGE -> if (waiting) grown(kind, day, if (shape == Shape.LARGE) 1.6f else 1f) else if (shape == Shape.WIDE) wide(kind, day) else large(kind, day)
            Shape.SMALL -> { c.translate((w - 78) / 2, (h - 78) / 2); w = 78f; h = 78f; small(kind, day) }
            Shape.STRIP -> strip(kind, day)
            Shape.SQUARE -> square(kind, day)
        }
        return bitmap
    }

    /** The square's layout, [by] times as big, over the whole card. */
    private fun grown(kind: WidgetKind, d: WidgetDay, by: Float) {
        c.scale(by, by)
        w /= by
        h /= by
        square(kind, d)
    }

    private fun shapeOf(kind: WidgetKind, wd: Float, hd: Float): Shape = when {
        kind == WidgetKind.DAY -> Shape.STRIP
        hd < ONE_ROW_DP -> if (wd < ONE_COLUMN_DP) Shape.SMALL else Shape.STRIP
        wd < ONE_COLUMN_DP -> Shape.SMALL
        wd < WIDE_DP -> Shape.SQUARE
        hd < TALL_DP -> Shape.WIDE
        else -> Shape.LARGE
    }

    private fun background(kind: WidgetKind, d: WidgetDay, shape: Shape): Int = when {
        kind == WidgetKind.SLEEP && shape != Shape.SMALL && d.asleepMin == null -> if (black) DEEP_NIGHT_OFF else NIGHT_OFF
        kind == WidgetKind.SLEEP && (shape == Shape.STRIP || shape == Shape.SQUARE) -> if (black) DEEP_NIGHT else NIGHT
        !black && kind == WidgetKind.RECOVERY && shape == Shape.STRIP && d.recovery != null && !d.carried -> recoveryFill(d.recovery)
        else -> card
    }

    // MARK: - One cell

    private fun small(kind: WidgetKind, d: WidgetDay) {
        val m = 39f
        when (kind) {
            WidgetKind.TODAY, WidgetKind.RECOVERY, WidgetKind.DAY -> {
                recoveryArc(d, m, m, 66f, 6f, 20f)
                icon(PULSE, m - 7.5f, 57f, 15f, if (d.recovery != null) recoveryColor(d.recovery) else mute)
            }
            WidgetKind.SLEEP -> { arcScore(m, m, 66f, 6f, d.sleep?.toString(), (d.sleep ?: 0) / 100.0, blue, 20f, MOON); if (d.sleep != null) icon(MOON, m - 7.5f, 57f, 15f, blue) }
            WidgetKind.EFFORT -> { arcScore(m, m, 66f, 6f, d.effort?.let(::effortText), (d.effort ?: 0.0) / d.effortMax, orange, 20f, BOLT); if (d.effort != null) icon(BOLT, m - 7.5f, 57f, 15f, orange) }
            WidgetKind.HEART -> stack(d.heartNow?.toString(), "bpm", if (heartOld(d)) mute else ink) { heart(m - 10, 11f, 20f, heartColor(d)) }
            WidgetKind.STEPS -> stack(d.steps?.let(::whole), uiString(R.string.tuup_steps).lowercase(Locale.getDefault()), ink) { icon(FEET, m - 10, 11f, 20f, green) }
            WidgetKind.STRESS -> if (d.stress == null) stack(null, "", ink) { icon(PULSE, m - 10, 11f, 20f, mute) } else {
                number(one(d.stress), m, 12f, 20f, align = CENTER)
                stressBars(d, 13f, 36f, 52f, 16f, 9, 4f)
                text(stressWord(d.stress), m, 57f, 11f, 600, stressColor(d.stress), CENTER)
            }
            WidgetKind.ENERGY -> {
                pile(d.energy, 14f, 16f, 20f, 42f)
                if (d.energy != null) number("${d.energy}", 42f, 29f, 20f) else text("\u2013", 46f, 28f, 18f, 600, mute)
            }
            WidgetKind.STRAP -> {
                icon(STRAP, m - 10, 10f, 20f, strapColor(d))
                number(d.battery?.toString() ?: "\u2013", m, 35f, 20f, unit = if (d.battery != null) "%" else "", align = CENTER)
                bar(16f, 61f, 46f, 5f, (d.battery ?: 0) / 100f, batteryColor(d))
            }
            WidgetKind.WEEK -> {
                text(uiString(R.string.tuup_week), m, 10f, 11f, 500, mute, CENTER)
                weekBars(d, { it.recovery?.toDouble() }, 100.0, ::recoveryColor, 11f, 28f, 56f, 38f, 6f, numbers = false, letters = false)
            }
        }
    }

    private fun stack(value: String?, unit: String, color: Int, mark: () -> Unit) {
        mark()
        fitted(value ?: "\u2013", 39f, 35f, 20f, 66f, if (value == null) mute else color)
        if (value != null) text(unit, 39f, 57f, 11f, 500, mute, CENTER)
    }

    // MARK: - One row

    private fun strip(kind: WidgetKind, d: WidgetDay) {
        val p = 14f
        val mid = h / 2
        val broad = w >= 300
        when (kind) {
            WidgetKind.TODAY -> {
                val size = if (broad) 50f else min(48f, (w - 34) / 3)
                if (broad) {
                    val names = listOf(uiString(R.string.today_metric_rest), uiString(R.string.today_metric_charge), uiString(R.string.today_metric_effort))
                    val used = names.sumOf { width(it, 12f, 600).toDouble() }.toFloat() + 3 * (size + 6)
                    val gap = (w - 2 * 12 - used) / 2
                    var x = 12f
                    names.forEachIndexed { i, name ->
                        third(i, d, x + size / 2, mid + 2, size, 5f, 16f)
                        text(name, x + size + 6, mid - 7.5f, 12f, 600, thirdColor(i, d))
                        x += size + 6 + width(name, 12f, 600) + gap
                    }
                } else (0..2).forEach { third(it, d, 11 + size / 2 + it * (w - 22 - size) / 2, mid + 2, size, 5f, 15f) }
            }
            WidgetKind.RECOVERY -> if (d.recovery == null || d.carried) {
                recoveryArc(d, p + 25, mid + 2, 50f, 5.5f, 16f)
                val x = p + 60
                text(uiString(R.string.today_metric_charge), x, mid - 17, 13f, 600, ink)
                paragraph(recoveryWait(d), x, mid + 1, 11f, w - x - 8, mute)
            } else {
                number("${d.recovery}", p, mid - 21, 42f, color = if (black) recoveryColor(d.recovery) else ON_FILL)
                val x = p + width("${d.recovery}", 42f, 700) + 12
                val word = uiString(readyWord(d.recovery))
                val lines = lines(word, 11f, 500, w - x - 8).size
                val top = mid - (15 + 14 * lines) / 2f
                text(uiString(R.string.today_metric_charge), x, top, 12f, 600, if (black) ink else ON_FILL, max = w - x - 8)
                paragraph(word, x, top + 16, 11f, w - x - 8, if (black) mute else ON_FILL)
            }
            WidgetKind.SLEEP -> {
                sky(w, h, 0.8f, w - 50, mid - 27, strip = true, faded = d.asleepMin == null)
                if (d.asleepMin != null) {
                    number(spanText(d.asleepMin.toDouble()), p, mid - 24, 28f, color = WHITE)
                    text(nightSpan(d), p, mid + 9, 12f, 500, NIGHT_TEXT)
                } else {
                    text(uiString(R.string.today_metric_rest), p, mid - 25, 13f, 600, WHITE)
                    paragraph(uiString(R.string.tuup_w_sleep_wait), p, mid - 7, 11f, w - p - 54, NIGHT_TEXT)
                }
            }
            WidgetKind.HEART -> {
                heart(p, mid - 24, 13f, heartColor(d))
                text(if (d.heartNow != null) clockOf(d.heartAt) else uiString(R.string.tuup_heart), p + 18, mid - 25, 11f, 500, if (heartOld(d)) amber else mute)
                if (d.heartNow != null) {
                    number("${d.heartNow}", p, mid - 4, 28f, unit = "bpm", color = if (heartOld(d)) mute else ink)
                    val x = p + 82
                    curve(if (broad) d.heart else d.heart.filter { it.sec >= d.heartAt - 8 * 3600 }, x, mid - 23, w - x - p, 46f, heartColor(d), gap = HR_GAP)
                } else paragraph(uiString(R.string.tuup_heart_waiting), p, mid - 6, 11f, w - 2 * p, mute)
            }
            WidgetKind.EFFORT -> {
                val name = d.effort?.let(::effortText)
                if (name != null) number(name, p, mid - 24, 28f) else text(uiString(R.string.tuup_waiting), p, mid - 20, 15f, 600, mute)
                text(d.effortGoal?.let { uiString(R.string.tuup_w_goal, plain(it)) } ?: uiString(R.string.today_metric_effort), w - p, mid - 13, 12f, 500, mute, RIGHT)
                bar(p, mid + 15, w - 2 * p, 9f, ((d.effort ?: 0.0) / (d.effortGoal ?: d.effortMax)).toFloat(), orange)
            }
            WidgetKind.STEPS -> {
                icon(FEET, p, mid - 25, 14f, green)
                text(uiString(R.string.tuup_steps), p + 19, mid - 26, 12f, 500, mute)
                number(d.steps?.let(::whole) ?: "\u2013", p, mid - 4, 26f, color = if (d.steps == null) mute else ink)
                val span = if (broad) 150f else 48f
                weekBars(d, { it.steps?.toDouble() }, null, { green }, w - p - span, mid - 20, span, 40f, if (broad) 12f else 5f, numbers = false, letters = false)
            }
            WidgetKind.STRESS -> {
                text(uiString(R.string.nav_stress), p, mid - 26, 12f, 500, mute)
                if (d.stress != null) {
                    number(one(d.stress), p, mid - 6, 26f)
                    text(stressWord(d.stress), p + width(one(d.stress), 26f, 700) + 6, mid + 2, 12f, 600, stressColor(d.stress))
                    val x = if (broad) p + 110 else p + 78
                    stressBars(d, x, mid - 20, w - p - x, 40f, if (broad) 24 else 10, if (broad) 5f else 4f)
                } else paragraph(uiString(R.string.tuup_stress_waiting), p, mid - 7, 11f, w - 2 * p, mute)
            }
            WidgetKind.ENERGY -> {
                pile(d.energy, p, mid - 25, 24f, 50f)
                val x = p + 36
                text(uiString(R.string.tuup_tr_energy), x, mid - 26, 12f, 500, mute)
                if (d.energy != null) {
                    number("${d.energy}", x, mid - 7, 26f)
                    if (broad) curve(d.energyCurve, x + 60, mid - 22, w - x - 60 - p, 44f, energyColor(d.energy), 0.0, 100.0)
                    else d.energyWake?.let { text(uiString(R.string.tuup_w_woke, it), x + 38, mid + 1, 11f, 500, mute, max = w - x - 44) }
                } else paragraph(uiString(R.string.tuup_after_sleep), x, mid - 6, 12f, w - x - p, mute)
            }
            WidgetKind.STRAP -> if (far(d)) {
                icon(STRAP, p, mid - 21, 16f, amber)
                text(uiString(R.string.tuup_w_far), p + 22, mid - 21, 13f, 600, ink, max = w - p - 30)
                text(lastOf(d.lastSeen), p, mid + 4, 12f, 500, mute, max = w - 2 * p)
            } else {
                icon(STRAP, p, mid - 22, 17f, batteryColor(d))
                number(d.battery?.toString() ?: "\u2013", p + 24, mid - 23, 22f, unit = if (d.battery != null) "%" else "")
                daysLeft(d)?.let { text(it, w - p, mid - 17, 12f, 500, mute, RIGHT) }
                bar(p, mid + 13, w - 2 * p, 9f, (d.battery ?: 0) / 100f, batteryColor(d))
            }
            WidgetKind.WEEK -> weekBars(d, { it.recovery?.toDouble() }, 100.0, ::recoveryColor, p + 2, mid - 32, w - 2 * p - 4, 64f, if (broad) 24f else 14f, numbers = broad, letters = true)
            WidgetKind.DAY -> dayLine(d, p)
        }
    }

    /** The day from midnight to midnight: the night, the last workout and where we are now. */
    private fun dayLine(d: WidgetDay, p: Float) {
        val start = d.day.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
        val y = h / 2 - 20
        val wide = w - 2 * p
        fun x(sec: Long) = p + ((sec - start) / 86_400f).coerceIn(0f, 1f) * wide
        round(p, y, wide, 12f, 6f, track)
        if (d.bed != null && d.wake != null && d.wake > start) x(d.bed).let { round(it, y, max(12f, x(d.wake) - it), 12f, 6f, blue) }
        d.workout?.let { val a = x(it.start); round(a, y, max(12f, x(it.end) - a), 12f, 6f, orange) }
        val here = x(nowSec).coerceIn(p + 7, w - p - 7)
        c.drawCircle(here, y + 6, 10f, fill(card))
        c.drawCircle(here, y + 6, 7f, fill(ink))
        val ty = h / 2 + 7
        icon(MOON, p, ty + 1, 14f, blue)
        text(d.asleepMin?.let { spanText(it.toDouble()) } ?: uiString(R.string.tuup_after_sleep), p + 19, ty, 13f, 600, if (d.asleepMin == null) mute else ink)
        val job = d.workout
        if (job != null) {
            val effort = job.effort?.let { "${uiString(R.string.today_metric_effort).lowercase(Locale.getDefault())} ${effortText(it)}" }.orEmpty()
            text(effort, w - p, ty + 1, 12f, 500, mute, RIGHT)
            val right = w - p - if (effort.isEmpty()) 0f else width(effort, 12f, 500) + 6
            val title = "${job.name} ${((job.end - job.start) / 60).coerceAtLeast(1)} min"
            val room = right - p - 100
            text(title, right, ty, 13f, 600, ink, RIGHT, room)
            icon(RUN, right - min(width(title, 13f, 600), room) - 20, ty, 15f, orange)
        } else text(d.effort?.let { "${uiString(R.string.today_metric_effort)} ${effortText(it)}" }.orEmpty(), w - p, ty, 13f, 600, orange, RIGHT)
    }

    // MARK: - Two by two

    private fun square(kind: WidgetKind, d: WidgetDay) {
        val p = 14f
        val cx = w / 2
        val cy = h / 2
        when (kind) {
            WidgetKind.TODAY -> {
                recoveryArc(d, cx, cy - 18, 106f, 10f, 34f)
                val y = h - 36
                fun foot(x: Float, mark: String, value: String?, color: Int) {
                    val v = value ?: "\u2013"
                    val total = 22 + width(v, 20f, 700)
                    icon(mark, x - total / 2, y + 2, 16f, color)
                    number(v, x - total / 2 + 22, y, 20f, color = if (value == null) mute else ink)
                }
                foot(w * 0.28f, MOON, d.sleep?.toString(), blue)
                foot(w * 0.72f, BOLT, d.effort?.let(::effortText), orange)
            }
            WidgetKind.RECOVERY -> {
                recoveryArc(d, cx, cy, 138f, 11f, 44f, ticks = true)
                text(uiString(R.string.today_metric_charge), cx, cy + 49, 12f, 600, if (d.recovery != null) recoveryColor(d.recovery) else mute, CENTER)
            }
            WidgetKind.EFFORT -> {
                arc(cx, cy, 138f, 11f, (d.effort ?: 0.0) / d.effortMax, orange, goal = d.effortGoal?.let { it / d.effortMax })
                if (d.effort != null) {
                    number(effortText(d.effort), cx, cy - 25, 40f, align = CENTER)
                    d.effortGoal?.let { text(uiString(R.string.tuup_w_of, plain(it)), cx, cy + 17, 12f, 500, mute, CENTER) }
                } else text(uiString(R.string.tuup_waiting), cx, cy - 9, 14f, 600, mute, CENTER)
                text(uiString(R.string.today_metric_effort), cx, cy + 49, 12f, 600, orange, CENTER)
            }
            WidgetKind.SLEEP -> {
                sky(w, h, 1.15f, w - 66, 12f, strip = false, faded = d.asleepMin == null)
                text(uiString(R.string.today_metric_rest), p, p, 13f, 600, WHITE)
                if (d.asleepMin == null) { paragraph(uiString(R.string.tuup_w_sleep_wait), p, h - p - 50, 13f, w - 2 * p, NIGHT_TEXT); return }
                number(spanText(d.asleepMin.toDouble()), p, h - 101, 36f, color = WHITE)
                text(nightSpan(d), p, h - 57, 12f, 500, NIGHT_TEXT)
                bar(p, h - 35, w - 2 * p, 6f, d.asleepMin / (d.needMin ?: 480).toFloat(), WHITE, if (black) DEEP_NIGHT_TRACK else NIGHT_TRACK)
                d.needMin?.let { text("${uiString(R.string.tuup_goal)} ${spanText(it.toDouble())}", p, h - 25, 11f, 500, NIGHT_TEXT) }
                d.sleep?.let { text(uiString(R.string.tuup_w_score, it), w - p, h - 25, 11f, 600, WHITE, RIGHT) }
            }
            WidgetKind.HEART -> {
                heart(p, p, 16f, heartColor(d))
                text(uiString(R.string.tuup_heart), p + 22, p, 13f, 600, ink)
                if (d.heartNow == null) { paragraph(uiString(R.string.tuup_heart_waiting), p, h - p - 34, 13f, w - 2 * p, mute); return }
                text(clockOf(d.heartAt), w - p, p + 1, 11f, if (heartOld(d)) 600 else 500, if (heartOld(d)) amber else mute, RIGHT)
                number("${d.heartNow}", p, 38f, 34f, unit = "bpm", color = if (heartOld(d)) mute else ink)
                curve(d.heart, p, 78f, w - 2 * p, h - 78 - 34, heartColor(d), gap = HR_GAP)
                text("${uiString(R.string.tuup_min)} ${d.heartMin}", p, h - 28, 11f, 500, mute)
                text("${uiString(R.string.tuup_max)} ${d.heartMax}", w - p, h - 28, 11f, 500, mute, RIGHT)
            }
            WidgetKind.STRESS -> {
                head(PULSE, uiString(R.string.nav_stress), d.stress?.let(::stressColor) ?: mute, p)
                if (d.stress == null) { paragraph(uiString(R.string.tuup_stress_waiting), p, h - p - 34, 13f, w - 2 * p, mute); return }
                text(stressWord(d.stress), w - p, p, 12f, 600, stressColor(d.stress), RIGHT)
                number(one(d.stress), p, 38f, 34f)
                stressBars(d, p, 82f, w - 2 * p, h - 82 - 34, 24, 4f)
                text("0h", p, h - 28, 11f, 500, mute)
                text("24h", w - p, h - 28, 11f, 500, mute, RIGHT)
            }
            WidgetKind.ENERGY -> {
                head(FLAME, uiString(R.string.tuup_tr_energy), d.energy?.let(::energyColor) ?: mute, p)
                pile(d.energy, w - p - 36, h - p - 76, 36f, 76f)
                if (d.energy == null) { paragraph(uiString(R.string.tuup_after_sleep), p, h - p - 18, 13f, w - 80, mute); return }
                number("${d.energy}", p, h - 78, 42f)
                d.energyWake?.let { paragraph(uiString(R.string.tuup_w_woke, it), p, h - 29, 11f, w - 2 * p - 42, mute) }
            }
            WidgetKind.STEPS -> {
                head(FEET, uiString(R.string.tuup_steps), green, p)
                number(d.steps?.let(::whole) ?: "\u2013", p, 38f, 34f, color = if (d.steps == null) mute else ink)
                weekBars(d, { it.steps?.toDouble() }, null, { green }, p, 82f, w - 2 * p, h - 82 - 14, 14f, numbers = false, letters = true)
            }
            WidgetKind.STRAP -> {
                head(STRAP, uiString(R.string.tuup_strap), strapColor(d), p)
                picture(cx - 70, 34f, 140f, h - 34 - 66)
                val y = h - 62
                if (far(d)) {
                    text(uiString(R.string.tuup_w_far), p, y, 13f, 600, amber)
                    text(lastOf(d.lastSeen), p, y + 20, 12f, 500, mute, max = w - 2 * p)
                } else {
                    number(d.battery?.toString() ?: "\u2013", p, y, 26f, unit = if (d.battery != null) "%" else "")
                    daysLeft(d)?.let { text(it, w - p, y + 9, 12f, 500, mute, RIGHT) }
                    bar(p, h - 24, w - 2 * p, 8f, (d.battery ?: 0) / 100f, batteryColor(d))
                }
            }
            WidgetKind.WEEK, WidgetKind.DAY -> {
                head(RISE, uiString(R.string.tuup_week), green, p)
                average(d) { it.recovery?.toDouble() }?.let { text("${uiString(R.string.tuup_avg)} ${it.roundToInt()}", w - p, p + 1, 11f, 500, mute, RIGHT) }
                weekBars(d, { it.recovery?.toDouble() }, 100.0, ::recoveryColor, p, 40f, w - 2 * p, h - 40 - 14, 15f, numbers = true, letters = true)
            }
        }
    }

    // MARK: - Four by two

    private fun wide(kind: WidgetKind, d: WidgetDay) {
        val p = 16f
        when (kind) {
            WidgetKind.TODAY, WidgetKind.DAY -> threeArcs(d, h / 2 + 2, 92f, 126f, 26f, 40f)
            WidgetKind.HEART -> heartPanel(d, p, p, h - p)
            WidgetKind.SLEEP -> sleepPanel(d, p, p, h - p)
            WidgetKind.WEEK -> weekPanel(d, p, p, h - p, effort = false)
            WidgetKind.RECOVERY -> beside(d, p, { it.recovery?.toDouble() }, 100.0, ::recoveryColor) { x, y ->
                recoveryArc(d, x, y, 132f, 11f, 42f, ticks = true)
                text(uiString(R.string.today_metric_charge), x, y + 48, 12f, 600, if (d.recovery != null) recoveryColor(d.recovery) else mute, CENTER)
            }
            WidgetKind.EFFORT -> beside(d, p, { it.effort }, d.effortMax, { orange }) { x, y ->
                arc(x, y, 132f, 11f, (d.effort ?: 0.0) / d.effortMax, orange, goal = d.effortGoal?.let { it / d.effortMax })
                if (d.effort != null) {
                    number(effortText(d.effort), x, y - 24, 38f, align = CENTER)
                    d.effortGoal?.let { text(uiString(R.string.tuup_w_of, plain(it)), x, y + 16, 12f, 500, mute, CENTER) }
                } else text(uiString(R.string.tuup_waiting), x, y - 9, 14f, 600, mute, CENTER)
                text(uiString(R.string.today_metric_effort), x, y + 48, 12f, 600, orange, CENTER)
            }
            WidgetKind.STRESS -> stressPanel(d, p, p, h - p)
            WidgetKind.ENERGY -> energyPanel(d, p, p, h - p)
            WidgetKind.STEPS -> stepsPanel(d, p, p, h - p)
            WidgetKind.STRAP -> strapPanel(d, p)
        }
    }

    /** A gauge on the left and its own week on the right. */
    private fun beside(d: WidgetDay, p: Float, value: (WidgetDay.Bar) -> Double?, top: Double, color: (Int) -> Int, gauge: (Float, Float) -> Unit) {
        gauge(p + 66, h / 2 + 2)
        val x = p + 158
        text(uiString(R.string.tuup_week), x, p, 12f, 500, mute)
        weekBars(d, value, top, color, x, p + 22, w - p - x, h - 2 * p - 22, 15f, numbers = true, letters = true)
    }

    // MARK: - Four by four

    private fun large(kind: WidgetKind, d: WidgetDay) {
        val p = 16f
        when (kind) {
            WidgetKind.TODAY, WidgetKind.DAY -> {
                threeArcs(d, 82f, 86f, 114f, 24f, 36f)
                line(p, 153f)
                heartPanel(d, p, 163f, h - 72)
                line(p, h - 60)
                val items = listOf(
                    Triple(FEET, uiString(R.string.tuup_steps), d.steps?.let(::whole)), Triple(PULSE, uiString(R.string.nav_stress), d.stress?.let(::one)),
                    Triple(FLAME, uiString(R.string.tuup_tr_energy), d.energy?.toString()), Triple(STRAP, uiString(R.string.tuup_strap), d.battery?.let { "$it%" }),
                )
                val used = items.map { max(width(it.second, 11f, 500) + 18, width(it.third ?: "\u2013", 18f, 700)) }
                val gap = (w - 2 * p - used.sum()) / 3
                var x = p
                items.forEachIndexed { i, (mark, name, value) ->
                    icon(mark, x, h - 49, 13f, mute)
                    text(name, x + 18, h - 50, 11f, 500, mute)
                    number(value ?: "\u2013", x, h - 32, 18f, color = if (value == null) mute else ink)
                    x += used[i] + gap
                }
            }
            WidgetKind.WEEK -> weekPanel(d, p, p, h - p, effort = true)
            WidgetKind.HEART -> heartPanel(d, p, p, h - p)
            WidgetKind.SLEEP -> sleepPanel(d, p, p, h - p)
            WidgetKind.STRESS -> stressPanel(d, p, p, h - p)
            WidgetKind.ENERGY -> energyPanel(d, p, p, h - p)
            WidgetKind.STEPS -> stepsPanel(d, p, p, h - p)
            // The square, twice as big: the picture is what fills the room here.
            WidgetKind.STRAP -> grown(kind, d, 1.8f)
            WidgetKind.RECOVERY, WidgetKind.EFFORT -> {
                val recovery = kind == WidgetKind.RECOVERY
                val r = 160f
                val cy = p + r / 2
                if (recovery) recoveryArc(d, w / 2, cy, r, 13f, 52f, ticks = true) else {
                    arc(w / 2, cy, r, 13f, (d.effort ?: 0.0) / d.effortMax, orange, goal = d.effortGoal?.let { it / d.effortMax })
                    if (d.effort != null) number(effortText(d.effort), w / 2, cy - 26, 48f, align = CENTER) else text(uiString(R.string.tuup_waiting), w / 2, cy - 9, 14f, 600, mute, CENTER)
                }
                text(uiString(if (recovery) R.string.today_metric_charge else R.string.today_metric_effort), w / 2, cy + 54, 13f, 600, if (!recovery) orange else if (d.recovery != null) recoveryColor(d.recovery) else mute, CENTER)
                line(p, p + r + 6)
                weekBars(d, { if (recovery) it.recovery?.toDouble() else it.effort }, if (recovery) 100.0 else d.effortMax, if (recovery) ::recoveryColor else { _ -> orange }, p, p + r + 18, w - 2 * p, h - p - (p + r + 18), 28f, numbers = true, letters = true)
            }
        }
    }

    // MARK: - Panels shared by the big sizes

    private fun threeArcs(d: WidgetDay, cy: Float, side: Float, mid: Float, zSide: Float, zMid: Float) {
        val low = cy + mid / 2 - 8
        val cx = listOf(16 + side / 2, w / 2, w - 16 - side / 2)
        listOf(uiString(R.string.today_metric_rest), uiString(R.string.today_metric_charge), uiString(R.string.today_metric_effort)).forEachIndexed { i, name ->
            val s = if (i == 1) mid else side
            third(i, d, cx[i], low - s / 2 - 4, s, if (i == 1) 11f else 8f, if (i == 1) zMid else zSide)
            text(name, cx[i], low, 12f, 600, thirdColor(i, d), CENTER)
        }
    }

    private fun third(i: Int, d: WidgetDay, x: Float, y: Float, size: Float, stroke: Float, z: Float) = when (i) {
        0 -> arcScore(x, y, size, stroke, d.sleep?.toString(), (d.sleep ?: 0) / 100.0, blue, z, MOON)
        1 -> recoveryArc(d, x, y, size, stroke, z)
        else -> arcScore(x, y, size, stroke, d.effort?.let(::effortText), (d.effort ?: 0.0) / d.effortMax, orange, z, BOLT)
    }

    private fun thirdColor(i: Int, d: WidgetDay) = when (i) { 0 -> blue; 1 -> d.recovery?.let(::recoveryColor) ?: green; else -> orange }

    private fun heartPanel(d: WidgetDay, p: Float, top: Float, bottom: Float) {
        heart(p, top + 3, 16f, heartColor(d))
        text(uiString(R.string.tuup_heart), p + 22, top + 3, 13f, 600, ink)
        if (d.heartNow != null) {
            val unit = " bpm"
            val value = "${d.heartNow}"
            text(unit, w - p, top + 7, 11f, 500, mute, RIGHT)
            val x = w - p - width(unit, 11f, 500)
            number(value, x, top, 24f, color = if (heartOld(d)) mute else ink, align = RIGHT)
            text(clockOf(d.heartAt), x - width(value, 24f, 700) - 8, top + 7, 11f, if (heartOld(d)) 600 else 500, if (heartOld(d)) amber else mute, RIGHT)
        } else text(uiString(R.string.tuup_waiting), w - p, top + 3, 12f, 500, mute, RIGHT)
        val y = top + 34
        val foot = bottom - 15
        grid(p, y, foot - 6)
        dayCurve(d, d.heart, p, y, foot - 6, heartColor(d), gap = HR_GAP)
        hours(p, foot)
    }

    private fun stressPanel(d: WidgetDay, p: Float, top: Float, bottom: Float) {
        head(PULSE, uiString(R.string.nav_stress), d.stress?.let(::stressColor) ?: mute, p, top + 3)
        if (d.stress == null) return
        number(one(d.stress), w - p, top, 24f, align = RIGHT)
        text(stressWord(d.stress), w - p - width(one(d.stress), 24f, 700) - 8, top + 6, 12f, 600, stressColor(d.stress), RIGHT)
        val foot = bottom - 15
        stressBars(d, p, top + 38, w - 2 * p, foot - 8 - top - 38, 48, 4.5f)
        hours(p, foot)
    }

    private fun energyPanel(d: WidgetDay, p: Float, top: Float, bottom: Float) {
        head(FLAME, uiString(R.string.tuup_tr_energy), d.energy?.let(::energyColor) ?: mute, p, top + 3)
        if (d.energy == null) return
        number("${d.energy}", w - p, top, 24f, align = RIGHT)
        d.energyWake?.let { text(uiString(R.string.tuup_w_woke, it), w - p - width("${d.energy}", 24f, 700) - 8, top + 7, 11f, 500, mute, RIGHT) }
        val foot = bottom - 15
        grid(p, top + 34, foot - 6)
        dayCurve(d, d.energyCurve, p, top + 34, foot - 6, energyColor(d.energy), 0.0, 100.0)
        hours(p, foot)
    }

    private fun stepsPanel(d: WidgetDay, p: Float, top: Float, bottom: Float) {
        head(FEET, uiString(R.string.tuup_steps), green, p, top + 3)
        number(d.steps?.let(::whole) ?: "\u2013", w - p, top, 24f, color = if (d.steps == null) mute else ink, align = RIGHT)
        weekBars(d, { it.steps?.toDouble() }, null, { green }, p, top + 34, w - 2 * p, bottom - top - 34, 28f, numbers = true, letters = true) { short(it.steps ?: 0) }
    }

    private fun strapPanel(d: WidgetDay, p: Float) {
        picture(p, p + 6, w * 0.42f, h - 2 * p - 12)
        val x = p + w * 0.42f + 20
        val y = h / 2
        text(uiString(R.string.tuup_strap), x, y - 48, 13f, 600, ink)
        number(d.battery?.toString() ?: "\u2013", x, y - 24, 36f, unit = if (d.battery != null) "%" else "")
        bar(x, y + 20, w - p - x, 9f, (d.battery ?: 0) / 100f, batteryColor(d))
        text(if (far(d)) lastOf(d.lastSeen) else daysLeft(d).orEmpty(), x, y + 36, 12f, 500, if (far(d)) amber else mute, max = w - p - x)
    }

    private fun weekPanel(d: WidgetDay, p: Float, top: Float, bottom: Float, effort: Boolean) {
        fun part(name: String, y0: Float, y1: Float, tint: Int, value: (WidgetDay.Bar) -> Double?, topValue: Double, color: (Int) -> Int, mean: (Double) -> String) {
            text(name, p, y0, 13f, 600, tint)
            average(d, value)?.let { text("${uiString(R.string.tuup_avg)} ${mean(it)}", w - p, y0 + 1, 12f, 500, mute, RIGHT) }
            weekBars(d, value, topValue, color, p, y0 + 26, w - 2 * p, y1 - y0 - 26, 28f, numbers = true, letters = true)
        }
        if (!effort) { part(uiString(R.string.tuup_w_recovery_week), top, bottom, ink, { it.recovery?.toDouble() }, 100.0, ::recoveryColor) { "${it.roundToInt()}" }; return }
        head(RISE, uiString(R.string.tuup_w_your_week), green, p, top)
        val y = top + 28
        val half = (bottom - y) / 2
        part(uiString(R.string.today_metric_charge), y, y + half - 10, green, { it.recovery?.toDouble() }, 100.0, ::recoveryColor) { "${it.roundToInt()}" }
        line(p, y + half - 1)
        part(uiString(R.string.today_metric_effort), y + half + 9, bottom, orange, { it.effort }, d.effortMax, { orange }, ::effortText)
    }

    private fun sleepPanel(d: WidgetDay, p: Float, top: Float, bottom: Float) {
        head(MOON, uiString(R.string.today_metric_rest), blue, p, top + 3)
        if (d.asleepMin == null) return
        val span = spanText(d.asleepMin.toDouble())
        number(span, w - p, top, 24f, align = RIGHT)
        d.sleep?.let { text(uiString(R.string.tuup_w_score, it), w - p - width(span, 24f, 700) - 10, top + 6, 12f, 600, blue, RIGHT) }
        val foot = bottom - 15
        if (d.stages.isEmpty()) {
            bar(p, (top + 30 + foot) / 2 - 6, w - 2 * p, 12f, d.asleepMin / (d.needMin ?: 480).toFloat(), blue)
            text(nightSpan(d), p, foot, 11f, 500, mute)
            d.needMin?.let { text("${uiString(R.string.tuup_goal)} ${spanText(it.toDouble())}", w - p, foot, 11f, 500, mute, RIGHT) }
            return
        }
        val y = top + 36
        val lane = (foot - 10 - y) / 4
        val from = d.stages.first().start
        val wide = (w - 2 * p) / (d.stages.last().end - from).coerceAtLeast(1)
        fun x(sec: Long) = p + (sec - from) * wide
        d.stages.zipWithNext { a, b -> if (a.kind != b.kind) c.drawLine(x(b.start), y + (min(a.kind, b.kind) + .5f) * lane, x(b.start), y + (max(a.kind, b.kind) + .5f) * lane, stroke(if (dark) 0xFF454B5A.toInt() else track, 1f)) }
        d.stages.forEach { round(x(it.start), y + it.kind * lane + 2, max(2.5f, x(it.end) - x(it.start) - .6f), min(lane - 4, 26f), 3f, stageColors[it.kind]) }
        val names = listOf(3 to R.string.tuup_w_deep, 1 to R.string.tuup_w_rem, 2 to R.string.tuup_w_light, 0 to R.string.tuup_w_awake).map { (k, r) -> Triple(k, uiString(r), spanText(d.stageMinutes(k).toDouble())) }
        val used = names.map { 12 + width(it.second, 11f, 500) + 4 + width(it.third, 11f, 600) }
        val gap = (w - 2 * p - used.sum()) / 3
        var at = p
        names.forEachIndexed { i, (k, name, value) ->
            round(at, foot + 3, 8f, 8f, 3f, stageColors[k])
            text(name, at + 12, foot, 11f, 500, mute)
            text(value, at + 16 + width(name, 11f, 500), foot, 11f, 600, ink)
            at += used[i] + gap
        }
    }

    // MARK: - Pieces

    private fun head(mark: String, name: String, tint: Int, p: Float, y: Float = p) {
        icon(mark, p, y, 16f, tint)
        text(name, p + 22, y, 13f, 600, ink)
    }

    private fun recoveryArc(d: WidgetDay, x: Float, y: Float, size: Float, stroke: Float, z: Float, ticks: Boolean = false) {
        if (d.recovery == null && d.nights != null) {
            val r = size / 2 - stroke / 2 - 1
            val box = RectF(x - r, y - r, x + r, y + r)
            val step = (270f + NIGHT_GAP) / NIGHTS
            repeat(NIGHTS) { c.drawArc(box, 135f + it * step, step - NIGHT_GAP, false, stroke(if (it < d.nights) green else track, stroke)) }
            if (size >= 100) {
                text(uiString(R.string.tuup_w_night), x, y - 26, 12f, 500, mute, CENTER)
                number(uiString(R.string.tuup_w_n_of, d.nights, NIGHTS), x, y - 8, z * .6f, align = CENTER)
            } else number("${d.nights}/$NIGHTS", x, y - z * .45f, z * .9f, align = CENTER)
            return
        }
        val tint = d.recovery?.let(::recoveryColor) ?: green
        arcScore(x, y, size, stroke, d.recovery?.toString(), (d.recovery ?: 0) / 100.0, if (d.carried) faint(tint) else tint, z, PULSE, if (d.carried) mute else ink, ticks)
    }

    /** A score in its arc; before there is one, the arc is empty and holds the score's own mark. */
    private fun arcScore(x: Float, y: Float, size: Float, stroke: Float, value: String?, share: Double, tint: Int, z: Float, mark: String, color: Int = ink, ticks: Boolean = false) {
        arc(x, y, size, stroke, share, tint, ticks)
        if (value != null) fitted(value, x, y - z / 2, z, size - 2 * stroke - 6, color) else (size * .3f).let { icon(mark, x - it / 2, y - it / 2, it, mute) }
    }

    private fun arc(x: Float, y: Float, size: Float, stroke: Float, share: Double, tint: Int, ticks: Boolean = false, goal: Double? = null) {
        val r = size / 2 - stroke / 2 - 1
        val box = RectF(x - r, y - r, x + r, y + r)
        fun at(part: Double, radius: Float) = Math.toRadians(135 + 270 * part).let { x + radius * cos(it).toFloat() to y + radius * sin(it).toFloat() }
        c.drawArc(box, 135f, 270f, false, stroke(track, stroke))
        val s = share.coerceIn(0.0, 1.0)
        if (s > 0) c.drawArc(box, 135f, (270 * s).toFloat(), false, stroke(tint, stroke))
        if (ticks) (1..19).forEach { val a = at(it / 20.0, r - stroke / 2 - 5); val b = at(it / 20.0, r - stroke / 2 - 9); c.drawLine(a.first, a.second, b.first, b.second, stroke(if (dark) 0xFF4A4F5C.toInt() else mute, 1.5f)) }
        if (goal != null) at(goal.coerceIn(0.0, 1.0), r).let { (a, b) -> c.drawCircle(a, b, stroke / 2 + 1, fill(card)); c.drawCircle(a, b, stroke / 2 + 1, stroke(ink, 2f)) }
        else if (s > 0) at(s, r).let { (a, b) -> c.drawCircle(a, b, stroke * .26f, fill(WHITE)) }
    }

    private fun bar(x: Float, y: Float, wide: Float, high: Float, share: Float, tint: Int, behind: Int = track) {
        round(x, y, wide, high, high / 2, behind)
        val s = share.coerceIn(0f, 1f)
        if (s > 0) round(x, y, max(high, wide * s), high, high / 2, tint)
    }

    private fun pile(level: Int?, x: Float, y: Float, wide: Float, high: Float) {
        round(x + wide * .3f, y, wide * .4f, 4f, 2f, track)
        val body = RectF(x, y + 6, x + wide, y + high)
        val r = min(8f, wide * .3f)
        c.drawRoundRect(body, r, r, fill(track))
        if (level == null) return
        c.save()
        c.clipPath(Path().apply { addRoundRect(body, r, r, Path.Direction.CW) })
        c.drawRect(x, body.bottom - body.height() * level.coerceIn(0, 100) / 100f, x + wide, body.bottom, fill(energyColor(level)))
        c.restore()
    }

    /** Seven bars, today in full colour. [text] replaces the figure over a bar; null leaves the rounded value. */
    private fun weekBars(
        d: WidgetDay, value: (WidgetDay.Bar) -> Double?, top: Double?, color: (Int) -> Int, x: Float, y: Float, wide: Float, high: Float, bar: Float,
        numbers: Boolean, letters: Boolean, text: ((WidgetDay.Bar) -> String)? = null,
    ) {
        val week = d.week.ifEmpty { (6L downTo 0L).map { WidgetDay.Bar(d.day.minusDays(it), null, null, null, null) } }
        val most = top ?: week.mapNotNull(value).maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val room = high - (if (numbers) 19 else 0) - (if (letters) 19 else 0)
        val base = y + high - if (letters) 19 else 0
        val step = (wide - bar) / 6
        if (numbers && high > 80 && week.all { value(it) == null }) text(uiString(R.string.tuup_waiting), x + wide / 2, base - room / 2 - 8, 13f, 500, mute, CENTER)
        week.forEachIndexed { i, b ->
            val left = x + i * step
            val now = i == week.lastIndex
            val v = value(b)
            val tall = if (v == null) 4f else max(bar.coerceAtMost(6f), (v / most * room).toFloat().coerceAtMost(room))
            val tint = if (v == null) track else color(v.roundToInt())
            round(left, base - tall, bar, tall, min(bar / 2, 6f), if (now || v == null) tint else faint(tint))
            if (numbers && v != null) {
                val s = text?.invoke(b) ?: if (top == 21.0) one(v) else "${v.roundToInt()}"
                text(s, left + bar / 2, base - tall - 18, 11f, if (now) 600 else 500, if (now) ink else mute, CENTER)
            }
            if (letters) text(dayLetter(b.day), left + bar / 2, base + 5, 11f, if (now) 700 else 500, if (now) ink else mute, CENTER)
        }
    }

    /** The day's stress in [slots] equal parts; with few of them, only the latest hours. */
    private fun stressBars(d: WidgetDay, x: Float, y: Float, wide: Float, high: Float, slots: Int, bar: Float) {
        val start = d.day.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
        val whole = slots >= 24
        val each = if (whole) 86_400L / slots else 3_600L
        val by = d.stressCurve.groupBy { (it.sec - start) / each }
        val guess = d.stressEstimate.groupBy { (it.sec - start) / each }
        val last = if (whole) slots - 1L else (by.keys.maxOrNull() ?: 0L).coerceAtLeast(slots - 1L)
        val step = (wide - bar) / (slots - 1)
        repeat(slots) { i ->
            val slot = last - slots + 1 + i
            val read = by[slot]?.map { it.value }?.average()
            val v = read ?: guess[slot]?.map { it.value }?.average()
            val tall = if (v == null) 3f else max(4f, (v / 3 * high).toFloat().coerceAtMost(high))
            round(x + i * step, y + high - tall, bar, tall, min(bar / 2, tall / 2), if (v == null) track else if (read == null) faint(estimate) else stressColor(v))
        }
    }

    private fun grid(p: Float, y0: Float, y1: Float) =
        listOf(y0, (y0 + y1) / 2, y1).forEach { c.drawLine(p, it, w - p, it, stroke(track, 1f)) }

    private fun hours(p: Float, y: Float) = listOf(0, 6, 12, 18, 24).forEachIndexed { i, hour ->
        text("${hour}h", if (i == 0) p else if (i == 4) w - p else p + (w - 2 * p) * i / 4, y, 11f, 500, mute, if (i == 0) LEFT else if (i == 4) RIGHT else CENTER)
    }

    private fun dayCurve(d: WidgetDay, points: List<WidgetDay.Point>, p: Float, y0: Float, y1: Float, tint: Int, lo: Double? = null, hi: Double? = null, gap: Long? = null) {
        val start = d.day.atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
        val part = points.filter { it.sec >= start }
        if (part.size < 2) return
        fun x(sec: Long) = p + ((sec - start) / 86_400f).coerceIn(0f, 1f) * (w - 2 * p)
        val a = x(part.first().sec)
        curve(part, a, y0, max(8f, x(part.last().sec) - a), y1 - y0, tint, lo, hi, gap)
    }

    private fun curve(points: List<WidgetDay.Point>, x: Float, y: Float, wide: Float, high: Float, tint: Int, lo: Double? = null, hi: Double? = null, gap: Long? = null) {
        if (points.size < 2) return
        // About one point every three units: enough for the shape, few enough to stay smooth.
        val from = points.first().sec
        val span = (points.last().sec - from).coerceAtLeast(1)
        val slots = (wide / 3).toInt().coerceIn(6, 120)
        val groups = points.groupBy { ((it.sec - from) * slots / span).toInt() }.toSortedMap().values.toList()
        val mean = groups.map { g -> g.map { it.sec }.average() to g.map { it.value }.average() }
        // Where the readings stop for longer than [gap], the line is an estimate: dashed, in its own color.
        val silent = groups.zipWithNext { a, b -> gap != null && b.first().sec - a.last().sec > gap }
        val low = lo ?: mean.minOf { it.second }
        val top = max(hi ?: mean.maxOf { it.second }, low + 1)
        val pts = mean.map { (s, v) -> x + ((s - from) / span).toFloat() * (wide - 4) to y + high - 4 - ((v - low) / (top - low)).toFloat() * (high - 10) }
        fun area(part: List<Pair<Float, Float>>, line: Path, color: Int, alpha: Int) =
            c.drawPath(Path(line).apply { lineTo(part.last().first, y + high); lineTo(part[0].first, y + high); close() }, fill(color).apply { this.alpha = alpha })
        var first = 0
        for (i in 1..pts.size) {
            if (i < pts.size && !silent[i - 1]) continue
            val part = pts.subList(first, i)
            if (part.size == 1) c.drawCircle(part[0].first, part[0].second, 1.4f, fill(tint)) else {
                val path = Path().apply {
                    moveTo(part[0].first, part[0].second)
                    for (k in 1 until part.size) { val a = part[k - 1]; val b = part[k]; quadTo(a.first, a.second, (a.first + b.first) / 2, (a.second + b.second) / 2) }
                    lineTo(part.last().first, part.last().second)
                }
                area(part, path, tint, if (dark) 61 else 46)
                c.drawPath(path, stroke(tint, 2.4f))
            }
            if (i < pts.size) {
                val join = listOf(pts[i - 1], pts[i])
                val path = Path().apply { moveTo(join[0].first, join[0].second); lineTo(join[1].first, join[1].second) }
                area(join, path, estimate, 20)
                c.drawPath(path, stroke(estimate, 2f).apply { pathEffect = DashPathEffect(floatArrayOf(2f, 4f), 0f) })
            }
            first = i
        }
        c.drawCircle(pts.last().first, pts.last().second, 4f, fill(tint))
    }

    private fun sky(wide: Float, high: Float, scale: Float, x: Float, y: Float, strip: Boolean, faded: Boolean) {
        val stars = if (strip) listOf(Triple(wide - 70, high * .18f, 1.3f), Triple(wide - 58, high * .44f, 1f), Triple(wide - 14, high * .8f, 1.3f))
        else listOf(Triple(20f, high * .34f, 1.2f), Triple(wide * .52f, high * .13f, 1.5f), Triple(wide * .39f, high * .235f, 1f), Triple(wide - 22, high * .45f, 1.3f))
        stars.forEach { (a, b, r) -> c.drawCircle(a, b, r, fill(WHITE).apply { alpha = 216 }) }
        c.save(); c.translate(x, y); c.scale(scale, scale)
        c.drawPath(path("M44 33A21 21 0 1 1 21 8a17 17 0 0 0 23 25z"), fill(if (faded) 0xFF6473BD.toInt() else 0xFFFFE3A1.toInt()))
        c.restore()
    }

    private fun picture(x: Float, y: Float, wide: Float, high: Float) {
        val image = BitmapFactory.decodeResource(context.resources, R.drawable.strap_band) ?: return
        val s = min(wide / image.width, high / image.height)
        val iw = image.width * s
        val ih = image.height * s
        c.drawBitmap(image, null, RectF(x + (wide - iw) / 2, y + (high - ih) / 2, x + (wide + iw) / 2, y + (high + ih) / 2), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    }

    private fun line(p: Float, y: Float) = c.drawRect(p, y, w - p, y + 1, fill(track))
    private fun round(x: Float, y: Float, wide: Float, high: Float, r: Float, color: Int) = c.drawRoundRect(x, y, x + wide, y + high, r, r, fill(color))

    private val paths = HashMap<String, Path>()
    private fun path(d: String) = paths.getOrPut(d) { PathParser.createPathFromPathData(d) }

    private fun icon(d: String, x: Float, y: Float, size: Float, color: Int) {
        c.save(); c.translate(x, y); c.scale(size / 24, size / 24); c.drawPath(path(d), stroke(color, 2f)); c.restore()
    }

    private fun heart(x: Float, y: Float, size: Float, color: Int) {
        c.save(); c.translate(x, y); c.scale(size / 24, size / 24); c.drawPath(path(HEART), fill(color)); c.restore()
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    // MARK: - Text

    private fun font(size: Float, weight: Int, color: Int = ink) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = face(weight); textSize = size; this.color = color
        if (weight == 700) letterSpacing = -.02f
    }

    private fun width(s: String, size: Float, weight: Int) = font(size, weight).measureText(s)

    /** One line whose top is [y]; shrinks to stay inside [max]. */
    private fun text(s: String, x: Float, y: Float, size: Float, weight: Int, color: Int, align: Paint.Align = LEFT, max: Float = Float.MAX_VALUE) {
        val f = font(size, weight, color).apply { textAlign = align }
        val wide = f.measureText(s)
        if (wide > max && max > 0) f.textSize = size * max / wide
        c.drawText(s, x, y + size * .625f + size * .35f, f)
    }

    /** A figure whose digits fill the height from [y] to [y] + [size]. */
    private fun number(s: String, x: Float, y: Float, size: Float, unit: String = "", color: Int = ink, align: Paint.Align = LEFT) {
        val f = font(size, 700, color)
        val u = font(max(11f, size * .42f), 500, if (color == ink) mute else color)
        val gap = if (unit.isEmpty()) 0f else size * .1f
        val total = f.measureText(s) + gap + if (unit.isEmpty()) 0f else u.measureText(unit)
        val left = when (align) { CENTER -> x - total / 2; RIGHT -> x - total; else -> x }
        c.drawText(s, left, y + size * .85f, f)
        if (unit.isNotEmpty()) c.drawText(unit, left + f.measureText(s) + gap, y + size * .85f, u)
    }

    private fun fitted(s: String, x: Float, y: Float, size: Float, max: Float, color: Int) {
        val z = min(size, size * max / width(s, size, 700).coerceAtLeast(1f))
        number(s, x, y + (size - z) / 2, z, color = color, align = CENTER)
    }

    private fun lines(s: String, size: Float, weight: Int, max: Float): List<String> {
        val f = font(size, weight)
        val out = ArrayList<String>()
        for (word in s.split(" ")) {
            val joined = if (out.isEmpty()) word else "${out.last()} $word"
            if (out.isNotEmpty() && f.measureText(joined) <= max) out[out.lastIndex] = joined else out += word
        }
        return out
    }

    private fun paragraph(s: String, x: Float, y: Float, size: Float, max: Float, color: Int) =
        lines(s, size, 500, max).forEachIndexed { i, l -> text(l, x, y + i * size * 1.27f, size, 500, color, max = max) }

    // MARK: - Words and colours

    private fun one(v: Double) = String.format(Locale.getDefault(), "%.1f", v)
    private fun whole(v: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(v)
    private fun plain(v: Double) = "${v.roundToInt()}"
    private fun effortText(v: Double) = one(v)
    private fun short(v: Int) = if (v >= 1000) one(v / 1000.0) + "k" else "$v"
    private fun average(d: WidgetDay, value: (WidgetDay.Bar) -> Double?) = d.week.mapNotNull(value).takeIf { it.isNotEmpty() }?.average()

    private fun nightSpan(d: WidgetDay) = if (d.bed != null && d.wake != null) "${clockOf(d.bed)} \u2013 ${clockOf(d.wake)}" else ""
    private fun daysLeft(d: WidgetDay) = d.batteryDays?.takeIf { it > 0 }?.let { uiString(if (it == 1) R.string.tuup_w_day_left else R.string.tuup_w_days_left, it) }

    /** The time for something from today, the date for anything older. */
    private fun lastOf(sec: Long): String {
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochSecond(sec).atZone(zone).toLocalDate()
        return if (day == Instant.ofEpochSecond(nowSec).atZone(zone).toLocalDate()) uiString(R.string.tuup_w_last_at, clockOf(sec)) else uiString(R.string.tuup_w_last_on, "${day.dayOfMonth}/${day.monthValue}")
    }

    private fun recoveryWait(d: WidgetDay) = when {
        d.nights != null -> uiString(R.string.tuup_calibrating, d.nights, NIGHTS)
        d.carried -> uiString(R.string.tuup_w_last_night)
        else -> uiString(R.string.tuup_after_sleep)
    }

    private fun readyWord(v: Int) = if (v >= 67) R.string.tuup_w_ready else if (v >= 34) R.string.tuup_w_steady else R.string.tuup_w_easy
    private fun stressWord(v: Double) = uiString(if (v < 1) R.string.tuup_low else if (v < 2) R.string.tuup_medium else R.string.tuup_high)
    private fun stressColor(v: Double) = if (v < 1) green else if (v < 2) amber else orange
    private fun recoveryColor(v: Int) = if (v >= 67) green else if (v >= 34) amber else red
    private fun recoveryFill(v: Int) = (if (v >= 67) DarkTokens.chargeColor else if (v >= 34) DarkTokens.statusWarning else DarkTokens.statusCritical).toArgb()
    private fun energyColor(v: Int) = if (v >= 60) green else if (v >= 25) amber else red
    private fun batteryColor(d: WidgetDay) = d.battery.let { if (it == null) mute else if (it > 30) green else if (it > 15) amber else red }
    private fun strapColor(d: WidgetDay) = if (far(d)) amber else batteryColor(d)
    private fun heartOld(d: WidgetDay) = nowSec - d.heartAt > OLD_SEC
    private fun heartColor(d: WidgetDay) = if (d.heartNow == null) mute else if (heartOld(d)) faint(red) else red
    private fun far(d: WidgetDay) = d.lastSeen > 0 && nowSec - d.lastSeen > FAR_SEC

    /** The colour at half strength over the card, solid so overlapping shapes do not show through. */
    private fun faint(color: Int): Int {
        fun mix(shift: Int) = (((color shr shift) and 0xFF) + ((card shr shift) and 0xFF)) / 2
        return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    companion object {
        const val ONE_COLUMN_DP = 115f
        const val ONE_ROW_DP = 135f
        const val WIDE_DP = 245f
        const val TALL_DP = 290f
        private const val NIGHTS = com.noop.analytics.Baselines.minNightsRecovery
        private const val NIGHT_GAP = 5f
        private const val HR_GAP = com.noop.ui.HR_CARD_BUCKET_SECONDS
        private const val OLD_SEC = 3_600L
        private const val FAR_SEC = 2 * 3_600L

        private val LEFT = Paint.Align.LEFT
        private val CENTER = Paint.Align.CENTER
        private val RIGHT = Paint.Align.RIGHT
        private const val WHITE = -1
        private val ON_FILL = 0xFF08130D.toInt()
        private val NIGHT = 0xFF3348C4.toInt()
        private val NIGHT_OFF = 0xFF232C5E.toInt()
        private val NIGHT_TEXT = 0xFFDFE5FF.toInt()
        private val NIGHT_TRACK = 0xFF5A6CE0.toInt()
        private val DEEP_NIGHT = 0xFF0B1236.toInt()
        private val DEEP_NIGHT_OFF = 0xFF090D22.toInt()
        private val DEEP_NIGHT_TRACK = 0xFF24327A.toInt()

        private const val HEART = "M12 20.5S3.8 15.4 3.8 9.6A4.5 4.5 0 0 1 12 7a4.5 4.5 0 0 1 8.2 2.6c0 5.8-8.2 10.9-8.2 10.9z"
        private const val MOON = "M19.5 14.5A8 8 0 0 1 9.5 4.5a8 8 0 1 0 10 10z"
        private const val PULSE = "M2.5 12.5h5l2.5-7 4 13 2.500-6h5"
        private const val BOLT = "M13 3L5.500 13.500H12L11 21l7.500-10.500H12z"
        private const val RUN = "M12.700 4.800a1.800 1.800 0 1 0 3.600 0a1.800 1.800 0 1 0-3.600 0M7 11l3.500-2.800L14 10l2 3h3M12.500 9.500l-2 4.500 3 2.500V21M10 14l-1.500 3.500H5"
        private const val RISE = "M4 17l5-6 4 3.500L20 7M15.500 7H20v4.500"
        private const val FLAME = "M12 3c.6 3.6 5.6 5.600 5.600 11a5.600 5.600 0 0 1-11.200 0c0-2.200 1-3.600 2.200-4.800.3 1.600 1 2.400 1.900 2.800C10.300 8.600 10.600 5.600 12 3z"
        private const val STRAP = "M8 8h8v8h-8zM9.500 8V3.500M14.500 8V3.500M9.500 16v4.500M14.500 16v4.500"
        private const val FEET = "M8 4c2 0 3 2 3 4.500S10 13 8.500 13 5.500 11 5.500 8.500 6 4 8 4zM6.500 15.500h3.500v1.700a1.750 1.750 0 0 1-3.500 0zM16 7.500c2 0 2.500 2 2.500 4.500s-1.500 4.500-3 4.500-2.500-2-2.500-4.500 1-4.500 3-4.500zM14 19h3.500v.7a1.750 1.750 0 0 1-3.500 0z"
    }
}
