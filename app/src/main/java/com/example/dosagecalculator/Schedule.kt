package com.example.dosagecalculator

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor

private const val LOW_STOCK_DOSES = 2
private const val LOW_STOCK_DAYS = 7
private const val FORECAST_DRAWS = 5

enum class DoseStatus { TAKEN, DUE, MISSED, UPCOMING }

data class ScheduledDose(
    val reminderId: String,
    val label: String,
    val atMillis: Long,
    val status: DoseStatus
)

data class CycleProgress(val taken: Int, val missed: Int, val total: Int)

data class CycleStart(val startMillis: Long, val weekOffsets: List<Int>)

data class VialForecast(
    val dosesLeft: Int,
    val weeksLeft: Double?,
    val runOutMillis: Long?,
    val isLow: Boolean,
    val discardComesFirst: Boolean
)

/** Which calculator a preset came from. [key] is stored in saved reminders. */
enum class PresetKind(val key: String, val label: String) {
    STACK("stack", "Oil Stack"),
    PEPTIDE("peptide", "Peptide"),
    BLEND("blend", "Blend");

    companion object {
        /** Reminders saved before other kinds existed were all linked to oil stack presets. */
        fun fromKey(key: String?): PresetKind = entries.find { it.key == key } ?: STACK
    }
}

/** A saved preset from any calculator, reduced to what a schedule needs. */
data class SchedulablePreset(
    val kind: PresetKind,
    val name: String,
    val frequency: FrequencyOption?,
    /** Only oil stack presets store a length; for the others it's chosen with the schedule. */
    val cycleWeeks: Double?,
    val dose: LogDoseRequest?
) {
    val id: String get() = "${kind.key}:$name"
}

/** One line of the dose history chart: a compound in one unit, oldest dose first. */
data class DoseSeries(val compound: String, val unit: String, val points: List<Pair<Long, Double>>) {
    val id: String get() = "${compound.lowercase()}|$unit"
}

// ────────────────────────────────────────────────
// Dates
// ────────────────────────────────────────────────

