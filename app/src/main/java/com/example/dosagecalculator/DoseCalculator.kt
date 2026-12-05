package com.example.dosagecalculator

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

// ────────────────────────────────────────────────
// Options
// ────────────────────────────────────────────────

/** [label] is stored in saved data, so changing the wording would orphan existing presets. */
data class FrequencyOption(val label: String, val pinsPerWeek: Double, val shortLabel: String)

/** [markMl] is the assumed spacing of printed marks; real syringes can differ. */
data class SyringeOption(
    val label: String,
    val capacityMl: Double,
    val isU100: Boolean,
    val markMl: Double,
    val majorMarkMl: Double
)

val SYRINGE_OPTIONS = listOf(
    SyringeOption("0.3 mL Insulin (30u)", 0.3, true, 0.01, 0.05),
    SyringeOption("0.5 mL Insulin (50u)", 0.5, true, 0.01, 0.1),
    SyringeOption("1.0 mL Insulin (100u)", 1.0, true, 0.02, 0.1),
    SyringeOption("3.0 mL Luer", 3.0, false, 0.1, 0.5)
)
val DEFAULT_SYRINGE = SYRINGE_OPTIONS[2]

val FREQUENCY_OPTIONS = listOf(
    FrequencyOption("Once Weekly (1x/wk)", 1.0, "Once weekly"),
    FrequencyOption("Twice Weekly (2x/wk)", 2.0, "Twice weekly"),
    FrequencyOption("Every 3 Days (E3D)", 7.0 / 3.0, "Every 3 days"),
    FrequencyOption("Every Other Day (EOD)", 3.5, "Every 2 days"),
    FrequencyOption("Daily (ED)", 7.0, "Daily")
)
val DEFAULT_FREQUENCY = FREQUENCY_OPTIONS[1]

internal const val EPSILON = 1e-9
private const val OFF_MARK_WARNING_FRACTION = 0.05

// ────────────────────────────────────────────────
// Input validation
// ────────────────────────────────────────────────

sealed interface DecimalInput {
    data class Valid(val value: Double) : DecimalInput
    data class Problem(val message: String) : DecimalInput
}

private val PLAIN_DECIMAL = Regex("""\d+\.?\d*|\.\d+""")
private val THOUSANDS_GROUPED = Regex("""[1-9]\d{0,2}(,\d{3})+""")

/** Keeps the comma so that [parsePositive] can read it, rather than dropping it and turning 2,5 into 25. */
fun sanitizeDecimalInput(raw: String): String =
    raw.filter { it in '0'..'9' || it == '.' || it == ',' }

fun parsePositive(input: String): DecimalInput {
    val text = input.trim()
    if (text.isEmpty()) return DecimalInput.Problem("Required")
    if (THOUSANDS_GROUPED.matches(text)) return DecimalInput.Problem("Use 1.5 or 1500")
    val normalized = text.replace(',', '.')
    if (!PLAIN_DECIMAL.matches(normalized)) return DecimalInput.Problem("Not a number")
    val value = normalized.toDouble()
    return when {
        value.isInfinite() -> DecimalInput.Problem("Not a number")
        value <= 0.0 -> DecimalInput.Problem("Must be above 0")
        else -> DecimalInput.Valid(value)
    }
}

fun fieldError(input: String): String? = (parsePositive(input) as? DecimalInput.Problem)?.message

fun positiveOrNull(input: String): Double? = (parsePositive(input) as? DecimalInput.Valid)?.value

sealed interface CalcResult<out T> {
    data class Ok<T>(val value: T) : CalcResult<T>
    data class Invalid(val problems: List<String>) : CalcResult<Nothing>
}

private class ProblemCollector {
    val problems = mutableListOf<String>()

    fun positive(label: String, input: String): Double =
        when (val parsed = parsePositive(input)) {
            is DecimalInput.Valid -> parsed.value
            is DecimalInput.Problem -> {
                problems += "$label: ${parsed.message}"
                0.0
            }
        }
}

