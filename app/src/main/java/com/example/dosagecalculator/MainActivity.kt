package com.example.dosagecalculator

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.DosagecalculatorTheme
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Locale

// ────────────────────────────────────────────────
// Models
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
    val syringeLabel: String
)

data class CompoundDataDto(val name: String, val conc: String, val dose: String, val vialMl: String)

data class StackSettings(val syringeLabel: String, val frequencyLabel: String, val lengthWeeks: String)

private val PALETTE = listOf(
    Color(0xFF00E5FF), Color(0xFFA855F7), Color(0xFF34D399),
    Color(0xFFFBBF24), Color(0xFFF472B6)
)

// ────────────────────────────────────────────────
// ViewModel for Oil Stack
// ────────────────────────────────────────────────

class StackViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    val palette = PALETTE
    val syringeOptions = SYRINGE_OPTIONS
    val frequencies = FREQUENCY_OPTIONS

    var compounds = mutableStateListOf<CompoundState>()
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
    var cycleWeeksInput by mutableStateOf("12")

    var presetNameInput by mutableStateOf("")
    var savedPresets by mutableStateOf<List<SavedCycleDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<StackResult>
        get() = calculateStack(
            compounds.map {
                CompoundInput(it.name, it.concInput, it.weeklyDoseInput, it.vialMlInput)
            },
            selectedSyringe,
            selectedFrequency,
            cycleWeeksInput
        )

    init {
        reload()
    }

    fun reload() {
        compounds.clear()
        compounds.addAll(StorageHelper.loadActiveStack(app, palette))
        StorageHelper.loadStackSettings(app)?.let { settings ->
            syringeOptions.find { it.label == settings.syringeLabel }?.let { selectedSyringe = it }
            frequencies.find { it.label == settings.frequencyLabel }?.let { selectedFrequency = it }
            cycleWeeksInput = settings.lengthWeeks
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadSavedCycles(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    fun saveActive() {
        StorageHelper.saveActiveStack(app, compounds)
    }

    fun saveSettings() {
        StorageHelper.saveStackSettings(
            app,
            StackSettings(selectedSyringe.label, selectedFrequency.label, cycleWeeksInput)
        )
    }

    fun addCompound() {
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
        saveActive()
    }

    fun removeCompound(index: Int) {
        if (compounds.size > 1) {
            compounds.removeAt(index)
            saveActive()
        }
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = StorageHelper.saveCyclePreset(
            app,
            name,
            compounds,
            selectedSyringe.label,
            selectedFrequency.label,
            cycleWeeksInput
        )
        refreshPresets()
        if (saved) presetNameInput = ""
        return saved
    }

    fun loadPreset(cycleName: String) {
        val preset = savedPresets.firstOrNull { it.cycleName == cycleName } ?: return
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
        saveActive()

        syringeOptions.find { it.label == preset.syringeLabel }?.let { selectedSyringe = it }
        frequencies.find { it.label == preset.frequencyLabel }?.let { selectedFrequency = it }
        if (preset.lengthWeeks.isNotBlank()) cycleWeeksInput = preset.lengthWeeks
        saveSettings()
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(cycleName: String): (() -> Unit)? {
        val removed = StorageHelper.deleteCyclePreset(app, cycleName) ?: return null
        refreshPresets()
        return {
            StorageHelper.restoreCyclePreset(app, removed)
            refreshPresets()
        }
    }
}

// ────────────────────────────────────────────────
// ViewModel for Peptides
// ────────────────────────────────────────────────

class PeptideViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    var peptideName by mutableStateOf("BPC-157")
    var vialMgInput by mutableStateOf("5")
    var bacWaterMlInput by mutableStateOf("2.0")
    var desiredDoseMcgInput by mutableStateOf("250")
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)

    var presetNameInput by mutableStateOf("")
    var savedPresets by mutableStateOf<List<SavedPeptideDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<PeptideResult>
        get() = calculatePeptide(vialMgInput, bacWaterMlInput, desiredDoseMcgInput, selectedSyringe)

    init {
        reload()
    }

    fun reload() {
        StorageHelper.loadActivePeptide(app)?.let(::apply)
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadPeptidePresets(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    private fun apply(peptide: SavedPeptideDto) {
        peptideName = peptide.name
        vialMgInput = peptide.vial
        bacWaterMlInput = peptide.bac
        desiredDoseMcgInput = peptide.dose
        SYRINGE_OPTIONS.find { it.label == peptide.syringeLabel }?.let { selectedSyringe = it }
    }

    private fun snapshot(presetName: String) = SavedPeptideDto(
        presetName,
        peptideName,
        vialMgInput,
        bacWaterMlInput,
        desiredDoseMcgInput,
        selectedSyringe.label
    )

    fun saveActive() {
        StorageHelper.saveActivePeptide(app, snapshot(""))
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = StorageHelper.savePeptidePreset(app, snapshot(name))
        refreshPresets()
        if (saved) presetNameInput = ""
        return saved
    }

    fun loadPreset(presetName: String) {
        savedPresets.firstOrNull { it.presetName == presetName }?.let {
            apply(it)
            saveActive()
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = StorageHelper.deletePeptidePreset(app, presetName) ?: return null
        refreshPresets()
        return {
            StorageHelper.restorePeptidePreset(app, presetName, removed)
            refreshPresets()
        }
    }
}

// ────────────────────────────────────────────────
// ViewModel for Blends
// ────────────────────────────────────────────────

class BlendViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    val blendPeptides = mutableStateListOf<BlendPeptideState>()
    var bacWaterMlInput by mutableStateOf("2.0")
    var targetDoseInput by mutableStateOf("250")
    var primaryIndex by mutableIntStateOf(0)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)

    var presetNameInput by mutableStateOf("")
    var savedPresets by mutableStateOf<List<SavedBlendDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<BlendResult>
        get() = calculateBlend(
            blendPeptides.map { BlendInput(it.name, it.mgInput) },
            bacWaterMlInput,
            targetDoseInput,
            primaryIndex,
            selectedSyringe,
            selectedFrequency.pinsPerWeek
        )

    init {
        reload()
    }

    fun reload() {
        val active = StorageHelper.loadActiveBlend(app)
        if (active != null && active.peptides.isNotEmpty()) {
            apply(active)
        } else if (blendPeptides.isEmpty()) {
            blendPeptides.add(BlendPeptideState("BPC-157", "5", PALETTE[0]))
            blendPeptides.add(BlendPeptideState("TB-500", "5", PALETTE[1]))
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadBlendPresets(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    /** Builds fresh state objects, so edits never reach back into the saved preset. */
    private fun apply(blend: SavedBlendDto) {
        blendPeptides.clear()
        blend.peptides.forEachIndexed { idx, peptide ->
            blendPeptides.add(
                BlendPeptideState(peptide.name, peptide.mg, PALETTE[idx % PALETTE.size])
            )
        }
        if (blend.bacWater.isNotBlank()) bacWaterMlInput = blend.bacWater
        if (blend.targetDose.isNotBlank()) targetDoseInput = blend.targetDose
        primaryIndex = blend.primaryIndex.coerceAtMost(blendPeptides.lastIndex).coerceAtLeast(0)
        FREQUENCY_OPTIONS.find { it.label == blend.frequencyLabel }?.let { selectedFrequency = it }
        SYRINGE_OPTIONS.find { it.label == blend.syringeLabel }?.let { selectedSyringe = it }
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
        StorageHelper.saveActiveBlend(app, snapshot(""))
    }

    fun addPeptide() {
        val nextIdx = blendPeptides.size
        blendPeptides.add(
            BlendPeptideState("Peptide ${nextIdx + 1}", "5", PALETTE[nextIdx % PALETTE.size])
        )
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
        val saved = StorageHelper.saveBlendPreset(app, snapshot(name))
        refreshPresets()
        if (saved) presetNameInput = ""
        return saved
    }

    fun loadPreset(presetName: String) {
        savedPresets.firstOrNull { it.presetName == presetName }?.let {
            apply(it)
            saveActive()
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = StorageHelper.deleteBlendPreset(app, presetName) ?: return null
        refreshPresets()
        return {
            StorageHelper.restoreBlendPreset(app, removed)
            refreshPresets()
        }
    }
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
// Shared components
// ────────────────────────────────────────────────

val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> {
    error("No SnackbarHostState provided")
}

suspend fun SnackbarHostState.offerUndo(message: String, undo: () -> Unit) {
    val result = showSnackbar(
        message = message,
        actionLabel = "Undo",
        duration = SnackbarDuration.Long
    )
    if (result == SnackbarResult.ActionPerformed) undo()
}

@Composable
fun WarningText(message: String) {
    Text(
        message,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.error
    )
}

@Composable
private fun InvalidResults(problems: List<String>) {
    Text("Can't calculate yet", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
    problems.forEach {
        Text(it, fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
    }
}

/** Number entry that flags bad input in place, so the result is never a misleading zero. */
@Composable
fun DecimalField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier
) {
    val error = fieldError(value)
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(sanitizeDecimalInput(it)) },
        label = { Text(label) },
        isError = error != null,
        supportingText = error?.let { message -> { Text(message) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> OptionDropdown(
    label: String,
    selected: T,
    options: List<T>,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = optionLabel(selected),
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            modifier = Modifier
                .menuAnchor()
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(optionLabel(option)) },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    }
                )
            }
        }
    }
}

data class PresetRow(val name: String, val detail: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetCard(
    title: String,
    nameLabel: String,
    loadLabel: String,
    presets: List<PresetRow>,
    unreadable: Int,
    nameInput: String,
    onNameChange: (String) -> Unit,
    onSave: () -> Boolean,
    onLoad: (String) -> Unit,
    onDelete: (String) -> (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var dropdownExpanded by remember { mutableStateOf(false) }
    var confirmOverwrite by remember { mutableStateOf(false) }

    fun save() {
        if (!onSave()) {
            scope.launch { snackbar.showSnackbar("Couldn't save that preset.") }
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                title,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = onNameChange,
                    label = { Text(nameLabel) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        val name = nameInput.trim()
                        when {
                            name.isBlank() -> Unit
                            presets.any { it.name.equals(name, ignoreCase = true) } ->
                                confirmOverwrite = true
                            else -> save()
                        }
                    },
                    modifier = Modifier.align(Alignment.CenterVertically)
                ) {
                    Text("Save")
                }
            }

            if (unreadable > 0) {
                WarningText("$unreadable saved preset(s) couldn't be read and were skipped.")
            }

            if (presets.isNotEmpty()) {
                ExposedDropdownMenuBox(
                    expanded = dropdownExpanded,
                    onExpandedChange = { dropdownExpanded = !dropdownExpanded }
                ) {
                    OutlinedTextField(
                        value = loadLabel,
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
                        presets.forEach { preset ->
                            DropdownMenuItem(
                                text = { Text("${preset.name} (${preset.detail})") },
                                onClick = {
                                    onLoad(preset.name)
                                    dropdownExpanded = false
                                },
                                trailingIcon = {
                                    TextButton(
                                        onClick = {
                                            onDelete(preset.name)?.let { undo ->
                                                scope.launch {
                                                    snackbar.offerUndo("${preset.name} deleted", undo)
                                                }
                                            }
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

    if (confirmOverwrite) {
        AlertDialog(
            onDismissRequest = { confirmOverwrite = false },
            title = { Text("Replace preset?") },
            text = { Text("A preset called \"${nameInput.trim()}\" already exists.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmOverwrite = false
                    save()
                }) {
                    Text("Replace")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmOverwrite = false }) { Text("Cancel") }
            }
        )
    }
}

// ────────────────────────────────────────────────
// Main Screen with Tabs
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(isDarkMode: Boolean, onThemeToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val stackViewModel: StackViewModel = viewModel()
    val peptideViewModel: PeptideViewModel = viewModel()
    val blendViewModel: BlendViewModel = viewModel()
    val trackerViewModel: TrackerViewModel = viewModel()

    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<Map<String, String>?>(null) }
    val tabs = listOf("Oil Stack", "Peptides", "Blend Vial", "Log", "Vials")

    fun reloadAll() {
        stackViewModel.reload()
        peptideViewModel.reload()
        blendViewModel.reload()
        trackerViewModel.reload()
    }

    val exportBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = BackupManager.exportTo(context, uri)
                snackbar.showSnackbar(if (saved) "Backup saved" else "Couldn't save the backup.")
            }
        }
    }

    val importBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                when (val read = BackupManager.readFrom(context, uri)) {
                    is BackupRead.Valid -> pendingRestore = read.values
                    is BackupRead.Failed -> snackbar.showSnackbar(read.message)
                }
            }
        }
    }

    CompositionLocalProvider(LocalSnackbar provides snackbar) {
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
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More Options")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Export Backup") },
                                    onClick = {
                                        menuExpanded = false
                                        exportBackup.launch("dosage-backup.json")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import Backup") },
                                    onClick = {
                                        menuExpanded = false
                                        importBackup.launch(arrayOf("application/json"))
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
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
                        0 -> MultiCompoundStackScreen(stackViewModel)
                        1 -> PeptideReconstitutionScreen(peptideViewModel)
                        2 -> MultiPeptideBlendScreen(blendViewModel)
                        3 -> InjectionLogScreen(trackerViewModel)
                        4 -> VialTrackingScreen(trackerViewModel)
                    }
                }
            }
        }
    }

    pendingRestore?.let { values ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Replace all data?") },
            text = {
                Text("This replaces your presets, log, vials and reminders with the backup.")
            },
            confirmButton = {
                TextButton(onClick = {
                    val previous = BackupManager.currentValues(context)
                    BackupManager.replaceAll(context, values)
                    reloadAll()
                    pendingRestore = null
                    scope.launch {
                        snackbar.offerUndo("Backup restored") {
                            BackupManager.replaceAll(context, previous)
                            reloadAll()
                        }
                    }
                }) {
                    Text("Replace")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            }
        )
    }
}

// ────────────────────────────────────────────────
// Oil Stack Screen
// ────────────────────────────────────────────────

@Composable
fun MultiCompoundStackScreen(viewModel: StackViewModel = viewModel()) {
    val concPresets = listOf("50", "100", "150", "200", "250", "300", "400", "500")
    val bounceModifier = rememberBounceClickModifier()
    val syringe = viewModel.selectedSyringe
    val result = viewModel.result

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Preset Card
        PresetCard(
            title = "📁 Save & Load Stack Presets",
            nameLabel = "Preset Name (e.g. Winter Bulk)",
            loadLabel = "Load / Manage Saved Stacks...",
            presets = viewModel.savedPresets.map {
                PresetRow(it.cycleName, "${it.compounds.size} compounds")
            },
            unreadable = viewModel.unreadablePresets,
            nameInput = viewModel.presetNameInput,
            onNameChange = { viewModel.presetNameInput = it },
            onSave = viewModel::savePreset,
            onLoad = viewModel::loadPreset,
            onDelete = viewModel::deletePreset,
            modifier = bounceModifier
        )

        // Syringe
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

        // Frequency + Length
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
                modifier = Modifier.weight(1.5f)
            )
            DecimalField(
                value = viewModel.cycleWeeksInput,
                onValueChange = {
                    viewModel.cycleWeeksInput = it
                    viewModel.saveSettings()
                },
                label = "Length (wks)",
                modifier = Modifier.weight(1f)
            )
        }

        if (result is CalcResult.Ok) {
            Text(
                "Total Scheduled Pins: ${result.value.totalPins} injections",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }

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
                                    viewModel.saveActive()
                                },
                                label = { Text("Name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (viewModel.compounds.size > 1) {
                            TextButton(onClick = { viewModel.removeCompound(index) }) {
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
                                    viewModel.saveActive()
                                },
                                label = { Text("$preset mg") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DecimalField(
                            value = item.concInput,
                            onValueChange = {
                                item.concInput = it
                                viewModel.saveActive()
                            },
                            label = "Conc (mg/mL)",
                            modifier = Modifier.weight(1f)
                        )
                        DecimalField(
                            value = item.weeklyDoseInput,
                            onValueChange = {
                                item.weeklyDoseInput = it
                                viewModel.saveActive()
                            },
                            label = "Weekly (mg)",
                            modifier = Modifier.weight(1f)
                        )
                        DecimalField(
                            value = item.vialMlInput,
                            onValueChange = {
                                item.vialMlInput = it
                                viewModel.saveActive()
                            },
                            label = "Vial (mL)",
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { viewModel.addCompound() },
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

                when (result) {
                    is CalcResult.Invalid -> InvalidResults(result.problems)
                    is CalcResult.Ok -> {
                        result.value.lines.forEachIndexed { idx, line ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "${idx + 1}. ${line.name}",
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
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
                        }
                        readingWarnings(result.value.total, syringe).forEach { WarningText(it) }
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Peptide Reconstitution Screen
// ────────────────────────────────────────────────

@Composable
fun PeptideReconstitutionScreen(viewModel: PeptideViewModel = viewModel()) {
    val syringe = viewModel.selectedSyringe

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Peptide Reconstitution", fontSize = 18.sp, fontWeight = FontWeight.Bold)

        PresetCard(
            title = "📁 Save & Load Peptide Presets",
            nameLabel = "Preset Name",
            loadLabel = "Load Saved Peptide...",
            presets = viewModel.savedPresets.map {
                PresetRow(it.presetName, "${it.dose} mcg")
            },
            unreadable = viewModel.unreadablePresets,
            nameInput = viewModel.presetNameInput,
            onNameChange = { viewModel.presetNameInput = it },
            onSave = viewModel::savePreset,
            onLoad = viewModel::loadPreset,
            onDelete = viewModel::deletePreset
        )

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
                when (val result = viewModel.result) {
                    is CalcResult.Invalid -> InvalidResults(result.problems)
                    is CalcResult.Ok -> {
                        val output = result.value
                        Text(
                            "Pull Syringe To: ${formatVolume(output.drawMl, syringe)}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            String.format(
                                Locale.US,
                                "Nearest mark %s gives %.0f mcg",
                                formatMark(output.reading.markMl, syringe),
                                output.markDoseMcg
                            ),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            String.format(
                                Locale.US,
                                "%.0f mcg/mL  •  %s in vial",
                                output.concMcgPerMl,
                                formatDoseCount(output.dosesInVial)
                            ),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        readingWarnings(output.reading, syringe).forEach { WarningText(it) }
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Multi-Peptide Blend Screen (IMPROVED)
// ────────────────────────────────────────────────

@Composable
fun MultiPeptideBlendScreen(viewModel: BlendViewModel = viewModel()) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val blendPeptides = viewModel.blendPeptides
    val syringe = viewModel.selectedSyringe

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
        PresetCard(
            title = "📁 Save & Load Blend Presets",
            nameLabel = "Blend Preset Name",
            loadLabel = "Load Saved Blend...",
            presets = viewModel.savedPresets.map {
                PresetRow(it.presetName, "${it.peptides.size} peptides")
            },
            unreadable = viewModel.unreadablePresets,
            nameInput = viewModel.presetNameInput,
            onNameChange = { viewModel.presetNameInput = it },
            onSave = viewModel::savePreset,
            onLoad = viewModel::loadPreset,
            onDelete = viewModel::deletePreset
        )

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
                        TextButton(onClick = {
                            if (viewModel.removePeptide(idx)) {
                                val basis = blendPeptides.firstOrNull()?.name.orEmpty()
                                scope.launch { snackbar.showSnackbar("Dose is now based on $basis") }
                            }
                        }) {
                            Text("X", color = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = { viewModel.addPeptide() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("+ Add Peptide to Blend")
        }

        // BAC water
        DecimalField(
            value = viewModel.bacWaterMlInput,
            onValueChange = {
                viewModel.bacWaterMlInput = it
                viewModel.saveActive()
            },
            label = "BAC Water (mL)",
            modifier = Modifier.fillMaxWidth()
        )

        // Primary peptide + Target dose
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
                label = "Target Dose (mcg)",
                modifier = Modifier.weight(1f)
            )
        }

        // Syringe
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

        // Frequency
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

                when (val result = viewModel.result) {
                    is CalcResult.Invalid -> InvalidResults(result.problems)
                    is CalcResult.Ok -> BlendResults(result.value, syringe, blendPeptides)
                }
            }
        }
    }
}

@Composable
private fun BlendResults(
    output: BlendResult,
    syringe: SyringeOption,
    peptides: List<BlendPeptideState>
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Pull Syringe To:", fontWeight = FontWeight.SemiBold)
        Text(
            formatVolume(output.drawMl, syringe),
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp
        )
    }

    Text(
        "Nearest mark ${formatMark(output.reading.markMl, syringe)}",
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    readingWarnings(output.reading, syringe).forEach { WarningText(it) }

    HorizontalDivider()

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

    Text(
        "Concentrations & Delivered Amounts",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    output.lines.forEachIndexed { idx, line ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "• ${line.name}",
                    color = peptides.getOrNull(idx)?.color ?: Color.Unspecified,
                    fontWeight = FontWeight.SemiBold
                )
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

// ────────────────────────────────────────────────
// Storage Helper
// ────────────────────────────────────────────────

object StorageHelper {
    private const val TAG = "StorageHelper"
    private const val PREF_NAME = "DosageAppPrefsV24"
    private const val KEY_ACTIVE_STACK = "active_compound_stack"
    private const val KEY_STACK_SETTINGS = "stack_settings"
    private const val KEY_ACTIVE_PEPTIDE = "active_peptide"
    private const val KEY_ACTIVE_BLEND = "active_blend"
    private const val KEY_SAVED_CYCLES = "saved_cycles_list"
    private const val KEY_SAVED_BLENDS = "saved_blend_presets_v2"
    private const val KEY_SAVED_PEPTIDES = "saved_peptide_presets"
    private const val KEY_DARK_MODE = "is_dark_mode"

    val backupKeys = listOf(
        KEY_ACTIVE_STACK,
        KEY_STACK_SETTINGS,
        KEY_ACTIVE_PEPTIDE,
        KEY_ACTIVE_BLEND,
        KEY_SAVED_CYCLES,
        KEY_SAVED_BLENDS,
        KEY_SAVED_PEPTIDES,
        TrackingStore.KEY_LOG,
        TrackingStore.KEY_VIALS,
        TrackingStore.KEY_REMINDERS
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** Runs a save, reporting failure to the caller instead of losing it silently. */
    private inline fun saved(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: JSONException) {
        Log.w(TAG, "Saved data could not be updated", e)
        false
    }

    fun saveDarkMode(context: Context, isDark: Boolean) {
        prefs(context).edit { putBoolean(KEY_DARK_MODE, isDark) }
    }

    fun loadDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK_MODE, true)

    // Active stack

    fun saveActiveStack(context: Context, compounds: List<CompoundState>) {
        saved {
            prefs(context).edit { putString(KEY_ACTIVE_STACK, compoundsToJson(compounds).toString()) }
        }
    }

    fun loadActiveStack(context: Context, palette: List<Color>): MutableList<CompoundState> {
        val list = mutableStateListOf<CompoundState>()
        try {
            val jsonStr = prefs(context).getString(KEY_ACTIVE_STACK, null)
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
        } catch (e: JSONException) {
            Log.w(TAG, "Active stack could not be read", e)
        }
        if (list.isEmpty()) {
            list.add(CompoundState("Testosterone E", "250", "300", "10", palette[0]))
        }
        return list
    }

    private fun compoundsToJson(compounds: List<CompoundState>) = JSONArray().apply {
        for (c in compounds) {
            put(
                JSONObject()
                    .put("name", c.name)
                    .put("conc", c.concInput)
                    .put("dose", c.weeklyDoseInput)
                    .put("vialMl", c.vialMlInput)
            )
        }
    }

    fun saveStackSettings(context: Context, settings: StackSettings) {
        saved {
            val json = JSONObject()
                .put("syringeLabel", settings.syringeLabel)
                .put("frequencyLabel", settings.frequencyLabel)
                .put("lengthWeeks", settings.lengthWeeks)
            prefs(context).edit { putString(KEY_STACK_SETTINGS, json.toString()) }
        }
    }

    fun loadStackSettings(context: Context): StackSettings? {
        val json = prefs(context).getString(KEY_STACK_SETTINGS, null) ?: return null
        return try {
            val obj = JSONObject(json)
            StackSettings(
                obj.getString("syringeLabel"),
                obj.getString("frequencyLabel"),
                obj.getString("lengthWeeks")
            )
        } catch (e: JSONException) {
            Log.w(TAG, "Stack settings could not be read", e)
            null
        }
    }

    // Stack presets

    fun saveCyclePreset(
        context: Context,
        cycleName: String,
        compounds: List<CompoundState>,
        syringeLabel: String,
        frequencyLabel: String,
        lengthWeeks: String
    ): Boolean = saved {
        val cycleObj = JSONObject().apply {
            put("cycleName", cycleName)
            put("syringeLabel", syringeLabel)
            put("frequencyLabel", frequencyLabel)
            put("lengthWeeks", lengthWeeks)
            put("compounds", compoundsToJson(compounds))
        }
        val prefs = prefs(context)
        val updated = upsertByName(prefs.getString(KEY_SAVED_CYCLES, null), "cycleName", cycleObj)
        prefs.edit { putString(KEY_SAVED_CYCLES, updated) }
    }

    fun loadSavedCycles(context: Context): Loaded<SavedCycleDto> =
        parseJsonList(prefs(context).getString(KEY_SAVED_CYCLES, null), ::cycleFromJson)

    internal fun cycleFromJson(obj: JSONObject): SavedCycleDto {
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
        return SavedCycleDto(
            cycleName = obj.getString("cycleName"),
            syringeLabel = obj.optString("syringeLabel", ""),
            frequencyLabel = obj.optString("frequencyLabel", ""),
            lengthWeeks = obj.optString("lengthWeeks", ""),
            compounds = comps
        )
    }

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deleteCyclePreset(context: Context, cycleName: String): String? =
        removeFromList(context, KEY_SAVED_CYCLES, "cycleName", cycleName)

    fun restoreCyclePreset(context: Context, json: String): Boolean =
        restoreToList(context, KEY_SAVED_CYCLES, "cycleName", json)

    // Blends

    private fun blendToJson(blend: SavedBlendDto) = JSONObject().apply {
        put("presetName", blend.presetName)
        put("bacWater", blend.bacWater)
        put("targetDose", blend.targetDose)
        put("primaryIndex", blend.primaryIndex)
        put("frequencyLabel", blend.frequencyLabel)
        put("syringeLabel", blend.syringeLabel)
        put("peptides", JSONArray().apply {
            for (p in blend.peptides) {
                put(JSONObject().put("name", p.name).put("mg", p.mg))
            }
        })
    }

    internal fun blendFromJson(obj: JSONObject): SavedBlendDto {
        val pList = mutableListOf<BlendPeptideDto>()
        val pArr = obj.getJSONArray("peptides")
        for (j in 0 until pArr.length()) {
            val p = pArr.getJSONObject(j)
            pList.add(BlendPeptideDto(p.getString("name"), p.getString("mg")))
        }
        return SavedBlendDto(
            presetName = obj.getString("presetName"),
            bacWater = obj.optString("bacWater", "2.0"),
            targetDose = obj.optString("targetDose", "250"),
            primaryIndex = obj.optInt("primaryIndex", 0),
            frequencyLabel = obj.optString("frequencyLabel", ""),
            syringeLabel = obj.optString("syringeLabel", ""),
            peptides = pList
        )
    }

    fun saveActiveBlend(context: Context, blend: SavedBlendDto) {
        saved { prefs(context).edit { putString(KEY_ACTIVE_BLEND, blendToJson(blend).toString()) } }
    }

    fun loadActiveBlend(context: Context): SavedBlendDto? {
        val json = prefs(context).getString(KEY_ACTIVE_BLEND, null) ?: return null
        return try {
            blendFromJson(JSONObject(json))
        } catch (e: JSONException) {
            Log.w(TAG, "Active blend could not be read", e)
            null
        }
    }

    fun saveBlendPreset(context: Context, blend: SavedBlendDto): Boolean = saved {
        val prefs = prefs(context)
        val updated = upsertByName(
            prefs.getString(KEY_SAVED_BLENDS, null),
            "presetName",
            blendToJson(blend)
        )
        prefs.edit { putString(KEY_SAVED_BLENDS, updated) }
    }

    fun loadBlendPresets(context: Context): Loaded<SavedBlendDto> =
        parseJsonList(prefs(context).getString(KEY_SAVED_BLENDS, null), ::blendFromJson)

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deleteBlendPreset(context: Context, presetName: String): String? =
        removeFromList(context, KEY_SAVED_BLENDS, "presetName", presetName)

    fun restoreBlendPreset(context: Context, json: String): Boolean =
        restoreToList(context, KEY_SAVED_BLENDS, "presetName", json)

    // Peptides

    private fun peptideToJson(peptide: SavedPeptideDto) = JSONObject()
        .put("name", peptide.name)
        .put("vial", peptide.vial)
        .put("bac", peptide.bac)
        .put("dose", peptide.dose)
        .put("syringeLabel", peptide.syringeLabel)

    internal fun peptideFromJson(presetName: String, obj: JSONObject) = SavedPeptideDto(
        presetName = presetName,
        name = obj.getString("name"),
        vial = obj.getString("vial"),
        bac = obj.getString("bac"),
        dose = obj.getString("dose"),
        syringeLabel = obj.optString("syringeLabel", "")
    )

    fun saveActivePeptide(context: Context, peptide: SavedPeptideDto) {
        saved {
            prefs(context).edit { putString(KEY_ACTIVE_PEPTIDE, peptideToJson(peptide).toString()) }
        }
    }

    fun loadActivePeptide(context: Context): SavedPeptideDto? {
        val json = prefs(context).getString(KEY_ACTIVE_PEPTIDE, null) ?: return null
        return try {
            peptideFromJson("", JSONObject(json))
        } catch (e: JSONException) {
            Log.w(TAG, "Active peptide could not be read", e)
            null
        }
    }

    fun savePeptidePreset(context: Context, peptide: SavedPeptideDto): Boolean = saved {
        val prefs = prefs(context)
        val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
        rootObj.keys().asSequence().toList()
            .filter { it.equals(peptide.presetName, ignoreCase = true) }
            .forEach { rootObj.remove(it) }
        rootObj.put(peptide.presetName, peptideToJson(peptide))
        prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
    }

    fun loadPeptidePresets(context: Context): Loaded<SavedPeptideDto> =
        parsePeptides(prefs(context).getString(KEY_SAVED_PEPTIDES, null))

    internal fun parsePeptides(json: String?): Loaded<SavedPeptideDto> {
        if (json.isNullOrBlank()) return Loaded(emptyList())
        val rootObj = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return Loaded(emptyList(), skipped = 1)
        }
        val items = mutableListOf<SavedPeptideDto>()
        var skipped = 0
        rootObj.keys().forEach { key ->
            try {
                items += peptideFromJson(key, rootObj.getJSONObject(key))
            } catch (_: JSONException) {
                skipped++
            }
        }
        return Loaded(items, skipped)
    }

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deletePeptidePreset(context: Context, presetName: String): String? {
        var removed: String? = null
        saved {
            val prefs = prefs(context)
            val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
            removed = rootObj.optJSONObject(presetName)?.toString()
            rootObj.remove(presetName)
            prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
        }
        return removed
    }

    fun restorePeptidePreset(context: Context, presetName: String, json: String): Boolean = saved {
        val prefs = prefs(context)
        val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
        rootObj.put(presetName, JSONObject(json))
        prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
    }

    // Shared list handling

    private fun removeFromList(
        context: Context,
        key: String,
        nameKey: String,
        name: String
    ): String? {
        var removed: String? = null
        saved {
            val prefs = prefs(context)
            val (updated, match) = removeFirstByName(prefs.getString(key, null), nameKey, name)
            removed = match
            prefs.edit { putString(key, updated) }
        }
        return removed
    }

    private fun restoreToList(context: Context, key: String, nameKey: String, json: String): Boolean =
        saved {
            val prefs = prefs(context)
            val updated = upsertByName(prefs.getString(key, null), nameKey, JSONObject(json))
            prefs.edit { putString(key, updated) }
        }

    /** Replaces any preset with the same name, ignoring case, so names stay unique. */
    internal fun upsertByName(arrayJson: String?, nameKey: String, item: JSONObject): String {
        val existing = JSONArray(arrayJson ?: "[]")
        val name = item.getString(nameKey)
        val updated = JSONArray()
        var placed = false
        for (i in 0 until existing.length()) {
            val current = existing.getJSONObject(i)
            if (current.optString(nameKey).equals(name, ignoreCase = true)) {
                if (!placed) {
                    updated.put(item)
                    placed = true
                }
            } else {
                updated.put(current)
            }
        }
        if (!placed) updated.put(item)
        return updated.toString()
    }

    /** Removes only the first match, so an older duplicate name can't take a second preset with it. */
    internal fun removeFirstByName(
        arrayJson: String?,
        nameKey: String,
        name: String
    ): Pair<String, String?> {
        val existing = JSONArray(arrayJson ?: "[]")
        val updated = JSONArray()
        var removed: String? = null
        for (i in 0 until existing.length()) {
            val current = existing.getJSONObject(i)
            if (removed == null && current.optString(nameKey) == name) {
                removed = current.toString()
            } else {
                updated.put(current)
            }
        }
        return updated.toString() to removed
    }
}
