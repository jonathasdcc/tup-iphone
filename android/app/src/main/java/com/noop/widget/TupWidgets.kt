package com.noop.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.noop.NoopApplication
import com.noop.R
import com.noop.ui.MainActivity
import com.noop.ui.clockOf
import com.noop.ui.spanText
import com.noop.ui.uiString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.min

/** What a widget is about. Its format follows the size it is stretched to; see [WidgetPainter]. */
internal enum class WidgetKind(val provider: Class<out TupWidget>, @StringRes val title: Int) {
    TODAY(TodayWidget::class.java, R.string.nav_today),
    DAY(DayWidget::class.java, R.string.tuup_my_day),
    RECOVERY(RecoveryWidget::class.java, R.string.today_metric_charge),
    SLEEP(SleepWidget::class.java, R.string.today_metric_rest),
    EFFORT(EffortWidget::class.java, R.string.today_metric_effort),
    HEART(HeartWidget::class.java, R.string.tuup_heart),
    STRESS(StressWidget::class.java, R.string.nav_stress),
    ENERGY(EnergyWidget::class.java, R.string.tuup_tr_energy),
    STEPS(StepsWidget::class.java, R.string.tuup_steps),
    STRAP(StrapWidget::class.java, R.string.tuup_strap),
    WEEK(WeekWidget::class.java, R.string.tuup_week),
}

class TodayWidget : TupWidget()
class DayWidget : TupWidget()
class RecoveryWidget : TupWidget()
class SleepWidget : TupWidget()
class EffortWidget : TupWidget()
class HeartWidget : TupWidget()
class StressWidget : TupWidget()
class EnergyWidget : TupWidget()
class StepsWidget : TupWidget()
class StrapWidget : TupWidget()
class WeekWidget : TupWidget()

/** Draws from what is on disk at once, then reads the store again when that has grown old. */
abstract class TupWidget : AppWidgetProvider() {

    /** Placed, restarted or updated, and every half hour after that: the times and the date move on by themselves. */
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = later(context) {
        TupWidgets.draw(context, ids)
        TupWidgets.refresh(context, olderThanMs = STALE_MS)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = later(context) {
        TupWidgets.draw(context, intArrayOf(id))
    }

    private fun later(context: Context, work: suspend () -> Unit) {
        val pending: PendingResult? = goAsync()
        TupWidgets.scope.launch {
            try {
                withTimeoutOrNull(RUN_MS) { work() }
            } finally {
                pending?.finish()
            }
        }
    }

    private companion object {
        const val STALE_MS = 20 * 60_000L

        /** Under the ten seconds Android gives a broadcast from an app on screen. */
        const val RUN_MS = 9_000L
    }
}

internal object TupWidgets {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val reading = Mutex()
    @Volatile private var readAt = 0L
    private var next: Job? = null

    private fun placed(context: Context): Map<WidgetKind, IntArray> {
        val manager = AppWidgetManager.getInstance(context) ?: return emptyMap()
        return WidgetKind.entries.associateWith { manager.getAppWidgetIds(ComponentName(context, it.provider)) }.filterValues { it.isNotEmpty() }
    }

    /** Reads the store and redraws. Does nothing without a widget on the home screen. */
    suspend fun refresh(context: Context, olderThanMs: Long = 0) = reading.withLock {
        val app = context.applicationContext as NoopApplication
        if (readAt != 0L && SystemClock.elapsedRealtime() - readAt < olderThanMs) return@withLock
        if (placed(app).isEmpty()) return@withLock
        WidgetDay.save(app, WidgetFeed.read(app))
        readAt = SystemClock.elapsedRealtime()
        redraw(app)
    }

    /**
     * For callers that fire often: one read at most every [everyMs], and always one after the last call, so
     * the newest data is never the one that is skipped.
     */
    @Synchronized
    fun refreshSoon(context: Context, everyMs: Long) {
        if (next?.isActive == true) return
        val app = context.applicationContext
        val wait = if (readAt == 0L) 0 else (readAt + everyMs - SystemClock.elapsedRealtime()).coerceAtLeast(0)
        next = scope.launch {
            delay(wait.coerceAtLeast(SETTLE_MS))
            runCatching { refresh(app) }.onFailure { Log.w("TupWidgets", "refresh: $it") }
            // Also paces the callers when no widget is placed and nothing was read.
            delay(SETTLE_MS)
        }
    }