// ────────────────────────────────────────────────
// Syringe readings
// ────────────────────────────────────────────────

data class SyringeReading(
    val exactMl: Double,
    val markMl: Double,
    val overCapacity: Boolean,
    val belowSmallestMark: Boolean
) {
    val offMarkFraction: Double
        get() = if (exactMl > 0.0) abs(markMl - exactMl) / exactMl else 0.0
}

fun readSyringe(volumeMl: Double, syringe: SyringeOption): SyringeReading {
    // A dose exactly between two marks takes the lower one, so the mark never suggests more than the target.
    val marks = ceil(volumeMl / syringe.markMl - 0.5 - EPSILON).toLong()
    return SyringeReading(
        exactMl = volumeMl,
        markMl = marks * syringe.markMl,
        overCapacity = volumeMl > syringe.capacityMl + EPSILON,
        belowSmallestMark = marks == 0L
    )
}

fun formatVolume(volumeMl: Double, syringe: SyringeOption): String =
    if (syringe.isU100) {
        String.format(Locale.US, "%.1f u (%.3f mL)", volumeMl * 100.0, volumeMl)
    } else {
        String.format(Locale.US, "%.3f mL", volumeMl)
    }

fun formatDoseCount(doses: Int): String = if (doses == 1) "1 dose" else "$doses doses"

/** For prefilling number fields: 0.125 stays as it is and 150.000 becomes 150. */
fun trimNumber(value: Double): String =
    String.format(Locale.US, "%.3f", value).trimEnd('0').trimEnd('.')

fun formatMark(volumeMl: Double, syringe: SyringeOption): String =
    if (syringe.isU100) {
        String.format(Locale.US, "%.0f u", volumeMl * 100.0)
    } else {
        String.format(Locale.US, "%.1f mL", volumeMl)
    }

enum class WarningSeverity { CRITICAL, ADVISORY }

fun classifyWarning(warning: String): WarningSeverity = when {
    warning.startsWith("Over capacity") ||
        warning.startsWith("Too small to measure") ||
        warning.startsWith("Dose exceeds vial") ||
        warning.contains("(0 at nearest mark)") ||
        warning.startsWith("Past discard") -> WarningSeverity.CRITICAL
    else -> WarningSeverity.ADVISORY
}

fun readingWarnings(reading: SyringeReading, syringe: SyringeOption): List<String> {
    val warnings = mutableListOf<String>()
    if (reading.overCapacity) {
        warnings += "Over capacity: won't fit in a ${syringe.label}. Split the dose or use a larger syringe."
        return warnings
    }
    if (reading.belowSmallestMark) {
        warnings += "Too small to measure: below the smallest mark on this syringe."
    } else if (reading.offMarkFraction > OFF_MARK_WARNING_FRACTION) {
        warnings += String.format(
            Locale.US,
            "The nearest mark is %.0f%% away from this dose.",
            reading.offMarkFraction * 100.0
        )
    }
    return warnings
}

fun peptideWarnings(result: PeptideResult, syringe: SyringeOption): List<String> {
    val warnings = mutableListOf<String>()
    if (result.dosesInVial == 0) {
        warnings += "Dose exceeds vial contents: this draw is larger than the entire reconstituted vial."
    }
    warnings += readingWarnings(result.reading, syringe)
    return warnings
}

fun blendWarnings(result: BlendResult, syringe: SyringeOption): List<String> {
    val warnings = mutableListOf<String>()
    if (result.dosesInVial == 0) {
        warnings += "Dose exceeds vial contents: this draw is larger than the entire reconstituted vial."
    }
    warnings += readingWarnings(result.reading, syringe)
    return warnings
}

