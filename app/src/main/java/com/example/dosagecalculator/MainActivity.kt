package com.example.dosagecalculator

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.DosagecalculatorTheme
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

// ────────────────────────────────────────────────
// Models
// ────────────────────────────────────────────────

data class FrequencyOption(val label: String, val pinsPerWeek: Double)
data class SyringeOption(val label: String, val capacityMl: Double, val isU100: Boolean)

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
}

class BlendPeptideState(initialName: String, initialMg: String, val color: Color) {
    var name by mutableStateOf(initialName)
    var mgInput by mutableStateOf(initialMg)
}

data class SavedCycleDto(
    val cycleName: String,
    val syringeLabel: String,
    val frequencyLabel: String,
    val lengthWeeks: String,
    val compounds: List<CompoundDataDto>
)

data class SavedBlendDto(
    val presetName: String,
    val bacWater: String,
    val vialVol: String,
    val targetDose: String,
    val peptides: List<BlendPeptideState>
)

data class CompoundDataDto(val name: String, val conc: String, val dose: String, val vialMl: String)

// ────────────────────────────────────────────────
// Pure calculation helpers
// ────────────────────────────────────────────────

fun pinMg(weeklyMg: Double, pinsPerWeek: Double): Double =
    if (pinsPerWeek > 0.0) weeklyMg / pinsPerWeek else 0.0

fun drawMl(pinMg: Double, concMgPerMl: Double): Double =
    if (concMgPerMl > 0.0) pinMg / concMgPerMl else 0.0

fun weeksOfSupply(vialMl: Double, drawMl: Double, pinsPerWeek: Double): Double =
    if (drawMl > 0.0 && pinsPerWeek > 0.0) (vialMl / drawMl) / pinsPerWeek else 0.0

// ────────────────────────────────────────────────
// ViewModel for Oil Stack
// ────────────────────────────────────────────────

class StackViewModel : ViewModel() {
    val palette = listOf(
        Color(0xFF00E5FF), Color(0xFFA855F7), Color(0xFF34D399),
        Color(0xFFFBBF24), Color(0xFFF472B6)
    )

    val syringeOptions = listOf(
        SyringeOption("0.3 mL Insulin (30u)", 0.3, true),
        SyringeOption("0.5 mL Insulin (50u)", 0.5, true),
        SyringeOption("1.0 mL Insulin (100u)", 1.0, true),
        SyringeOption("3.0 mL Luer", 3.0, false)
    )

    val frequencies = listOf(
        FrequencyOption("Once Weekly (1x/wk)", 1.0),
        FrequencyOption("Twice Weekly (2x/wk)", 2.0),
        FrequencyOption("Every 3 Days (E3D)", 7.0 / 3.0),
        FrequencyOption("Every Other Day (EOD)", 3.5),
        FrequencyOption("Daily (ED)", 7.0)
    )

    var compounds = mutableStateListOf<CompoundState>()
    var selectedSyringe by mutableStateOf(syringeOptions[2])
    var selectedFrequency by mutableStateOf(frequencies[1])
    var cycleWeeksInput by mutableStateOf("12")

    var presetNameInput by mutableStateOf("")
    var savedPresets by mutableStateOf<List<SavedCycleDto>>(emptyList())

    fun init(context: Context) {
        if (compounds.isEmpty()) {
            compounds.addAll(StorageHelper.loadActiveStack(context, palette))
        }
        savedPresets = StorageHelper.loadSavedCycles(context)
    }

    fun saveActive(context: Context) {
        StorageHelper.saveActiveStack(context, compounds)
    }

    fun addCompound(context: Context) {
        val nextIndex = compounds.size
        compounds.add(
            CompoundState(
                "Compound ${nextIndex + 1}",
                "200",
                "150",
                "10",
                palette[nextIndex % palette.size]
            )
        )
        saveActive(context)
    }

    fun removeCompound(index: Int, context: Context) {
        if (compounds.size > 1) {
            compounds.removeAt(index)
            saveActive(context)
        }
    }

