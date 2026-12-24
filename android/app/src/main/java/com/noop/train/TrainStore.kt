package com.noop.train

import com.noop.data.LiftDao
import com.noop.data.LiftMuscle
import com.noop.data.LiftProgramItemRow
import com.noop.data.LiftProgramRow
import com.noop.data.LiftSessionRow
import com.noop.data.LiftSetEntity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalDate
import java.util.UUID

/**
 * Plans, finished workouts and choices of the Training tab, in the strength tables of the database, so they are
 * part of every backup. The choices live in one archived plan row, because those tables have no place for them.
 */
class TrainStore(private val dao: LiftDao) {
    private val _data = MutableStateFlow(TrainData())
    val data: StateFlow<TrainData> = _data.asStateFlow()
    private val writing = Mutex()

    suspend fun load() = writing.withLock {
        val programs = dao.programs(DEVICE)
        val items = dao.programItems(DEVICE).groupBy { it.programId }
        val sets = dao.sets(DEVICE).groupBy { it.sessionId }
        _data.value = TrainData(
            plans = programs.filter { !it.archived && it.id != SETTINGS_ID }.sortedBy { it.createdAt }.map { p ->
                Plan(p.id, p.name, items[p.id].orEmpty().sortedBy { it.ord }.map { PlanItem(it.exercise, it.targetSets ?: 3, it.targetRepsLow ?: 8, it.targetRepsHigh ?: 12, it.restSec ?: 90) }, p.updatedAt)
            },
            workouts = dao.sessions(DEVICE).filter { it.endTs != null }.map { s ->
                DoneWorkout(
                    s.id, s.programId, s.programName.orEmpty(), s.startTs, s.endTs ?: s.startTs,
                    sets[s.id].orEmpty().map { DoneSet(it.exercise, it.setIndex, it.weightKg ?: 0.0, it.reps ?: 0, it.startTs ?: 0, it.endTs ?: 0, it.restSec) },
                )
            },
            settings = TrainSettings.fromJson(programs.firstOrNull { it.id == SETTINGS_ID }?.note),
            ready = true,
        )
        Exercises.own = _data.value.settings.own
    }

    suspend fun changeSettings(change: (TrainSettings) -> TrainSettings) {
        _data.update { it.copy(settings = change(it.settings)) }
        Exercises.own = _data.value.settings.own
        writing.withLock {
            val now = seconds()
            dao.putProgram(LiftProgramRow(SETTINGS_ID, DEVICE, "", _data.value.settings.toJson(), now, now, archived = true))
        }
    }

    suspend fun savePlans(plans: List<Plan>) = writing.withLock {
        val now = seconds()
        val stamped = plans.mapIndexed { i, p -> p.copy(updatedAt = now + i) }
        stamped.forEach { p ->
            dao.saveProgram(
                LiftProgramRow(p.id, DEVICE, p.name, null, createdAt(p, now), p.updatedAt),
                p.items.mapIndexed { i, it ->
                    LiftProgramItemRow("${p.id}:$i", DEVICE, p.id, i, it.exercise, it.sets, it.low, it.high, restSec = it.rest)
                },
            )
        }
        _data.update { d ->
            val new = stamped.associateBy { it.id }
            d.copy(plans = d.plans.map { new[it.id] ?: it } + stamped.filter { s -> d.plans.none { it.id == s.id } })
        }
    }

    /** New plans keep the order they were made in; an edited one keeps its place. */
    private suspend fun createdAt(plan: Plan, now: Long): Long {
        val rows = dao.programs(DEVICE)
        return rows.firstOrNull { it.id == plan.id }?.createdAt ?: maxOf(now, (rows.filter { it.id != SETTINGS_ID }.maxOfOrNull { it.createdAt } ?: 0L) + 1)
    }

    /** Archived, not erased: finished workouts still point at it. */
    suspend fun deletePlan(id: String) = writing.withLock {
        dao.programs(DEVICE).firstOrNull { it.id == id }?.let { dao.putProgram(it.copy(archived = true)) }
        _data.update { d -> d.copy(plans = d.plans.filterNot { it.id == id }) }
    }

    suspend fun saveWorkout(w: DoneWorkout, sport: String, catalog: Exercises.Catalog?) = writing.withLock {
        dao.saveSession(
            LiftSessionRow(w.id, DEVICE, w.start, w.end, sport, w.planId, w.name),
            w.sets.mapIndexed { i, s ->
                val e = catalog?.get(s.exercise)
                LiftSetEntity(
                    "${w.id}:$i", DEVICE, w.id, i, s.exercise,
                    primaryMuscle = e?.primary?.firstNotNullOfOrNull { it.stored }?.name,
                    secondaryMuscles = e?.secondary?.mapNotNull { it.stored }?.distinct()?.let(LiftMuscle::encodeList),
                    setIndex = s.index, weightKg = s.weight, reps = s.reps, startTs = s.start, endTs = s.end, restSec = s.rest,
                )
            },
        )
        _data.update { d -> d.copy(workouts = (d.workouts.filterNot { it.id == w.id } + w).sortedByDescending { it.start }) }
    }

    /** New times for the workout that began at [start], so its Effort is still found by its start. */
    suspend fun moveWorkout(start: Long, newStart: Long, newEnd: Long) = writing.withLock {
        val w = _data.value.workouts.firstOrNull { it.start == start } ?: return@withLock
        val row = dao.sessions(DEVICE).firstOrNull { it.id == w.id } ?: return@withLock
        dao.putSession(row.copy(startTs = newStart, endTs = newEnd))
        _data.update { d -> d.copy(workouts = d.workouts.map { if (it.id == w.id) it.copy(start = newStart, end = newEnd) else it }.sortedByDescending { it.start }) }
    }

    suspend fun deleteWorkout(id: String) = writing.withLock {
        dao.deleteSession(id)
        _data.update { d -> d.copy(workouts = d.workouts.filterNot { it.id == id }) }
    }

    suspend fun markDay(day: LocalDate, mark: DayMark?) = changeSettings { s ->
        s.copy(dates = if (mark == null) s.dates - day else s.dates + (day to mark))
    }

    /** Marks the same weekday of every week, and drops a one-off mark on [day] that would hide it. */
    suspend fun markWeekday(day: LocalDate, mark: DayMark?) = changeSettings { s ->
        s.copy(week = s.week.toMutableList().also { it[day.dayOfWeek.value - 1] = mark }, dates = s.dates - day)
    }

    companion object {
        /** Not a strap: training belongs to the person, and stays when the strap changes. */
        const val DEVICE = "tup-train"
        const val SETTINGS_ID = "tup.train.settings"
        fun newId(): String = UUID.randomUUID().toString()
        private fun seconds() = System.currentTimeMillis() / 1000L
    }
}