/** Total-volume warnings plus per-compound mark warnings for multi-compound stacks. */
fun stackWarnings(result: StackResult, syringe: SyringeOption): List<String> {
    val warnings = readingWarnings(result.total, syringe).toMutableList()
    if (result.total.overCapacity || result.lines.size <= 1) return warnings
    result.lines.forEachIndexed { idx, line ->
        val label = line.name.trim().ifEmpty { "Compound ${idx + 1}" }
        if (line.markDeliveredMg <= EPSILON) {
            warnings += "$label: too small to measure on this syringe (0 at nearest mark)."
        } else if (line.pinMg > 0.0) {
            val errorFraction = abs(line.markDeliveredMg - line.pinMg) / line.pinMg
            if (errorFraction > OFF_MARK_WARNING_FRACTION) {
                warnings += String.format(
                    Locale.US,
                    "%s: nearest mark is %.0f%% away from target dose.",
                    label,
                    errorFraction * 100.0
                )
            }
        }
    }
    return warnings
}

/**
 * Recommends a better syringe when the current one is over capacity, below its smallest mark,
 * or more than 5% off the nearest printed mark. Returns null if the current syringe is already
 * suitable or no available syringe improves on it.
 */
fun recommendSyringe(volumeMl: Double, current: SyringeOption): SyringeOption? {
    if (!volumeMl.isFinite() || volumeMl <= 0.0) return null
    val curReading = readSyringe(volumeMl, current)
    val curErr = curReading.offMarkFraction
    val needsSwitch = curReading.overCapacity || curReading.belowSmallestMark || curErr > OFF_MARK_WARNING_FRACTION
    if (!needsSwitch) return null

    val candidates = SYRINGE_OPTIONS.filter { s ->
        val r = readSyringe(volumeMl, s)
        !r.overCapacity && !r.belowSmallestMark
    }
    if (candidates.isEmpty()) return null

    val best = candidates.sortedWith(
        Comparator { a, b ->
            val errA = readSyringe(volumeMl, a).offMarkFraction
            val errB = readSyringe(volumeMl, b).offMarkFraction
            if (abs(errA - errB) > 0.005) errA.compareTo(errB) else a.capacityMl.compareTo(b.capacityMl)
        }
    ).first()
    if (best.label == current.label) return null
    if (curReading.overCapacity || curReading.belowSmallestMark) return best
    val bestErr = readSyringe(volumeMl, best).offMarkFraction
    return best.takeIf { bestErr + EPSILON < curErr }
}

private val CLEAN_BAC_CANDIDATES = listOf(1.0, 1.5, 2.0, 2.5, 3.0, 4.0, 5.0)

data class CleanBacSuggestion(val bacMl: Double, val drawMl: Double)

/**
 * Suggests a practical BAC water volume (mL) that lands on a clean printed syringe mark
 * with comfortable visual resolution.
 */
fun suggestCleanBacWater(
    vialMg: Double,
    doseMcg: Double,
    syringe: SyringeOption
): CleanBacSuggestion? {
    if (!vialMg.isFinite() || vialMg <= 0.0 || !doseMcg.isFinite() || doseMcg <= 0.0) return null
    val totalMcg = vialMg * 1000.0
    if (doseMcg > totalMcg + EPSILON) return null

    var best: CleanBacSuggestion? = null
    var bestScore = Double.POSITIVE_INFINITY
    val idealMl = if (syringe.isU100) minOf(0.15, syringe.capacityMl * 0.4) else syringe.capacityMl * 0.25
    for (bacMl in CLEAN_BAC_CANDIDATES) {
        val drawMl = (doseMcg * bacMl) / totalMcg
        val r = readSyringe(drawMl, syringe)
        if (r.overCapacity || r.belowSmallestMark) continue
        if (r.offMarkFraction > 0.005) continue
        val score = abs(drawMl - idealMl) + if (drawMl < 0.05) 0.5 else 0.0
        if (score < bestScore) {
            bestScore = score
            best = CleanBacSuggestion(bacMl, drawMl)
        }
    }
    return best
}

// ────────────────────────────────────────────────
// Peptide reconstitution
// ────────────────────────────────────────────────

data class PeptideResult(
    val concMcgPerMl: Double,
    val drawMl: Double,
    val reading: SyringeReading,
    val markDoseMcg: Double,
    val dosesInVial: Int,
    val weeksOfSupply: Double
)

