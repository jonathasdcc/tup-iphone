package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.HrSample
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import com.noop.data.WorkoutRow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A workout saved with the app closed for most of it is completed by the strap's history. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class WorkoutHistoryFillTest {
    private val id = "my-whoop"
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())
    private val start = 1_780_322_400L
    private val end = start + 3_600L

    @After fun close() { db.close(); IntelligenceEngine.workoutsAwaitingHistory = { emptySet() } }

    private suspend fun pass(awaiting: Set<Long>): WorkoutRow {
        IntelligenceEngine.workoutsAwaitingHistory = { awaiting }
        IntelligenceEngine.analyzeRecent(
            repo, UserProfile(age = 30.0), maxDays = 2, importedDeviceId = id, nowSeconds = end + 3_600L,
        )
        return repo.workouts(id, start - 1, end + 1).single { it.source == "manual" }
    }

    @Test fun theMissingMiddleOfAWorkoutIsScoredWhenTheHistoryArrives() = runBlocking {
        // Ten minutes seen live, scored as such; the other fifty come from the strap.
        repo.upsertWorkouts(listOf(WorkoutRow(
            deviceId = id, startTs = start, endTs = end, sport = "Running", source = "manual",
            durationS = 3_600.0, energyKcal = 90.0, avgHr = 120, maxHr = 130, strain = 5.0,
        )))
        repo.insertHr((start - 7_200 until start).map { HrSample(id, it, 60) })   // a calm morning before it
        repo.insertHr((start..end).map { HrSample(id, it, 150) })
        assertEquals("not marked: left alone", 90.0, pass(emptySet()).energyKcal!!, 0.0)
        val filled = pass(setOf(start))
        assertTrue("${filled.energyKcal}", filled.energyKcal!! > 300.0)
        assertTrue(filled.strain!! > 5.0)
        assertEquals(150, filled.avgHr)
        assertEquals("a second pass changes nothing", filled, pass(setOf(start)))
    }
}
