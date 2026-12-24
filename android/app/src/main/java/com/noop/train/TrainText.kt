package com.noop.train

import android.content.Context
import com.noop.R
import java.text.NumberFormat
import java.util.Locale

/** Numbers and short phrases said the same way on every screen and in the notification. */
object TrainText {
    fun number(v: Double): String =
        NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 2; isGroupingUsed = v >= 1_000 }.format(v)

    fun kg(v: Double): String = number(v) + " kg"

    fun clock(seconds: Int): String =
        if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)

    fun rest(seconds: Int): String = if (seconds < 60) "$seconds s" else clock(seconds)

    /** "8 to 12", "20 to 40 s", "10 min". */
    fun range(c: Context, low: Int, high: Int, timed: Boolean): String = when {
        timed && low >= 120 -> if (low == high) "${low / 60} min" else c.getString(R.string.tuup_gym_range, low / 60, high / 60) + " min"
        low == high -> if (timed) "$low s" else "$low"
        else -> c.getString(R.string.tuup_gym_range, low, high) + if (timed) " s" else ""
    }

    /** "60 kg × 10", "12 repetitions", "35 s". */
    fun load(c: Context, weight: Double, reps: Int, timed: Boolean): String {
        val amount = if (timed) (if (reps >= 120) clock(reps) else "$reps s") else null
        return when {
            weight > 0 -> kg(weight) + " × " + (amount ?: reps.toString())
            amount != null -> amount
            reps == 1 -> c.getString(R.string.tuup_gym_rep)
            else -> c.getString(R.string.tuup_gym_reps, reps)
        }
    }

    fun notification(c: Context, s: Session): Pair<String, String> {
        val item = s.item ?: return c.getString(R.string.tuup_gym_running) to s.name
        val name = Exercises.name(item.exercise)
        val set = c.getString(R.string.tuup_gym_set_of, s.doneIn(s.current) + 1, maxOf(item.sets, s.doneIn(s.current) + 1))
        val load = if (item.timed) range(c, item.low, item.high, true) else load(c, item.weight, item.reps, false)
        return when (s.phase) {
            Phase.SET -> name to "$set · $load"
            Phase.REST -> c.getString(R.string.tuup_gym_resting) to c.getString(R.string.tuup_gym_next_is, "$name · $set")
            Phase.COMPLETE -> c.getString(R.string.tuup_gym_all_done) to c.getString(R.string.tuup_gym_open_to_finish)
        }
    }
}
