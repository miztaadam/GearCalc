package com.example.dosagecalculator

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.floor

/** The compound name HGH kit doses are logged under. */
const val HGH_COMPOUND = "HGH (Somatropin)"

/** 1 mg = 3 IU holds for somatropin only; other peptides have no meaningful IU figure. */
fun isSomatropin(name: String): Boolean =
    name.contains("HGH", ignoreCase = true) || name.contains("somatropin", ignoreCase = true)

enum class HghCadence(val label: String) {
    EVERY_DAY("Every Day"),
    FIVE_TWO("5 Days On / 2 Off (Mon-Fri)");

    companion object {
        fun fromKey(key: String?): HghCadence = entries.find { it.name == key } ?: EVERY_DAY
    }
}

/**
 * A kit of identical IU vials. It stores only its setup: what has been used is worked out from the
 * injection log entries tagged with [id], so the log and the kit can never disagree.
 */
data class HghKit(
    val id: String,
    val name: String,
    val totalVials: Int = 10,
    val vialCapacityIu: Double = 10.0,
    /** The dose for days ticked from now on. Changing it never rewrites doses already logged. */
    val dailyDoseIu: Double = 2.0,
    val cadence: HghCadence = HghCadence.EVERY_DAY,
    val startedAtMillis: Long,
    /** Set when a newer kit replaced this one. */
    val finishedAtMillis: Long? = null,
    val compound: String = HGH_COMPOUND,
    val bacWaterMl: Double = 1.0
) {
    val totalIuCapacity: Double get() = totalVials * vialCapacityIu
    val dailyDoseMl: Double get() = if (vialCapacityIu > 0.0) (bacWaterMl / vialCapacityIu) * dailyDoseIu else 0.0
}

fun HghKit.formatDoseWithVolume(doseIu: Double = dailyDoseIu): String {
    val ml = if (vialCapacityIu > 0.0) (bacWaterMl / vialCapacityIu) * doseIu else 0.0
    return "${trimNumber(doseIu)} IU (${formatFixed(ml, 2)} mL)"
}

fun defaultKitName(totalVials: Int, vialCapacityIu: Double): String =
    "$totalVials × ${trimNumber(vialCapacityIu)} IU HGH Kit"

private val ISO_DAY = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

/** A calendar day as yyyy-MM-dd in [timeZone], used to group kit doses by day. */
fun isoDay(millis: Long, timeZone: TimeZone = TimeZone.getDefault()): String =
    ISO_DAY.get()!!.apply { this.timeZone = timeZone }.format(millis)

/** How much of a kit is used, from its log entries. */
data class KitStatus(val kit: HghKit, val doseByDay: Map<String, Double>) {
    val usedIu: Double get() = doseByDay.values.sum().coerceAtMost(kit.totalIuCapacity)
    val remainingIu: Double get() = (kit.totalIuCapacity - usedIu).coerceAtLeast(0.0)

    // The epsilon keeps an exactly used-up vial (e.g. 5 x 2 IU) from reading as 9.999... IU.
    val completedVials: Int
        get() = floor((usedIu + 1e-9) / kit.vialCapacityIu).toInt().coerceAtMost(kit.totalVials)
    val currentVialUsedIu: Double
        get() = if (isFinished) 0.0 else (usedIu - completedVials * kit.vialCapacityIu).coerceAtLeast(0.0)
    val activeVialNumber: Int get() = (completedVials + 1).coerceAtMost(kit.totalVials)
    val isFinished: Boolean get() = completedVials >= kit.totalVials

    fun isDosed(isoDate: String): Boolean = isoDate in doseByDay
}

fun kitStatus(kit: HghKit, entries: List<InjectionEntry>, timeZone: TimeZone = TimeZone.getDefault()) =
    KitStatus(
        kit,
        entries.filter { it.kitId == kit.id }
            .groupBy { isoDay(it.takenAtMillis, timeZone) }
            .mapValues { (_, dayEntries) ->
                dayEntries.sumOf { (parsePositive(it.doseAmount) as? DecimalInput.Valid)?.value ?: 0.0 }
            }
    )

fun isRestDay(cadence: HghCadence, dayMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Boolean {
    if (cadence != HghCadence.FIVE_TWO) return false
    val weekday = Calendar.getInstance(timeZone).apply { timeInMillis = dayMillis }.get(Calendar.DAY_OF_WEEK)
    return weekday == Calendar.SATURDAY || weekday == Calendar.SUNDAY
}

data class KitDay(val isoDate: String, val dayMillis: Long, val isRest: Boolean, val isFuture: Boolean)

/** The check-off strip: a couple of days back for late ticks, then the coming days. */
fun kitDays(
    cadence: HghCadence,
    nowMillis: Long,
    startOffsetDays: Int = -2,
    count: Int = 14,
    timeZone: TimeZone = TimeZone.getDefault()
): List<KitDay> {
    val today = startOfDay(nowMillis, timeZone)
    return (0 until count).map { i ->
        val day = addDays(today, startOffsetDays + i, timeZone)
        KitDay(isoDay(day, timeZone), day, isRestDay(cadence, day, timeZone), day > today)
    }
}

/**
 * The last day the kit is expected to be used, counting dose days from today (or tomorrow, if
 * today's dose is already logged). Null when nothing is left. There's no day cap: every cadence has
 * dose days each week, so this always ends, and a cap would give too early a date for long kits.
 */
fun projectedFinishDay(
    status: KitStatus,
    nowMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault()
): Long? {
    val kit = status.kit
    if (status.remainingIu <= 0.0 || kit.dailyDoseIu <= 0.0) return null
    var dosesLeft = ceil(status.remainingIu / kit.dailyDoseIu - 1e-9).toInt()
    var day = startOfDay(nowMillis, timeZone)
    if (status.isDosed(isoDay(day, timeZone))) day = addDays(day, 1, timeZone)
    while (true) {
        if (!isRestDay(kit.cadence, day, timeZone)) dosesLeft--
        if (dosesLeft <= 0) return day
        day = addDays(day, 1, timeZone)
    }
}

/** A dose ticked for today is logged now; an earlier day's at 9:00 that day. */
fun kitDoseTime(dayMillis: Long, nowMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    if (startOfDay(nowMillis, timeZone) == dayMillis) {
        nowMillis
    } else {
        Calendar.getInstance(timeZone).apply {
            timeInMillis = dayMillis
            set(Calendar.HOUR_OF_DAY, 9)
        }.timeInMillis
    }

fun HghKit.logEntry(id: String, takenAtMillis: Long, doseIu: Double = dailyDoseIu) = InjectionEntry(
    id = id,
    takenAtMillis = takenAtMillis,
    compound = compound,
    doseAmount = trimNumber(doseIu),
    doseUnit = PeptideUnit.IU.doseUnit,
    site = "",
    kitId = this.id
)
