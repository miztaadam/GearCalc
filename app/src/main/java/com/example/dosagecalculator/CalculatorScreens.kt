package com.example.dosagecalculator

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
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
import java.util.Locale

typealias LogDoseAction = (LogDoseRequest) -> Unit

/** Opens the Add Vial form prefilled, for when a vial is actually mixed or opened. */
typealias AddVialAction = (
    name: String,
    totalMlInput: String,
    drawMl: Double,
    frequency: FrequencyOption
) -> Unit

@Composable
private fun AddToVialsButton(onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(
            Icons.Default.Add,
            contentDescription = null,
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
private fun ColourDot(color: Color) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
    )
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
    val concPresets = listOf("50", "100", "150", "200", "250", "300", "400", "500")
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result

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
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ColourDot(item.color)
                                OutlinedTextField(
                                    value = item.name,
                                    onValueChange = {
                                        item.name = it
                                        viewModel.saveActive()
                                    },
                                    label = { Text("Name") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                if (viewModel.compounds.size > 1) {
                                    IconButton(onClick = { viewModel.removeCompound(index) }) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = "Remove ${item.name}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                concPresets.forEach { preset ->
                                    FilterChip(
                                        selected = item.concInput == preset,
                                        onClick = {
                                            item.concInput = preset
                                            viewModel.saveActive()
                                        },
                                        label = { Text("$preset mg/mL") }
                                    )
                                }
                            }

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
                }

                OutlinedButton(
                    onClick = { viewModel.addCompound() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(ButtonDefaults.IconSize)
                    )
                    Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                    Text("Add Compound")
                }

                if (result is CalcResult.Ok) {
                    SectionCard("CUMULATIVE DRAW & SCHEDULE") {
                        Text(
                            "${result.value.totalPins} injections scheduled",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        result.value.lines.forEachIndexed { idx, line ->
                            StackLineRow(idx, line, syringe)
                            AddToVialsButton(onClick = {
                                onAddVial(
                                    line.name,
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
                SyringeSegment(
                    line.drawMl,
                    viewModel.compounds.getOrNull(idx)?.color ?: MaterialTheme.colorScheme.primary
                )
            },
            problems = (result as? CalcResult.Invalid)?.problems.orEmpty(),
            onLogDose = {
                output?.let { stack ->
                    onLogDose(
                        LogDoseRequest(
                            compound = stack.lines.joinToString(" + ") { it.name },
                            doseAmount = trimNumber(stack.lines.sumOf { it.pinMg }),
                            doseUnit = "mg",
                            volumeMl = stack.total.exactMl,
                            vialDraws = stack.lines
                                .takeIf { it.size > 1 }.orEmpty()
                                .map { it.name to it.drawMl }
                        )
                    )
                }
            }
        )
    }
}

@Composable
private fun StackLineRow(index: Int, line: CompoundLine, syringe: SyringeOption) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "${index + 1}. ${line.name}",
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        "PULL TO",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        formatVolume(line.reading.exactMl, syringe),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        "Nearest mark ${formatMark(line.reading.markMl, syringe)}",
                        fontSize = 10.sp,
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
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            String.format(
                Locale.US,
                "Target %.1f mg, at nearest mark %.1f mg",
                line.pinMg,
                line.markDeliveredMg
            ),
            fontSize = 11.sp,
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
                    unreadable = viewModel.unreadablePresets,
                    nameInput = viewModel.presetNameInput,
                    onNameChange = { viewModel.presetNameInput = it },
                    onSave = viewModel::savePreset,
                    onLoad = viewModel::loadPreset,
                    onDelete = viewModel::deletePreset
                )

                SectionCard("RECONSTITUTION") {
                    OutlinedTextField(
                        value = viewModel.peptideName,
                        onValueChange = {
                            viewModel.peptideName = it
                            viewModel.saveActive()
                        },
                        label = { Text("Name") },
                        singleLine = true,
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
                    DecimalField(
                        value = viewModel.bacWaterMlInput,
                        onValueChange = {
                            viewModel.bacWaterMlInput = it
                            viewModel.saveActive()
                        },
                        label = "BAC Water (mL)",
                        modifier = Modifier.fillMaxWidth()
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
                    SectionCard("DETAILS") {
                        Text(
                            vialLastsLabel(output.weeksOfSupply),
                            style = MaterialTheme.typography.bodyMedium,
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
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AddToVialsButton(onClick = {
                            onAddVial(
                                viewModel.peptideName,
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
            onLogDose = {
                output?.let {
                    onLogDose(
                        LogDoseRequest(
                            viewModel.peptideName,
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
    val messages = LocalMessages.current
    val blendPeptides = viewModel.blendPeptides
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result
    val vialName = blendPeptides.joinToString(" + ") { it.name }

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
                    unreadable = viewModel.unreadablePresets,
                    nameInput = viewModel.presetNameInput,
                    onNameChange = { viewModel.presetNameInput = it },
                    onSave = viewModel::savePreset,
                    onLoad = viewModel::loadPreset,
                    onDelete = viewModel::deletePreset
                )

                blendPeptides.forEachIndexed { idx, p ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(10.dp)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ColourDot(p.color)
                            OutlinedTextField(
                                value = p.name,
                                onValueChange = {
                                    p.name = it
                                    viewModel.saveActive()
                                },
                                label = { Text("Name") },
                                singleLine = true,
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
                                        val basis = blendPeptides.firstOrNull()?.name.orEmpty()
                                        messages.show("Dose is now based on $basis")
                                    }
                                }) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Remove ${p.name}",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.addPeptide() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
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

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OptionDropdown(
                        label = "Dose based on",
                        selected = viewModel.primaryIndex,
                        options = blendPeptides.indices.toList(),
                        optionLabel = { blendPeptides.getOrNull(it)?.name ?: "Select" },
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
                    SectionCard("BLEND DETAILS") {
                        BlendDetails(result.value, blendPeptides)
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
            onLogDose = {
                output?.let {
                    val basis = blendPeptides.getOrNull(viewModel.primaryIndex)?.name.orEmpty()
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
private fun BlendDetails(output: BlendResult, peptides: List<BlendPeptideState>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Doses in vial:")
        Text(formatDoseCount(output.dosesInVial), fontWeight = FontWeight.Bold)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Vial lasts:")
        Text(
            String.format(Locale.US, "%.1f weeks", output.weeksOfSupply),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold
        )
    }

    HorizontalDivider()

    output.lines.forEachIndexed { idx, line ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ColourDot(peptides.getOrNull(idx)?.color ?: MaterialTheme.colorScheme.primary)
            Column(modifier = Modifier.weight(1f)) {
                Text(line.name, fontWeight = FontWeight.SemiBold)
                Text(
                    String.format(Locale.US, "%.0f mcg/mL", line.concMcgPerMl),
                    fontSize = 11.sp,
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
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
