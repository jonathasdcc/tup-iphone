package com.noop.analytics

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.noop.data.DeviceRegistry
import com.noop.data.GravityRow
import com.noop.data.PairedDeviceRow
import com.noop.data.StreamBatch
import com.noop.data.WhoopDatabase
import com.noop.data.WhoopRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The scoring pass over a night with motion and not one heartbeat, and over a night confirmed by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class MotionOnlyNightTest {
    private val strap = "strap-4"
    private val db = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext, WhoopDatabase::class.java,
    ).allowMainThreadQueries().build()
    private val repo = WhoopRepository(db.whoopDao())
    private val registry = DeviceRegistry(db.whoopDao(), object : DeviceRegistry.Transactor {
        override suspend fun <R> run(block: suspend () -> R): R = block()
    })
    private val zone = java.util.TimeZone.getDefault().getOffset(1_780_272_000_000L) / 1000L
    private val midnight = 1_780_272_000L - zone
    private val day = AnalyticsEngine.dayString(midnight + 7 * 3_600L, zone)

    @After fun close() = db.close()

    private suspend fun pair() = db.whoopDao().upsertPairedDevice(
        PairedDeviceRow(strap, "WHOOP", "4.0", null, sourceKind = "liveBLE", capabilities = "hr,hrv,sleep", status = "active", addedAt = 1, lastSeenAt = 1),
    )

    private suspend fun score() = IntelligenceEngine.analyzeRecent(
        repo, UserProfile(age = 30.0), importedDeviceId = "my-whoop", nowSeconds = midnight + 11 * 3_600L,
        ownerSource = RegistryDayOwnerSource(registry),
    )

    private suspend fun motion() {
        val r = Random(3)
        val bed = midnight - 1_800
        val wake = midnight + 7 * 3_600L
        var a = 0.4
        val rows = (midnight - 6 * 3_600L until midnight + 11 * 3_600L).map { t ->
            val asleep = t in bed until wake
            if (asleep && t % 1_500 == 0L) a = r.nextDouble() * 3
            val n = if (!asleep || t % 1_500 < 50) 0.12 else 0.002
            GravityRow(t, sin(a) * 0.8 + r.nextDouble(-n, n), 0.5 + r.nextDouble(-n, n), cos(a) * 0.8 + r.nextDouble(-n, n))
        }
        repo.insert(StreamBatch(gravity = rows), strap)
    }

    @Test fun `motion alone gives the day its sleep and no recovery`() = runBlocking {
        pair(); motion(); score()
        val row = repo.daysMerged(strap).single { it.day == day }
        assertTrue("slept ${row.totalSleepMin}", row.totalSleepMin!! in 360.0..460.0)
        assertNull(row.recovery)
    }

    @Test fun `a confirmed night takes the times given and survives the next pass`() = runBlocking {
        pair(); motion(); score()
        val from = midnight - 3_600
        val to = midnight + 6 * 3_600L
        repo.updateSleepGroupTimes(MorningCheck.overlapping(repo.allSleepSessionsUnion(strap, 4000), from, to), from, to)
        score()
        val s = repo.allSleepSessionsUnion(strap, 4000).single()
        assertEquals(from to to, s.effectiveStartTs to s.endTs)
        assertTrue(repo.daysMerged(strap).single { it.day == day }.totalSleepMin!! <= 420.0)
    }

    @Test fun `a night nobody recorded counts as sleep once confirmed`() = runBlocking {
        pair()
        repo.addManualNap(strap, midnight - 3_600, midnight + 7 * 3_600L, asleep = true)
        score()
        val s = repo.allSleepSessionsUnion(strap, 4000).single()
        assertEquals(480.0, SleepStageTotals.minutes(s.stagesJSON)!!.asleep, 0.1)
    }
}