fun calculatePeptide(
    vialMgInput: String,
    bacWaterMlInput: String,
    doseMcgInput: String,
    syringe: SyringeOption,
    pinsPerWeek: Double
): CalcResult<PeptideResult> {
    val collector = ProblemCollector()
    val vialMg = collector.positive("Vial", vialMgInput)
    val bacWaterMl = collector.positive("BAC water", bacWaterMlInput)
    val doseMcg = collector.positive("Dose", doseMcgInput)
    if (collector.problems.isNotEmpty()) return CalcResult.Invalid(collector.problems)

    val concMcgPerMl = (vialMg * 1000.0) / bacWaterMl
    val drawMl = doseMcg / concMcgPerMl
    val reading = readSyringe(drawMl, syringe)
    val dosesInVial = wholeDoses(bacWaterMl, drawMl)
    return CalcResult.Ok(
        PeptideResult(
            concMcgPerMl = concMcgPerMl,
            drawMl = drawMl,
            reading = reading,
            markDoseMcg = reading.markMl * concMcgPerMl,
            dosesInVial = dosesInVial,
            weeksOfSupply = dosesInVial / pinsPerWeek
        )
    )
}

// ────────────────────────────────────────────────
// Multi-peptide blend
// ────────────────────────────────────────────────

data class BlendInput(val name: String, val mgInput: String)

data class BlendLine(
    val name: String,
    val concMcgPerMl: Double,
    val deliveredMcg: Double,
    val markDeliveredMcg: Double
)

data class BlendResult(
    val drawMl: Double,
    val reading: SyringeReading,
    val dosesInVial: Int,
    val weeksOfSupply: Double,
    val lines: List<BlendLine>
)

fun calculateBlend(
    peptides: List<BlendInput>,
    bacWaterMlInput: String,
    targetDoseInput: String,
    primaryIndex: Int,
    syringe: SyringeOption,
    pinsPerWeek: Double
): CalcResult<BlendResult> {
    val collector = ProblemCollector()
    val bacWaterMl = collector.positive("BAC water", bacWaterMlInput)
    val targetDoseMcg = collector.positive("Target dose", targetDoseInput)
    val amountsMg = peptides.map { collector.positive(it.name.ifBlank { "Peptide" }, it.mgInput) }
    if (primaryIndex !in peptides.indices) collector.problems += "Choose which peptide the dose is based on"
    if (collector.problems.isNotEmpty()) return CalcResult.Invalid(collector.problems)

    val concentrations = amountsMg.map { (it * 1000.0) / bacWaterMl }
    val drawMl = targetDoseMcg / concentrations[primaryIndex]
    val reading = readSyringe(drawMl, syringe)
    val dosesInVial = wholeDoses(bacWaterMl, drawMl)
    return CalcResult.Ok(
        BlendResult(
            drawMl = drawMl,
            reading = reading,
            dosesInVial = dosesInVial,
            weeksOfSupply = dosesInVial / pinsPerWeek,
            lines = peptides.mapIndexed { idx, peptide ->
                BlendLine(
                    name = peptide.name,
                    concMcgPerMl = concentrations[idx],
                    deliveredMcg = concentrations[idx] * drawMl,
                    markDeliveredMcg = concentrations[idx] * reading.markMl
                )
            }
        )
    )
}

/** Where the primary peptide ends up after removing [removedIndex], or -1 if it was the one removed. */
fun primaryIndexAfterRemoval(primaryIndex: Int, removedIndex: Int): Int = when {
    removedIndex == primaryIndex -> -1
    removedIndex < primaryIndex -> primaryIndex - 1
    else -> primaryIndex
}

// ────────────────────────────────────────────────
// Oil stack
// ────────────────────────────────────────────────

data class CompoundInput(
    val name: String,
    val concInput: String,
    val weeklyDoseInput: String,
    val vialMlInput: String
)

