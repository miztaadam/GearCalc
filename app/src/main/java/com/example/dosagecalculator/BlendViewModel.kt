package com.example.dosagecalculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

class BlendViewModel(private val repository: CalculatorRepository) : ViewModel() {
    val blendPeptides = mutableStateListOf<BlendPeptideState>()
    var bacWaterMlInput by mutableStateOf("2.0")
    var targetDoseInput by mutableStateOf("250")
    var primaryIndex by mutableIntStateOf(0)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
        private set
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
        private set

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedBlendDto>>(emptyList())
        private set
    var unreadablePresets by mutableIntStateOf(0)
        private set

    private var markSpacings: Map<String, Double> = emptyMap()

    /** Everything on screen, in the same form a preset is saved in. */
    val inputs: SavedBlendDto get() = snapshot("")

    val result: CalcResult<BlendResult>
        get() = inputs.calculate(selectedSyringe, selectedFrequency.pinsPerWeek)

    init {
        reload()
    }

    fun reload() {
        markSpacings = repository.syringeMarks()
        val active = repository.activeBlend()
        if (active != null && active.peptides.isNotEmpty()) {
            apply(active)
        } else {
            if (blendPeptides.isEmpty()) {
                blendPeptides.add(BlendPeptideState("BPC-157", "5", PALETTE[0]))
                blendPeptides.add(BlendPeptideState("TB-500", "5", PALETTE[1]))
            }
            selectedSyringe = resolve(selectedSyringe)
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = repository.blends()
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    private fun resolve(syringe: SyringeOption): SyringeOption =
        markSpacings[syringe.label]?.let { syringe.withMarkSpacing(it) } ?: syringe

    /** Builds fresh state objects, so edits never reach back into the saved preset. */
    private fun apply(blend: SavedBlendDto) {
        blendPeptides.clear()
        blend.peptides.forEachIndexed { idx, peptide ->
            blendPeptides.add(BlendPeptideState(peptide.name, peptide.mg, PALETTE[idx % PALETTE.size]))
        }
        if (blend.bacWater.isNotBlank()) bacWaterMlInput = blend.bacWater
        if (blend.targetDose.isNotBlank()) targetDoseInput = blend.targetDose
        primaryIndex = blend.primaryIndex.coerceAtMost(blendPeptides.lastIndex).coerceAtLeast(0)
        FREQUENCY_OPTIONS.find { it.label == blend.frequencyLabel }?.let { selectedFrequency = it }
        selectedSyringe = resolve(SYRINGE_OPTIONS.find { it.label == blend.syringeLabel } ?: selectedSyringe)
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

    private fun snapshot(presetName: String) = SavedBlendDto(
        presetName,
        bacWaterMlInput,
        targetDoseInput,
        primaryIndex,
        selectedFrequency.label,
        selectedSyringe.label,
        blendPeptides.map { BlendPeptideDto(it.name, it.mgInput) }
    )

    fun saveActive() {
        activePreset = null
        repository.saveActiveBlend(snapshot(""))
    }

    fun addPeptide() {
        val next = blendPeptides.size
        blendPeptides.add(BlendPeptideState("Peptide ${next + 1}", "5", PALETTE[next % PALETTE.size]))
        saveActive()
    }

    /** Returns true if the removed peptide was the dose basis, which then falls back to the first one. */
    fun removePeptide(index: Int): Boolean {
        val nextPrimary = primaryIndexAfterRemoval(primaryIndex, index)
        blendPeptides.removeAt(index)
        primaryIndex = nextPrimary.coerceAtLeast(0)
        saveActive()
        return nextPrimary < 0
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = repository.saveBlend(snapshot(name))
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
            repository.saveActiveBlend(snapshot(""))
            activePreset = it.presetName
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = repository.deleteBlend(presetName) ?: return null
        if (activePreset.equals(presetName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                repository.restoreBlend(removed)
                refreshPresets()
            }
        }
    }
}
