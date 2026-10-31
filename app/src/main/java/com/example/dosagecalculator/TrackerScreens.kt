package com.example.dosagecalculator

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val VISIBLE_LOG_ENTRIES = 50

// ────────────────────────────────────────────────
// ViewModel for the log, reminders and vials
// ────────────────────────────────────────────────

class TrackerViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    var entries by mutableStateOf<List<InjectionEntry>>(emptyList())
        private set
    var vials by mutableStateOf<List<VialRecord>>(emptyList())
        private set
    var reminders by mutableStateOf<List<ReminderRecord>>(emptyList())
        private set
    var unreadableRecords by mutableIntStateOf(0)
        private set

    init {
        reload()
        ReminderScheduler.ensureChannel(app)
        ReminderScheduler.rescheduleAll(app)
    }

    fun reload() {
        val log = TrackingStore.loadLog(app)
        val storedVials = TrackingStore.loadVials(app)
        val storedReminders = TrackingStore.loadReminders(app)
        entries = log.items
        vials = storedVials.items
        reminders = storedReminders.items
        unreadableRecords = log.skipped + storedVials.skipped + storedReminders.skipped
    }

    fun logInjection(
        compound: String,
        doseAmount: String,
        doseUnit: String,
        site: String,
        vial: VialRecord?,
        volumeMl: Double?
    ) {
        val entry = InjectionEntry(
            id = UUID.randomUUID().toString(),
            takenAtMillis = System.currentTimeMillis(),
            compound = compound.trim(),
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            site = site,
            vialId = vial?.id,
            volumeMl = volumeMl
        )
        updateEntries(listOf(entry) + entries)
        if (vial != null && volumeMl != null) updateVial(vial.id) { it.afterDraw(volumeMl) }
    }

    /** Returns an undo action. Any volume the entry took from a vial goes back with it. */
    fun deleteEntry(entry: InjectionEntry): () -> Unit {
        val previousEntries = entries
        updateEntries(entries - entry)
        restoreVolume(entry)
        return {
            updateEntries(previousEntries)
            if (entry.vialId != null && entry.volumeMl != null) {
                updateVial(entry.vialId) { it.afterDraw(entry.volumeMl) }
            }
        }
    }

    private fun restoreVolume(entry: InjectionEntry) {
        if (entry.vialId != null && entry.volumeMl != null) {
            updateVial(entry.vialId) { it.afterRestore(entry.volumeMl) }
        }
    }

    fun addVial(name: String, totalMl: Double, mixedAtMillis: Long, discardAfterDays: Int?) {
        updateVials(
            vials + VialRecord(
                id = UUID.randomUUID().toString(),
                name = name.trim(),
                totalMl = totalMl,
                remainingMl = totalMl,
                mixedAtMillis = mixedAtMillis,
                discardAtMillis = discardAfterDays?.let { addDays(mixedAtMillis, it) }
            )
        )
    }

    fun recordDraw(vial: VialRecord, ml: Double) {
        updateVial(vial.id) { it.afterDraw(ml) }
    }

    /** Returns an undo action. */
    fun deleteVial(vial: VialRecord): () -> Unit {
        val previous = vials
        updateVials(vials - vial)
        return { updateVials(previous) }
    }

    fun addReminder(label: String, frequency: FrequencyOption, hour: Int, minute: Int) {
        val now = System.currentTimeMillis()
        val startToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val reminder = ReminderRecord(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            frequencyLabel = frequency.label,
            startMillis = if (startToday > now) startToday else addDays(startToday, 1),
            enabled = true
        )
        updateReminders(reminders + reminder)
        ReminderScheduler.schedule(app, reminder)
    }

    fun setReminderEnabled(reminder: ReminderRecord, enabled: Boolean) {
        val updated = reminder.copy(enabled = enabled)
        updateReminders(reminders.map { if (it.id == reminder.id) updated else it })
        ReminderScheduler.schedule(app, updated)
    }

    /** Returns an undo action. */
    fun deleteReminder(reminder: ReminderRecord): () -> Unit {
        val previous = reminders
        updateReminders(reminders - reminder)
        ReminderScheduler.cancel(app, reminder.id)
        return {
            updateReminders(previous)
            ReminderScheduler.schedule(app, reminder)
        }
    }

    private fun updateEntries(updated: List<InjectionEntry>) {
        entries = updated
        TrackingStore.saveLog(app, updated)
    }

    private fun updateVials(updated: List<VialRecord>) {
        vials = updated
        TrackingStore.saveVials(app, updated)
    }

    private fun updateVial(id: String, change: (VialRecord) -> VialRecord) {
        updateVials(vials.map { if (it.id == id) change(it) else it })
    }

    private fun updateReminders(updated: List<ReminderRecord>) {
        reminders = updated
        TrackingStore.saveReminders(app, updated)
    }
}

