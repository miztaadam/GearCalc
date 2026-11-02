package com.example.dosagecalculator

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class ScheduleTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val daily = "Daily (ED)"
    private val twiceWeekly = "Twice Weekly (2x/wk)"

    private fun at(day: Int, hour: Int = 9): Long = Calendar.getInstance(utc).apply {
        clear()
        set(2026, Calendar.MARCH, day, hour, 0)
    }.timeInMillis

    private fun reminder(frequency: String = daily, cycleWeeks: Double? = null) =
        ReminderRecord("r", "BPC-157", frequency, at(1), true, cycleWeeks = cycleWeeks)

    private fun entry(takenAt: Long, compound: String = "BPC-157", reminderId: String? = null) =
        InjectionEntry(takenAt.toString(), takenAt, compound, "250", "mcg", "", reminderId = reminderId)

    private fun statuses(reminder: ReminderRecord, entries: List<InjectionEntry>, now: Long) =
        scheduledDoses(reminder, entries, at(1, 0), at(6, 0), now, utc).map { it.status }

    @Test
    fun statusesFollowTheLogAndToday() {
        val result = statuses(reminder(), listOf(entry(at(1)), entry(at(3))), now = at(4, 12))
        assertEquals(
            listOf(
                DoseStatus.TAKEN,
                DoseStatus.MISSED,
                DoseStatus.TAKEN,
                DoseStatus.DUE,
                DoseStatus.UPCOMING
            ),
            result
        )
    }

    @Test
    fun earlyDoseOnTheSameDayCountsAsTaken() {
        val result = statuses(reminder(), listOf(entry(at(1, 7))), now = at(1, 8))
        assertEquals(DoseStatus.TAKEN, result.first())
    }

    @Test
    fun lateDoseBeforeTheNextOneIsNotMissed() {
        // Twice weekly doses fall on days 1 and 4, so day 3 still counts for the first.
        val result = scheduledDoses(
            reminder(twiceWeekly),
            listOf(entry(at(3))),
            at(1, 0),
            at(2, 0),
            now = at(5),
            timeZone = utc
        )
        assertEquals(DoseStatus.TAKEN, result.single().status)
    }

    @Test
    fun doseStaysDueUntilTheNextOneStarts() {
        val result = scheduledDoses(reminder(twiceWeekly), emptyList(), at(1, 0), at(2, 0), at(3), utc)
        assertEquals(DoseStatus.DUE, result.single().status)
    }

    @Test
    fun linkedEntryMatchesEvenWithADifferentName() {
        val linked = entry(at(1), compound = "A + B", reminderId = "r")
        assertTrue(linked.matches(reminder()))
        assertFalse(entry(at(1), compound = "Other").matches(reminder()))
    }

    @Test
    fun scheduleStopsAtTheEndOfTheCycle() {
        val oneWeek = reminder(cycleWeeks = 1.0)
        assertEquals(7, oneWeek.totalDoses())
        val doses = scheduledDoses(oneWeek, emptyList(), at(1, 0), at(30, 0), at(1), utc)
        assertEquals(7, doses.size)
    }

    @Test
    fun noRemindersFireAfterTheCycleEnds() {
        assertNull(nextOccurrence(at(1), 7.0, at(20), utc, maxOccurrences = 7))
        assertEquals(at(7), nextOccurrence(at(1), 7.0, at(6, 12), utc, maxOccurrences = 7))
    }

    @Test
    fun cycleProgressCountsTakenAndMissed() {
        val progress = cycleProgress(
            reminder(cycleWeeks = 1.0),
            listOf(entry(at(1)), entry(at(3))),
            now = at(4, 12),
            timeZone = utc
        )
        assertEquals(CycleProgress(taken = 2, missed = 1, total = 7), progress)
        assertNull(cycleProgress(reminder(), emptyList(), at(4), utc))
    }

    @Test
    fun monthGridStartsOnTheRightWeekday() {
        // March 2026 starts on a Sunday.
        val sundayFirst = monthWeeks(2026, Calendar.MARCH, Calendar.SUNDAY, utc)
        assertEquals(1, sundayFirst[0][0])
        val mondayFirst = monthWeeks(2026, Calendar.MARCH, Calendar.MONDAY, utc)
        assertEquals(1, mondayFirst[0][6])
        assertNull(mondayFirst[0][5])
        assertTrue(mondayFirst.all { it.size == 7 })
        assertEquals(31, mondayFirst.flatten().filterNotNull().size)
    }

    @Test
    fun changingTheDateKeepsTheTime() {
        assertEquals(at(5, 21), withDate(at(1, 21), at(5, 3), utc))
        assertEquals(at(1, 21), withTime(at(1, 3), 21, 0, utc))
    }

    private val vial = VialRecord("v", "BPC-157", 2.0, 1.0, 0L)

    private fun draw(ml: Double, takenAt: Long = at(1)) = InjectionEntry(
        ml.toString(), takenAt, "BPC-157", "250", "mcg", "", vialId = "v", volumeMl = ml
    )

    @Test
    fun noForecastBeforeTheFirstLoggedDraw() {
        assertNull(forecastVial(vial, emptyList(), emptyList(), at(1), utc))
    }

    @Test
    fun forecastWithoutAScheduleHasNoDate() {
        val forecast = forecastVial(vial, emptyList(), listOf(draw(0.1)), at(1), utc)!!
        assertEquals(10, forecast.dosesLeft)
        assertNull(forecast.runOutMillis)
        assertFalse(forecast.isLow)
    }

    @Test
    fun forecastUsesTheSchedule() {
        val forecast = forecastVial(vial, listOf(reminder()), listOf(draw(0.1)), at(1), utc)!!
        assertEquals(at(11), forecast.runOutMillis)
    }

    @Test
    fun lowStockWithinAWeekOrTwoDoses() {
        val fewDoses = vial.copy(remainingMl = 0.2)
        assertTrue(forecastVial(fewDoses, emptyList(), listOf(draw(0.1)), at(1), utc)!!.isLow)
        val thisWeek = vial.copy(remainingMl = 0.6)
        assertTrue(forecastVial(thisWeek, listOf(reminder()), listOf(draw(0.1)), at(1), utc)!!.isLow)
    }

    @Test
    fun pausedRemindersDoNotDriveTheForecast() {
        val paused = reminder().copy(enabled = false)
        assertNull(reminderForVial(vial, listOf(paused), emptyList()))
    }

    @Test
    fun discardDateBeforeRunOutIsFlagged() {
        val discarding = vial.copy(discardAtMillis = at(5))
        val forecast = forecastVial(discarding, listOf(reminder()), listOf(draw(0.1)), at(1), utc)
        assertNotNull(forecast)
        assertTrue(forecast!!.discardComesFirst)
    }

    @Test
    fun newReminderAndEntryFieldsSurviveJson() {
        val full = ReminderRecord("r", "Pin", daily, 5L, true, "250", "mcg", 12.0)
        assertEquals(full, reminderFromJson(JSONObject(full.toJson().toString())))
        val linked = InjectionEntry("1", 1L, "A", "1", "mg", "", reminderId = "r")
        assertEquals(linked, injectionFromJson(JSONObject(linked.toJson().toString())))
    }

    @Test
    fun remindersSavedBeforeThisVersionStillLoad() {
        val legacy = JSONObject(
            """{"id":"r","label":"Pin","frequencyLabel":"Daily (ED)","startMillis":5,"enabled":true}"""
        )
        val loaded = reminderFromJson(legacy)
        assertEquals("", loaded.doseAmount)
        assertNull(loaded.cycleWeeks)
    }

    @Test
    fun plannedDoseGivesAForecastBeforeAnythingIsLogged() {
        val planned = VialRecord(
            "v", "Deca", 10.0, 10.0, 0L,
            plannedDrawMl = 0.5,
            plannedFrequencyLabel = twiceWeekly
        )
        val forecast = forecastVial(planned, emptyList(), emptyList(), at(1), utc)!!
        assertEquals(20, forecast.dosesLeft)
        assertEquals(10.0, forecast.weeksLeft!!, 1e-9)
        assertEquals(addDays(at(1), 70, utc), forecast.runOutMillis)
    }

    @Test
    fun loggedDrawsAndRemindersOverrideThePlan() {
        val planned = vial.copy(plannedDrawMl = 0.5, plannedFrequencyLabel = twiceWeekly)
        val forecast = forecastVial(planned, listOf(reminder()), listOf(draw(0.1)), at(1), utc)!!
        assertEquals(10, forecast.dosesLeft)
        assertEquals(10.0 / 7.0, forecast.weeksLeft!!, 1e-9)
    }

    @Test
    fun plannedDoseWithoutAScheduleHasNoDuration() {
        val planned = vial.copy(plannedDrawMl = 0.1)
        val forecast = forecastVial(planned, emptyList(), emptyList(), at(1), utc)!!
        assertEquals(10, forecast.dosesLeft)
        assertNull(forecast.weeksLeft)
    }

    @Test
    fun plannedDoseSurvivesJsonAndOldVialsStillLoad() {
        val planned = vial.copy(plannedDrawMl = 0.5, plannedFrequencyLabel = twiceWeekly)
        assertEquals(planned, vialFromJson(JSONObject(planned.toJson().toString())))
        assertNull(vialFromJson(JSONObject(vial.toJson().toString())).plannedDrawMl)
    }

    @Test
    fun stackDrawsCountTowardsEachVialsForecast() {
        val stackEntry = InjectionEntry(
            "1", at(1), "A + B", "250", "mg", "",
            volumeMl = 1.1,
            stackDraws = listOf(VialDraw("v", 0.1), VialDraw("other", 1.0))
        )
        assertEquals(10, forecastVial(vial, emptyList(), listOf(stackEntry), at(1), utc)!!.dosesLeft)
    }

    @Test
    fun entryDrawsCoverEverySource() {
        assertEquals(listOf(VialDraw("v", 0.1)), draw(0.1).draws())
        assertTrue(entry(at(1)).draws().isEmpty())
        val noVolume = entry(at(1)).copy(vialId = "v")
        assertTrue(noVolume.draws().isEmpty())
    }

    @Test
    fun stackDrawsSurviveJson() {
        val entry = InjectionEntry(
            "1", 1L, "A + B", "1", "mg", "",
            stackDraws = listOf(VialDraw("a", 0.6), VialDraw("b", 0.5))
        )
        assertEquals(entry, injectionFromJson(JSONObject(entry.toJson().toString())))
    }

    @Test
    fun matchingPrefersTheNewestVialWithSomeLeft() {
        val old = VialRecord("old", "BPC-157", 2.0, 1.0, 0L)
        val new = VialRecord("new", "bpc-157", 2.0, 2.0, 1L)
        val empty = VialRecord("empty", "BPC-157", 2.0, 0.0, 2L)
        assertEquals("new", matchVial(listOf(old, new, empty), " BPC-157 ")?.id)
        assertEquals("empty", matchVial(listOf(empty), "BPC-157")?.id)
        assertNull(matchVial(listOf(old), "Other"))
    }

    private val bulkPreset = SavedCycleDto(
        "Bulk", "", twiceWeekly, "12",
        listOf(
            CompoundDataDto("Testosterone E", "250", "300", "10"),
            CompoundDataDto("Deca", "300", "300", "10")
        )
    )

    @Test
    fun presetLinkedReminderTakesTheScheduleAndDoseFromThePreset() {
        val linked = ReminderRecord("r", "", "", at(1), true).syncedWith(bulkPreset)
        assertEquals(twiceWeekly, linked.frequencyLabel)
        assertEquals(12.0, linked.cycleWeeks!!, 0.0)
        assertEquals("300", linked.doseAmount)
        assertEquals("Bulk", linked.presetName)
        assertEquals(24, linked.totalDoses())
    }

    @Test
    fun cycleFromPresetPlacesEveryInjectionOnTheCalendar() {
        val linked = ReminderRecord("r", "", "", at(1), true).syncedWith(bulkPreset)
        val doses = scheduledDoses(linked, emptyList(), Long.MIN_VALUE, Long.MAX_VALUE, at(1), utc)
        assertEquals(24, doses.size)
        assertEquals(addDays(at(1), 80, utc), doses.last().atMillis)
    }

    @Test
    fun editingThePresetUpdatesTheLinkedReminder() {
        val linked = ReminderRecord("r", "", "", at(1), true).syncedWith(bulkPreset)
        val edited = bulkPreset.copy(frequencyLabel = daily, lengthWeeks = "2")
        val updated = linked.syncedWith(edited)
        assertEquals(daily, updated.frequencyLabel)
        assertEquals(14, updated.totalDoses())
        assertEquals(at(1), updated.startMillis)
    }

    @Test
    fun presetWithoutAScheduleLeavesTheReminderAlone() {
        val linked = ReminderRecord("r", "Bulk", twiceWeekly, at(1), true, presetName = "Bulk")
        assertEquals(linked, linked.syncedWith(bulkPreset.copy(frequencyLabel = "")))
    }

    @Test
    fun presetLogRequestDrawsFromEachCompound() {
        val request = bulkPreset.logRequest(FREQUENCY_OPTIONS[1])!!
        assertEquals("Testosterone E + Deca", request.compound)
        assertEquals(1.1, request.volumeMl, 1e-9)
        assertEquals(listOf("Testosterone E", "Deca"), request.vialDraws.map { it.first })
        assertEquals(0.6, request.vialDraws[0].second, 1e-9)
    }

    @Test
    fun startTimeAlreadyPassedTodayMovesToTomorrow() {
        assertEquals(at(2), firstReminderTime(at(1, 0), 9, 0, at(1, 12), utc))
        assertEquals(at(1, 15), firstReminderTime(at(1, 0), 15, 0, at(1, 12), utc))
        assertEquals(at(5), firstReminderTime(at(5, 0), 9, 0, at(1, 12), utc))
    }

    @Test
    fun presetLinkSurvivesJson() {
        val linked = ReminderRecord("r", "Bulk", twiceWeekly, 5L, true, presetName = "Bulk")
        assertEquals(linked, reminderFromJson(JSONObject(linked.toJson().toString())))
    }

    // March 2026 starts on a Sunday, so the 2nd is a Monday and the 5th a Thursday.
    private val monday = Calendar.MONDAY
    private val thursday = Calendar.THURSDAY
    private val saturday = Calendar.SATURDAY

    @Test
    fun firstDayAutofillsThreeDaysLater() {
        assertEquals(thursday, pairedWeekday(monday))
        assertEquals(Calendar.WEDNESDAY, pairedWeekday(Calendar.SUNDAY))
        assertEquals(Calendar.TUESDAY, pairedWeekday(saturday))
    }

    @Test
    fun cycleStartsOnTheFirstChosenDayFromTheStartDate() {
        val start = cycleStart(at(2, 0), 9, 0, listOf(monday, thursday), at(1), utc)
        assertEquals(at(2), start.startMillis)
        assertEquals(listOf(0, 3), start.weekOffsets)

        val midWeek = cycleStart(at(4, 0), 9, 0, listOf(monday, thursday), at(1), utc)
        assertEquals(at(5), midWeek.startMillis)
        assertEquals(listOf(0, 4), midWeek.weekOffsets)
    }

    @Test
    fun timeAlreadyPassedTodayMovesToTheNextChosenDay() {
        val start = cycleStart(at(2, 0), 9, 0, listOf(monday, thursday), at(2, 12), utc)
        assertEquals(at(5), start.startMillis)
    }

    @Test
    fun chosenDaysRepeatEveryWeek() {
        val reminder = ReminderRecord(
            "r", "Bulk", twiceWeekly, at(2), true,
            cycleWeeks = 2.0,
            weekOffsets = listOf(0, 3)
        )
        val doses = scheduledDoses(reminder, emptyList(), at(1, 0), at(31, 0), at(1), utc)
        assertEquals(listOf(at(2), at(5), at(9), at(12)), doses.map { it.atMillis })
    }

    @Test
    fun secondDayEarlierInTheWeekStillSpacesCorrectly() {
        val start = cycleStart(at(4, 0), 9, 0, listOf(saturday, monday), at(1), utc)
        assertEquals(at(7), start.startMillis)
        assertEquals(listOf(0, 2), start.weekOffsets)
        val days = (0..3).map { occurrenceAt(start.startMillis, 2.0, it, utc, start.weekOffsets) }
        assertEquals(listOf(at(7), at(9), at(14), at(16)), days)
    }

    @Test
    fun remindersFollowChosenDaysAndStopAtTheEnd() {
        val offsets = listOf(0, 3)
        assertEquals(
            at(5),
            nextOccurrence(at(2), 2.0, at(3), utc, maxOccurrences = 4, weekOffsets = offsets)
        )
        assertNull(nextOccurrence(at(2), 2.0, at(12), utc, maxOccurrences = 4, weekOffsets = offsets))
    }

    @Test
    fun onlyOnceAndTwiceWeeklyUseFixedDays() {
        assertEquals(listOf(1, 2, 0, 0, 0), FREQUENCY_OPTIONS.map(::fixedWeekdayCount))
    }

    @Test
    fun changingThePresetsFrequencyDropsChosenDaysThatNoLongerFit() {
        val linked = ReminderRecord(
            "r", "", "", at(2), true,
            weekOffsets = listOf(0, 3)
        ).syncedWith(bulkPreset)
        assertEquals(listOf(0, 3), linked.weekOffsets)
        val daily = linked.syncedWith(bulkPreset.copy(frequencyLabel = this.daily))
        assertTrue(daily.weekOffsets.isEmpty())
    }

    @Test
    fun chosenDaysSurviveJsonAndOldRemindersStillLoad() {
        val reminder = ReminderRecord("r", "Bulk", twiceWeekly, 5L, true, weekOffsets = listOf(0, 3))
        assertEquals(reminder, reminderFromJson(JSONObject(reminder.toJson().toString())))
        val evenlySpaced = reminder.copy(weekOffsets = emptyList())
        assertTrue(reminderFromJson(JSONObject(evenlySpaced.toJson().toString())).weekOffsets.isEmpty())
    }

    @Test
    fun trimmedNumbersDropOnlyTrailingZeros() {
        assertEquals("150", trimNumber(150.0))
        assertEquals("0.125", trimNumber(0.125))
        assertEquals("1.5", trimNumber(1.5))
    }
}
