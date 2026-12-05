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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.LocalGearColors
import java.util.Locale
import kotlin.math.abs

typealias LogDoseAction = (LogDoseRequest) -> Unit

/** Opens the Add Vial form prefilled, for when a vial is actually mixed or opened. */
typealias AddVialAction = (
    name: String,
    totalMlInput: String,
    drawMl: Double,
    frequency: FrequencyOption
) -> Unit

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
            Icons.Default.Add,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(ButtonDefaults.IconSize)
        )
        Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
        Text("Add to Vials")
    }
}

private fun countLabel(count: Int, noun: String): String =
    if (count == 1) "1 $noun" else "$count ${noun}s"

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
                    {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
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
    suggestion: CleanBacSuggestion,
    syringe: SyringeOption,
    onApply: () -> Unit
) {
    AssistChip(
        onClick = onApply,
        leadingIcon = {
            Icon(
                Icons.Default.AutoFixHigh,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
        },
        label = {
            Text(
                "Clean mark: ${trimNumber(suggestion.bacMl)} mL → ${formatMark(suggestion.drawMl, syringe)}",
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
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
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
fun MultiCompoundStackScreen(
    viewModel: StackViewModel = viewModel(),
    onLogDose: LogDoseAction,
    onAddVial: AddVialAction
) {
    val gear = LocalGearColors.current
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val addInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = "Stack Presets",
                    nameLabel = "Preset Name (e.g. Winter Bulk)",
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.cycleName,
                            listOfNotNull(
                                countLabel(it.compounds.size, "compound"),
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

                OptionDropdown(
                    label = "Syringe Size",
                    selected = syringe,
                    options = viewModel.syringeOptions,
                    optionLabel = { it.label },
                    onSelect = {
                        viewModel.selectedSyringe = it
                        viewModel.saveSettings()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OptionDropdown(
                        label = "Schedule",
                        selected = viewModel.selectedFrequency,
                        options = viewModel.frequencies,
                        optionLabel = { it.label },
                        onSelect = {
                            viewModel.selectedFrequency = it
                            viewModel.saveSettings()
                        },
                        modifier = Modifier.weight(2f),
                        selectedLabel = { it.shortLabel }
                    )
                    DecimalField(
                        value = viewModel.cycleWeeksInput,
                        onValueChange = {
                            viewModel.cycleWeeksInput = it
                            viewModel.saveSettings()
                        },
                        label = "Weeks",
                        modifier = Modifier.weight(1f)
                    )
                }

                viewModel.compounds.forEachIndexed { index, item ->
                    val spineColor = gear.compoundAt(index)
                    val safeName = item.name.trim().ifEmpty { "Compound ${index + 1}" }
                    CompoundCard(accentColor = spineColor) {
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
                                label = { Text("Name") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            if (viewModel.compounds.size > 1) {
                                IconButton(
                                    onClick = { viewModel.moveCompound(index, -1) },
                                    enabled = index > 0
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowUp,
                                        contentDescription = "Move $safeName up"
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.moveCompound(index, 1) },
                                    enabled = index < viewModel.compounds.lastIndex
                                ) {
                                    Icon(
                                        Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Move $safeName down"
                                    )
                                }
                                IconButton(onClick = { viewModel.removeCompound(index) }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove $safeName",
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

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DecimalField(
                                value = item.concInput,
                                onValueChange = {
                                    item.concInput = it
                                    viewModel.saveActive()
                                },
                                label = "mg/mL",
                                modifier = Modifier.weight(1f)
                            )
                            DecimalField(
                                value = item.weeklyDoseInput,
                                onValueChange = {
                                    item.weeklyDoseInput = it
                                    viewModel.saveActive()
                                },
                                label = "mg/week",
                                modifier = Modifier.weight(1f)
                            )
                            DecimalField(
                                value = item.vialMlInput,
                                onValueChange = {
                                    item.vialMlInput = it
                                    viewModel.saveActive()
                                },
                                label = "Vial mL",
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
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Add Compound")
                }

                if (result is CalcResult.Ok) {
                    SectionCard("Cumulative draw & schedule") {
                        Text(
                            "${result.value.totalPins} injections scheduled",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        result.value.lines.forEachIndexed { idx, line ->
                            if (idx > 0) {
                                HorizontalDivider(color = gear.hairline)
                            }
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
            onSelectSyringe = { next ->
                viewModel.selectedSyringe = next
                viewModel.saveSettings()
            },
            onLogDose = {
                output?.let { onLogDose(stackLogRequest(it)) }
            }
        )
    }
}

@Composable
private fun StackLineRow(
    index: Int,
    line: CompoundLine,
    syringe: SyringeOption,
    accentColor: Color
) {
    val gear = LocalGearColors.current
    val safeName = line.name.trim().ifEmpty { "Compound ${index + 1}" }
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
                    "${index + 1}. $safeName",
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
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        "Pull to",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatVolume(line.reading.exactMl, syringe),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Nearest mark ${formatMark(line.reading.markMl, syringe)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Text(
            String.format(
                Locale.US,
                "+%.3f mL  •  ~%.1f wks  •  %d vial(s) for cycle",
                line.drawMl,
                line.weeksOfSupply,
                line.vialsForCycle
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            String.format(
                Locale.US,
                "Target %.1f mg, at nearest mark %.1f mg",
                line.pinMg,
                line.markDeliveredMg
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ────────────────────────────────────────────────
// Peptide Reconstitution Screen
// ────────────────────────────────────────────────

@Composable
fun PeptideReconstitutionScreen(
    viewModel: PeptideViewModel = viewModel(),
    onLogDose: LogDoseAction,
    onAddVial: AddVialAction
) {
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val vialMg = positiveOrNull(viewModel.vialMgInput)
    val bacMl = positiveOrNull(viewModel.bacWaterMlInput)
    val doseMcg = positiveOrNull(viewModel.desiredDoseMcgInput)
    val cleanBac = if (vialMg != null && doseMcg != null) {
        suggestCleanBacWater(vialMg, doseMcg, syringe)
    } else null
    val cleanBacSuggestion = cleanBac?.takeIf { bacMl == null || abs(it.bacMl - bacMl) > EPSILON }
    val safeName = viewModel.peptideName.trim().ifEmpty { "Peptide" }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = "Peptide Presets",
                    nameLabel = "Preset Name",
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.presetName,
                            listOfNotNull("${it.dose} mcg", it.lastsLabel()).joinToString("  •  ")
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

                SectionCard("Reconstitution") {
                    OutlinedTextField(
                        value = viewModel.peptideName,
                        onValueChange = {
                            viewModel.peptideName = it
                            viewModel.saveActive()
                        },
                        label = { Text("Name") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    DecimalField(
                        value = viewModel.vialMgInput,
                        onValueChange = {
                            viewModel.vialMgInput = it
                            viewModel.saveActive()
                        },
                        label = "Vial (mg)",
                        modifier = Modifier.fillMaxWidth()
                    )
                    QuickChipsRow(
                        values = VIAL_MG_PRESETS,
                        unit = "mg",
                        currentInput = viewModel.vialMgInput,
                        onSelect = {
                            viewModel.vialMgInput = it
                            viewModel.saveActive()
                        }
                    )
                    DecimalField(
                        value = viewModel.bacWaterMlInput,
                        onValueChange = {
                            viewModel.bacWaterMlInput = it
                            viewModel.saveActive()
                        },
                        label = "BAC Water (mL)",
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
                        trailingChip = cleanBacSuggestion?.let { suggestion ->
                            {
                                CleanBacChip(
                                    suggestion = suggestion,
                                    syringe = syringe,
                                    onApply = {
                                        viewModel.bacWaterMlInput = trimNumber(suggestion.bacMl)
                                        viewModel.saveActive()
                                    }
                                )
                            }
                        }
                    )
                    DecimalField(
                        value = viewModel.desiredDoseMcgInput,
                        onValueChange = {
                            viewModel.desiredDoseMcgInput = it
                            viewModel.saveActive()
                        },
                        label = "Dose (mcg)",
                        modifier = Modifier.fillMaxWidth()
                    )
                    QuickChipsRow(
                        values = DOSE_MCG_PRESETS,
                        unit = "mcg",
                        currentInput = viewModel.desiredDoseMcgInput,
                        onSelect = {
                            viewModel.desiredDoseMcgInput = it
                            viewModel.saveActive()
                        }
                    )
                    OptionDropdown(
                        label = "Syringe Size",
                        selected = syringe,
                        options = SYRINGE_OPTIONS,
                        optionLabel = { it.label },
                        onSelect = {
                            viewModel.selectedSyringe = it
                            viewModel.saveActive()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OptionDropdown(
                        label = "Injection Frequency",
                        selected = viewModel.selectedFrequency,
                        options = FREQUENCY_OPTIONS,
                        optionLabel = { it.label },
                        onSelect = {
                            viewModel.selectedFrequency = it
                            viewModel.saveActive()
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (result is CalcResult.Ok) {
                    val output = result.value
                    SectionCard("Details") {
                        Text(
                            vialLastsLabel(output.weeksOfSupply),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            String.format(
                                Locale.US,
                                "Nearest mark %s gives %.0f mcg",
                                formatMark(output.reading.markMl, syringe),
                                output.markDoseMcg
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            String.format(
                                Locale.US,
                                "%.0f mcg/mL  •  %s in vial",
                                output.concMcgPerMl,
                                formatDoseCount(output.dosesInVial)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AddToVialsButton(onClick = {
                            onAddVial(
                                safeName,
                                viewModel.bacWaterMlInput,
                                output.drawMl,
                                viewModel.selectedFrequency
                            )
                        })
                    }
                }
            }
        }

        val output = (result as? CalcResult.Ok)?.value
        ResultBar(
            syringe = syringe,
            reading = output?.reading,
            segments = output?.let {
                listOf(SyringeSegment(it.drawMl, MaterialTheme.colorScheme.primary))
            }.orEmpty(),
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            warnings = output?.let { peptideWarnings(it, syringe) },
            onSelectSyringe = { next ->
                viewModel.selectedSyringe = next
                viewModel.saveActive()
            },
            onLogDose = {
                output?.let {
                    onLogDose(
                        LogDoseRequest(
                            safeName,
                            viewModel.desiredDoseMcgInput,
                            "mcg",
                            it.drawMl
                        )
                    )
                }
            }
        )
    }
}

// ────────────────────────────────────────────────
// Multi-Peptide Blend Screen
// ────────────────────────────────────────────────

@Composable
fun MultiPeptideBlendScreen(
    viewModel: BlendViewModel = viewModel(),
    onLogDose: LogDoseAction,
    onAddVial: AddVialAction
) {
    val gear = LocalGearColors.current
    val messages = LocalMessages.current
    val blendPeptides = viewModel.blendPeptides
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val peptideNames = blendPeptides.mapIndexed { i, p -> p.name.trim().ifEmpty { "Peptide ${i + 1}" } }
    val vialName = peptideNames.joinToString(" + ")

    val primaryMg = positiveOrNull(blendPeptides.getOrNull(viewModel.primaryIndex)?.mgInput.orEmpty())
    val bacMl = positiveOrNull(viewModel.bacWaterMlInput)
    val targetDoseMcg = positiveOrNull(viewModel.targetDoseInput)
    val cleanBac = if (primaryMg != null && targetDoseMcg != null) {
        suggestCleanBacWater(primaryMg, targetDoseMcg, syringe)
    } else null
    val cleanBacSuggestion = cleanBac?.takeIf { bacMl == null || abs(it.bacMl - bacMl) > EPSILON }
    val addInteraction = remember { MutableInteractionSource() }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f)) {
            CalculatorColumn {
                PresetButton(
                    title = "Blend Presets",
                    nameLabel = "Blend Preset Name",
                    presets = viewModel.savedPresets.map {
                        PresetRow(
                            it.presetName,
                            listOfNotNull(
                                countLabel(it.peptides.size, "peptide"),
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
                    val safeLabel = p.name.trim().ifEmpty { "Peptide ${idx + 1}" }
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
                                label = { Text("Name") },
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
                                label = "mg",
                                modifier = Modifier.weight(1f)
                            )
                            if (blendPeptides.size > 1) {
                                IconButton(onClick = {
                                    if (viewModel.removePeptide(idx)) {
                                        val basis = blendPeptides.firstOrNull()?.name?.trim()
                                            ?.ifEmpty { "Peptide 1" } ?: "Peptide 1"
                                        messages.show("Dose is now based on $basis")
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove $safeLabel",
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
                        Icons.Default.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Add Peptide to Blend")
                }

                DecimalField(
                    value = viewModel.bacWaterMlInput,
                    onValueChange = {
                        viewModel.bacWaterMlInput = it
                        viewModel.saveActive()
                    },
                    label = "BAC Water (mL)",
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
                    trailingChip = cleanBacSuggestion?.let { suggestion ->
                        {
                            CleanBacChip(
                                suggestion = suggestion,
                                syringe = syringe,
                                onApply = {
                                    viewModel.bacWaterMlInput = trimNumber(suggestion.bacMl)
                                    viewModel.saveActive()
                                }
                            )
                        }
                    }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OptionDropdown(
                        label = "Dose based on",
                        selected = viewModel.primaryIndex,
                        options = blendPeptides.indices.toList(),
                        optionLabel = { peptideNames.getOrNull(it) ?: "Select" },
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
                        label = "Dose (mcg)",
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

                OptionDropdown(
                    label = "Syringe Size",
                    selected = syringe,
                    options = SYRINGE_OPTIONS,
                    optionLabel = { it.label },
                    onSelect = {
                        viewModel.selectedSyringe = it
                        viewModel.saveActive()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                OptionDropdown(
                    label = "Injection Frequency",
                    selected = viewModel.selectedFrequency,
                    options = FREQUENCY_OPTIONS,
                    optionLabel = { it.label },
                    onSelect = {
                        viewModel.selectedFrequency = it
                        viewModel.saveActive()
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (result is CalcResult.Ok) {
                    SectionCard("Blend details") {
                        BlendDetails(result.value)
                        AddToVialsButton(onClick = {
                            onAddVial(
                                vialName,
                                viewModel.bacWaterMlInput,
                                result.value.drawMl,
                                viewModel.selectedFrequency
                            )
                        })
                    }
                }
            }
        }

        val output = (result as? CalcResult.Ok)?.value
        ResultBar(
            syringe = syringe,
            reading = output?.reading,
            segments = output?.let {
                listOf(SyringeSegment(it.drawMl, MaterialTheme.colorScheme.primary))
            }.orEmpty(),
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            warnings = output?.let { blendWarnings(it, syringe) },
            onSelectSyringe = { next ->
                viewModel.selectedSyringe = next
                viewModel.saveActive()
            },
            onLogDose = {
                output?.let {
                    val basis = peptideNames.getOrNull(viewModel.primaryIndex) ?: "Peptide 1"
                    onLogDose(
                        LogDoseRequest(
                            compound = "$vialName (by $basis)",
                            doseAmount = viewModel.targetDoseInput,
                            doseUnit = "mcg",
                            volumeMl = it.drawMl,
                            vialName = vialName
                        )
                    )
                }
            }
        )
    }
}

@Composable
private fun BlendDetails(output: BlendResult) {
    val gear = LocalGearColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Doses in vial:", style = MaterialTheme.typography.bodyMedium)
        Text(formatDoseCount(output.dosesInVial), fontWeight = FontWeight.Bold)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Vial lasts:", style = MaterialTheme.typography.bodyMedium)
        Text(
            String.format(Locale.US, "%.1f weeks", output.weeksOfSupply),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }

    HorizontalDivider(color = gear.hairline)

    output.lines.forEachIndexed { idx, line ->
        val safeName = line.name.trim().ifEmpty { "Peptide ${idx + 1}" }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColourDot(gear.compoundAt(idx), sizeDp = 10)
            Column(modifier = Modifier.weight(1f)) {
                Text(safeName, fontWeight = FontWeight.SemiBold)
                Text(
                    String.format(Locale.US, "%.0f mcg/mL", line.concMcgPerMl),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    String.format(Locale.US, "%.1f mcg", line.deliveredMcg),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    String.format(Locale.US, "%.1f mcg at mark", line.markDeliveredMcg),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
