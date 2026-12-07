package com.example.dosagecalculator

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosagecalculator.ui.theme.LocalGearColors
import kotlin.math.abs

typealias LogDoseAction = (LogDoseRequest) -> Unit

/** Opens the Add Vial form prefilled, for when a vial is actually mixed or opened. */
typealias AddVialAction = (name: String, totalMlInput: String, drawMl: Double, frequency: FrequencyOption) -> Unit

private val CONC_PRESETS = listOf("50", "100", "150", "200", "250", "300", "400", "500")
private val VIAL_MG_PRESETS = listOf("2", "5", "10")
private val BAC_ML_PRESETS = listOf("1", "2", "3")
private val DOSE_MCG_PRESETS = listOf("100", "250", "500")

@Composable
private fun AddToVialsButton(onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        interactionSource = interaction,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tactilePress(interaction)
    ) {
        Icon(
            Icons.Outlined.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(ButtonDefaults.IconSize)
        )
        Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
        Text(stringResource(R.string.add_to_vials))
    }
}

@Composable
private fun CalculatorColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
private fun ColourDot(color: Color, sizeDp: Int = 10) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun QuickChipsRow(
    values: List<String>,
    unit: String,
    currentInput: String,
    onSelect: (String) -> Unit,
    trailingChip: (@Composable () -> Unit)? = null
) {
    val currentNum = positiveOrNull(currentInput)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        values.forEach { preset ->
            val selected = currentNum != null && abs(currentNum - preset.toDouble()) < EPSILON
            FilterChip(
                selected = selected,
                onClick = { onSelect(preset) },
                leadingIcon = if (selected) {
                    { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else null,
                label = { Text("$preset $unit") },
                shape = RoundedCornerShape(10.dp)
            )
        }
        trailingChip?.invoke()
    }
}

@Composable
private fun CleanBacChip(
    suggestion: BacSuggestion,
    syringe: SyringeOption,
    onApply: () -> Unit
) {
    AssistChip(
        onClick = onApply,
        leadingIcon = {
            Icon(
                Icons.Outlined.AutoFixHigh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        },
        label = {
            Text(
                "Clean mark: ${trimNumber(suggestion.bacWaterMl)} mL → ${formatMark(suggestion.drawMl, syringe)}",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
        shape = RoundedCornerShape(10.dp)
    )
}

@Composable
private fun CompoundCard(
    accentColor: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    val gear = LocalGearColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, gear.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .fillMaxHeight()
                    .padding(vertical = 14.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(accentColor)
            )
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content
            )
        }
    }
}

// ────────────────────────────────────────────────
// Oil Stack Screen
// ────────────────────────────────────────────────

@Composable
fun MultiCompoundStackScreen(viewModel: StackViewModel, onLogDose: LogDoseAction, onAddVial: AddVialAction) {
    val gear = LocalGearColors.current
    val resources = LocalResources.current
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val addInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = stringResource(R.string.stack_presets),
                    nameLabel = stringResource(R.string.stack_preset_name),
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.cycleName,
                            listOfNotNull(
                                resources.getQuantityString(R.plurals.compound_count, it.compounds.size, it.compounds.size),
                                it.lastsLabel()
                            ).joinToString("  •  ")
                        )
                    },
                    currentLasts = (result as? CalcResult.Ok)?.value?.let(::stackLastsLabel),
                    activePreset = viewModel.activePreset,
                    unreadable = viewModel.unreadablePresets,
                    nameInput = viewModel.presetNameInput,
                    onNameChange = { viewModel.presetNameInput = it },
                    onSave = viewModel::savePreset,
                    onLoad = viewModel::loadPreset,
                    onDelete = viewModel::deletePreset
                )

                SyringePicker(
                    syringe = syringe,
                    options = viewModel.syringeOptions,
                    onSelect = viewModel::selectSyringe,
                    onMarkSpacingChange = viewModel::setMarkSpacing,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OptionDropdown(
                        label = stringResource(R.string.schedule),
                        selected = viewModel.selectedFrequency,
                        options = viewModel.frequencies,
                        optionLabel = { it.label },
                        onSelect = viewModel::selectFrequency,
                        modifier = Modifier.weight(2f),
                        selectedLabel = { it.shortLabel }
                    )
                    DecimalField(
                        value = viewModel.cycleWeeksInput,
                        onValueChange = {
                            viewModel.cycleWeeksInput = it
                            viewModel.saveSettings()
                        },
                        label = stringResource(R.string.weeks),
                        modifier = Modifier.weight(1f)
                    )
                }

                viewModel.compounds.forEachIndexed { index, item ->
                    val safeName = item.name.trim().ifEmpty { "Compound ${index + 1}" }
                    CompoundCard(accentColor = gear.compoundAt(index)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedTextField(
                                value = item.name,
                                onValueChange = {
                                    item.name = it
                                    viewModel.saveActive()
                                },
                                label = { Text(stringResource(R.string.name)) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            if (viewModel.compounds.size > 1) {
                                IconButton(
                                    onClick = { viewModel.moveCompound(index, -1) },
                                    enabled = index > 0
                                ) {
                                    Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Move $safeName up")
                                }
                                IconButton(
                                    onClick = { viewModel.moveCompound(index, 1) },
                                    enabled = index < viewModel.compounds.lastIndex
                                ) {
                                    Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Move $safeName down")
                                }
                                IconButton(onClick = { viewModel.removeCompound(index) }) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.vial_remove, safeName),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        QuickChipsRow(
                            values = CONC_PRESETS,
                            unit = "mg/mL",
                            currentInput = item.concInput,
                            onSelect = { preset ->
                                item.concInput = preset
                                viewModel.saveActive()
                            }
                        )

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DecimalField(
                                value = item.concInput,
                                onValueChange = {
                                    item.concInput = it
                                    viewModel.saveActive()
                                },
                                label = stringResource(R.string.mg_per_ml),
                                modifier = Modifier.weight(1f)
                            )
                            DecimalField(
                                value = item.weeklyDoseInput,
                                onValueChange = {
                                    item.weeklyDoseInput = it
                                    viewModel.saveActive()
                                },
                                label = stringResource(R.string.mg_per_week),
                                modifier = Modifier.weight(1f)
                            )
                            DecimalField(
                                value = item.vialMlInput,
                                onValueChange = {
                                    item.vialMlInput = it
                                    viewModel.saveActive()
                                },
                                label = stringResource(R.string.vial_ml),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.addCompound() },
                    interactionSource = addInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactilePress(addInteraction)
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.add_compound))
                }

                if (result is CalcResult.Ok) {
                    SectionCard(stringResource(R.string.stack_cumulative)) {
                        Text(
                            pluralStringResource(R.plurals.injections_scheduled, result.value.totalPins, result.value.totalPins),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        result.value.lines.forEachIndexed { idx, line ->
                            if (idx > 0) HorizontalDivider(color = gear.hairline)
                            StackLineRow(idx, line, syringe, gear.compoundAt(idx))
                            AddToVialsButton(onClick = {
                                onAddVial(
                                    line.name.trim().ifEmpty { "Compound ${idx + 1}" },
                                    viewModel.compounds.getOrNull(idx)?.vialMlInput.orEmpty(),
                                    line.drawMl,
                                    viewModel.selectedFrequency
                                )
                            })
                        }
                    }
                }
            }
        }

        val output = (result as? CalcResult.Ok)?.value
        ResultBar(
            syringe = syringe,
            reading = output?.total,
            segments = output?.lines.orEmpty().mapIndexed { idx, line ->
                SyringeSegment(line.drawMl, gear.compoundAt(idx))
            },
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            warnings = output?.let { stackWarnings(it, syringe) },
            onSelectSyringe = viewModel::selectSyringe,
            onLogDose = { output?.let { onLogDose(stackLogRequest(it)) } }
        )
    }
}