    /** Draws again from what is on disk, e.g. after the theme changed. */
    fun redraw(context: Context) = placed(context).values.forEach { draw(context, it) }

    fun draw(context: Context, ids: IntArray) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val day = WidgetDay.load(context)
        val painter = WidgetPainter(context, WidgetTheme.tokens(context))
        val density = context.resources.displayMetrics.density
        for (id in ids) runCatching {
            val info = manager.getAppWidgetInfo(id) ?: return@runCatching
            val kind = WidgetKind.entries.firstOrNull { it.provider.name == info.provider.className } ?: return@runCatching
            val options = manager.getAppWidgetOptions(id)
            // Portrait is the narrow width with the tall height. Some launchers report nothing until resized.
            val wide = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).takeIf { it > 0 } ?: (info.minWidth / density).toInt()
            val tall = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).takeIf { it > 0 } ?: (info.minHeight / density).toInt()
            val w = wide.coerceIn(40, 900).toFloat()
            val h = tall.coerceIn(40, 900).toFloat()
            val radius = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                context.resources.getDimension(android.R.dimen.system_app_widget_background_radius) / density
            } else 24f
            manager.updateAppWidget(id, views(context, kind, day, painter.draw(kind, day, w, h, scale(density, w, h), radius)))
        }.onFailure { Log.w("TupWidgets", "draw: $it") }
    }

    /** Sharp on the screen, while a very large widget stays well inside what one update may carry. */
    private fun scale(density: Float, w: Float, h: Float) = min(density, kotlin.math.sqrt(MAX_PIXELS / (w * h)))

    private fun views(context: Context, kind: WidgetKind, day: WidgetDay, picture: android.graphics.Bitmap) = RemoteViews(context.packageName, R.layout.tup_widget).apply {
        setImageViewBitmap(R.id.tup_widget_picture, picture)
        setViewVisibility(R.id.tup_widget_wait, View.GONE)
        setContentDescription(R.id.tup_widget_picture, describe(kind, day))
        val open = Intent(context, MainActivity::class.java).setAction("com.noop.widget.OPEN.${kind.name}").putExtra(WidgetTap.EXTRA, kind.name)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        setOnClickPendingIntent(R.id.tup_widget_root, PendingIntent.getActivity(context, kind.ordinal, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    /** What a screen reader says in place of the picture. */
    fun describe(kind: WidgetKind, d: WidgetDay): String {
        fun one(v: Double) = String.format(java.util.Locale.getDefault(), "%.1f", v)
        val value = when (kind) {
            WidgetKind.TODAY, WidgetKind.DAY, WidgetKind.WEEK -> listOfNotNull(
                d.recovery?.let { "${uiString(R.string.today_metric_charge)} $it" }, d.sleep?.let { "${uiString(R.string.today_metric_rest)} $it" },
                d.effort?.let { "${uiString(R.string.today_metric_effort)} ${one(it)}" },
            ).joinToString().ifEmpty { null }
            WidgetKind.RECOVERY -> d.recovery?.toString()
            WidgetKind.SLEEP -> d.asleepMin?.let { spanText(it.toDouble()) }
            WidgetKind.EFFORT -> d.effort?.let(::one)
            WidgetKind.HEART -> d.heartNow?.let { "$it bpm, ${clockOf(d.heartAt)}" }
            WidgetKind.STRESS -> d.stress?.let(::one)
            WidgetKind.ENERGY -> d.energy?.toString()
            WidgetKind.STEPS -> d.steps?.toString()
            WidgetKind.STRAP -> d.battery?.let { "$it%" }
        }
        return "${uiString(kind.title)}: ${value ?: uiString(R.string.tuup_waiting)}"
    }

    private const val SETTLE_MS = 2_000L
    private const val MAX_PIXELS = 1_600_000f
}

/** The widget that was tapped, until its screen has opened. */
internal object WidgetTap {
    const val EXTRA = "tup.widget"

    var open by mutableStateOf<WidgetKind?>(null)

    fun read(intent: Intent?) {
        // Coming back from the recent apps list repeats the old intent; that is not a tap.
        if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        intent.getStringExtra(EXTRA)?.let { name -> open = WidgetKind.entries.firstOrNull { it.name == name } }
    }
}