    fun savePreset(context: Context) {
        val name = presetNameInput.trim()
        if (name.isBlank()) return
        StorageHelper.saveCyclePreset(
            context,
            name,
            compounds,
            selectedSyringe.label,
            selectedFrequency.label,
            cycleWeeksInput
        )
        savedPresets = StorageHelper.loadSavedCycles(context)
        presetNameInput = ""
    }

    fun loadPreset(preset: SavedCycleDto, context: Context) {
        compounds.clear()
        preset.compounds.forEachIndexed { idx, dto ->
            compounds.add(
                CompoundState(
                    dto.name,
                    dto.conc,
                    dto.dose,
                    dto.vialMl,
                    palette[idx % palette.size]
                )
            )
        }
        saveActive(context)

        syringeOptions.find { it.label == preset.syringeLabel }?.let { selectedSyringe = it }
        frequencies.find { it.label == preset.frequencyLabel }?.let { selectedFrequency = it }
        if (preset.lengthWeeks.isNotBlank()) cycleWeeksInput = preset.lengthWeeks
    }

    fun deletePreset(cycleName: String, context: Context) {
        StorageHelper.deleteCyclePreset(context, cycleName)
        savedPresets = StorageHelper.loadSavedCycles(context)
    }

    val cycleWeeks: Double
        get() = cycleWeeksInput.toDoubleOrNull() ?: 12.0

    val totalPins: Int
        get() = (cycleWeeks * selectedFrequency.pinsPerWeek).toInt()
}

