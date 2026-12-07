package com.example.dosagecalculator

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

// ────────────────────────────────────────────────
// Models
// ────────────────────────────────────────────────

/** Items that parsed, plus a count of the ones that didn't, so callers can report them. */
data class Loaded<T>(val items: List<T>, val skipped: Int = 0)

data class VialDraw(val vialId: String, val volumeMl: Double)

data class InjectionEntry(
    val id: String,
    val takenAtMillis: Long,
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val site: String,
    val vialId: String? = null,
    val volumeMl: Double? = null,
    val reminderId: String? = null,
    val stackDraws: List<VialDraw> = emptyList(),
    /** The HGH kit this dose counts toward, if any. */
    val kitId: String? = null
)

data class VialRecord(
    val id: String,
    val name: String,
    val totalMl: Double,
    val remainingMl: Double,
    val mixedAtMillis: Long,
    val discardAtMillis: Long? = null,
    val plannedDrawMl: Double? = null,
    val plannedFrequencyLabel: String? = null
)

data class ReminderRecord(
    val id: String,
    val label: String,
    val frequencyLabel: String,
    val startMillis: Long,
    val enabled: Boolean,
    val doseAmount: String = "",
    val doseUnit: String = DOSE_UNITS[0],
    val cycleWeeks: Double? = null,
    val presetName: String? = null,
    /** Days after the first dose in each repeating week. Empty means evenly spaced doses. */
    val weekOffsets: List<Int> = emptyList(),
    /** Which calculator [presetName] belongs to, since presets of different kinds can share a name. */
    val presetKind: PresetKind = PresetKind.STACK
)

/** The injection being added or edited. It's held in the ViewModel so it survives rotation. */
data class LogDraft(
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val volumeInput: String,
    val takenAtMillis: Long,
    val site: String?,
    val vialId: String?,
    val reminderId: String?,
    val editingId: String? = null,
    val stackDraws: List<VialDraw> = emptyList(),
    val kitId: String? = null
)

/** What a calculator hands to the log form. A multi-compound stack lists one draw per compound. */
data class LogDoseRequest(
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val volumeMl: Double,
    val vialName: String = compound,
    val vialDraws: List<Pair<String, Double>> = emptyList()
)

/** The Add Vial form's starting values, held in the ViewModel so a calculator can prefill it. */
data class VialDraft(
    val name: String = "",
    val totalMlInput: String = "",
    val drawMlInput: String = "",
    val frequencyLabel: String = DEFAULT_FREQUENCY.label,
    /** Set when editing an existing vial rather than adding one. */
    val editingId: String? = null,
    val remainingMlInput: String = "",
    val mixedAtMillis: Long? = null,
    val discardAtMillis: Long? = null
)

fun VialRecord.toDraft(): VialDraft = VialDraft(
    name = name,
    totalMlInput = trimNumber(totalMl),
    drawMlInput = plannedDrawMl?.let(::trimNumber).orEmpty(),
    frequencyLabel = plannedFrequencyLabel ?: DEFAULT_FREQUENCY.label,
    editingId = id,
    remainingMlInput = trimNumber(remainingMl),
    mixedAtMillis = mixedAtMillis,
    discardAtMillis = discardAtMillis
)

/** A common discard window for reconstituted vials; the product's own labelling takes priority. */
const val DEFAULT_DISCARD_DAYS = 28

val INJECTION_SITES = listOf(
    "Left glute", "Right glute",
    "Left delt", "Right delt",
    "Left quad", "Right quad",
    "Left abdomen", "Right abdomen"
)

val DOSE_UNITS = listOf("mg", "mcg", "IU")

// ────────────────────────────────────────────────
// Vial and date helpers
// ────────────────────────────────────────────────

/** One entry per vial used: a stack draws from several, anything else from at most one. */
fun InjectionEntry.draws(): List<VialDraw> = when {
    stackDraws.isNotEmpty() -> stackDraws
    vialId != null && volumeMl != null -> listOf(VialDraw(vialId, volumeMl))
    else -> emptyList()
}

/** An old vial can share a name with its replacement, so prefer the newest with some left. */
fun matchVial(vials: List<VialRecord>, name: String): VialRecord? {
    val named = vials.filter { it.name.equals(name.trim(), ignoreCase = true) }
    return named.lastOrNull { it.remainingMl > 0.0 } ?: named.lastOrNull()
}

fun VialRecord.afterDraw(ml: Double): VialRecord =
    copy(remainingMl = max(0.0, remainingMl - ml))

fun VialRecord.afterRestore(ml: Double): VialRecord =
    copy(remainingMl = min(totalMl, remainingMl + ml))

fun VialRecord.isPastDiscard(nowMillis: Long): Boolean =
    discardAtMillis != null && nowMillis >= discardAtMillis

fun addDays(startMillis: Long, days: Int, timeZone: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(timeZone).apply {
        timeInMillis = startMillis
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis

/** Material date pickers work in UTC midnights; this keeps the calendar day the user actually chose. */
fun utcDayToLocalMillis(utcMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    convertDay(utcMillis, TimeZone.getTimeZone("UTC"), timeZone)

fun localDayToUtcMillis(localMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    convertDay(localMillis, timeZone, TimeZone.getTimeZone("UTC"))

private fun convertDay(millis: Long, from: TimeZone, to: TimeZone): Long {
    val source = Calendar.getInstance(from).apply { timeInMillis = millis }
    return Calendar.getInstance(to).apply {
        clear()
        set(
            source.get(Calendar.YEAR),
            source.get(Calendar.MONTH),
            source.get(Calendar.DAY_OF_MONTH)
        )
    }.timeInMillis
}
