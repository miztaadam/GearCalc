package com.example.dosagecalculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Kit maths, with a fixed clock and time zone so dates are exact. */
class HghKitTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(year, month, day, hour, 0)
        }.timeInMillis

    /** Wednesday 4 November 2026, midday. */
    private val now = at(2026, Calendar.NOVEMBER, 4)
    private val kit = HghKit(id = "k", name = "Kit", startedAtMillis = now, dailyDoseIu = 2.0)

    private fun dose(day: Int, iu: Double = 2.0, kitId: String? = "k") =
        InjectionEntry("e$day-$iu", at(2026, Calendar.NOVEMBER, day), HGH_COMPOUND, trimNumber(iu), "IU", "", kitId = kitId)

    private fun daysBetween(from: Long, to: Long) = Math.round((to - from) / 86_400_000.0)

    @Test
    fun usageComesFromTheKitsLogEntries() {
        val entries = (1..5).map { dose(it) } + dose(6, kitId = null) + dose(7, kitId = "other")
        val status = kitStatus(kit, entries, utc)
        assertEquals(10.0, status.usedIu, 1e-9)
        assertEquals(1, status.completedVials)
        assertEquals(0.0, status.currentVialUsedIu, 1e-9)
        assertEquals(90.0, status.remainingIu, 1e-9)
        assertEquals(2, status.activeVialNumber)
        assertTrue(status.isDosed("2026-11-03"))
        assertFalse("untagged doses don't count", status.isDosed("2026-11-06"))
    }

    @Test
    fun eachDayKeepsTheDoseItWasLoggedWith() {
        val status = kitStatus(kit, listOf(dose(1, 2.0), dose(2, 2.0), dose(3, 4.0)), utc)
        // 2 + 2 + 4, not 3 x the current daily dose.
        assertEquals(8.0, status.usedIu, 1e-9)
        assertEquals(4.0, status.doseByDay["2026-11-03"]!!, 1e-9)
    }

    @Test
    fun fractionalDosesFillAVialExactly() {
        val entries = (1..100).map { i ->
            InjectionEntry("e$i", now - i * 3_600_000L, HGH_COMPOUND, "0.1", "IU", "", kitId = "k")
        }
        val status = kitStatus(kit, entries, utc)
        assertEquals(1, status.completedVials)
        assertEquals(0.0, status.currentVialUsedIu, 1e-6)
    }

    @Test
    fun aFinishedKitReportsItself() {
        val small = kit.copy(totalVials = 1, vialCapacityIu = 4.0)
        val status = kitStatus(small, listOf(dose(1), dose(2), dose(3)), utc)
        assertTrue(status.isFinished)
        assertEquals(4.0, status.usedIu, 1e-9)
        assertNull(projectedFinishDay(status, now, utc))
    }

    @Test
    fun projectedFinishCountsTheLastDoseDay() {
        // 100 IU at 2 IU a day is 50 doses: today plus 49 more days.
        val finish = projectedFinishDay(kitStatus(kit, emptyList(), utc), now, utc)!!
        assertEquals(49L, daysBetween(startOfDay(now, utc), finish))
    }

    @Test
    fun todaysLoggedDoseMovesTheProjectionToTomorrow() {
        val status = kitStatus(kit.copy(totalVials = 1, vialCapacityIu = 6.0), listOf(dose(4)), utc)
        // 4 IU left at 2 IU is 2 doses: tomorrow and the day after.
        assertEquals(at(2026, Calendar.NOVEMBER, 6, 0), projectedFinishDay(status, now, utc))
    }

    @Test
    fun projectedFinishIsNotCappedAtAYear() {
        // 400 weekday doses is 80 weeks.
        val slow = kit.copy(dailyDoseIu = 0.25, cadence = HghCadence.FIVE_TWO)
        val finish = projectedFinishDay(kitStatus(slow, emptyList(), utc), now, utc)!!
        val days = daysBetween(startOfDay(now, utc), finish)
        assertTrue("finish is $days days out", days in 555L..562L)
        assertFalse("the last dose falls on a weekday", isRestDay(HghCadence.FIVE_TWO, finish, utc))
    }

    @Test
    fun checkOffStripMarksRestAndFutureDays() {
        val days = kitDays(HghCadence.FIVE_TWO, now, timeZone = utc)
        assertEquals(14, days.size)
        assertEquals("2026-11-02", days.first().isoDate)
        assertEquals(listOf("2026-11-07", "2026-11-08", "2026-11-14", "2026-11-15"), days.filter { it.isRest }.map { it.isoDate })
        assertEquals("2026-11-05", days.first { it.isFuture }.isoDate)
    }

    @Test
    fun tickedDaysAreLoggedNowOrAtNine() {
        val today = startOfDay(now, utc)
        assertEquals(now, kitDoseTime(today, now, utc))
        assertEquals(at(2026, Calendar.NOVEMBER, 3, 9), kitDoseTime(addDays(today, -1, utc), now, utc))
    }

    @Test
    fun somatropinIsRecognisedByName() {
        assertTrue(isSomatropin("HGH (Somatropin)"))
        assertTrue(isSomatropin("hgh"))
        assertFalse(isSomatropin("BPC-157"))
    }

    // Migration from the single, self-contained kit

    @Test
    fun legacyKitBecomesLogEntries() {
        val legacy = """{"id":"default_hgh_kit","name":"10 × 10 IU HGH Kit","totalVials":10,"vialCapacityIu":10,
            "dailyDoseIu":3,"cadence":"FIVE_TWO","doseLog":{"2026-11-02":2,"2026-11-03":3}}"""
        val migrated = migrateLegacyKit(legacy, emptyList(), emptyList(), utc)
        val kit = migrated.kits.single()
        assertEquals(HghCadence.FIVE_TWO, kit.cadence)
        assertEquals(3.0, kit.dailyDoseIu, 1e-9)
        assertEquals(2, migrated.log.size)
        assertEquals(at(2026, Calendar.NOVEMBER, 3, 9), migrated.log.first().takenAtMillis)
        assertEquals(5.0, kitStatus(kit, migrated.log, utc).usedIu, 1e-9)

        val again = migrateLegacyKit(legacy, migrated.kits, migrated.log, utc)
        assertEquals("running twice adds nothing", migrated, again)
    }

    @Test
    fun oldestKitFormatUsesTheDailyDose() {
        val legacy = """{"dailyDoseIu":2.5,"completedDates":["2026-11-01","2026-11-02"]}"""
        val migrated = migrateLegacyKit(legacy, emptyList(), emptyList(), utc)
        assertEquals(5.0, kitStatus(migrated.kits.single(), migrated.log, utc).usedIu, 1e-9)
    }

    @Test
    fun unreadableLegacyKitChangesNothing() {
        val log = listOf(dose(1))
        assertEquals(KitMigration(emptyList(), log), migrateLegacyKit("not json", emptyList(), log, utc))
    }
}
