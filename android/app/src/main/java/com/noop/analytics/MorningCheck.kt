package com.noop.analytics

import com.noop.data.JournalEntry
import com.noop.data.SleepSession
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The questions asked once on waking: whether it is time to ask, which night they sit under, and the answers
 * they open with. Pure rules; reading the store and drawing are the callers'.
 *
 * A night is shown as found unless there is a reason to doubt it. Then the same page asks for its times, filled
 * in already, so that a night the strap could not close is still right after one tap.
 */
object MorningCheck {

    /** Journal keys, in the order asked. They are data and never translated. */
    val questions: List<String> = listOf(
        "Did you eat close to bedtime?",
        "Did you drink any alcohol?",
        "Did you have caffeine late in the day?",
        "Did you view a screen in bed?",
        "Did you feel stressed?",
    )

    /** [asleepMin] is time asleep, so it can be shorter than the span. [doubtful] asks for the times; [found] is false for the usual times. */
    data class Night(val start: Long, val end: Long, val asleepMin: Double, val doubtful: Boolean, val blocks: List<SleepSession>, val found: Boolean = true)

    /** The usual bedtime and wake time in minutes of the day. */
    data class Usual(val bed: Int, val wake: Int)

    /** What the strap has said so far. [heart] is every moment with heart rate since yesterday evening. */
    data class Strap(val heart: List<Long>, val lastSyncAt: Long?, val pendingSync: Boolean)

    private const val HOUR = 3_600L
    private const val MAIN_NIGHT = 3 * HOUR
    private const val ASK_WITHIN = 12 * HOUR

    /** Opening the app this long before the usual wake time is a glance in the middle of the night. */
    private const val EARLY = 5 * HOUR / 2
    private const val FULL_NIGHT = 6 * HOUR

    /** A sync this fresh came with the person already up and holding the phone. */
    private const val FRESH_SYNC = 20 * 60L
    private const val NIGHT_CLOSED = 30 * 60L

    /** With no night found, the page waits this long past the usual wake time, and gives up after [LATEST_GUESS]. */
    private const val EARLIEST_GUESS = 45 * 60L
    private const val LATEST_GUESS = 6 * HOUR

    private fun span(s: SleepSession) = s.endTs - s.effectiveStartTs

    private fun median(v: List<Int>) = v.sorted()[v.size / 2]

    /** Learned from the last two weeks of main nights before [today]; 23:00 to 7:00 until there are three. */
    fun usual(sessions: List<SleepSession>, today: LocalDate, zone: ZoneId): Usual {
        fun at(ts: Long) = Instant.ofEpochSecond(ts).atZone(zone)
        val nights = sessions.filter { span(it) >= MAIN_NIGHT }
            .groupBy { at(it.endTs).toLocalDate() }
            .filterKeys { it < today && it >= today.minusDays(14) }
            .values.map { blocks -> blocks.minOf { it.effectiveStartTs } to blocks.maxOf { it.endTs } }
        if (nights.size < 3) return Usual(23 * 60, 7 * 60)
        fun minute(ts: Long) = at(ts).let { it.hour * 60 + it.minute }
        // Counted from noon, so half past midnight is later than eleven, not earlier.
        val bed = median(nights.map { (minute(it.first) + 720) % 1_440 })
        return Usual((bed + 720) % 1_440, median(nights.map { minute(it.second) }))
    }

    /**
     * The night to ask about at [now], or null while it is not time: nobody is up yet, the strap is still
     * sending the night, or it is too late in the day. [midsleep] is the learned middle of the sleep.
     */
    fun night(sessions: List<SleepSession>, strap: Strap, now: Long, zone: ZoneId, midsleep: Long?): Night? {
        val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
        val usual = usual(sessions, today, zone)
        val wakeAt = today.atStartOfDay(zone).toEpochSecond() + usual.wake * 60L
        val offset = zone.rules.getOffset(Instant.ofEpochSecond(now)).totalSeconds.toLong()
        val mine = sessions
            .filter { span(it) > 0 && it.endTs <= now + 60 && Instant.ofEpochSecond(it.endTs).atZone(zone).toLocalDate() == today }
            .sortedBy { it.effectiveStartTs }
        val blocks = SleepStageTotals.mainNightGroupIndices(
            mine.map { SleepStageTotals.NightBlock(it.effectiveStartTs, it.endTs) }, offset, midsleep,
        ).orEmpty().map { mine[it] }
        val start = blocks.minOfOrNull { it.effectiveStartTs }
        val end = blocks.maxOfOrNull { it.endTs }
        if (start != null && end != null && end - start >= MAIN_NIGHT) {
            val up = end - start >= FULL_NIGHT || now >= wakeAt - EARLY
            if (!up || now - end > ASK_WITHIN || !closed(end, strap, now)) return null
            return Night(start, end, asleep(blocks, start, end), doubtful(blocks, start, end, strap.heart, usual, zone), blocks)
        }
        return guessed(sessions, strap, now, wakeAt, usual, zone)
    }

    /** Has the strap handed over everything up to the waking? */
    private fun closed(end: Long, strap: Strap, now: Long): Boolean {
        if (strap.pendingSync) return false
        val sync = strap.lastSyncAt ?: 0L
        if (sync >= end + NIGHT_CLOSED || (sync >= end && now - sync <= FRESH_SYNC)) return true
        return strap.heart.any { it >= end + NIGHT_CLOSED && it <= end + 2 * NIGHT_CLOSED }
    }

