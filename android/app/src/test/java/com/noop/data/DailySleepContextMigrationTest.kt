package com.noop.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** v41 -> v42: the need and regularity a night's Rest was scored with travel on its own row. */
class DailySleepContextMigrationTest {

    @Test
    fun migrationIsTwoNullableAdditiveColumns() {
        assertEquals(
            listOf(
                "ALTER TABLE `dailyMetric` ADD COLUMN `sleepNeedMin` REAL",
                "ALTER TABLE `dailyMetric` ADD COLUMN `sleepRegularity` REAL",
            ),
            WhoopDatabase.DAILY_SLEEP_CONTEXT_MIGRATION_SQL,
        )
        assertEquals(41, WhoopDatabase.MIGRATION_41_42.startVersion)
        assertEquals(42, WhoopDatabase.MIGRATION_41_42.endVersion)
    }

    @Test
    fun contextFollowsTheSleepItDescribes() {
        val hollow = DailyMetric(deviceId = "a", day = "2026-10-01", steps = 10)
        val night = DailyMetric(deviceId = "b", day = "2026-10-01", totalSleepMin = 400.0, sleepNeedMin = 510.0, sleepRegularity = 0.8)
        val folded = WhoopRepository.coalesceDay(hollow, night)
        assertEquals(510.0, folded.sleepNeedMin!!, 0.0)
        assertEquals(0.8, folded.sleepRegularity!!, 0.0)
        assertEquals(510.0, WhoopRepository.mergeDaily(listOf(hollow), listOf(night)).single().sleepNeedMin!!, 0.0)
    }
}