fun startOfDay(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(timeZone).apply {
        timeInMillis = millis
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

fun withTime(
    dayMillis: Long,
    hour: Int,
    minute: Int,
    timeZone: TimeZone = TimeZone.getDefault()
): Long = Calendar.getInstance(timeZone).apply {
    timeInMillis = dayMillis
    set(Calendar.HOUR_OF_DAY, hour)
    set(Calendar.MINUTE, minute)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/** Keeps the time of day from [timeMillis] while moving it onto the day of [dayMillis]. */
fun withDate(
    timeMillis: Long,
    dayMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): Long {
    val time = Calendar.getInstance(timeZone).apply { timeInMillis = timeMillis }
    return withTime(
        dayMillis,
        time.get(Calendar.HOUR_OF_DAY),
        time.get(Calendar.MINUTE),
        timeZone
    )
}

/** One list per week of [month], with nulls for the days outside it. */
fun monthWeeks(
    year: Int,
    month: Int,
    firstDayOfWeek: Int,
    timeZone: TimeZone = TimeZone.getDefault()
): List<List<Int?>> {
    val calendar = Calendar.getInstance(timeZone).apply {
        clear()
        set(year, month, 1)
    }
    val leadingBlanks = (calendar.get(Calendar.DAY_OF_WEEK) - firstDayOfWeek + 7) % 7
    val days = List<Int?>(leadingBlanks) { null } +
        (1..calendar.getActualMaximum(Calendar.DAY_OF_MONTH)).toList()
    return days.chunked(7) { week -> week + List(7 - week.size) { null } }
}

// ────────────────────────────────────────────────
// Scheduled doses
// ────────────────────────────────────────────────

fun ReminderRecord.frequency(): FrequencyOption? =
    FREQUENCY_OPTIONS.find { it.label == frequencyLabel }

/** Null when the schedule has no end date. */
fun ReminderRecord.totalDoses(): Int? {
    val weeks = cycleWeeks ?: return null
    val pinsPerWeek = frequency()?.pinsPerWeek ?: return null
    return floor(weeks * pinsPerWeek + EPSILON).toInt()
}

/** Brings a linked reminder in line with its preset. A preset with no schedule leaves it unchanged. */
fun ReminderRecord.syncedWith(preset: SchedulablePreset): ReminderRecord {
    val frequency = preset.frequency ?: return this
    val dose = preset.dose
    return copy(
        label = preset.name,
        frequencyLabel = frequency.label,
        cycleWeeks = if (preset.kind == PresetKind.STACK) preset.cycleWeeks else cycleWeeks,
        doseAmount = dose?.doseAmount ?: doseAmount,
        doseUnit = dose?.doseUnit ?: doseUnit,
        presetName = preset.name,
        presetKind = preset.kind,
        weekOffsets = weekOffsets.takeIf { it.size.toDouble() == frequency.pinsPerWeek }.orEmpty()
    )
}

fun ReminderRecord.syncedWith(preset: SavedCycleDto): ReminderRecord = syncedWith(preset.toSchedulable())

/**
 * One series per compound and unit, so mg and mcg doses never share an axis. Compounds match
 * ignoring case, and the most recently logged one comes first.
 */
fun doseSeries(entries: List<InjectionEntry>): List<DoseSeries> =
    entries
        .sortedByDescending { it.takenAtMillis }
        .mapNotNull { entry ->
            (parsePositive(entry.doseAmount) as? DecimalInput.Valid)?.value?.let { entry to it }
        }
        .groupBy { (entry, _) -> entry.compound.trim().lowercase() to entry.doseUnit }
        .values
        .map { doses ->
            val newest = doses.first().first
            DoseSeries(
                compound = newest.compound.trim(),
                unit = newest.doseUnit,
                points = doses.map { (entry, amount) -> entry.takenAtMillis to amount }.reversed()
            )
        }

/** How many fixed weekdays a schedule can use. Other schedules drift across the week. */
fun fixedWeekdayCount(frequency: FrequencyOption): Int = when (frequency.pinsPerWeek) {
    1.0 -> 1
    2.0 -> 2
    else -> 0
}

/** Three days on, as evenly as a week allows: Monday pairs with Thursday. */
fun pairedWeekday(firstWeekday: Int): Int = (firstWeekday - 1 + 3) % 7 + 1

/**
 * The first chosen weekday on or after the start day, plus the gaps to the others. A time already
 * gone today is skipped, so the first dose still lands on a day the user chose.
 */
fun cycleStart(
    dayMillis: Long,
    hour: Int,
    minute: Int,
    weekdays: List<Int>,
    now: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): CycleStart {
    val earliest = firstReminderTime(dayMillis, hour, minute, now, timeZone)
    if (weekdays.isEmpty()) return CycleStart(earliest, emptyList())
    val earliestWeekday = Calendar.getInstance(timeZone).apply { timeInMillis = earliest }
        .get(Calendar.DAY_OF_WEEK)
    val daysAway = weekdays.map { (it - earliestWeekday + 7) % 7 }.distinct().sorted()
    return CycleStart(
        startMillis = addDays(earliest, daysAway.first(), timeZone),
        weekOffsets = daysAway.map { it - daysAway.first() }
    )
}

/** A time already gone today moves to tomorrow, so a new schedule never starts with a missed dose. */
fun firstReminderTime(
    dayMillis: Long,
    hour: Int,
    minute: Int,
    now: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): Long {
    val chosen = withTime(dayMillis, hour, minute, timeZone)
    val isEarlierToday = chosen <= now && startOfDay(chosen, timeZone) == startOfDay(now, timeZone)
    return if (isEarlierToday) addDays(chosen, 1, timeZone) else chosen
}

fun InjectionEntry.matches(reminder: ReminderRecord): Boolean =
    reminderId == reminder.id || compound.equals(reminder.label, ignoreCase = true)

/**
 * A dose counts as taken if it was logged any time between its own day and the next scheduled
 * day, so a late dose isn't reported as missed. Only once that window closes is it missed.
 */
fun scheduledDoses(
    reminder: ReminderRecord,
    entries: List<InjectionEntry>,
    rangeStart: Long,
    rangeEnd: Long,
    now: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): List<ScheduledDose> {
    val pinsPerWeek = reminder.frequency()?.pinsPerWeek ?: return emptyList()
    val limit = reminder.totalDoses()
    val takenTimes = entries.filter { it.matches(reminder) }.map { it.takenAtMillis }
    val doses = mutableListOf<ScheduledDose>()
    // Skip straight to just before the range rather than walking every past dose.
    var index = if (rangeStart > reminder.startMillis) {
        maxOf(
            0,
            floor(((rangeStart - reminder.startMillis).toDouble() / 86_400_000.0) * (pinsPerWeek / 7.0)).toInt() - 2
        )
    } else {
        0
    }
    while (limit == null || index < limit) {
        val atMillis = occurrenceAt(
            reminder.startMillis,
            pinsPerWeek,
            index,
            timeZone,
            reminder.weekOffsets
        )
        if (atMillis >= rangeEnd) break
        if (atMillis >= rangeStart) {
            val windowStart = startOfDay(atMillis, timeZone)
            val nextAt = occurrenceAt(
                reminder.startMillis,
                pinsPerWeek,
                index + 1,
                timeZone,
                reminder.weekOffsets
            )
            val windowEnd = startOfDay(nextAt, timeZone)
            val status = when {
                takenTimes.any { it in windowStart until windowEnd } -> DoseStatus.TAKEN
                now >= windowEnd -> DoseStatus.MISSED
                now >= windowStart -> DoseStatus.DUE
                else -> DoseStatus.UPCOMING
            }
            doses += ScheduledDose(reminder.id, reminder.label, atMillis, status)
        }
        index++
    }
    return doses
}

/** Null when the schedule has no end date, because there's nothing to measure against. */
fun cycleProgress(
    reminder: ReminderRecord,
    entries: List<InjectionEntry>,
    now: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): CycleProgress? {
    val total = reminder.totalDoses() ?: return null
    val doses = scheduledDoses(reminder, entries, Long.MIN_VALUE, Long.MAX_VALUE, now, timeZone)
    return CycleProgress(
        taken = doses.count { it.status == DoseStatus.TAKEN },
        missed = doses.count { it.status == DoseStatus.MISSED },
        total = total
    )
}

// ────────────────────────────────────────────────
// Vial forecast
// ────────────────────────────────────────────────

fun reminderForVial(
    vial: VialRecord,
    reminders: List<ReminderRecord>,
    entries: List<InjectionEntry>
): ReminderRecord? {
    val active = reminders.filter { it.enabled }
    return active.find { it.label.equals(vial.name, ignoreCase = true) }
        ?: entries.firstOrNull { entry ->
            entry.reminderId != null && entry.draws().any { it.vialId == vial.id }
        }
            ?.let { entry -> active.find { it.id == entry.reminderId } }
}

/**
 * Logged draws and active reminders show what's really happening, so they take priority. Until
 * those exist, the planned draw and schedule from when the vial was added are used. With no draw
 * size at all there's no forecast, and with no schedule there's no duration or date.
 */
fun forecastVial(
    vial: VialRecord,
    reminders: List<ReminderRecord>,
    entries: List<InjectionEntry>,
    now: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): VialForecast? {
    val recentDraws = entries
        .flatMap { it.draws() }
        .filter { it.vialId == vial.id }
        .map { it.volumeMl }
        .take(FORECAST_DRAWS)
    val drawMl = if (recentDraws.isEmpty()) vial.plannedDrawMl else recentDraws.average()
    if (drawMl == null) return null

    val dosesLeft = floor(vial.remainingMl / drawMl + EPSILON).toInt()
    val pinsPerWeek = reminderForVial(vial, reminders, entries)?.frequency()?.pinsPerWeek
        ?: FREQUENCY_OPTIONS.find { it.label == vial.plannedFrequencyLabel }?.pinsPerWeek
    val daysLeft = pinsPerWeek?.let { ceil(dosesLeft * 7.0 / it).toInt() }
    val runOutMillis = daysLeft?.let { addDays(now, it, timeZone) }
    return VialForecast(
        dosesLeft = dosesLeft,
        weeksLeft = pinsPerWeek?.let { dosesLeft / it },
        runOutMillis = runOutMillis,
        isLow = dosesLeft <= LOW_STOCK_DOSES || (daysLeft != null && daysLeft <= LOW_STOCK_DAYS),
        discardComesFirst = runOutMillis != null && vial.discardAtMillis != null &&
            vial.discardAtMillis < runOutMillis
    )
}