// ────────────────────────────────────────────────
// Main Activity
// ────────────────────────────────────────────────

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = applicationContext
            var isDarkMode by remember { mutableStateOf(StorageHelper.loadDarkMode(context)) }

            DosagecalculatorTheme(darkTheme = isDarkMode, dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MainAppScreen(isDarkMode) { newMode ->
                        isDarkMode = newMode
                        StorageHelper.saveDarkMode(context, newMode)
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Bounce click modifier
// ────────────────────────────────────────────────

@Composable
fun rememberBounceClickModifier(): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.97f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "bounceScale"
    )
    return Modifier.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

// ────────────────────────────────────────────────
// Main Screen with Tabs
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(isDarkMode: Boolean, onThemeToggle: (Boolean) -> Unit) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Oil Stack", "Peptides", "Blend Vial")

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Dosage & Cycle Manager",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    IconButton(onClick = { onThemeToggle(!isDarkMode) }) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Toggle Theme"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .imePadding()
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.primary,
                edgePadding = 12.dp
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        modifier = Modifier
                            .height(48.dp)
                            .padding(horizontal = 12.dp),
                        text = {
                            Text(
                                text = title,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    )
                }
            }

            Crossfade(
                targetState = selectedTab,
                label = "TabTransition",
                modifier = Modifier.fillMaxSize()
            ) { tab ->
                when (tab) {
                    0 -> MultiCompoundStackScreen()
                    1 -> PeptideReconstitutionScreen()
                    2 -> MultiPeptideBlendScreen()
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Oil Stack Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiCompoundStackScreen(viewModel: StackViewModel = viewModel()) {
    val context = LocalContext.current
    val concPresets = listOf("50", "100", "150", "200", "250", "300", "400", "500")

    LaunchedEffect(Unit) {
        viewModel.init(context)
    }

    var syringeExpanded by remember { mutableStateOf(false) }
    var freqExpanded by remember { mutableStateOf(false) }
    var presetDropdownExpanded by remember { mutableStateOf(false) }

    val bounceModifier = rememberBounceClickModifier()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Preset Card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .then(bounceModifier),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "📁 Save & Load Stack Presets",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = viewModel.presetNameInput,
                        onValueChange = { viewModel.presetNameInput = it },
                        label = { Text("Preset Name (e.g. Winter Bulk)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.savePreset(context) },
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text("Save")
                    }
                }

                if (viewModel.savedPresets.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = presetDropdownExpanded,
                        onExpandedChange = { presetDropdownExpanded = !presetDropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = "Load / Manage Saved Stacks...",
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = presetDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = presetDropdownExpanded,
                            onDismissRequest = { presetDropdownExpanded = false }
                        ) {
                            viewModel.savedPresets.forEach { preset ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${preset.cycleName} (${preset.compounds.size} compounds)")
                                    },
                                    onClick = {
                                        viewModel.loadPreset(preset, context)
                                        presetDropdownExpanded = false
                                    },
                                    trailingIcon = {
                                        TextButton(
                                            onClick = {
                                                viewModel.deletePreset(preset.cycleName, context)
                                            }
                                        ) {
                                            Text("Del", color = Color(0xFFEF4444), fontSize = 12.sp)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Syringe
        ExposedDropdownMenuBox(
            expanded = syringeExpanded,
            onExpandedChange = { syringeExpanded = !syringeExpanded }
        ) {
            OutlinedTextField(
                value = viewModel.selectedSyringe.label,
                onValueChange = {},
                readOnly = true,
                label = { Text("Syringe Size") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = syringeExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = syringeExpanded,
                onDismissRequest = { syringeExpanded = false }
            ) {
                viewModel.syringeOptions.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            viewModel.selectedSyringe = option
                            syringeExpanded = false
                        }
                    )
                }
            }
        }

        // Frequency + Length
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = freqExpanded,
                onExpandedChange = { freqExpanded = !freqExpanded },
                modifier = Modifier.weight(1.5f)
            ) {
                OutlinedTextField(
                    value = viewModel.selectedFrequency.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Schedule") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = freqExpanded)
                    },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = freqExpanded,
                    onDismissRequest = { freqExpanded = false }
                ) {
                    viewModel.frequencies.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = {
                                viewModel.selectedFrequency = option
                                freqExpanded = false
                            }
                        )
                    }
                }
            }
            OutlinedTextField(
                value = viewModel.cycleWeeksInput,
                onValueChange = {
                    viewModel.cycleWeeksInput = it.filter { c -> c.isDigit() || c == '.' }
                },
                label = { Text("Length (wks)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            "Total Scheduled Pins: ${viewModel.totalPins} injections",
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )

        // Compounds
        viewModel.compounds.forEachIndexed { index, item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(item.color)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedTextField(
                                value = item.name,
                                onValueChange = {
                                    item.name = it
                                    viewModel.saveActive(context)
                                },
                                label = { Text("Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (viewModel.compounds.size > 1) {
                            TextButton(onClick = { viewModel.removeCompound(index, context) }) {
                                Text("Remove", color = Color(0xFFEF4444))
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
                                    viewModel.saveActive(context)
                                },
                                label = { Text("$preset mg") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = item.concInput,
                            onValueChange = {
                                item.concInput = it.filter { c -> c.isDigit() || c == '.' }
                                viewModel.saveActive(context)
                            },
                            label = { Text("Conc (mg/mL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = item.weeklyDoseInput,
                            onValueChange = {
                                item.weeklyDoseInput = it.filter { c -> c.isDigit() || c == '.' }
                                viewModel.saveActive(context)
                            },
                            label = { Text("Weekly (mg)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = item.vialMlInput,
                            onValueChange = {
                                item.vialMlInput = it.filter { c -> c.isDigit() || c == '.' }
                                viewModel.saveActive(context)
                            },
                            label = { Text("Vial (mL)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { viewModel.addCompound(context) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Add Compound")
        }

        // Cumulative Draw Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "CUMULATIVE DRAW & SCHEDULE",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                var runningVolumeMl = 0.0
                viewModel.compounds.forEachIndexed { idx, item ->
                    val conc = item.concInput.toDoubleOrNull() ?: 0.0
                    val weeklyMg = item.weeklyDoseInput.toDoubleOrNull() ?: 0.0
                    val vialMl = item.vialMlInput.toDoubleOrNull() ?: 10.0
                    val pin = pinMg(weeklyMg, viewModel.selectedFrequency.pinsPerWeek)
                    val draw = drawMl(pin, conc)
                    runningVolumeMl += draw
                    val supplyWeeks = weeksOfSupply(vialMl, draw, viewModel.selectedFrequency.pinsPerWeek)

                    val displayMark = if (viewModel.selectedSyringe.isU100) {
                        String.format(Locale.US, "%.1f u (%.2f mL)", runningVolumeMl * 100.0, runningVolumeMl)
                    } else {
                        String.format(Locale.US, "%.2f mL", runningVolumeMl)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "${idx + 1}. ${item.name}",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp
                            )
                            Text(
                                "+${String.format(Locale.US, "%.2f", draw)} mL  •  ~${String.format(Locale.US, "%.1f", supplyWeeks)} wks",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surface,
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
                                    displayMark,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Peptide Reconstitution Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeptideReconstitutionScreen() {
    val context = LocalContext.current
    var peptideName by remember { mutableStateOf("BPC-157") }
    var vialMgInput by remember { mutableStateOf("5") }
    var bacWaterMlInput by remember { mutableStateOf("2.0") }
    var desiredDoseMcgInput by remember { mutableStateOf("250") }

    var presetName by remember { mutableStateOf("") }
    var savedPresets by remember { mutableStateOf(StorageHelper.loadPeptidePresets(context)) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    val vialMg = vialMgInput.toDoubleOrNull() ?: 0.0
    val bacWaterMl = bacWaterMlInput.toDoubleOrNull() ?: 0.0
    val desiredDoseMcg = desiredDoseMcgInput.toDoubleOrNull() ?: 0.0

    val totalVialMcg = vialMg * 1000.0
    val concMcgPerMl = if (bacWaterMl > 0) totalVialMcg / bacWaterMl else 0.0
    val drawVolumeMl = if (concMcgPerMl > 0) desiredDoseMcg / concMcgPerMl else 0.0
    val drawUnits = drawVolumeMl * 100.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Peptide Reconstitution", fontSize = 18.sp, fontWeight = FontWeight.Bold)

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "📁 Save & Load Peptide Presets",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Preset Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (presetName.isNotBlank()) {
                                StorageHelper.savePeptidePreset(
                                    context,
                                    presetName.trim(),
                                    peptideName,
                                    vialMgInput,
                                    bacWaterMlInput,
                                    desiredDoseMcgInput
                                )
                                savedPresets = StorageHelper.loadPeptidePresets(context)
                                presetName = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text("Save")
                    }
                }

                if (savedPresets.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = "Load Saved Peptide...",
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            savedPresets.forEach { (name, map) ->
                                DropdownMenuItem(
                                    text = { Text("$name (${map["dose"]} mcg)") },
                                    onClick = {
                                        peptideName = map["name"] ?: peptideName
                                        vialMgInput = map["vial"] ?: vialMgInput
                                        bacWaterMlInput = map["bac"] ?: bacWaterMlInput
                                        desiredDoseMcgInput = map["dose"] ?: desiredDoseMcgInput
                                        dropdownExpanded = false
                                    },
                                    trailingIcon = {
                                        TextButton(
                                            onClick = {
                                                StorageHelper.deletePeptidePreset(context, name)
                                                savedPresets = StorageHelper.loadPeptidePresets(context)
                                            }
                                        ) {
                                            Text("Del", color = Color(0xFFEF4444), fontSize = 12.sp)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = peptideName,
                    onValueChange = { peptideName = it },
                    label = { Text("Name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = vialMgInput,
                    onValueChange = { vialMgInput = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Vial (mg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = bacWaterMlInput,
                    onValueChange = { bacWaterMlInput = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("BAC Water (mL)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desiredDoseMcgInput,
                    onValueChange = { desiredDoseMcgInput = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Dose (mcg)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "RECONSTITUTION OUTPUT",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    String.format(Locale.US, "Pull Syringe To: %.1f Units", drawUnits),
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

// ────────────────────────────────────────────────
// Multi-Peptide Blend Screen (IMPROVED)
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiPeptideBlendScreen() {
    val context = LocalContext.current
    val palette = listOf(
        Color(0xFF00E5FF), Color(0xFFA855F7), Color(0xFF34D399),
        Color(0xFFFBBF24), Color(0xFFF472B6)
    )

    val blendPeptides = remember {
        mutableStateListOf(
            BlendPeptideState("BPC-157", "5", palette[0]),
            BlendPeptideState("TB-500", "5", palette[1])
        )
    }

    var bacWaterMlInput by remember { mutableStateOf("2.0") }
    var vialMlInput by remember { mutableStateOf("2.0") }
    var targetDoseInput by remember { mutableStateOf("250") }
    var primaryIndex by remember { mutableIntStateOf(0) }

    val frequencies = listOf(
        FrequencyOption("Once Weekly (1x/wk)", 1.0),
        FrequencyOption("Twice Weekly (2x/wk)", 2.0),
        FrequencyOption("Every 3 Days (E3D)", 7.0 / 3.0),
        FrequencyOption("Every Other Day (EOD)", 3.5),
        FrequencyOption("Daily (ED)", 7.0)
    )
    var selectedFrequency by remember { mutableStateOf(frequencies[1]) }
    var freqExpanded by remember { mutableStateOf(false) }

    var presetName by remember { mutableStateOf("") }
    var savedPresets by remember { mutableStateOf(StorageHelper.loadBlendPresets(context, palette)) }
    var dropdownExpanded by remember { mutableStateOf(false) }
    var primaryExpanded by remember { mutableStateOf(false) }

    // Calculations
    val bacWaterMl = bacWaterMlInput.toDoubleOrNull() ?: 0.0
    val vialMl = vialMlInput.toDoubleOrNull() ?: bacWaterMl
    val targetDoseMcg = targetDoseInput.toDoubleOrNull() ?: 0.0

    val concentrations = blendPeptides.map { p ->
        val mg = p.mgInput.toDoubleOrNull() ?: 0.0
        if (bacWaterMl > 0) (mg * 1000.0) / bacWaterMl else 0.0
    }

    val primaryConc = concentrations.getOrElse(primaryIndex) { 0.0 }
    val drawMl = if (primaryConc > 0) targetDoseMcg / primaryConc else 0.0
    val drawUnits = drawMl * 100.0

    val totalDoses = if (drawMl > 0) vialMl / drawMl else 0.0
    val weeksOfSupply = if (selectedFrequency.pinsPerWeek > 0) {
        totalDoses / selectedFrequency.pinsPerWeek
    } else 0.0

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            "Multi-Peptide Blend Vial Calculator",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )

        // Preset Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "📁 Save & Load Blend Presets",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = presetName,
                        onValueChange = { presetName = it },
                        label = { Text("Blend Preset Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            if (presetName.isNotBlank()) {
                                StorageHelper.saveBlendPreset(
                                    context,
                                    presetName.trim(),
                                    blendPeptides,
                                    bacWaterMlInput,
                                    vialMlInput,
                                    targetDoseInput
                                )
                                savedPresets = StorageHelper.loadBlendPresets(context, palette)
                                presetName = ""
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text("Save")
                    }
                }

                if (savedPresets.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = dropdownExpanded,
                        onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                    ) {
                        OutlinedTextField(
                            value = "Load Saved Blend...",
                            onValueChange = {},
                            readOnly = true,
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = dropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false }
                        ) {
                            savedPresets.forEach { preset ->
                                DropdownMenuItem(
                                    text = {
                                        Text("${preset.presetName} (${preset.peptides.size} peptides)")
                                    },
                                    onClick = {
                                        blendPeptides.clear()
                                        preset.peptides.forEach { blendPeptides.add(it) }
                                        if (preset.bacWater.isNotBlank()) bacWaterMlInput = preset.bacWater
                                        if (preset.vialVol.isNotBlank()) vialMlInput = preset.vialVol
                                        if (preset.targetDose.isNotBlank()) targetDoseInput = preset.targetDose
                                        primaryIndex = 0
                                        dropdownExpanded = false
                                    },
                                    trailingIcon = {
                                        TextButton(
                                            onClick = {
                                                StorageHelper.deleteBlendPreset(context, preset.presetName)
                                                savedPresets = StorageHelper.loadBlendPresets(context, palette)
                                            }
                                        ) {
                                            Text("Del", color = Color(0xFFEF4444), fontSize = 12.sp)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Peptide list
        blendPeptides.forEachIndexed { idx, p ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .padding(14.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(p.color)
                    )
                    OutlinedTextField(
                        value = p.name,
                        onValueChange = { p.name = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.weight(1.5f)
                    )
                    OutlinedTextField(
                        value = p.mgInput,
                        onValueChange = { p.mgInput = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("mg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    if (blendPeptides.size > 1) {
                        TextButton(onClick = {
                            blendPeptides.removeAt(idx)
                            if (primaryIndex >= blendPeptides.size) {
                                primaryIndex = (blendPeptides.size - 1).coerceAtLeast(0)
                            }
                        }) {
                            Text("X", color = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = {
                val nextIdx = blendPeptides.size
                blendPeptides.add(
                    BlendPeptideState(
                        "Peptide ${nextIdx + 1}",
                        "5",
                        palette[nextIdx % palette.size]
                    )
                )
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Add Peptide to Blend")
        }

        // BAC + Vial volume
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = bacWaterMlInput,
                onValueChange = { bacWaterMlInput = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("BAC Water (mL)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = vialMlInput,
                onValueChange = { vialMlInput = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("Final Vial Vol (mL)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        // Primary peptide + Target dose
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ExposedDropdownMenuBox(
                expanded = primaryExpanded,
                onExpandedChange = { primaryExpanded = !primaryExpanded },
                modifier = Modifier.weight(1.2f)
            ) {
                OutlinedTextField(
                    value = blendPeptides.getOrNull(primaryIndex)?.name ?: "Select",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Dose based on") },
                    trailingIcon = {
                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = primaryExpanded)
                    },
                    modifier = Modifier
                        .menuAnchor()
                        .fillMaxWidth()
                )
                ExposedDropdownMenu(
                    expanded = primaryExpanded,
                    onDismissRequest = { primaryExpanded = false }
                ) {
                    blendPeptides.forEachIndexed { idx, p ->
                        DropdownMenuItem(
                            text = { Text(p.name) },
                            onClick = {
                                primaryIndex = idx
                                primaryExpanded = false
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = targetDoseInput,
                onValueChange = { targetDoseInput = it.filter { c -> c.isDigit() || c == '.' } },
                label = { Text("Target Dose (mcg)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }

        // Frequency
        ExposedDropdownMenuBox(
            expanded = freqExpanded,
            onExpandedChange = { freqExpanded = !freqExpanded }
        ) {
            OutlinedTextField(
                value = selectedFrequency.label,
                onValueChange = {},
                readOnly = true,
                label = { Text("Injection Frequency") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = freqExpanded)
                },
                modifier = Modifier
                    .menuAnchor()
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = freqExpanded,
                onDismissRequest = { freqExpanded = false }
            ) {
                frequencies.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option.label) },
                        onClick = {
                            selectedFrequency = option
                            freqExpanded = false
                        }
                    )
                }
            }
        }

        // Results Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "BLEND DRAW & LONGEVITY",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pull Syringe To:", fontWeight = FontWeight.SemiBold)
                    Text(
                        String.format(Locale.US, "%.1f Units", drawUnits),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                }

                Text(
                    String.format(Locale.US, "%.3f mL per injection", drawMl),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Doses in vial:")
                    Text(
                        String.format(Locale.US, "%.0f doses", totalDoses),
                        fontWeight = FontWeight.Bold
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Vial lasts:")
                    Text(
                        String.format(Locale.US, "%.1f weeks", weeksOfSupply),
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }

                HorizontalDivider()

                Text(
                    "Concentrations & Delivered Amounts",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                blendPeptides.forEachIndexed { idx, p ->
                    val conc = concentrations.getOrElse(idx) { 0.0 }
                    val delivered = conc * drawMl

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "• ${p.name}",
                                color = p.color,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                String.format(Locale.US, "%.0f mcg/mL", conc),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            String.format(Locale.US, "%.1f mcg", delivered),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Storage Helper
// ────────────────────────────────────────────────

object StorageHelper {
    private const val PREF_NAME = "DosageAppPrefsV24"
    private const val KEY_ACTIVE_STACK = "active_compound_stack"
    private const val KEY_SAVED_CYCLES = "saved_cycles_list"
    private const val KEY_SAVED_BLENDS = "saved_blend_presets_v2"
    private const val KEY_SAVED_PEPTIDES = "saved_peptide_presets"
    private const val KEY_DARK_MODE = "is_dark_mode"

    fun saveDarkMode(context: Context, isDark: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DARK_MODE, isDark)
            .apply()
    }

    fun loadDarkMode(context: Context): Boolean {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_DARK_MODE, true)
    }

    fun saveActiveStack(context: Context, compounds: List<CompoundState>) {
        try {
            val jsonArray = JSONArray()
            for (c in compounds) {
                jsonArray.put(
                    JSONObject()
                        .put("name", c.name)
                        .put("conc", c.concInput)
                        .put("dose", c.weeklyDoseInput)
                        .put("vialMl", c.vialMlInput)
                )
            }
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACTIVE_STACK, jsonArray.toString())
                .apply()
        } catch (_: Exception) {}
    }

    fun loadActiveStack(context: Context, palette: List<Color>): MutableList<CompoundState> {
        val list = mutableStateListOf<CompoundState>()
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val jsonStr = prefs.getString(KEY_ACTIVE_STACK, null)
            if (jsonStr != null) {
                val jsonArray = JSONArray(jsonStr)
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    list.add(
                        CompoundState(
                            obj.optString("name"),
                            obj.optString("conc", "250"),
                            obj.optString("dose", "300"),
                            obj.optString("vialMl", "10"),
                            palette[i % palette.size]
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        if (list.isEmpty()) {
            list.add(CompoundState("Testosterone E", "250", "300", "10", palette[0]))
        }
        return list
    }

    fun saveCyclePreset(
        context: Context,
        cycleName: String,
        compounds: List<CompoundState>,
        syringeLabel: String,
        frequencyLabel: String,
        lengthWeeks: String
    ) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val cyclesArray = JSONArray(prefs.getString(KEY_SAVED_CYCLES, "[]"))
            val cycleObj = JSONObject().apply {
                put("cycleName", cycleName)
                put("syringeLabel", syringeLabel)
                put("frequencyLabel", frequencyLabel)
                put("lengthWeeks", lengthWeeks)
                put("compounds", JSONArray().apply {
                    for (c in compounds) {
                        put(
                            JSONObject()
                                .put("name", c.name)
                                .put("conc", c.concInput)
                                .put("dose", c.weeklyDoseInput)
                                .put("vialMl", c.vialMlInput)
                        )
                    }
                })
            }
            cyclesArray.put(cycleObj)
            prefs.edit().putString(KEY_SAVED_CYCLES, cyclesArray.toString()).apply()
        } catch (_: Exception) {}
    }

    fun loadSavedCycles(context: Context): List<SavedCycleDto> {
        val list = mutableListOf<SavedCycleDto>()
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val jsonArray = JSONArray(prefs.getString(KEY_SAVED_CYCLES, "[]"))
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val comps = mutableListOf<CompoundDataDto>()
                val cArr = obj.getJSONArray("compounds")
                for (j in 0 until cArr.length()) {
                    val c = cArr.getJSONObject(j)
                    comps.add(
                        CompoundDataDto(
                            c.getString("name"),
                            c.getString("conc"),
                            c.getString("dose"),
                            c.getString("vialMl")
                        )
                    )
                }
                list.add(
                    SavedCycleDto(
                        cycleName = obj.getString("cycleName"),
                        syringeLabel = obj.optString("syringeLabel", ""),
                        frequencyLabel = obj.optString("frequencyLabel", ""),
                        lengthWeeks = obj.optString("lengthWeeks", ""),
                        compounds = comps
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    fun deleteCyclePreset(context: Context, cycleName: String) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val jsonArray = JSONArray(prefs.getString(KEY_SAVED_CYCLES, "[]"))
            val newArray = JSONArray()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.getString("cycleName") != cycleName) {
                    newArray.put(obj)
                }
            }
            prefs.edit().putString(KEY_SAVED_CYCLES, newArray.toString()).apply()
        } catch (_: Exception) {}
    }

    fun saveBlendPreset(
        context: Context,
        presetName: String,
        peptides: List<BlendPeptideState>,
        bacWater: String,
        vialVol: String,
        targetDose: String
    ) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val blendsArray = JSONArray(prefs.getString(KEY_SAVED_BLENDS, "[]"))
            val blendObj = JSONObject().apply {
                put("presetName", presetName)
                put("bacWater", bacWater)
                put("vialVol", vialVol)
                put("targetDose", targetDose)
                put("peptides", JSONArray().apply {
                    for (p in peptides) {
                        put(JSONObject().put("name", p.name).put("mg", p.mgInput))
                    }
                })
            }
            blendsArray.put(blendObj)
            prefs.edit().putString(KEY_SAVED_BLENDS, blendsArray.toString()).apply()
        } catch (_: Exception) {}
    }

    fun loadBlendPresets(context: Context, palette: List<Color>): List<SavedBlendDto> {
        val list = mutableListOf<SavedBlendDto>()
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val jsonArray = JSONArray(prefs.getString(KEY_SAVED_BLENDS, "[]"))
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val pList = mutableListOf<BlendPeptideState>()
                val pArr = obj.getJSONArray("peptides")
                for (j in 0 until pArr.length()) {
                    val p = pArr.getJSONObject(j)
                    pList.add(
                        BlendPeptideState(
                            p.getString("name"),
                            p.getString("mg"),
                            palette[j % palette.size]
                        )
                    )
                }
                list.add(
                    SavedBlendDto(
                        presetName = obj.getString("presetName"),
                        bacWater = obj.optString("bacWater", "2.0"),
                        vialVol = obj.optString("vialVol", "2.0"),
                        targetDose = obj.optString("targetDose", "250"),
                        peptides = pList
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    fun deleteBlendPreset(context: Context, presetName: String) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val jsonArray = JSONArray(prefs.getString(KEY_SAVED_BLENDS, "[]"))
            val newArray = JSONArray()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.getString("presetName") != presetName) {
                    newArray.put(obj)
                }
            }
            prefs.edit().putString(KEY_SAVED_BLENDS, newArray.toString()).apply()
        } catch (_: Exception) {}
    }

    fun savePeptidePreset(
        context: Context,
        presetName: String,
        name: String,
        vial: String,
        bac: String,
        dose: String
    ) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
            val obj = JSONObject()
                .put("name", name)
                .put("vial", vial)
                .put("bac", bac)
                .put("dose", dose)
            rootObj.put(presetName, obj)
            prefs.edit().putString(KEY_SAVED_PEPTIDES, rootObj.toString()).apply()
        } catch (_: Exception) {}
    }

    fun loadPeptidePresets(context: Context): Map<String, Map<String, String>> {
        val map = mutableMapOf<String, Map<String, String>>()
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
            val keys = rootObj.keys()
            while (keys.hasNext()) {
                val key = keys.next() as String
                val obj = rootObj.getJSONObject(key)
                map[key] = mapOf(
                    "name" to obj.getString("name"),
                    "vial" to obj.getString("vial"),
                    "bac" to obj.getString("bac"),
                    "dose" to obj.getString("dose")
                )
            }
        } catch (_: Exception) {}
        return map
    }

    fun deletePeptidePreset(context: Context, presetName: String) {
        try {
            val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
            rootObj.remove(presetName)
            prefs.edit().putString(KEY_SAVED_PEPTIDES, rootObj.toString()).apply()
        } catch (_: Exception) {}
    }
}