@Composable
private fun StackLineRow(index: Int, line: CompoundLine, syringe: SyringeOption, accentColor: Color) {
    val gear = LocalGearColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ColourDot(accentColor, sizeDp = 10)
                Text(
                    stringResource(R.string.stack_line_name, index + 1, line.name),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, gear.hairline),
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.End) {
                    Text(stringResource(R.string.pull_to), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        formatVolume(line.reading.exactMl, syringe),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        stringResource(R.string.nearest_mark, formatMark(line.reading.markMl, syringe)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        roundingShortLabel(line.reading, syringe),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (line.reading.direction == Rounding.Up) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            pluralStringResource(
                R.plurals.stack_line_supply,
                line.vialsForCycle,
                formatFixed(line.drawMl, 3),
                formatFixed(line.weeksOfSupply, 1),
                line.vialsForCycle
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.stack_line_target, formatFixed(line.pinMg, 1), formatFixed(line.markDeliveredMg, 1)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ────────────────────────────────────────────────
// Peptide Reconstitution Screen
// ────────────────────────────────────────────────

@Composable
fun PeptideReconstitutionScreen(viewModel: PeptideViewModel, onLogDose: LogDoseAction, onAddVial: AddVialAction) {
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val unit = viewModel.unit
    val cleanBac = remember(viewModel.vialMgInput, viewModel.desiredDoseMcgInput, viewModel.bacWaterMlInput, syringe, unit) {
        suggestBacWater(
            vialAmountInput = viewModel.vialMgInput,
            doseInput = viewModel.desiredDoseMcgInput,
            currentBacInput = viewModel.bacWaterMlInput,
            syringe = syringe,
            unit = unit,
            limit = 1
        ).firstOrNull()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = stringResource(R.string.peptide_presets),
                    nameLabel = stringResource(R.string.preset_name),
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.presetName,
                            listOfNotNull("${it.dose} ${PeptideUnit.fromKey(it.doseUnit).doseUnit}", it.lastsLabel())
                                .joinToString("  •  ")
                        )
                    },
                    currentLasts = (result as? CalcResult.Ok)?.value?.let { vialLastsLabel(it.weeksOfSupply) },
                    activePreset = viewModel.activePreset,
                    unreadable = viewModel.unreadablePresets,
                    nameInput = viewModel.presetNameInput,
                    onNameChange = { viewModel.presetNameInput = it },
                    onSave = viewModel::savePreset,
                    onLoad = viewModel::loadPreset,
                    onDelete = viewModel::deletePreset
                )

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.quick_vial_presets),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HGH_QUICK_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = viewModel.activeQuickPresetId == preset.id,
                                onClick = { viewModel.applyQuickPreset(preset) },
                                label = { Text(preset.chipLabel) },
                                shape = RoundedCornerShape(10.dp),
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }

                SectionCard(stringResource(R.string.reconstitution)) {
                    OutlinedTextField(
                        value = viewModel.peptideName,
                        onValueChange = {
                            viewModel.peptideName = it
                            viewModel.onInputEdited()
                        },
                        label = { Text(stringResource(R.string.name)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    DecimalField(
                        value = viewModel.vialMgInput,
                        onValueChange = {
                            viewModel.vialMgInput = it
                            viewModel.onInputEdited()
                        },
                        label = stringResource(R.string.vial_amount, unit.vialUnit),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (unit == PeptideUnit.MCG) {
                        QuickChipsRow(
                            values = VIAL_MG_PRESETS,
                            unit = "mg",
                            currentInput = viewModel.vialMgInput,
                            onSelect = {
                                viewModel.vialMgInput = it
                                viewModel.onInputEdited()
                            }
                        )
                    }
                    DecimalField(
                        value = viewModel.bacWaterMlInput,
                        onValueChange = {
                            viewModel.bacWaterMlInput = it
                            viewModel.onInputEdited()
                        },
                        label = stringResource(R.string.bac_water),
                        modifier = Modifier.fillMaxWidth()
                    )
                    QuickChipsRow(
                        values = BAC_ML_PRESETS,
                        unit = "mL",
                        currentInput = viewModel.bacWaterMlInput,
                        onSelect = {
                            viewModel.bacWaterMlInput = it
                            viewModel.onInputEdited()
                        },
                        trailingChip = cleanBac?.let { suggestion ->
                            {
                                CleanBacChip(
                                    suggestion = suggestion,
                                    syringe = syringe,
                                    onApply = {
                                        viewModel.bacWaterMlInput = trimNumber(suggestion.bacWaterMl)
                                        viewModel.onInputEdited()
                                    }
                                )
                            }
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            stringResource(R.string.dose_unit),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PeptideUnit.entries.forEach { option ->
                                FilterChip(
                                    selected = unit == option,
                                    onClick = { viewModel.selectUnit(option) },
                                    label = { Text(option.doseUnit) },
                                    shape = RoundedCornerShape(10.dp)
                                )
                            }
                        }
                    }

                    DecimalField(
                        value = viewModel.desiredDoseMcgInput,
                        onValueChange = {
                            viewModel.desiredDoseMcgInput = it
                            viewModel.onInputEdited()
                        },
                        label = stringResource(R.string.dose_with_unit, unit.doseUnit),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (unit == PeptideUnit.MCG) {
                        QuickChipsRow(
                            values = DOSE_MCG_PRESETS,
                            unit = "mcg",
                            currentInput = viewModel.desiredDoseMcgInput,
                            onSelect = {
                                viewModel.desiredDoseMcgInput = it
                                viewModel.onInputEdited()
                            }
                        )
                    }

                    viewModel.doseEquivalenceText?.let { equivalence ->
                        val draw = (result as? CalcResult.Ok)?.value?.let { formatVolume(it.drawMl, syringe) }
                        Text(
                            listOfNotNull(equivalence, draw).joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                        )
                    }

                    SyringePicker(
                        syringe = syringe,
                        options = SYRINGE_OPTIONS,
                        onSelect = viewModel::selectSyringe,
                        onMarkSpacingChange = viewModel::setMarkSpacing,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OptionDropdown(
                        label = stringResource(R.string.injection_frequency),
                        selected = viewModel.selectedFrequency,
                        options = FREQUENCY_OPTIONS,
                        optionLabel = { it.label },
                        onSelect = viewModel::selectFrequency,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (result is CalcResult.Ok) {
                    val output = result.value
                    SectionCard(stringResource(R.string.details)) {
                        Text(
                            vialLastsLabel(output.weeksOfSupply),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            stringResource(
                                R.string.peptide_mark_gives,
                                formatMark(output.reading.markMl, syringe),
                                formatDoseAmount(output.markDose, unit),
                                unit.doseUnit
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            stringResource(
                                R.string.peptide_concentration,
                                formatDoseAmount(output.concPerMl, unit),
                                unit.doseUnit,
                                formatDoseCount(output.dosesInVial)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AddToVialsButton(onClick = {
                            onAddVial(viewModel.peptideName, viewModel.bacWaterMlInput, output.drawMl, viewModel.selectedFrequency)
                        })
                    }
                }
            }
        }

        val output = (result as? CalcResult.Ok)?.value
        ResultBar(
            syringe = syringe,
            reading = output?.reading,
            segments = output?.let { listOf(SyringeSegment(it.drawMl, MaterialTheme.colorScheme.primary)) }.orEmpty(),
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            warnings = output?.let { peptideWarnings(it, syringe) },
            onSelectSyringe = viewModel::selectSyringe,
            onLogDose = { output?.let { onLogDose(viewModel.inputs.logRequest(it)) } }
        )
    }
}

// ────────────────────────────────────────────────
// Multi-Peptide Blend Screen
// ────────────────────────────────────────────────

@Composable
fun MultiPeptideBlendScreen(viewModel: BlendViewModel, onLogDose: LogDoseAction, onAddVial: AddVialAction) {
    val gear = LocalGearColors.current
    val messages = LocalMessages.current
    val resources = LocalResources.current
    val blendPeptides = viewModel.blendPeptides
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val vialName = blendPeptides.joinToString(" + ") { it.name }
    val primaryMgInput = blendPeptides.getOrNull(viewModel.primaryIndex)?.mgInput.orEmpty()
    val cleanBac = remember(primaryMgInput, viewModel.targetDoseInput, viewModel.bacWaterMlInput, syringe) {
        suggestBacWater(
            vialAmountInput = primaryMgInput,
            doseInput = viewModel.targetDoseInput,
            currentBacInput = viewModel.bacWaterMlInput,
            syringe = syringe,
            unit = PeptideUnit.MCG,
            limit = 1
        ).firstOrNull()
    }
    val addInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = stringResource(R.string.blend_presets),
                    nameLabel = stringResource(R.string.blend_preset_name),
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.presetName,
                            listOfNotNull(
                                resources.getQuantityString(R.plurals.peptide_count, it.peptides.size, it.peptides.size),
                                it.lastsLabel()
                            ).joinToString("  •  ")
                        )
                    },
                    currentLasts = (result as? CalcResult.Ok)?.value?.let { vialLastsLabel(it.weeksOfSupply) },
                    activePreset = viewModel.activePreset,
                    unreadable = viewModel.unreadablePresets,
                    nameInput = viewModel.presetNameInput,
                    onNameChange = { viewModel.presetNameInput = it },
                    onSave = viewModel::savePreset,
                    onLoad = viewModel::loadPreset,
                    onDelete = viewModel::deletePreset
                )

                blendPeptides.forEachIndexed { idx, p ->
                    CompoundCard(accentColor = gear.compoundAt(idx)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = p.name,
                                onValueChange = {
                                    p.name = it
                                    viewModel.saveActive()
                                },
                                label = { Text(stringResource(R.string.name)) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.5f)
                            )
                            DecimalField(
                                value = p.mgInput,
                                onValueChange = {
                                    p.mgInput = it
                                    viewModel.saveActive()
                                },
                                label = stringResource(R.string.mg),
                                modifier = Modifier.weight(1f)
                            )
                            if (blendPeptides.size > 1) {
                                IconButton(onClick = {
                                    if (viewModel.removePeptide(idx)) {
                                        val basis = blendPeptides.firstOrNull()?.name.orEmpty()
                                        messages.show(resources.getString(R.string.blend_basis_changed, basis))
                                    }
                                }) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.vial_remove, p.name),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.addPeptide() },
                    interactionSource = addInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactilePress(addInteraction)
                ) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                    Text(stringResource(R.string.blend_add_peptide))
                }

                DecimalField(
                    value = viewModel.bacWaterMlInput,
                    onValueChange = {
                        viewModel.bacWaterMlInput = it
                        viewModel.saveActive()
                    },
                    label = stringResource(R.string.bac_water),
                    modifier = Modifier.fillMaxWidth()
                )
                QuickChipsRow(
                    values = BAC_ML_PRESETS,
                    unit = "mL",
                    currentInput = viewModel.bacWaterMlInput,
                    onSelect = {
                        viewModel.bacWaterMlInput = it
                        viewModel.saveActive()
                    },
                    trailingChip = cleanBac?.let { suggestion ->
                        {
                            CleanBacChip(
                                suggestion = suggestion,
                                syringe = syringe,
                                onApply = {
                                    viewModel.bacWaterMlInput = trimNumber(suggestion.bacWaterMl)
                                    viewModel.saveActive()
                                }
                            )
                        }
                    }
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val select = stringResource(R.string.select)
                    OptionDropdown(
                        label = stringResource(R.string.blend_dose_based_on),
                        selected = viewModel.primaryIndex,
                        options = blendPeptides.indices.toList(),
                        optionLabel = { blendPeptides.getOrNull(it)?.name ?: select },
                        onSelect = {
                            viewModel.primaryIndex = it
                            viewModel.saveActive()
                        },
                        modifier = Modifier.weight(1.2f)
                    )
                    DecimalField(
                        value = viewModel.targetDoseInput,
                        onValueChange = {
                            viewModel.targetDoseInput = it
                            viewModel.saveActive()
                        },
                        label = stringResource(R.string.dose_with_unit, PeptideUnit.MCG.doseUnit),
                        modifier = Modifier.weight(1f)
                    )
                }
                QuickChipsRow(
                    values = DOSE_MCG_PRESETS,
                    unit = "mcg",
                    currentInput = viewModel.targetDoseInput,
                    onSelect = {
                        viewModel.targetDoseInput = it
                        viewModel.saveActive()
                    }
                )

                SyringePicker(
                    syringe = syringe,
                    options = SYRINGE_OPTIONS,
                    onSelect = viewModel::selectSyringe,
                    onMarkSpacingChange = viewModel::setMarkSpacing,
                    modifier = Modifier.fillMaxWidth()
                )

                OptionDropdown(
                    label = stringResource(R.string.injection_frequency),
                    selected = viewModel.selectedFrequency,
                    options = FREQUENCY_OPTIONS,
                    optionLabel = { it.label },
                    onSelect = viewModel::selectFrequency,
                    modifier = Modifier.fillMaxWidth()
                )

                if (result is CalcResult.Ok) {
                    SectionCard(stringResource(R.string.blend_details)) {
                        BlendDetails(result.value)
                        AddToVialsButton(onClick = {
                            onAddVial(vialName, viewModel.bacWaterMlInput, result.value.drawMl, viewModel.selectedFrequency)
                        })
                    }
                }
            }
        }

        val output = (result as? CalcResult.Ok)?.value
        ResultBar(
            syringe = syringe,
            reading = output?.reading,
            segments = output?.let { listOf(SyringeSegment(it.drawMl, MaterialTheme.colorScheme.primary)) }.orEmpty(),
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            warnings = output?.let { blendWarnings(it, syringe) },
            onSelectSyringe = viewModel::selectSyringe,
            onLogDose = {
                output?.let {
                    onLogDose(
                        blendLogRequest(blendPeptides.map { p -> p.name }, viewModel.primaryIndex, viewModel.targetDoseInput, it.drawMl)
                    )
                }
            }
        )
    }
}

@Composable
private fun BlendDetails(output: BlendResult) {
    val gear = LocalGearColors.current
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.blend_doses_in_vial))
        Text(formatDoseCount(output.dosesInVial), fontWeight = FontWeight.Bold)
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.blend_vial_lasts))
        Text(
            stringResource(R.string.weeks_value, formatFixed(output.weeksOfSupply, 1)),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }

    HorizontalDivider(color = gear.hairline)

    output.lines.forEachIndexed { idx, line ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColourDot(gear.compoundAt(idx), sizeDp = 10)
            Column(modifier = Modifier.weight(1f)) {
                Text(line.name, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(R.string.mcg_per_ml_value, formatFixed(line.concMcgPerMl, 0)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(stringResource(R.string.mcg_value, formatFixed(line.deliveredMcg, 1)), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    stringResource(R.string.mcg_at_mark, formatFixed(line.markDeliveredMcg, 1)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
