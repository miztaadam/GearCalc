package com.example.dosagecalculator

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.UUID

enum class LogSection(val label: String) {
    HISTORY("History"),
    CALENDAR("Calendar"),
    REMINDERS("Reminders")
}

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
    var draft by mutableStateOf<LogDraft?>(null)
    var vialDraft by mutableStateOf<VialDraft?>(null)
    var presets by mutableStateOf<List<SavedCycleDto>>(emptyList())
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
        entries = log.items.sortedByDescending { it.takenAtMillis }
        vials = storedVials.items
        reminders = storedReminders.items
        unreadableRecords = log.skipped + storedVials.skipped + storedReminders.skipped
    }

    fun startDraft(
        compound: String = "",
        doseAmount: String = "",
        doseUnit: String = DOSE_UNITS[0],
        volumeMl: Double? = null,
        takenAtMillis: Long = System.currentTimeMillis(),
        reminderId: String? = null,
        vialName: String = compound,
        vialDraws: List<Pair<String, Double>> = emptyList()
    ) {
        val name = compound.trim()
        draft = LogDraft(
            compound = name,
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            volumeInput = volumeMl?.let(::trimNumber).orEmpty(),
            takenAtMillis = takenAtMillis,
            site = null,
            vialId = if (vialDraws.isEmpty()) matchVial(vials, vialName)?.id else null,
            reminderId = reminderId
                ?: reminders.find { it.label.equals(name, ignoreCase = true) }?.id
                ?: reminders.find { logRequestFor(it)?.compound.equals(name, ignoreCase = true) }?.id,
            stackDraws = vialDraws.mapNotNull { (vialLabel, ml) ->
                matchVial(vials, vialLabel)?.let { VialDraw(it.id, ml) }
            }
        )
    }

    /** Logging a past dose keeps its scheduled time, so it lands on the right day. */
    fun startDraftForReminder(reminderId: String, atMillis: Long? = null) {
        val reminder = reminders.find { it.id == reminderId } ?: return
        val takenAtMillis = minOf(atMillis ?: Long.MAX_VALUE, System.currentTimeMillis())
        val request = logRequestFor(reminder)
        if (request != null) {
            startDraft(
                compound = request.compound,
                doseAmount = request.doseAmount,
                doseUnit = request.doseUnit,
                volumeMl = request.volumeMl,
                takenAtMillis = takenAtMillis,
                reminderId = reminder.id,
                vialDraws = request.vialDraws
            )
        } else {
            startDraft(
                compound = reminder.label,
                doseAmount = reminder.doseAmount,
                doseUnit = reminder.doseUnit,
                takenAtMillis = takenAtMillis,
                reminderId = reminder.id
            )
        }
    }

    private fun presetFor(reminder: ReminderRecord): SavedCycleDto? =
        reminder.presetName?.let { name ->
            presets.find { it.cycleName.equals(name, ignoreCase = true) }
        }

    private fun logRequestFor(reminder: ReminderRecord): LogDoseRequest? {
        val frequency = reminder.frequency() ?: return null
        return presetFor(reminder)?.logRequest(frequency)
    }

    /** Keeps linked reminders matching their presets. A deleted preset leaves its reminder as it was. */
    fun syncPresets(updated: List<SavedCycleDto>) {
        presets = updated
        val synced = reminders.map { reminder ->
            presetFor(reminder)?.let(reminder::syncedWith) ?: reminder
        }
        if (synced == reminders) return
        val changed = synced.filter { it !in reminders }
        updateReminders(synced)
        changed.forEach { ReminderScheduler.schedule(app, it) }
    }

    fun startCycle(preset: SavedCycleDto, start: CycleStart) {
        val reminder = ReminderRecord(
            id = UUID.randomUUID().toString(),
            label = preset.cycleName,
            frequencyLabel = preset.frequencyLabel,
            startMillis = start.startMillis,
            enabled = true,
            weekOffsets = start.weekOffsets
        ).syncedWith(preset)
        updateReminders(reminders + reminder)
        ReminderScheduler.schedule(app, reminder)
    }

    fun startEditing(entry: InjectionEntry) {
        draft = LogDraft(
            compound = entry.compound,
            doseAmount = entry.doseAmount,
            doseUnit = entry.doseUnit,
            volumeInput = entry.volumeMl?.let(::trimNumber).orEmpty(),
            takenAtMillis = entry.takenAtMillis,
            site = entry.site,
            vialId = entry.vialId,
            reminderId = entry.reminderId,
            editingId = entry.id,
            stackDraws = entry.stackDraws
        )
    }

    /** Returns the vial the dose came from, if logging it left that vial running low. */
    fun saveDraft(site: String): VialRecord? {
        val current = draft ?: return null
        val editing = entries.find { it.id == current.editingId }
        editing?.let(::restoreVolume)

        val volumeMl = (parsePositive(current.volumeInput) as? DecimalInput.Valid)?.value
        val entry = InjectionEntry(
            id = editing?.id ?: UUID.randomUUID().toString(),
            takenAtMillis = current.takenAtMillis,
            compound = current.compound.trim(),
            doseAmount = current.doseAmount,
            doseUnit = current.doseUnit,
            site = site,
            vialId = current.vialId,
            volumeMl = volumeMl,
            reminderId = current.reminderId,
            stackDraws = current.stackDraws
        )
        updateEntries(entries.filter { it.id != entry.id } + entry)
        applyDraws(entry)
        draft = null
        val usedVials = entry.draws().mapNotNull { draw -> vials.find { it.id == draw.vialId } }
        return usedVials.firstOrNull { forecast(it)?.isLow == true }
    }

    fun forecast(vial: VialRecord): VialForecast? =
        forecastVial(vial, reminders, entries, System.currentTimeMillis())

    /** Returns an undo action. Any volume the entry took from a vial goes back with it. */
    fun deleteEntry(entry: InjectionEntry): () -> Unit {
        updateEntries(entries.filter { it.id != entry.id })
        restoreVolume(entry)
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateEntries(entries.filter { it.id != entry.id } + entry)
                applyDraws(entry)
            }
        }
    }

    private fun applyVialChanges(entry: InjectionEntry, change: (VialRecord, Double) -> VialRecord) {
        val entryDraws = entry.draws()
        if (entryDraws.isEmpty()) return
        val nextVials = vials.map { vial ->
            entryDraws.fold(vial) { acc, draw ->
                if (draw.vialId == acc.id) change(acc, draw.volumeMl) else acc
            }
        }
        updateVials(nextVials)
    }

    private fun applyDraws(entry: InjectionEntry) {
        applyVialChanges(entry) { vial, ml -> vial.afterDraw(ml) }
    }

    private fun restoreVolume(entry: InjectionEntry) {
        applyVialChanges(entry) { vial, ml -> vial.afterRestore(ml) }
    }

    fun newVial(
        name: String,
        totalMl: Double,
        mixedAtMillis: Long,
        plannedDrawMl: Double?,
        frequencyLabel: String
    ) = VialRecord(
        id = UUID.randomUUID().toString(),
        name = name.trim(),
        totalMl = totalMl,
        remainingMl = totalMl,
        mixedAtMillis = mixedAtMillis,
        plannedDrawMl = plannedDrawMl,
        plannedFrequencyLabel = frequencyLabel
    )

    fun addVial(vial: VialRecord) {
        updateVials(vials + vial)
    }

    fun recordDraw(vial: VialRecord, ml: Double) {
        updateVial(vial.id) { it.afterDraw(ml) }
    }

    /** Returns an undo action. */
    fun deleteVial(vial: VialRecord): () -> Unit {
        updateVials(vials.filter { it.id != vial.id })
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateVials(vials.filter { it.id != vial.id } + vial)
            }
        }
    }

    fun addReminder(
        label: String,
        frequency: FrequencyOption,
        startDayMillis: Long,
        hour: Int,
        minute: Int,
        doseAmount: String,
        doseUnit: String,
        cycleWeeks: Double?
    ) {
        val reminder = ReminderRecord(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            frequencyLabel = frequency.label,
            startMillis = firstReminderTime(startDayMillis, hour, minute, System.currentTimeMillis()),
            enabled = true,
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            cycleWeeks = cycleWeeks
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
        updateReminders(reminders.filter { it.id != reminder.id })
        ReminderScheduler.cancel(app, reminder.id)
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateReminders(reminders.filter { it.id != reminder.id } + reminder)
                ReminderScheduler.schedule(app, reminder)
            }
        }
    }

    private fun updateEntries(updated: List<InjectionEntry>) {
        entries = updated.sortedByDescending { it.takenAtMillis }
        TrackingStore.saveLog(app, entries)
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
// Log Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(
    viewModel: TrackerViewModel = viewModel(),
    section: LogSection,
    onSectionChange: (LogSection) -> Unit
) {
    var cycleSheetOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            LogSection.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = section == option,
                    onClick = { onSectionChange(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, LogSection.entries.size),
                    label = { Text(option.label) }
                )
            }
        }

        if (section != LogSection.HISTORY) {
            OutlinedButton(
                onClick = { cycleSheetOpen = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text("Start Cycle from Preset")
            }
        }

        if (viewModel.unreadableRecords > 0) {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                WarningText("${viewModel.unreadableRecords} saved record(s) couldn't be read and were skipped.")
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            when (section) {
                LogSection.HISTORY -> HistoryList(viewModel)
                LogSection.CALENDAR -> DoseCalendar(viewModel)
                LogSection.REMINDERS -> ReminderList(viewModel)
            }
            if (section != LogSection.REMINDERS) {
                AddButton(
                    label = "Log Dose",
                    onClick = { viewModel.startDraft() },
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            }
        }
    }

    if (viewModel.draft != null) LogEntrySheet(viewModel)
    if (cycleSheetOpen) CycleSheet(viewModel, onClose = { cycleSheetOpen = false })
}