data class CompoundLine(
    val name: String,
    val pinMg: Double,
    val drawMl: Double,
    val reading: SyringeReading,
    val markDeliveredMg: Double,
    val weeksOfSupply: Double,
    val mlForCycle: Double,
    val vialsForCycle: Int
)

data class StackResult(
    val lines: List<CompoundLine>,
    val totalPins: Int,
    val total: SyringeReading
)

fun calculateStack(
    compounds: List<CompoundInput>,
    syringe: SyringeOption,
    frequency: FrequencyOption,
    cycleWeeksInput: String
): CalcResult<StackResult> {
    val collector = ProblemCollector()
    val cycleWeeks = collector.positive("Length", cycleWeeksInput)
    val parsed = compounds.mapIndexed { idx, compound ->
        val label = compound.name.ifBlank { "Compound ${idx + 1}" }
        Triple(
            collector.positive("$label concentration", compound.concInput),
            collector.positive("$label weekly dose", compound.weeklyDoseInput),
            collector.positive("$label vial", compound.vialMlInput)
        )
    }
    if (compounds.isEmpty()) collector.problems += "Add at least one compound"
    if (collector.problems.isNotEmpty()) return CalcResult.Invalid(collector.problems)

    val totalPins = floor(cycleWeeks * frequency.pinsPerWeek + EPSILON).toInt()
    if (totalPins < 1) return CalcResult.Invalid(listOf("Length: Too short for even one injection"))
    var runningMl = 0.0
    var previousMarkMl = 0.0
    val lines = compounds.mapIndexed { idx, compound ->
        val (conc, weeklyMg, vialMl) = parsed[idx]
        val pinMg = weeklyMg / frequency.pinsPerWeek
        val drawMl = pinMg / conc
        runningMl += drawMl
        val reading = readSyringe(runningMl, syringe)
        val markDeliveredMg = (reading.markMl - previousMarkMl) * conc
        previousMarkMl = reading.markMl
        val mlForCycle = drawMl * totalPins
        CompoundLine(
            name = compound.name,
            pinMg = pinMg,
            drawMl = drawMl,
            reading = reading,
            markDeliveredMg = markDeliveredMg,
            weeksOfSupply = wholeDoses(vialMl, drawMl) / frequency.pinsPerWeek,
            mlForCycle = mlForCycle,
            vialsForCycle = ceil(mlForCycle / vialMl - EPSILON).toInt()
        )
    }
    return CalcResult.Ok(StackResult(lines, totalPins, lines.last().reading))
}

private fun wholeDoses(totalMl: Double, drawMl: Double): Int =
    floor(totalMl / drawMl + EPSILON).toInt()

/** One injection of the whole stack. Only a multi-compound stack needs separate vial draws. */
fun stackLogRequest(stack: StackResult): LogDoseRequest = LogDoseRequest(
    compound = stack.lines.joinToString(" + ") { it.name },
    doseAmount = trimNumber(stack.lines.sumOf { it.pinMg }),
    doseUnit = "mg",
    volumeMl = stack.total.exactMl,
    vialDraws = stack.lines.takeIf { it.size > 1 }.orEmpty().map { it.name to it.drawMl }
)

/** Null if the preset's saved numbers can't be calculated. */
fun SavedCycleDto.logRequest(frequency: FrequencyOption): LogDoseRequest? {
    val inputs = compounds.map { CompoundInput(it.name, it.conc, it.dose, it.vialMl) }
    // Length doesn't change the dose per injection, and older presets may not have one.
    val result = calculateStack(inputs, DEFAULT_SYRINGE, frequency, "1")
    return (result as? CalcResult.Ok)?.value?.let(::stackLogRequest)
}

// ────────────────────────────────────────────────
// Vial duration
// ────────────────────────────────────────────────

fun vialLastsLabel(weeks: Double): String =
    String.format(Locale.US, "Vial lasts ~%.1f wks", weeks)

/** A stack's vials run out at different times, so this reports the first one to go. */
fun stackLastsLabel(result: StackResult): String {
    val shortest = result.lines.minOf { it.weeksOfSupply }
    return if (result.lines.size == 1) {
        vialLastsLabel(shortest)
    } else {
        String.format(Locale.US, "First vial lasts ~%.1f wks", shortest)
    }
}