// ────────────────────────────────────────────────
// Injection Log Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InjectionLogScreen(viewModel: TrackerViewModel = viewModel()) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    var compound by rememberSaveable { mutableStateOf("") }
    var doseAmount by rememberSaveable { mutableStateOf("") }
    var doseUnit by rememberSaveable { mutableStateOf(DOSE_UNITS[0]) }
    var volumeInput by rememberSaveable { mutableStateOf("") }
    var selectedVialId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosenSite by rememberSaveable { mutableStateOf<String?>(null) }

    val selectedVial = viewModel.vials.find { it.id == selectedVialId }
    val suggestedSite = suggestNextSite(INJECTION_SITES, viewModel.entries.map { it.site })
    val site = chosenSite ?: suggestedSite ?: INJECTION_SITES[0]
    val canLog = compound.isNotBlank() && fieldError(doseAmount) == null &&
        (selectedVial == null || fieldError(volumeInput) == null)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (viewModel.unreadableRecords > 0) {
            WarningText("${viewModel.unreadableRecords} saved record(s) couldn't be read and were skipped.")
        }

        TrackerCard("LOG AN INJECTION") {
            if (viewModel.vials.isNotEmpty()) {
                OptionDropdown(
                    label = "From Vial (optional)",
                    selected = selectedVial,
                    options = listOf<VialRecord?>(null) + viewModel.vials,
                    optionLabel = { it?.name ?: "None" },
                    onSelect = { vial ->
                        selectedVialId = vial?.id
                        vial?.let { compound = it.name }
                    }
                )
            }
            OutlinedTextField(
                value = compound,
                onValueChange = { compound = it },
                label = { Text("Compound") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DecimalField(
                    value = doseAmount,
                    onValueChange = { doseAmount = it },
                    label = "Dose",
                    modifier = Modifier.weight(1f)
                )
                OptionDropdown(
                    label = "Unit",
                    selected = doseUnit,
                    options = DOSE_UNITS,
                    optionLabel = { it },
                    onSelect = { doseUnit = it },
                    modifier = Modifier.weight(1f)
                )
            }
            if (selectedVial != null) {
                DecimalField(
                    value = volumeInput,
                    onValueChange = { volumeInput = it },
                    label = "Volume Drawn (mL)",
                    modifier = Modifier.fillMaxWidth()
                )
                if (selectedVial.isPastDiscard(System.currentTimeMillis())) {
                    WarningText("This vial is past the discard date you set.")
                }
            }
            OptionDropdown(
                label = "Site",
                selected = site,
                options = INJECTION_SITES,
                optionLabel = { it },
                onSelect = { chosenSite = it }
            )
            suggestedSite?.let {
                Text(
                    "Least recently used: $it",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    viewModel.logInjection(
                        compound = compound,
                        doseAmount = doseAmount,
                        doseUnit = doseUnit,
                        site = site,
                        vial = selectedVial,
                        volumeMl = (parsePositive(volumeInput) as? DecimalInput.Valid)?.value
                            ?.takeIf { selectedVial != null }
                    )
                    doseAmount = ""
                    volumeInput = ""
                    chosenSite = null
                },
                enabled = canLog,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Log Injection")
            }
        }

        ReminderCard(viewModel)

        TrackerCard("HISTORY") {
            if (viewModel.entries.isEmpty()) {
                Text(
                    "No injections logged yet.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            viewModel.entries.take(VISIBLE_LOG_ENTRIES).forEach { entry ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "${entry.compound}: ${entry.doseAmount} ${entry.doseUnit}",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        Text(
                            "${formatDateTime(entry.takenAtMillis)}  •  ${entry.site}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = {
                        val undo = viewModel.deleteEntry(entry)
                        scope.launch { snackbar.offerUndo("Entry deleted", undo) }
                    }) {
                        Text("Del", color = Color(0xFFEF4444), fontSize = 12.sp)
                    }
                }
            }
            if (viewModel.entries.size > VISIBLE_LOG_ENTRIES) {
                Text(
                    "Showing the latest $VISIBLE_LOG_ENTRIES of ${viewModel.entries.size}.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ────────────────────────────────────────────────
// Reminders
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderCard(viewModel: TrackerViewModel) {
    val context = LocalContext.current
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    var label by rememberSaveable { mutableStateOf("") }
    var frequency by remember { mutableStateOf(DEFAULT_FREQUENCY) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    val timeState = rememberTimePickerState(initialHour = 9, initialMinute = 0)

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            scope.launch { snackbar.showSnackbar("Notifications are off, so reminders won't appear.") }
        }
    }

    TrackerCard("REMINDERS") {
        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Reminder Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        OptionDropdown(
            label = "Schedule",
            selected = frequency,
            options = FREQUENCY_OPTIONS,
            optionLabel = { it.label },
            onSelect = { frequency = it }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = { showTimePicker = true },
                modifier = Modifier.weight(1f)
            ) {
                Text(String.format(Locale.US, "%02d:%02d", timeState.hour, timeState.minute))
            }
            Button(
                onClick = {
                    viewModel.addReminder(label, frequency, timeState.hour, timeState.minute)
                    label = ""
                    val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) != PackageManager.PERMISSION_GRANTED
                    if (needsPermission) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                enabled = label.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Add")
            }
        }

        viewModel.reminders.forEach { reminder ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(reminder.label, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Text(
                        "${reminder.frequencyLabel} at ${formatTime(reminder.startMillis)}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = reminder.enabled,
                    onCheckedChange = { viewModel.setReminderEnabled(reminder, it) }
                )
                TextButton(onClick = {
                    val undo = viewModel.deleteReminder(reminder)
                    scope.launch { snackbar.offerUndo("Reminder deleted", undo) }
                }) {
                    Text("Del", color = Color(0xFFEF4444), fontSize = 12.sp)
                }
            }
        }
    }

    if (showTimePicker) {
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = { showTimePicker = false }) { Text("OK") }
            },
            text = { TimePicker(state = timeState) }
        )
    }
}

