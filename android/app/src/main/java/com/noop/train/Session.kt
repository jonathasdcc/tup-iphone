package com.noop.train

import org.json.JSONArray
import org.json.JSONObject

/** One set that was done. Times are epoch milliseconds. */
data class LiveSet(
    val item: Int,
    val weight: Double,
    /** Repetitions, or seconds for a timed exercise. */
    val reps: Int,
    val start: Long,
    val end: Long,
    /** What the strap counted; null when it did not count this one. */
    val counted: Int? = null,
    /** The number came from the plan, not from the strap or the person. */
    val assumed: Boolean = false,
)

/** An exercise in the running workout. [weight] and [reps] are what the next set starts from. */
data class LiveItem(
    val exercise: String,
    val sets: Int,
    val low: Int,
    val high: Int,
    val rest: Int,
    val timed: Boolean,
    val weight: Double,
    val reps: Int,
)

enum class Phase { SET, REST, COMPLETE }

/**
 * A running workout. Every change returns a new value, so the screen, the notification and the saved copy always
 * agree, and undo is just the previous one.
 *
 * One double tap means one thing only: the set is done. During rest it means the next set is done too, because
 * people often start before the rest is over and nobody should have to look at a screen for that.
 */
data class Session(
    val id: String,
    val planId: String?,
    val name: String,
    val startedAt: Long,
    val items: List<LiveItem>,
    val done: List<LiveSet> = emptyList(),
    val current: Int = 0,
    val phase: Phase = Phase.SET,
    val phaseStart: Long = startedAt,
    val restEnd: Long = 0L,
    val restTotal: Int = 0,
) {
    val item: LiveItem? get() = items.getOrNull(current)
    fun doneIn(index: Int): Int = done.count { it.item == index }
    val setsDone: Int get() = done.size
    val setsPlanned: Int get() = items.indices.sumOf { maxOf(items[it].sets, doneIn(it)) }
    fun left(index: Int): Int = (items[index].sets - doneIn(index)).coerceAtLeast(0)
    val lastActivity: Long get() = maxOf(startedAt, done.lastOrNull()?.end ?: 0L, if (phase == Phase.SET) phaseStart else 0L)
    fun restLeftMs(now: Long): Long = (restEnd - now).coerceAtLeast(0L)

    /** A strap can report one double tap twice, and nobody does two sets five seconds apart. */
    fun acceptsTap(now: Long): Boolean =
        phase != Phase.COMPLETE && items.isNotEmpty() && now - (done.lastOrNull()?.end ?: 0L) >= TAP_GAP_MS

    fun setDone(now: Long): Session {
        val it = item ?: return this
        if (phase == Phase.COMPLETE) return this
        val start = if (phase == Phase.REST) minOf(restEnd, now) else phaseStart
        val reps = when {
            it.timed -> ((now - start) / 1000L).toInt().coerceIn(1, 3600)
            else -> it.reps
        }
        val set = LiveSet(current, it.weight, reps, start, now, assumed = !it.timed)
        val next = copy(done = done + set)
        val to = next.nextIndex()
        return if (to == null) {
            next.copy(phase = Phase.COMPLETE, phaseStart = now, restEnd = 0L, restTotal = 0)
        } else {
            next.copy(current = to, phase = Phase.REST, phaseStart = now, restEnd = now + it.rest * 1000L, restTotal = it.rest)
        }
    }

    /** Same exercise while it has sets left, then the first one that still does. */
    private fun nextIndex(): Int? = when {
        current in items.indices && left(current) > 0 -> current
        else -> ((current + 1 until items.size) + (0 until minOf(current, items.size))).firstOrNull { left(it) > 0 }
    }

    /** The rest ran out, or was skipped at [now]. */
    fun startSet(now: Long): Session =
        if (phase == Phase.REST) copy(phase = Phase.SET, phaseStart = now, restEnd = 0L, restTotal = 0) else this

    fun addRest(seconds: Int, now: Long): Session {
        if (phase != Phase.REST) return this
        val end = restEnd + seconds * 1000L
        return if (end <= now) startSet(now) else copy(restEnd = end, restTotal = (restTotal + seconds).coerceAtLeast(1))
    }

    fun setWeight(weight: Double): Session = editItem(current) { it.copy(weight = weight.coerceIn(0.0, 999.0)) }
    fun setReps(reps: Int): Session = editItem(current) { it.copy(reps = reps.coerceIn(0, 999)) }

    /** Corrects the set that was just done. The next one starts from the corrected number too. */
    fun correctLast(reps: Int? = null, weight: Double? = null): Session = correct(done.lastIndex, reps, weight)

    fun correct(index: Int, reps: Int? = null, weight: Double? = null): Session {
        val set = done.getOrNull(index) ?: return this
        val fixed = set.copy(
            reps = (reps ?: set.reps).coerceIn(0, 3600),
            weight = (weight ?: set.weight).coerceIn(0.0, 999.0),
            assumed = set.assumed && reps == null,
        )
        val changed = copy(done = done.toMutableList().also { it[index] = fixed })
        return if (weight == null) changed else changed.editItem(set.item) { it.copy(weight = fixed.weight) }
    }

    /** The strap's own count for a set that was filled in from the plan. */
    fun counted(index: Int, reps: Int): Session = done.getOrNull(index)?.let { set ->
        copy(done = done.toMutableList().also { it[index] = set.copy(reps = reps, counted = reps, assumed = false) })
    } ?: this

    /** Takes back the last set and goes back to doing it. */
    fun undo(now: Long): Session {
        val last = done.lastOrNull() ?: return this
        return copy(done = done.dropLast(1), current = last.item, phase = Phase.SET, phaseStart = minOf(last.start, now), restEnd = 0L, restTotal = 0)
    }

    fun goTo(index: Int, now: Long): Session {
        if (index !in items.indices) return this
        val more = if (left(index) == 0) editItem(index) { it.copy(sets = doneIn(index) + 1) } else this
        return more.copy(
            current = index,
            phase = if (phase == Phase.COMPLETE) Phase.SET else phase,
            phaseStart = if (phase == Phase.COMPLETE) now else phaseStart,
        )
    }

    fun changeSets(index: Int, by: Int, now: Long): Session {
        if (index !in items.indices) return this
        val wanted = (items[index].sets + by).coerceIn(maxOf(1, doneIn(index)), 20)
        val changed = editItem(index) { it.copy(sets = wanted) }
        return when {
            changed.phase == Phase.COMPLETE && changed.left(index) > 0 -> changed.copy(current = index, phase = Phase.SET, phaseStart = now)
            changed.phase != Phase.COMPLETE && changed.left(changed.current) == 0 ->
                changed.nextIndex()?.let { changed.copy(current = it) } ?: changed.copy(phase = Phase.COMPLETE, phaseStart = now, restEnd = 0L, restTotal = 0)
            else -> changed
        }
    }

    fun add(item: LiveItem, now: Long): Session {
        val more = copy(items = items + item)
        return if (phase == Phase.COMPLETE || items.isEmpty()) more.copy(current = more.items.lastIndex, phase = Phase.SET, phaseStart = now) else more
    }

    /** Swaps an exercise nobody has done a set of yet. */
    fun replace(index: Int, item: LiveItem): Session = if (doneIn(index) > 0) this else editItem(index) { item }

    private fun editItem(index: Int, change: (LiveItem) -> LiveItem): Session =
        if (index !in items.indices) this else copy(items = items.toMutableList().also { it[index] = change(it[index]) })

    val volume: Double get() = done.sumOf { if (items[it.item].timed) 0.0 else it.weight * it.reps }

    /** Average rest really taken between sets, seconds. */
    val averageRest: Int
        get() = done.zipWithNext { a, b -> (b.start - a.end) / 1000L }.filter { it in 1..1800 }.let { if (it.isEmpty()) 0 else it.average().toInt() }

    fun toJson(): String = JSONObject().apply {
        put("id", id); put("plan", planId ?: JSONObject.NULL); put("name", name); put("start", startedAt)
        put("cur", current); put("phase", phase.name); put("ps", phaseStart); put("re", restEnd); put("rt", restTotal)
        put("items", JSONArray(items.map {
            JSONObject().put("e", it.exercise).put("s", it.sets).put("l", it.low).put("h", it.high).put("r", it.rest)
                .put("t", it.timed).put("w", it.weight).put("n", it.reps)
        }))
        put("done", JSONArray(done.map {
            JSONObject().put("i", it.item).put("w", it.weight).put("n", it.reps).put("a", it.start).put("b", it.end)
                .put("c", it.counted ?: -1).put("g", it.assumed)
        }))
    }.toString()

    companion object {
        const val TAP_GAP_MS = 5_000L

        fun fromJson(text: String?): Session? = runCatching {
            val o = JSONObject(text ?: return null)
            val items = o.getJSONArray("items")
            val done = o.getJSONArray("done")
            Session(
                id = o.getString("id"),
                planId = if (o.isNull("plan")) null else o.getString("plan"),
                name = o.getString("name"),
                startedAt = o.getLong("start"),
                items = List(items.length()) { i ->
                    items.getJSONObject(i).run {
                        LiveItem(getString("e"), getInt("s"), getInt("l"), getInt("h"), getInt("r"), getBoolean("t"), getDouble("w"), getInt("n"))
                    }
                },
                done = List(done.length()) { i ->
                    done.getJSONObject(i).run {
                        LiveSet(getInt("i"), getDouble("w"), getInt("n"), getLong("a"), getLong("b"), getInt("c").takeIf { it >= 0 }, getBoolean("g"))
                    }
                },
                current = o.getInt("cur"),
                phase = Phase.valueOf(o.getString("phase")),
                phaseStart = o.getLong("ps"),
                restEnd = o.getLong("re"),
                restTotal = o.getInt("rt"),
            )
        }.getOrNull()
    }
}