private fun frequencyFor(label: String): FrequencyOption? =
    FREQUENCY_OPTIONS.find { it.label == label }

/** Presets saved before schedules were stored have no frequency, so these return null for them. */
fun SavedCycleDto.lastsLabel(): String? {
    val frequency = frequencyFor(frequencyLabel) ?: return null
    val inputs = compounds.map { CompoundInput(it.name, it.conc, it.dose, it.vialMl) }
    // Cycle length doesn't change how long a vial lasts, and older presets may not have one.
    val result = calculateStack(inputs, DEFAULT_SYRINGE, frequency, "1")
    return (result as? CalcResult.Ok)?.value?.let(::stackLastsLabel)
}

fun SavedBlendDto.lastsLabel(): String? {
    val frequency = frequencyFor(frequencyLabel) ?: return null
    val result = calculateBlend(
        peptides.map { BlendInput(it.name, it.mg) },
        bacWater,
        targetDose,
        primaryIndex,
        DEFAULT_SYRINGE,
        frequency.pinsPerWeek
    )
    return (result as? CalcResult.Ok)?.value?.let { vialLastsLabel(it.weeksOfSupply) }
}

fun SavedPeptideDto.lastsLabel(): String? {
    val frequency = frequencyFor(frequencyLabel) ?: return null
    val result = calculatePeptide(vial, bac, dose, DEFAULT_SYRINGE, frequency.pinsPerWeek)
    return (result as? CalcResult.Ok)?.value?.let { vialLastsLabel(it.weeksOfSupply) }
}

// ────────────────────────────────────────────────
// Scheduling
// ────────────────────────────────────────────────

/** Spreads doses over whole days, so twice weekly lands on days 0, 3, 7, 10, 14 rather than drifting by 12 hours. */
fun occurrenceDayOffset(
    index: Int,
    pinsPerWeek: Double,
    weekOffsets: List<Int> = emptyList()
): Int = if (weekOffsets.isEmpty()) {
    floor(index * 7.0 / pinsPerWeek + EPSILON).toInt()
} else {
    index / weekOffsets.size * 7 + weekOffsets[index % weekOffsets.size]
}

/** Steps in calendar days so the clock time survives DST. */
fun occurrenceAt(
    startMillis: Long,
    pinsPerWeek: Double,
    index: Int,
    timeZone: TimeZone = TimeZone.getDefault(),
    weekOffsets: List<Int> = emptyList()
): Long = Calendar.getInstance(timeZone).apply {
    timeInMillis = startMillis
    add(Calendar.DAY_OF_YEAR, occurrenceDayOffset(index, pinsPerWeek, weekOffsets))
}.timeInMillis

/** The first occurrence strictly after [afterMillis], or null once [maxOccurrences] have passed. */
fun nextOccurrence(
    startMillis: Long,
    pinsPerWeek: Double,
    afterMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
    maxOccurrences: Int? = null,
    weekOffsets: List<Int> = emptyList()
): Long? {
    // Jump close to the target instead of stepping from the first dose every time.
    val estimated = floor(((afterMillis - startMillis).toDouble() / 86_400_000.0) * (pinsPerWeek / 7.0)).toInt() - 2
    var index = maxOf(0, estimated)
    if (maxOccurrences != null) index = minOf(index, maxOccurrences)
    while (maxOccurrences == null || index < maxOccurrences) {
        val atMillis = occurrenceAt(startMillis, pinsPerWeek, index, timeZone, weekOffsets)
        if (atMillis > afterMillis) return atMillis
        index++
    }
    return null
}

/** Sites never used come first, then whichever was used longest ago. */
fun suggestNextSite(sites: List<String>, usedNewestFirst: List<String>): String? =
    sites.firstOrNull { it !in usedNewestFirst }
        ?: sites.maxByOrNull { usedNewestFirst.indexOf(it) }
