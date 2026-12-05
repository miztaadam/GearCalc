package com.example.dosagecalculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

// ────────────────────────────────────────────────
// Editable state
// ────────────────────────────────────────────────

class CompoundState(
    initialName: String,
    initialConc: String,
    initialWeeklyDose: String,
    initialVialMl: String,
    val color: Color
) {
    var name by mutableStateOf(initialName)
    var concInput by mutableStateOf(initialConc)
    var weeklyDoseInput by mutableStateOf(initialWeeklyDose)
    var vialMlInput by mutableStateOf(initialVialMl)

    fun toInput() = CompoundInput(name, concInput, weeklyDoseInput, vialMlInput)
}

class BlendPeptideState(initialName: String, initialMg: String, val color: Color) {
    var name by mutableStateOf(initialName)
    var mgInput by mutableStateOf(initialMg)
}

// ────────────────────────────────────────────────
// Saved forms
// ────────────────────────────────────────────────

data class SavedCycleDto(
    val cycleName: String,
    val syringeLabel: String,
    val frequencyLabel: String,
    val lengthWeeks: String,
    val compounds: List<CompoundDataDto>
)

data class BlendPeptideDto(val name: String, val mg: String)

data class SavedBlendDto(
    val presetName: String,
    val bacWater: String,
    val targetDose: String,
    val primaryIndex: Int,
    val frequencyLabel: String,
    val syringeLabel: String,
    val peptides: List<BlendPeptideDto>
)

data class SavedPeptideDto(
    val presetName: String,
    val name: String,
    val vial: String,
    val bac: String,
    val dose: String,
    val syringeLabel: String,
    val frequencyLabel: String,
    val doseUnit: String = PeptideUnit.MCG.key
)

data class CompoundDataDto(val name: String, val conc: String, val dose: String, val vialMl: String)

data class StackSettings(val syringeLabel: String, val frequencyLabel: String, val lengthWeeks: String)

val PALETTE = listOf(
    Color(0xFF00E5FF), Color(0xFFA855F7), Color(0xFF34D399),
    Color(0xFFFBBF24), Color(0xFFF472B6)
)

val DEFAULT_STACK = listOf(CompoundInput("Testosterone E", "250", "300", "10"))

// ────────────────────────────────────────────────
// Quick presets
// ────────────────────────────────────────────────

data class HghPeptidePreset(
    val id: String,
    val chipLabel: String,
    val peptideName: String,
    val vialMg: String,
    val bacWaterMl: String,
    val defaultDose: String,
    val unit: PeptideUnit
)

val HGH_QUICK_PRESETS = listOf(
    // In IU mode both the vial and the dose are in IU, so these vials are entered as their IU size.
    HghPeptidePreset("hgh_10iu", "HGH 10 IU", HGH_COMPOUND, "10", "1.0", "2.0", PeptideUnit.IU),
    HghPeptidePreset("hgh_36iu", "HGH 36 IU", HGH_COMPOUND, "36", "3.0", "2.0", PeptideUnit.IU),
    HghPeptidePreset("bpc_5mg", "BPC-157 5mg", "BPC-157", "5.0", "2.0", "250", PeptideUnit.MCG),
    HghPeptidePreset("tb_10mg", "TB-500 10mg", "TB-500", "10.0", "2.0", "2500", PeptideUnit.MCG)
)

// ────────────────────────────────────────────────
// Inputs → results. Plain functions, so the exact path from what's on screen to the dose shown is
// unit-tested; the IU bug lived in this step when it was inside a ViewModel.
// ────────────────────────────────────────────────

/** In IU mode the vial and dose are both IU, so no mg/mcg conversion belongs here. */
fun SavedPeptideDto.calculate(syringe: SyringeOption, pinsPerWeek: Double): CalcResult<PeptideResult> =
    calculatePeptide(vial, bac, dose, syringe, pinsPerWeek, PeptideUnit.fromKey(doseUnit))

fun SavedPeptideDto.logRequest(result: PeptideResult) =
    LogDoseRequest(name, dose, PeptideUnit.fromKey(doseUnit).doseUnit, result.drawMl)

/** "≈ 667 mcg" for an IU dose, or the IU equivalent of a mcg dose. Somatropin only. */
fun doseEquivalence(peptideName: String, doseInput: String, unit: PeptideUnit): String? {
    if (!isSomatropin(peptideName)) return null
    val dose = (parsePositive(doseInput) as? DecimalInput.Valid)?.value ?: return null
    return if (unit == PeptideUnit.IU) {
        "≈ ${formatDoseAmount(dose * 1000.0 / 3.0, PeptideUnit.MCG)} mcg"
    } else {
        "≈ ${formatDoseAmount(dose * 3.0 / 1000.0, PeptideUnit.IU)} IU"
    }
}

fun SavedBlendDto.calculate(syringe: SyringeOption, pinsPerWeek: Double): CalcResult<BlendResult> =
    calculateBlend(
        peptides.map { BlendInput(it.name, it.mg) },
        bacWater,
        targetDose,
        primaryIndex,
        syringe,
        pinsPerWeek
    )