@Composable
fun AddButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        icon = { Icon(Icons.Default.Add, contentDescription = null) },
        text = { Text(label) },
        modifier = modifier
            .padding(16.dp)
            .semantics { contentDescription = label }
    )
}

@Composable
private fun HistoryList(viewModel: TrackerViewModel) {
    val messages = LocalMessages.current

    if (viewModel.entries.isEmpty()) {
        EmptyMessage("No injections logged yet.")
        return
    }

    val entriesByDay = viewModel.entries.groupBy { startOfDay(it.takenAtMillis) }
    LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
        entriesByDay.forEach { (day, entries) ->
            item(key = day) {
                Text(
                    formatDate(day),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp)
                )
            }
            items(entries, key = { it.id }) { entry ->
                ListItem(
                    headlineContent = {
                        Text(
                            "${entry.compound}: ${entry.doseAmount} ${entry.doseUnit}",
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    supportingContent = {
                        Text("${formatTime(entry.takenAtMillis)}  •  ${entry.site}")
                    },
                    trailingContent = {
                        IconButton(onClick = {
                            val undo = viewModel.deleteEntry(entry)
                            messages.offerUndo("Entry deleted", undo)
                        }) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Delete ${entry.compound} entry",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    },
                    modifier = Modifier.clickable { viewModel.startEditing(entry) }
                )
            }
        }
    }
}

// ────────────────────────────────────────────────
// Log Entry Sheet
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogEntrySheet(viewModel: TrackerViewModel) {
    val messages = LocalMessages.current
    val draft = viewModel.draft ?: return
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val selectedVial = viewModel.vials.find { it.id == draft.vialId }
    val selectedReminder = viewModel.reminders.find { it.id == draft.reminderId }
    val suggestedSite = suggestNextSite(INJECTION_SITES, viewModel.entries.map { it.site })
    val site = draft.site ?: suggestedSite ?: INJECTION_SITES[0]
    val volumeMl = (parsePositive(draft.volumeInput) as? DecimalInput.Valid)?.value
    val isFuture = draft.takenAtMillis > System.currentTimeMillis()
    val hasValidVolume = draft.volumeInput.isBlank() && selectedVial == null || volumeMl != null
    val canSave = draft.compound.isNotBlank() && fieldError(draft.doseAmount) == null &&
        hasValidVolume && !isFuture
    val takenAt = Calendar.getInstance().apply { timeInMillis = draft.takenAtMillis }

    ModalBottomSheet(
        onDismissRequest = { viewModel.draft = null },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (draft.editingId == null) "Log Injection" else "Edit Injection",
                style = MaterialTheme.typography.titleMedium
            )
            if (viewModel.reminders.isNotEmpty()) {
                OptionDropdown(
                    label = "Scheduled Dose (optional)",
                    selected = selectedReminder,
                    options = listOf<ReminderRecord?>(null) + viewModel.reminders,
                    optionLabel = { it?.label ?: "None" },
                    onSelect = { viewModel.draft = draft.copy(reminderId = it?.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (draft.stackDraws.isNotEmpty()) {
                Text(
                    "Draws from",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                draft.stackDraws.forEach { draw ->
                    viewModel.vials.find { it.id == draw.vialId }?.let { vial ->
                        Text(
                            "${vial.name}: ${trimNumber(draw.volumeMl)} mL",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val alreadyDrawn = viewModel.entries
                            .find { it.id == draft.editingId }
                            ?.draws().orEmpty()
                            .filter { it.vialId == vial.id }
                            .sumOf { it.volumeMl }
                        if (draw.volumeMl > vial.remainingMl + alreadyDrawn + EPSILON) {
                            WarningText("This is more than ${vial.name} has left on record.")
                        }
                    }
                }
            } else if (viewModel.vials.isNotEmpty()) {
                OptionDropdown(
                    label = "From Vial (optional)",
                    selected = selectedVial,
                    options = listOf<VialRecord?>(null) + viewModel.vials,
                    optionLabel = { it?.name ?: "None" },
                    onSelect = { vial ->
                        viewModel.draft = draft.copy(
                            vialId = vial?.id,
                            compound = draft.compound.ifBlank { vial?.name.orEmpty() }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            OutlinedTextField(
                value = draft.compound,
                onValueChange = { viewModel.draft = draft.copy(compound = it) },
                label = { Text("Compound") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DecimalField(
                    value = draft.doseAmount,
                    onValueChange = { viewModel.draft = draft.copy(doseAmount = it) },
                    label = "Dose",
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
                )
                OptionDropdown(
                    label = "Unit",
                    selected = draft.doseUnit,
                    options = DOSE_UNITS,
                    optionLabel = { it },
                    onSelect = { viewModel.draft = draft.copy(doseUnit = it) },
                    modifier = Modifier.weight(1f)
                )
            }
            DecimalField(
                value = draft.volumeInput,
                onValueChange = { viewModel.draft = draft.copy(volumeInput = it) },
                label = if (selectedVial == null) "Volume (mL, optional)" else "Volume Drawn (mL)",
                modifier = Modifier.fillMaxWidth(),
                flagEmpty = false
            )
            selectedVial?.let { vial ->
                val alreadyDrawn = viewModel.entries
                    .find { it.id == draft.editingId && it.vialId == vial.id }
                    ?.volumeMl ?: 0.0
                if (volumeMl != null && volumeMl > vial.remainingMl + alreadyDrawn + EPSILON) {
                    WarningText("This is more than the vial has left on record.")
                }
                if (vial.isPastDiscard(draft.takenAtMillis)) {
                    WarningText("This vial is past the discard date you set.")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(formatDate(draft.takenAtMillis))
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(formatTime(draft.takenAtMillis))
                }
            }
            if (isFuture) WarningText("That time is in the future.")
            OptionDropdown(
                label = "Site",
                selected = site,
                options = INJECTION_SITES,
                optionLabel = { it },
                onSelect = { viewModel.draft = draft.copy(site = it) },
                modifier = Modifier.fillMaxWidth()
            )
            suggestedSite?.takeIf { draft.editingId == null }?.let {
                Text(
                    "Least recently used: $it",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    viewModel.saveDraft(site)?.let { messages.show("${it.name} is running low") }
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (draft.editingId == null) "Log Injection" else "Save Changes")
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(
            initialMillis = draft.takenAtMillis,
            onConfirm = {
                viewModel.draft = draft.copy(takenAtMillis = withDate(draft.takenAtMillis, it))
            },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showTimePicker) {
        TimePickerAlert(
            initialHour = takenAt.get(Calendar.HOUR_OF_DAY),
            initialMinute = takenAt.get(Calendar.MINUTE),
            onConfirm = { hour, minute ->
                viewModel.draft = draft.copy(
                    takenAtMillis = withTime(draft.takenAtMillis, hour, minute)
                )
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

// ────────────────────────────────────────────────
// Reminders
// ────────────────────────────────────────────────

/** Asks for notifications if they're off, then calls [onFinished] either way. */
@Composable
private fun rememberNotificationPermission(onFinished: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val messages = LocalMessages.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) messages.show("Notifications are off, so reminders won't appear.")
        onFinished()
    }
    return {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onFinished()
        }
    }
}

private fun cycleSummary(preset: SavedCycleDto, start: CycleStart): String? {
    val frequency = FREQUENCY_OPTIONS.find { it.label == preset.frequencyLabel } ?: return null
    val reminder = ReminderRecord(
        "",
        preset.cycleName,
        frequency.label,
        start.startMillis,
        true,
        weekOffsets = start.weekOffsets
    ).syncedWith(preset)
    val first = "First on ${formatDate(start.startMillis)}"
    val total = reminder.totalDoses() ?: return "$first  •  no end date"
    if (total < 1) return null
    val lastDose = occurrenceAt(
        start.startMillis,
        frequency.pinsPerWeek,
        total - 1,
        weekOffsets = start.weekOffsets
    )
    return "$first  •  $total injections  •  last on ${formatDate(lastDose)}"
}

private fun weekdayOf(millis: Long): Int =
    Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_WEEK)

/** Short names of the days a schedule lands on, such as "Mon, Thu". */
private fun weekdayNames(reminder: ReminderRecord): String {
    val names = DateFormatSymbols.getInstance().shortWeekdays
    return reminder.weekOffsets.joinToString(", ") { offset ->
        names[weekdayOf(addDays(reminder.startMillis, offset))]
    }
}

@Composable
private fun WeekdayPicker(
    label: String,
    selected: Int,
    onSelect: (Int) -> Unit,
    unavailable: Int? = null
) {
    val firstDayOfWeek = Calendar.getInstance().firstDayOfWeek
    val names = DateFormatSymbols.getInstance().shortWeekdays
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            (0 until 7).map { (firstDayOfWeek - 1 + it) % 7 + 1 }.forEach { weekday ->
                val isSelected = weekday == selected
                val isEnabled = weekday != unavailable
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            }
                        )
                        .selectable(
                            selected = isSelected,
                            enabled = isEnabled,
                            role = Role.RadioButton,
                            onClick = { onSelect(weekday) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        names[weekday],
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.onPrimary
                            isEnabled -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                        }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CycleSheet(viewModel: TrackerViewModel, onClose: () -> Unit) {
    val requestPermissionThenClose = rememberNotificationPermission(onClose)

    var presetName by rememberSaveable { mutableStateOf(viewModel.presets.firstOrNull()?.cycleName) }
    var startDay by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var firstWeekday by rememberSaveable { mutableIntStateOf(weekdayOf(System.currentTimeMillis())) }
    var secondWeekday by rememberSaveable { mutableIntStateOf(pairedWeekday(firstWeekday)) }
    var hour by rememberSaveable { mutableIntStateOf(9) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val preset = viewModel.presets.find { it.cycleName == presetName }
    val frequency = FREQUENCY_OPTIONS.find { it.label == preset?.frequencyLabel }
    val weekdayCount = frequency?.let(::fixedWeekdayCount) ?: 0
    val start = cycleStart(
        startDay,
        hour,
        minute,
        listOf(firstWeekday, secondWeekday).take(weekdayCount),
        System.currentTimeMillis()
    )
    val summary = preset?.let { cycleSummary(it, start) }
    val alreadyRunning = viewModel.reminders.any { reminder ->
        reminder.enabled && reminder.presetName.equals(presetName, ignoreCase = true)
    }

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Start Cycle from Preset", style = MaterialTheme.typography.titleMedium)

            if (viewModel.presets.isEmpty()) {
                Text(
                    "Save an Oil Stack preset first, then start it here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                OptionDropdown(
                    label = "Oil Stack Preset",
                    selected = preset,
                    options = viewModel.presets,
                    optionLabel = { it?.cycleName ?: "Choose a preset" },
                    onSelect = { presetName = it?.cycleName },
                    modifier = Modifier.fillMaxWidth()
                )
                if (weekdayCount > 0) {
                    WeekdayPicker(
                        label = if (weekdayCount > 1) "First Injection Day" else "Injection Day",
                        selected = firstWeekday,
                        onSelect = {
                            firstWeekday = it
                            secondWeekday = pairedWeekday(it)
                        }
                    )
                }
                if (weekdayCount > 1) {
                    WeekdayPicker(
                        label = "Second Injection Day",
                        selected = secondWeekday,
                        onSelect = { secondWeekday = it },
                        unavailable = firstWeekday
                    )
                }
                if (frequency != null && weekdayCount == 0) {
                    Text(
                        "${frequency.shortLabel} moves across the week, so the days follow your start date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (weekdayCount > 0) {
                                "From ${formatDate(startDay)}"
                            } else {
                                "Starts ${formatDate(start.startMillis)}"
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(0.7f)
                    ) {
                        Text(String.format(Locale.US, "%02d:%02d", hour, minute))
                    }
                }
                if (summary != null) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (preset != null) {
                    WarningText("Save this preset again so it has a schedule and length.")
                }
                if (alreadyRunning) WarningText("This preset already has a cycle running.")
                Button(
                    onClick = {
                        preset?.let { viewModel.startCycle(it, start) }
                        requestPermissionThenClose()
                    },
                    enabled = summary != null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Start Cycle")
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(
            initialMillis = startDay,
            onConfirm = { startDay = it },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showTimePicker) {
        TimePickerAlert(
            initialHour = hour,
            initialMinute = minute,
            onConfirm = { newHour, newMinute ->
                hour = newHour
                minute = newMinute
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

@Composable
private fun ReminderList(viewModel: TrackerViewModel) {
    val messages = LocalMessages.current
    var sheetOpen by rememberSaveable { mutableStateOf(false) }

    if (viewModel.reminders.isEmpty()) {
        EmptyMessage("No reminders yet. Add one to fill in the calendar.")
    } else {
        LazyColumn(contentPadding = PaddingValues(bottom = 88.dp)) {
            items(viewModel.reminders, key = { it.id }) { reminder ->
                ListItem(
                    headlineContent = {
                        Text(reminder.label, fontWeight = FontWeight.SemiBold)
                    },
                    supportingContent = {
                        Text(
                            listOfNotNull(
                                reminder.weekOffsets.takeIf { it.isNotEmpty() }
                                    ?.let { weekdayNames(reminder) } ?: reminder.frequencyLabel,
                                "at ${formatTime(reminder.startMillis)}",
                                "Starts ${formatDate(reminder.startMillis)}",
                                reminder.doseAmount.takeIf { it.isNotBlank() }
                                    ?.let { "$it ${reminder.doseUnit}" },
                                reminder.cycleWeeks?.let { "${trimNumber(it)} wks" }
                            ).joinToString("  •  ")
                        )
                    },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = reminder.enabled,
                                onCheckedChange = { viewModel.setReminderEnabled(reminder, it) }
                            )
                            IconButton(onClick = {
                                val undo = viewModel.deleteReminder(reminder)
                                messages.offerUndo("Reminder deleted", undo)
                            }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete ${reminder.label} reminder",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                )
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AddButton(
            label = "Add Reminder",
            onClick = { sheetOpen = true },
            modifier = Modifier.align(Alignment.BottomEnd)
        )
    }

    if (sheetOpen) ReminderSheet(viewModel, onClose = { sheetOpen = false })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSheet(viewModel: TrackerViewModel, onClose: () -> Unit) {
    val requestPermissionThenClose = rememberNotificationPermission(onClose)

    var label by rememberSaveable { mutableStateOf("") }
    var frequency by remember { mutableStateOf(DEFAULT_FREQUENCY) }
    var startDay by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var hour by rememberSaveable { mutableIntStateOf(9) }
    var minute by rememberSaveable { mutableIntStateOf(0) }
    var doseAmount by rememberSaveable { mutableStateOf("") }
    var doseUnit by rememberSaveable { mutableStateOf(DOSE_UNITS[0]) }
    var cycleWeeksInput by rememberSaveable { mutableStateOf("") }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val canAdd = label.isNotBlank() &&
        (doseAmount.isBlank() || fieldError(doseAmount) == null) &&
        (cycleWeeksInput.isBlank() || fieldError(cycleWeeksInput) == null)

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Add Reminder", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Compound") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OptionDropdown(
                label = "Schedule",
                selected = frequency,
                options = FREQUENCY_OPTIONS,
                optionLabel = { it.label },
                onSelect = { frequency = it },
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Starts ${formatDate(startDay)}")
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    modifier = Modifier.weight(0.7f)
                ) {
                    Text(String.format(Locale.US, "%02d:%02d", hour, minute))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DecimalField(
                    value = doseAmount,
                    onValueChange = { doseAmount = it },
                    label = "Dose (optional)",
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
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
            DecimalField(
                value = cycleWeeksInput,
                onValueChange = { cycleWeeksInput = it },
                label = "Cycle Length (wks, optional)",
                modifier = Modifier.fillMaxWidth(),
                flagEmpty = false
            )
            Button(
                onClick = {
                    viewModel.addReminder(
                        label,
                        frequency,
                        startDay,
                        hour,
                        minute,
                        doseAmount,
                        doseUnit,
                        (parsePositive(cycleWeeksInput) as? DecimalInput.Valid)?.value
                    )
                    requestPermissionThenClose()
                },
                enabled = canAdd,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add Reminder")
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(
            initialMillis = startDay,
            onConfirm = { startDay = it },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showTimePicker) {
        TimePickerAlert(
            initialHour = hour,
            initialMinute = minute,
            onConfirm = { newHour, newMinute ->
                hour = newHour
                minute = newMinute
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

private fun vialDurationSummary(forecast: VialForecast): String =
    listOfNotNull(
        "About ${formatDoseCount(forecast.dosesLeft)} left",
        forecast.weeksLeft?.let { String.format(Locale.US, "lasts ~%.1f wks", it) },
        forecast.runOutMillis?.let { "runs out around ${formatDate(it)}" }
    ).joinToString(", ")

// ────────────────────────────────────────────────
// Vial Tracking Screen
// ────────────────────────────────────────────────

@Composable
fun VialTrackingScreen(viewModel: TrackerViewModel = viewModel()) {
    val messages = LocalMessages.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (viewModel.vials.isEmpty()) {
            EmptyMessage("No vials tracked yet.")
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                viewModel.vials.forEach { vial ->
                    VialCard(
                        vial = vial,
                        forecast = viewModel.forecast(vial),
                        onDraw = { ml -> viewModel.recordDraw(vial, ml) },
                        onRemove = {
                            val undo = viewModel.deleteVial(vial)
                            messages.offerUndo("${vial.name} removed", undo)
                        }
                    )
                }
            }
        }
        AddButton(
            label = "Add Vial",
            onClick = { viewModel.vialDraft = VialDraft() },
            modifier = Modifier.align(Alignment.BottomEnd)
        )
    }

    viewModel.vialDraft?.let { draft ->
        VialSheet(viewModel, draft, onClose = { viewModel.vialDraft = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VialSheet(viewModel: TrackerViewModel, draft: VialDraft, onClose: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(draft.name) }
    var totalMlInput by rememberSaveable { mutableStateOf(draft.totalMlInput) }
    var drawMlInput by rememberSaveable { mutableStateOf(draft.drawMlInput) }
    var frequencyLabel by rememberSaveable { mutableStateOf(draft.frequencyLabel) }
    var mixedAtMillis by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    val totalMl = (parsePositive(totalMlInput) as? DecimalInput.Valid)?.value
    val drawMl = (parsePositive(drawMlInput) as? DecimalInput.Valid)?.value
    val vial = totalMl?.let { viewModel.newVial(name, it, mixedAtMillis, drawMl, frequencyLabel) }
    val forecast = vial?.let(viewModel::forecast)

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Add Vial", style = MaterialTheme.typography.titleMedium)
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
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
                )
                DecimalField(
                    value = drawMlInput,
                    onValueChange = { drawMlInput = it },
                    label = "mL per Dose",
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
                )
            }
            OptionDropdown(
                label = "Schedule",
                selected = frequencyLabel,
                options = FREQUENCY_OPTIONS.map { it.label },
                optionLabel = { it },
                onSelect = { frequencyLabel = it },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                forecast?.let(::vialDurationSummary)
                    ?: "Enter the volume and mL per dose to see how long it lasts.",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (forecast != null) FontWeight.SemiBold else FontWeight.Normal,
                color = if (forecast != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            OutlinedButton(
                onClick = { showDatePicker = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Mixed or Opened: ${formatDate(mixedAtMillis)}")
            }
            Button(
                onClick = {
                    vial?.let(viewModel::addVial)
                    onClose()
                },
                enabled = name.isNotBlank() && vial != null &&
                    (drawMlInput.isBlank() || drawMl != null),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Add Vial")
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(
            initialMillis = mixedAtMillis,
            onConfirm = { mixedAtMillis = it },
            onDismiss = { showDatePicker = false }
        )
    }
}

@Composable
private fun VialCard(
    vial: VialRecord,
    forecast: VialForecast?,
    onDraw: (Double) -> Unit,
    onRemove: () -> Unit
) {
    var drawInput by rememberSaveable(vial.id) { mutableStateOf("") }
    val isPastDiscard = vial.isPastDiscard(System.currentTimeMillis())

    SectionCard(vial.name) {
        LinearProgressIndicator(
            progress = { (vial.remainingMl / vial.totalMl).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            String.format(Locale.US, "%.2f of %.2f mL left", vial.remainingMl, vial.totalMl),
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )
        forecast?.let {
            Text(
                vialDurationSummary(it),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (it.isLow) WarningText("Running low")
            if (it.discardComesFirst) WarningText("You'll reach the discard date before it runs out.")
        }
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
                modifier = Modifier.weight(1f),
                flagEmpty = false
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
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Remove ${vial.name}",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}
