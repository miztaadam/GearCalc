package com.example.dosagecalculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

class StackViewModel(private val repository: CalculatorRepository) : ViewModel() {
    val palette = PALETTE
    val syringeOptions = SYRINGE_OPTIONS
    val frequencies = FREQUENCY_OPTIONS

    val compounds = mutableStateListOf<CompoundState>()
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
    var cycleWeeksInput by mutableStateOf("12")

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedCycleDto>>(emptyList())
        private set
    var unreadablePresets by mutableIntStateOf(0)
        private set

    private var markSpacings: Map<String, Double> = emptyMap()

    val result: CalcResult<StackResult>
        get() = calculateStack(compounds.map { it.toInput() }, selectedSyringe, selectedFrequency, cycleWeeksInput)

    init {
        reload()
    }

    fun reload() {
        markSpacings = repository.syringeMarks()
        val stored = repository.activeStack().orEmpty()
        setCompounds(stored.ifEmpty { DEFAULT_STACK })
        // Persist the starting point too, so a backup taken before the first edit isn't empty.
        if (stored.isEmpty()) saveActive()
        val settings = repository.stackSettings()
        selectedSyringe = resolve(syringeOptions.find { it.label == settings?.syringeLabel } ?: selectedSyringe)
        settings?.let {
            frequencies.find { option -> option.label == it.frequencyLabel }?.let { selectedFrequency = it }
            cycleWeeksInput = it.lengthWeeks
        }
        refreshPresets()
    }

    private fun setCompounds(inputs: List<CompoundInput>) {
        compounds.clear()
        inputs.forEachIndexed { i, c ->
            compounds.add(CompoundState(c.name, c.concInput, c.weeklyDoseInput, c.vialMlInput, palette[i % palette.size]))
        }
    }

    private fun refreshPresets() {
        val loaded = repository.cycles()
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    /** Applies the mark spacing remembered for this physical syringe, if one was chosen. */
    private fun resolve(syringe: SyringeOption): SyringeOption =
        markSpacings[syringe.label]?.let { syringe.withMarkSpacing(it) } ?: syringe

    fun selectSyringe(syringe: SyringeOption) {
        selectedSyringe = resolve(syringe)
        saveSettings()
    }

    fun selectFrequency(frequency: FrequencyOption) {
        selectedFrequency = frequency
        saveSettings()
    }

    fun setMarkSpacing(markMl: Double) {
        selectedSyringe = selectedSyringe.withMarkSpacing(markMl)
        markSpacings = markSpacings + (selectedSyringe.label to markMl)
        repository.saveSyringeMark(selectedSyringe.label, markMl)
        saveSettings()
    }

    fun saveActive() {
        activePreset = null
        repository.saveActiveStack(compounds.map { it.toInput() })
    }

    fun saveSettings() {
        activePreset = null
        repository.saveStackSettings(StackSettings(selectedSyringe.label, selectedFrequency.label, cycleWeeksInput))
    }

    fun addCompound() {
        val next = compounds.size
        compounds.add(CompoundState("Compound ${next + 1}", "200", "150", "10", palette[next % palette.size]))
        saveActive()
    }

    fun removeCompound(index: Int) {
        if (compounds.size > 1) {
            compounds.removeAt(index)
            setCompounds(compounds.map { it.toInput() })
            saveActive()
        }
    }

    fun moveCompound(index: Int, delta: Int) {
        val target = index + delta
        if (index !in compounds.indices || target !in compounds.indices) return
        val inputs = compounds.map { it.toInput() }.toMutableList()
        val moved = inputs.removeAt(index)
        inputs.add(target, moved)
        setCompounds(inputs)
        saveActive()
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = repository.saveCycle(
            SavedCycleDto(
                cycleName = name,
                syringeLabel = selectedSyringe.label,
                frequencyLabel = selectedFrequency.label,
                lengthWeeks = cycleWeeksInput,
                compounds = compounds.map { CompoundDataDto(it.name, it.concInput, it.weeklyDoseInput, it.vialMlInput) }
            )
        )
        refreshPresets()
        if (saved) {
            presetNameInput = ""
            activePreset = name
        }
        return saved
    }

    fun loadPreset(cycleName: String) {
        val preset = savedPresets.firstOrNull { it.cycleName == cycleName } ?: return
        setCompounds(preset.compounds.map { CompoundInput(it.name, it.conc, it.dose, it.vialMl) })
        repository.saveActiveStack(compounds.map { it.toInput() })
        selectedSyringe = resolve(syringeOptions.find { it.label == preset.syringeLabel } ?: selectedSyringe)
        frequencies.find { it.label == preset.frequencyLabel }?.let { selectedFrequency = it }
        if (preset.lengthWeeks.isNotBlank()) cycleWeeksInput = preset.lengthWeeks
        repository.saveStackSettings(StackSettings(selectedSyringe.label, selectedFrequency.label, cycleWeeksInput))
        activePreset = preset.cycleName
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(cycleName: String): (() -> Unit)? {
        val removed = repository.deleteCycle(cycleName) ?: return null
        if (activePreset.equals(cycleName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                repository.restoreCycle(removed)
                refreshPresets()
            }
        }
    }
}