    /** No night although it is well into the morning: the usual times, to be confirmed. */
    private fun guessed(sessions: List<SleepSession>, strap: Strap, now: Long, wakeAt: Long, usual: Usual, zone: ZoneId): Night? {
        if (now < wakeAt + EARLIEST_GUESS || now > wakeAt + LATEST_GUESS) return null
        if (strap.pendingSync || (strap.lastSyncAt ?: 0L) < wakeAt) return null
        // Someone who just installed the app, or has not worn the strap for days, has no night to confirm.
        val wearing = strap.heart.any { it < wakeAt } || sessions.any { it.endTs > wakeAt - 3 * 24 * HOUR && span(it) >= MAIN_NIGHT }
        if (!wearing) return null
        val length = Math.floorMod(usual.wake - usual.bed, 1_440).takeIf { it in 180..840 } ?: 480
        val start = wakeAt - length * 60L
        return Night(start, wakeAt, length.toDouble(), true, overlapping(sessions, start, wakeAt), found = false)
    }

    /** Sleep already stored inside a window: a correction moves these instead of adding a second night. */
    fun overlapping(sessions: List<SleepSession>, start: Long, end: Long): List<SleepSession> =
        sessions.filter { it.endTs > start && it.effectiveStartTs < end }

    private fun asleep(blocks: List<SleepSession>, start: Long, end: Long): Double {
        val stages = blocks.map { SleepStageTotals.minutes(it.stagesJSON)?.asleep ?: 0.0 }.sum()
        return if (stages >= 60) minOf(stages, (end - start) / 60.0) else (end - start) / 60.0
    }

    /**
     * Too short or too long, less than half of its hours with any heart rate (the phone was far, so lying still
     * and sleeping look alike), or much earlier than usual with nothing but stillness to say so. Times already
     * corrected by hand are never questioned.
     */
    private fun doubtful(blocks: List<SleepSession>, start: Long, end: Long, heart: List<Long>, usual: Usual, zone: ZoneId): Boolean {
        if (blocks.any { it.userEdited }) return false
        if (end - start < 4 * HOUR || end - start > 11 * HOUR) return true
        val hours = ((end - start) / HOUR).toInt()
        val covered = heart.filter { it in start until end }.mapTo(HashSet()) { (it - start) / HOUR }
        if (covered.count { it < hours } * 2 < hours) return true
        val local = Instant.ofEpochSecond(start).atZone(zone).let { it.hour * 60 + it.minute }
        val early = Math.floorMod(usual.bed - local, 1_440)
        return early in 90..720 && 0L !in covered && 1L !in covered
    }

    /** The answer each question had the last time, and the day those are from; No where it was never asked. */
    data class Answers(val yes: List<Boolean>, val from: String?)

    fun answers(entries: List<JournalEntry>, today: String): Answers {
        val before = entries.filter { it.day < today && it.question in questions }
        val last = before.groupBy { it.question }.mapValues { (_, rows) -> rows.maxBy { it.day } }
        return Answers(questions.map { last[it]?.answeredYes ?: false }, before.maxOfOrNull { it.day })
    }

    // MARK: - What the answers show

    /** Days on each side before an effect is named, and how far back they count: WHOOP's own rule. */
    const val DAYS_EACH_SIDE = 5
    const val LOOK_BACK_DAYS = 90L

    /** The mean on Yes days, the mean on No days and their difference; null until both sides have enough. */
    data class Habit(val question: String, val yes: Int, val no: Int, val withIt: Double?, val withoutIt: Double?) {
        val delta: Double? get() = if (withIt != null && withoutIt != null) withIt - withoutIt else null
        val missingYes get() = (DAYS_EACH_SIDE - yes).coerceAtLeast(0)
        val missingNo get() = (DAYS_EACH_SIDE - no).coerceAtLeast(0)
    }

    /**
     * Every question of the morning plus anything else answered in the journal, strongest effect first and
     * then the ones closest to having one. Only days that have a value in [outcome] count, on both sides.
     */
    fun habits(entries: List<JournalEntry>, outcome: Map<String, Double>, today: LocalDate): List<Habit> {
        val from = today.minusDays(LOOK_BACK_DAYS - 1).toString()
        val recent = entries.filter { it.day >= from && it.day <= today.toString() && it.day in outcome }
        val names = questions + recent.map { it.question }.filter { it !in questions }.distinct().sorted()
        return names.map { q ->
            val (yes, no) = recent.filter { it.question == q }.distinctBy { it.day }.partition { it.answeredYes }
            val enough = yes.size >= DAYS_EACH_SIDE && no.size >= DAYS_EACH_SIDE
            fun mean(rows: List<JournalEntry>) = rows.map { outcome.getValue(it.day) }.average()
            Habit(q, yes.size, no.size, if (enough) mean(yes) else null, if (enough) mean(no) else null)
        }.sortedWith(
            compareByDescending<Habit> { it.delta?.let { d -> kotlin.math.abs(d) } ?: -1.0 }.thenBy { it.missingYes + it.missingNo },
        )
    }
}
