package com.example.dosagecalculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

class PeptideViewModel(private val repository: CalculatorRepository) : ViewModel() {
    var peptideName by mutableStateOf("BPC-157")
    var vialMgInput by mutableStateOf("5")
    var bacWaterMlInput by mutableStateOf("2.0")
    var desiredDoseMcgInput by mutableStateOf("250")
    var unit by mutableStateOf(PeptideUnit.MCG)
        private set
    var activeQuickPresetId by mutableStateOf<String?>(null)
        private set

    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
        private set
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
        private set

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedPeptideDto>>(emptyList())
        private set
    var unreadablePresets by mutableIntStateOf(0)
        private set

    private var markSpacings: Map<String, Double> = emptyMap()

    /** Everything on screen, in the same form a preset is saved in. */
    val inputs: SavedPeptideDto get() = snapshot("")

    val result: CalcResult<PeptideResult>
        get() = inputs.calculate(selectedSyringe, selectedFrequency.pinsPerWeek)

    val doseEquivalenceText: String?
        get() = doseEquivalence(peptideName, desiredDoseMcgInput, unit)

    init {
        reload()
    }

    fun reload() {
        markSpacings = repository.syringeMarks()
        val active = repository.activePeptide()
        if (active != null) apply(active) else selectedSyringe = resolve(selectedSyringe)
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = repository.peptides()
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    private fun resolve(syringe: SyringeOption): SyringeOption =
        markSpacings[syringe.label]?.let { syringe.withMarkSpacing(it) } ?: syringe

    private fun apply(peptide: SavedPeptideDto) {
        peptideName = peptide.name
        vialMgInput = peptide.vial
        bacWaterMlInput = peptide.bac
        desiredDoseMcgInput = peptide.dose
        unit = PeptideUnit.fromKey(peptide.doseUnit)
        selectedSyringe = resolve(SYRINGE_OPTIONS.find { it.label == peptide.syringeLabel } ?: selectedSyringe)
        FREQUENCY_OPTIONS.find { it.label == peptide.frequencyLabel }?.let { selectedFrequency = it }
    }

    fun selectUnit(newUnit: PeptideUnit) {
        unit = newUnit
        activeQuickPresetId = null
        saveActive()
    }

    fun applyQuickPreset(preset: HghPeptidePreset) {
        activeQuickPresetId = preset.id
        peptideName = preset.peptideName
        vialMgInput = preset.vialMg
        bacWaterMlInput = preset.bacWaterMl
        desiredDoseMcgInput = preset.defaultDose
        unit = preset.unit
        saveActive()
    }

    /** Typing into a field means the inputs no longer match the quick preset chip. */
    fun onInputEdited() {
        activeQuickPresetId = null
        saveActive()
    }

    fun selectSyringe(syringe: SyringeOption) {
        selectedSyringe = resolve(syringe)
        saveActive()
    }

    fun selectFrequency(frequency: FrequencyOption) {
        selectedFrequency = frequency
        saveActive()
    }

    fun setMarkSpacing(markMl: Double) {
        selectedSyringe = selectedSyringe.withMarkSpacing(markMl)
        markSpacings = markSpacings + (selectedSyringe.label to markMl)
        repository.saveSyringeMark(selectedSyringe.label, markMl)
        saveActive()
    }

    private fun snapshot(presetName: String) = SavedPeptideDto(
        presetName = presetName,
        name = peptideName,
        vial = vialMgInput,
        bac = bacWaterMlInput,
        dose = desiredDoseMcgInput,
        syringeLabel = selectedSyringe.label,
        frequencyLabel = selectedFrequency.label,
        doseUnit = unit.key
    )

    fun saveActive() {
        activePreset = null
        repository.saveActivePeptide(snapshot(""))
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = repository.savePeptide(snapshot(name))
        refreshPresets()
        if (saved) {
            presetNameInput = ""
            activePreset = name
        }
        return saved
    }

    fun loadPreset(presetName: String) {
        savedPresets.firstOrNull { it.presetName == presetName }?.let {
            apply(it)
            activeQuickPresetId = null
            repository.saveActivePeptide(snapshot(""))
            activePreset = it.presetName
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = repository.deletePeptide(presetName) ?: return null
        if (activePreset.equals(presetName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                repository.restorePeptide(presetName, removed)
                refreshPresets()
            }
        }
    }
}