// ────────────────────────────────────────────────
// Vial Tracking Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VialTrackingScreen(viewModel: TrackerViewModel = viewModel()) {
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()

    var name by rememberSaveable { mutableStateOf("") }
    var totalMlInput by rememberSaveable { mutableStateOf("") }
    var discardDaysInput by rememberSaveable { mutableStateOf("") }
    var mixedAtMillis by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        TrackerCard("ADD A VIAL") {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DecimalField(
                    value = totalMlInput,
                    onValueChange = { totalMlInput = it },
                    label = "Volume (mL)",
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = discardDaysInput,
                    onValueChange = { input -> discardDaysInput = input.filter { it in '0'..'9' } },
                    label = { Text("Discard After (days)") },
                    supportingText = { Text("Optional") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Mixed or Opened: ${formatDate(mixedAtMillis)}")
            }
            Button(
                onClick = {
                    val totalMl = (parsePositive(totalMlInput) as DecimalInput.Valid).value
                    viewModel.addVial(name, totalMl, mixedAtMillis, discardDaysInput.toIntOrNull())
                    name = ""
                    totalMlInput = ""
                    discardDaysInput = ""
                    mixedAtMillis = System.currentTimeMillis()
                },
                enabled = name.isNotBlank() && fieldError(totalMlInput) == null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add Vial")
            }
        }

        viewModel.vials.forEach { vial ->
            VialCard(
                vial = vial,
                onDraw = { ml -> viewModel.recordDraw(vial, ml) },
                onRemove = {
                    val undo = viewModel.deleteVial(vial)
                    scope.launch { snackbar.offerUndo("${vial.name} removed", undo) }
                }
            )
        }
    }

    if (showDatePicker) {
        val dateState = rememberDatePickerState(
            initialSelectedDateMillis = localDayToUtcMillis(mixedAtMillis)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    dateState.selectedDateMillis?.let { mixedAtMillis = utcDayToLocalMillis(it) }
                    showDatePicker = false
                }) {
                    Text("OK")
                }
            }
        ) {
            DatePicker(state = dateState)
        }
    }
}

@Composable
private fun VialCard(vial: VialRecord, onDraw: (Double) -> Unit, onRemove: () -> Unit) {
    var drawInput by rememberSaveable(vial.id) { mutableStateOf("") }
    val isPastDiscard = vial.isPastDiscard(System.currentTimeMillis())

    TrackerCard(vial.name) {
        LinearProgressIndicator(
            progress = { (vial.remainingMl / vial.totalMl).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            String.format(Locale.US, "%.2f of %.2f mL left", vial.remainingMl, vial.totalMl),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
        Text(
            "Mixed or opened ${formatDate(vial.mixedAtMillis)}",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        vial.discardAtMillis?.let {
            if (isPastDiscard) {
                WarningText("Past discard date (${formatDate(it)})")
            } else {
                Text(
                    "Discard on ${formatDate(it)}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DecimalField(
                value = drawInput,
                onValueChange = { drawInput = it },
                label = "Draw (mL)",
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    onDraw((parsePositive(drawInput) as DecimalInput.Valid).value)
                    drawInput = ""
                },
                enabled = fieldError(drawInput) == null
            ) {
                Text("Record")
            }
            TextButton(onClick = onRemove) {
                Text("Remove", color = Color(0xFFEF4444))
            }
        }
    }
}

// ────────────────────────────────────────────────
// Shared
// ────────────────────────────────────────────────

@Composable
private fun TrackerCard(title: String, content: @Composable ColumnScope.() -> Unit) {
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
                title,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
    }
}

private fun formatDate(millis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

private fun formatTime(millis: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

private fun formatDateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
