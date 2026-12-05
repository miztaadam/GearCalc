package com.example.dosagecalculator

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.LocalGearColors
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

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

        val volumeMl = if (current.stackDraws.isNotEmpty()) {
            current.stackDraws.sumOf { it.volumeMl }
        } else {
            (parsePositive(current.volumeInput) as? DecimalInput.Valid)?.value
        }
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
        frequencyLabel: String,
        discardAtMillis: Long? = null
    ) = VialRecord(
        id = UUID.randomUUID().toString(),
        name = name.trim(),
        totalMl = totalMl,
        remainingMl = totalMl,
        mixedAtMillis = mixedAtMillis,
        discardAtMillis = discardAtMillis,
        plannedDrawMl = plannedDrawMl,
        plannedFrequencyLabel = frequencyLabel
    )

    fun addVial(vial: VialRecord) {
        updateVials(vials + vial)
    }

    fun updateVialRecord(updated: VialRecord) {
        updateVials(vials.map { if (it.id == updated.id) updated else it })
    }

    /** Records a draw and returns an undo action restoring the previous remaining volume. */
    fun recordDraw(vial: VialRecord, ml: Double): () -> Unit {
        val before = vial.remainingMl
        updateVial(vial.id) { it.afterDraw(ml) }
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateVial(vial.id) { it.copy(remainingMl = before) }
            }
        }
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
        cycleWeeks: Double?,
        start: CycleStart? = null
    ) {
        val reminder = ReminderRecord(
            id = UUID.randomUUID().toString(),
            label = label.trim(),
            frequencyLabel = frequency.label,
            startMillis = start?.startMillis ?: firstReminderTime(startDayMillis, hour, minute, System.currentTimeMillis()),
            enabled = true,
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            cycleWeeks = cycleWeeks,
            weekOffsets = start?.weekOffsets.orEmpty()
        )
        updateReminders(reminders + reminder)
        ReminderScheduler.schedule(app, reminder)
    }

    fun updateReminder(updated: ReminderRecord) {
        updateReminders(reminders.map { if (it.id == updated.id) updated else it })
        if (updated.enabled) {
            ReminderScheduler.schedule(app, updated)
        } else {
            ReminderScheduler.cancel(app, updated.id)
        }
    }

    fun setReminderEnabled(reminder: ReminderRecord, enabled: Boolean) {
        val updated = reminder.copy(enabled = enabled)
        updateReminders(reminders.map { if (it.id == reminder.id) updated else it })
        if (enabled) {
            ReminderScheduler.schedule(app, updated)
        } else {
            ReminderScheduler.cancel(app, updated.id)
        }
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
    var reminderSheetOpen by rememberSaveable { mutableStateOf(false) }
    var editingReminderId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingReminder = editingReminderId?.let { id -> viewModel.reminders.find { it.id == id } }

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
            val cycleInteraction = remember { MutableInteractionSource() }
            OutlinedButton(
                onClick = { cycleSheetOpen = true },
                interactionSource = cycleInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .tactilePress(cycleInteraction)
            ) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text("Start Cycle from Preset")
            }
        }

        if (viewModel.unreadableRecords > 0) {
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                WarningText("${viewModel.unreadableRecords} saved record(s) couldn't be read and were skipped.")
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = section,
                transitionSpec = {
                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                    GearMotion.directionalSlide(dir)
                },
                label = "LogSectionTransition",
                modifier = Modifier.fillMaxSize()
            ) { current ->
                when (current) {
                    LogSection.HISTORY -> HistoryList(viewModel, onLogDose = { viewModel.startDraft() })
                    LogSection.CALENDAR -> DoseCalendar(viewModel)
                    LogSection.REMINDERS -> ReminderList(
                        viewModel = viewModel,
                        onAddReminder = { reminderSheetOpen = true },
                        onStartCycle = { cycleSheetOpen = true },
                        onEditReminder = { editingReminderId = it.id }
                    )
                }
            }
            if (section == LogSection.REMINDERS) {
                AddButton(
                    label = "Add Reminder",
                    onClick = { reminderSheetOpen = true },
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            } else {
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
    if (reminderSheetOpen || editingReminder != null) {
        ReminderSheet(
            viewModel = viewModel,
            editing = editingReminder,
            onClose = {
                reminderSheetOpen = false
                editingReminderId = null
            }
        )
    }
}

@Composable
fun AddButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    ExtendedFloatingActionButton(
        onClick = onClick,
        interactionSource = interaction,
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(16.dp),
        icon = { Icon(Icons.Default.Add, contentDescription = null) },
        text = { Text(label, fontWeight = FontWeight.SemiBold) },
        modifier = modifier
            .padding(16.dp)
            .tactilePress(interaction)
            .semantics { contentDescription = label }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SiteRotationStrip(entries: List<InjectionEntry>, now: Long) {
    val gear = LocalGearColors.current
    val suggested = suggestNextSite(INJECTION_SITES, entries.map { it.site })
    val today = startOfDay(now)
    val lastUsedBySite = remember(entries) {
        buildMap {
            for (entry in entries) {
                if (entry.site.isNotBlank() && !containsKey(entry.site)) {
                    put(entry.site, entry.takenAtMillis)
                }
            }
        }
    }

    SectionCard(
        title = "Site rotation",
        headerAction = suggested?.let { nextSite ->
            {
                StatusPill(
                    text = "Next: $nextSite",
                    containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    contentColor = MaterialTheme.colorScheme.primary
                )
            }
        }
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = 4
        ) {
            INJECTION_SITES.forEach { site ->
                val last = lastUsedBySite[site]
                val daysAgo = last?.let { max(0, ((today - startOfDay(it)) / 86_400_000L).toInt()) }
                val isNext = site == suggested
                val freshness = when (daysAgo) {
                    null -> "Fresh"
                    0 -> "Today"
                    else -> "${daysAgo}d ago"
                }
                val bg = if (isNext) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.13f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                }
                val border = if (isNext) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    gear.hairline
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(10.dp))
                        .alpha(if (daysAgo == 0) 0.68f else 1f)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = site.replace("Left ", "L ").replace("Right ", "R "),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = freshness,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isNext) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isNext) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HistoryList(viewModel: TrackerViewModel, onLogDose: () -> Unit) {
    val gear = LocalGearColors.current
    val messages = LocalMessages.current
    val now = System.currentTimeMillis()
    var filter by rememberSaveable { mutableStateOf("ALL") }

    if (viewModel.entries.isEmpty()) {
        val ctaInteraction = remember { MutableInteractionSource() }
        EmptyStateCard(
            title = "No injections logged yet",
            subtitle = "Log one here, or tap Log Dose on any calculator result and the details come prefilled.",
            visual = {
                Box(modifier = Modifier.width(240.dp)) {
                    SyringeGraphic(syringe = DEFAULT_SYRINGE, segments = emptyList(), compact = true)
                }
            },
            actions = {
                Button(
                    onClick = onLogDose,
                    interactionSource = ctaInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.tactilePress(ctaInteraction)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Log First Dose")
                }
            }
        )
        return
    }

    val compounds = remember(viewModel.entries) { viewModel.entries.map { it.compound }.distinct() }
    val activeFilter = if (filter != "ALL" && filter in compounds) filter else "ALL"
    val visibleEntries = if (activeFilter == "ALL") {
        viewModel.entries
    } else {
        viewModel.entries.filter { it.compound == activeFilter }
    }
    val today = startOfDay(now)
    val yesterday = addDays(today, -1)
    val entriesByDay = visibleEntries.groupBy { startOfDay(it.takenAtMillis) }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "site_rotation") {
            SiteRotationStrip(entries = viewModel.entries, now = now)
        }

        if (compounds.size > 1) {
            item(key = "compound_filter") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = activeFilter == "ALL",
                        onClick = { filter = "ALL" },
                        leadingIcon = if (activeFilter == "ALL") {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                        label = { Text("All (${viewModel.entries.size})") },
                        shape = RoundedCornerShape(10.dp)
                    )
                    compounds.forEach { compound ->
                        val selected = activeFilter == compound
                        FilterChip(
                            selected = selected,
                            onClick = { filter = compound },
                            leadingIcon = if (selected) {
                                { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            } else null,
                            label = { Text(compound) },
                            shape = RoundedCornerShape(10.dp)
                        )
                    }
                }
            }
        }

        entriesByDay.forEach { (day, dayEntries) ->
            item(key = day) {
                val heading = when (day) {
                    today -> "Today"
                    yesterday -> "Yesterday"
                    else -> formatDate(day)
                }
                SectionCard(title = heading) {
                    dayEntries.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = gear.hairline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { viewModel.startEditing(entry) }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = formatTime(entry.takenAtMillis),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(60.dp)
                            )
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surface)
                                    .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = entry.compound,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    StatusPill(
                                        text = "${entry.doseAmount} ${entry.doseUnit}",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    if (entry.site.isNotBlank()) {
                                        Text(
                                            text = entry.site,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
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
                        }
                    }
                }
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

    val hasStackDraws = draft.stackDraws.isNotEmpty()
    val stackTotalMl = if (hasStackDraws) draft.stackDraws.sumOf { it.volumeMl } else null
    val selectedVial = viewModel.vials.find { it.id == draft.vialId }
    val selectedReminder = viewModel.reminders.find { it.id == draft.reminderId }
    val suggestedSite = suggestNextSite(INJECTION_SITES, viewModel.entries.map { it.site })
    val site = draft.site ?: suggestedSite ?: INJECTION_SITES[0]
    val volumeMl = if (hasStackDraws) stackTotalMl else (parsePositive(draft.volumeInput) as? DecimalInput.Valid)?.value
    val isFuture = draft.takenAtMillis > System.currentTimeMillis()
    val hasValidVolume = hasStackDraws || (draft.volumeInput.isBlank() && selectedVial == null) || volumeMl != null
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
            if (hasStackDraws) {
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
                        if (vial.isPastDiscard(draft.takenAtMillis)) {
                            WarningText("${vial.name} is past the discard date you set.")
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
                shape = RoundedCornerShape(12.dp),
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
            if (hasStackDraws) {
                OutlinedTextField(
                    value = stackTotalMl?.let(::trimNumber).orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Total Volume (mL, from stack draws)") },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                DecimalField(
                    value = draft.volumeInput,
                    onValueChange = { viewModel.draft = draft.copy(volumeInput = it) },
                    label = if (selectedVial == null) "Volume (mL, optional)" else "Volume Drawn (mL)",
                    modifier = Modifier.fillMaxWidth(),
                    flagEmpty = false
                )
            }
            if (!hasStackDraws) {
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
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(formatDate(draft.takenAtMillis))
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    shape = RoundedCornerShape(12.dp),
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
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    viewModel.saveDraft(site)?.let { messages.show("${it.name} is running low") }
                },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp),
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
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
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
                        shape = RoundedCornerShape(12.dp),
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
                        shape = RoundedCornerShape(12.dp),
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
                if (alreadyRunning) {
                    WarningText("This preset already has a cycle running.", severity = WarningSeverity.ADVISORY)
                }
                Button(
                    onClick = {
                        preset?.let { viewModel.startCycle(it, start) }
                        requestPermissionThenClose()
                    },
                    enabled = summary != null,
                    shape = RoundedCornerShape(12.dp),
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
private fun ReminderList(
    viewModel: TrackerViewModel,
    onAddReminder: () -> Unit,
    onStartCycle: () -> Unit,
    onEditReminder: (ReminderRecord) -> Unit
) {
    val gear = LocalGearColors.current
    val messages = LocalMessages.current

    if (viewModel.reminders.isEmpty()) {
        EmptyStateCard(
            title = "No reminders yet",
            subtitle = "Add one, or start a cycle from a saved Oil Stack preset, and the calendar fills in.",
            visual = {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(34.dp)
                    )
                }
            },
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddReminder, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Reminder")
                    }
                    if (viewModel.presets.isNotEmpty()) {
                        OutlinedButton(onClick = onStartCycle, shape = RoundedCornerShape(12.dp)) {
                            Text("Start Cycle")
                        }
                    }
                }
            }
        )
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(viewModel.reminders, key = { it.id }) { reminder ->
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, gear.hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            reminder.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            listOfNotNull(
                                reminder.weekOffsets.takeIf { it.isNotEmpty() }
                                    ?.let { weekdayNames(reminder) } ?: reminder.frequencyLabel,
                                "at ${formatTime(reminder.startMillis)}",
                                "Starts ${formatDate(reminder.startMillis)}",
                                reminder.doseAmount.takeIf { it.isNotBlank() }
                                    ?.let { "$it ${reminder.doseUnit}" },
                                reminder.cycleWeeks?.let { "${trimNumber(it)} wks" }
                            ).joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onEditReminder(reminder) }) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "Edit ${reminder.label} reminder"
                        )
                    }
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
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderSheet(
    viewModel: TrackerViewModel,
    editing: ReminderRecord?,
    onClose: () -> Unit
) {
    val messages = LocalMessages.current
    val requestPermissionThenClose = rememberNotificationPermission(onClose)
    val now = System.currentTimeMillis()
    val initialCal = remember(editing?.id) {
        editing?.let { Calendar.getInstance().apply { timeInMillis = it.startMillis } }
    }
    val initialFirstDay = initialCal?.get(Calendar.DAY_OF_WEEK) ?: weekdayOf(now)
    val initialSecondDay = if (editing != null && editing.weekOffsets.size > 1) {
        weekdayOf(addDays(editing.startMillis, editing.weekOffsets[1]))
    } else {
        pairedWeekday(initialFirstDay)
    }

    var label by rememberSaveable(editing?.id) { mutableStateOf(editing?.label.orEmpty()) }
    var frequency by remember(editing?.id) {
        mutableStateOf(FREQUENCY_OPTIONS.find { it.label == editing?.frequencyLabel } ?: DEFAULT_FREQUENCY)
    }
    var startDay by rememberSaveable(editing?.id) { mutableLongStateOf(editing?.startMillis ?: now) }
    var firstWeekday by rememberSaveable(editing?.id) { mutableIntStateOf(initialFirstDay) }
    var secondWeekday by rememberSaveable(editing?.id) { mutableIntStateOf(initialSecondDay) }
    var useFixedDays by rememberSaveable(editing?.id) { mutableStateOf(editing?.weekOffsets?.isNotEmpty() == true) }
    var hour by rememberSaveable(editing?.id) { mutableIntStateOf(initialCal?.get(Calendar.HOUR_OF_DAY) ?: 9) }
    var minute by rememberSaveable(editing?.id) { mutableIntStateOf(initialCal?.get(Calendar.MINUTE) ?: 0) }
    var doseAmount by rememberSaveable(editing?.id) { mutableStateOf(editing?.doseAmount.orEmpty()) }
    var doseUnit by rememberSaveable(editing?.id) { mutableStateOf(editing?.doseUnit ?: DOSE_UNITS[0]) }
    var cycleWeeksInput by rememberSaveable(editing?.id) {
        mutableStateOf(editing?.cycleWeeks?.let(::trimNumber).orEmpty())
    }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var showTimePicker by rememberSaveable { mutableStateOf(false) }

    val weekdayCount = fixedWeekdayCount(frequency)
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
            Text(
                if (editing == null) "Add Reminder" else "Edit Reminder",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Compound") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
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
            if (weekdayCount > 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Pin on specific weekdays",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Switch(
                        checked = useFixedDays,
                        onCheckedChange = { useFixedDays = it }
                    )
                }
            }
            if (useFixedDays && weekdayCount > 0) {
                WeekdayPicker(
                    label = if (weekdayCount > 1) "First Injection Day" else "Injection Day",
                    selected = firstWeekday,
                    onSelect = {
                        firstWeekday = it
                        secondWeekday = pairedWeekday(it)
                    }
                )
            }
            if (useFixedDays && weekdayCount > 1) {
                WeekdayPicker(
                    label = "Second Injection Day",
                    selected = secondWeekday,
                    onSelect = { secondWeekday = it },
                    unavailable = firstWeekday
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (useFixedDays && weekdayCount > 0) {
                            "From ${formatDate(startDay)}"
                        } else {
                            "Starts ${formatDate(startDay)}"
                        }
                    )
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    shape = RoundedCornerShape(12.dp),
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
                    val chosenWeekdays = if (useFixedDays && weekdayCount > 0) {
                        listOf(firstWeekday, secondWeekday).take(weekdayCount)
                    } else emptyList()
                    val parsedWeeks = (parsePositive(cycleWeeksInput) as? DecimalInput.Valid)?.value
                    if (editing != null) {
                        val initFreqCount = editing.frequency()?.let(::fixedWeekdayCount) ?: 0
                        val initWeekdays = if (editing.weekOffsets.isNotEmpty() && initFreqCount > 0) {
                            listOf(initialFirstDay, initialSecondDay).take(initFreqCount)
                        } else emptyList()
                        val unchanged = initialCal != null &&
                            frequency.label == editing.frequencyLabel &&
                            startOfDay(startDay) == startOfDay(editing.startMillis) &&
                            hour == initialCal.get(Calendar.HOUR_OF_DAY) &&
                            minute == initialCal.get(Calendar.MINUTE) &&
                            chosenWeekdays == initWeekdays
                        val nextStart = if (unchanged) {
                            CycleStart(editing.startMillis, editing.weekOffsets)
                        } else {
                            cycleStart(startDay, hour, minute, chosenWeekdays, System.currentTimeMillis())
                        }
                        viewModel.updateReminder(
                            editing.copy(
                                label = label.trim(),
                                frequencyLabel = frequency.label,
                                startMillis = nextStart.startMillis,
                                weekOffsets = nextStart.weekOffsets,
                                doseAmount = doseAmount,
                                doseUnit = doseUnit,
                                cycleWeeks = parsedWeeks
                            )
                        )
                        messages.show("Reminder updated")
                        onClose()
                    } else {
                        val nextStart = cycleStart(startDay, hour, minute, chosenWeekdays, System.currentTimeMillis())
                        viewModel.addReminder(
                            label = label,
                            frequency = frequency,
                            startDayMillis = startDay,
                            hour = hour,
                            minute = minute,
                            doseAmount = doseAmount,
                            doseUnit = doseUnit,
                            cycleWeeks = parsedWeeks,
                            start = nextStart
                        )
                        requestPermissionThenClose()
                    }
                },
                enabled = canAdd,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (editing == null) "Add Reminder" else "Save Reminder")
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
    val gear = LocalGearColors.current
    val messages = LocalMessages.current
    var editingVialId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingVial = editingVialId?.let { id -> viewModel.vials.find { it.id == id } }

    Box(modifier = Modifier.fillMaxSize()) {
        if (viewModel.vials.isEmpty()) {
            val ctaInteraction = remember { MutableInteractionSource() }
            EmptyStateCard(
                title = "No vials tracked yet",
                subtitle = "Add one here, or tap Add to Vials on a calculator result and the volume comes prefilled.",
                visual = {
                    VialGraphic(
                        fraction = 0f,
                        color = MaterialTheme.colorScheme.primary,
                        empty = true,
                        width = 56.dp,
                        height = 104.dp
                    )
                },
                actions = {
                    Button(
                        onClick = { viewModel.vialDraft = VialDraft() },
                        interactionSource = ctaInteraction,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.tactilePress(ctaInteraction)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add First Vial")
                    }
                }
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(viewModel.vials.withIndex().toList(), key = { it.value.id }) { (idx, vial) ->
                    VialCard(
                        vial = vial,
                        color = gear.compoundAt(idx),
                        forecast = viewModel.forecast(vial),
                        onDraw = { ml ->
                            val undo = viewModel.recordDraw(vial, ml)
                            messages.offerUndo("Drew ${trimNumber(ml)} mL from ${vial.name}", undo)
                        },
                        onEdit = { editingVialId = vial.id },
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
        VialSheet(viewModel = viewModel, draft = draft, editing = null, onClose = { viewModel.vialDraft = null })
    }
    editingVial?.let { vial ->
        VialSheet(
            viewModel = viewModel,
            draft = VialDraft(
                name = vial.name,
                totalMlInput = trimNumber(vial.totalMl),
                drawMlInput = vial.plannedDrawMl?.let(::trimNumber).orEmpty(),
                frequencyLabel = vial.plannedFrequencyLabel ?: DEFAULT_FREQUENCY.label
            ),
            editing = vial,
            onClose = { editingVialId = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VialSheet(
    viewModel: TrackerViewModel,
    draft: VialDraft,
    editing: VialRecord?,
    onClose: () -> Unit
) {
    val messages = LocalMessages.current
    var name by rememberSaveable(editing?.id) { mutableStateOf(draft.name) }
    var totalMlInput by rememberSaveable(editing?.id) { mutableStateOf(draft.totalMlInput) }
    var remainingMlInput by rememberSaveable(editing?.id) {
        mutableStateOf(editing?.remainingMl?.let(::trimNumber).orEmpty())
    }
    var drawMlInput by rememberSaveable(editing?.id) { mutableStateOf(draft.drawMlInput) }
    var frequencyLabel by rememberSaveable(editing?.id) { mutableStateOf(draft.frequencyLabel) }
    var mixedAtMillis by rememberSaveable(editing?.id) {
        mutableLongStateOf(editing?.mixedAtMillis ?: System.currentTimeMillis())
    }
    var discardDaysInput by rememberSaveable(editing?.id) {
        mutableStateOf(
            editing?.discardAtMillis?.let { discard ->
                val days = max(1, ((startOfDay(discard) - startOfDay(editing.mixedAtMillis)) / 86_400_000.0).roundToInt())
                days.toString()
            }.orEmpty()
        )
    }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    val totalMl = positiveOrNull(totalMlInput)
    val remainingParsed = when (val p = parsePositive(remainingMlInput)) {
        is DecimalInput.Valid -> p.value
        is DecimalInput.Problem -> if (p.message == "Must be above 0") 0.0 else null
    }
    val remainingValid = editing == null || (
        remainingParsed != null && (totalMl == null || remainingParsed <= totalMl + EPSILON)
        )
    val drawMl = positiveOrNull(drawMlInput)
    val discardDays = positiveOrNull(discardDaysInput)
    val discardValid = discardDaysInput.isBlank() || (discardDays != null && discardDays >= 1.0)
    val discardAtMillis = if (discardDays != null && discardDays >= 1.0) {
        addDays(startOfDay(mixedAtMillis), max(1, discardDays.roundToInt()))
    } else null

    val vial = totalMl?.let { total ->
        if (editing != null) {
            editing.copy(
                name = name.trim(),
                totalMl = total,
                remainingMl = minOf(total, remainingParsed ?: editing.remainingMl),
                mixedAtMillis = mixedAtMillis,
                discardAtMillis = discardAtMillis,
                plannedDrawMl = drawMl,
                plannedFrequencyLabel = frequencyLabel
            )
        } else {
            viewModel.newVial(name, total, mixedAtMillis, drawMl, frequencyLabel, discardAtMillis)
        }
    }
    val forecast = vial?.let(viewModel::forecast)
    val canSave = name.isNotBlank() && vial != null && remainingValid &&
        (drawMlInput.isBlank() || drawMl != null) && discardValid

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
            Text(
                if (editing == null) "Add Vial" else "Edit Vial",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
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
                if (editing != null) {
                    OutlinedTextField(
                        value = remainingMlInput,
                        onValueChange = { remainingMlInput = sanitizeDecimalInput(it) },
                        label = { Text("Remaining (mL)") },
                        isError = !remainingValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    DecimalField(
                        value = drawMlInput,
                        onValueChange = { drawMlInput = it },
                        label = "mL per Dose",
                        modifier = Modifier.weight(1f),
                        flagEmpty = false
                    )
                }
            }
            if (editing != null) {
                DecimalField(
                    value = drawMlInput,
                    onValueChange = { drawMlInput = it },
                    label = "mL per Dose",
                    modifier = Modifier.fillMaxWidth(),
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        "Opened ${formatDate(mixedAtMillis)}",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedTextField(
                    value = discardDaysInput,
                    onValueChange = { discardDaysInput = sanitizeDecimalInput(it) },
                    label = { Text("Discard (days)") },
                    isError = !discardValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(0.9f)
                )
            }
            Button(
                onClick = {
                    if (vial != null) {
                        if (editing != null) {
                            viewModel.updateVialRecord(vial)
                            messages.show("Vial updated")
                        } else {
                            viewModel.addVial(vial)
                        }
                    }
                    onClose()
                },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (editing == null) "Add Vial" else "Save Vial")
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
    color: Color,
    forecast: VialForecast?,
    onDraw: (Double) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit
) {
    val gear = LocalGearColors.current
    var drawInput by rememberSaveable(vial.id) { mutableStateOf("") }
    val isPastDiscard = vial.isPastDiscard(System.currentTimeMillis())
    val isEmpty = vial.remainingMl <= EPSILON
    val plannedMl = vial.plannedDrawMl?.takeIf { it > 0.0 }
    val customMl = positiveOrNull(drawInput)
    val customOverRemaining = customMl != null && customMl > vial.remainingMl + EPSILON
    val fraction = if (vial.totalMl > 0.0) (vial.remainingMl / vial.totalMl).toFloat() else 0f
    val quickInteraction = remember { MutableInteractionSource() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, gear.hairline)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VialGraphic(
                    fraction = fraction,
                    color = color,
                    empty = isEmpty,
                    width = 50.dp,
                    height = 94.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = vial.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isPastDiscard) {
                                StatusPill(
                                    text = "Past discard",
                                    containerColor = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            } else if (forecast?.isLow == true) {
                                StatusPill(
                                    text = "Low",
                                    containerColor = gear.warn.copy(alpha = 0.16f),
                                    contentColor = gear.warn
                                )
                            }
                        }
                        IconButton(onClick = onEdit) {
                            Icon(Icons.Default.Edit, contentDescription = "Edit ${vial.name}")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2f", vial.remainingMl),
                            fontSize = 26.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPastDiscard || forecast?.isLow == true) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = String.format(Locale.US, "of %.2f mL left", vial.totalMl),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }

                    forecast?.let {
                        Text(
                            vialDurationSummary(it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Mixed or opened ${formatDate(vial.mixedAtMillis)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    vial.discardAtMillis?.let { discard ->
                        if (!isPastDiscard) {
                            Text(
                                "Discard on ${formatDate(discard)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isPastDiscard) {
                vial.discardAtMillis?.let {
                    WarningText("Past discard date (${formatDate(it)})", severity = WarningSeverity.CRITICAL)
                }
            }
            if (forecast?.isLow == true) {
                WarningText("Running low", severity = WarningSeverity.ADVISORY)
            }
            if (forecast?.discardComesFirst == true) {
                WarningText(
                    "You'll reach the discard date before it runs out.",
                    severity = WarningSeverity.ADVISORY
                )
            }

            if (plannedMl != null && !isEmpty) {
                OutlinedButton(
                    onClick = { onDraw(plannedMl) },
                    interactionSource = quickInteraction,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .tactilePress(quickInteraction)
                ) {
                    Icon(
                        Icons.Default.Science,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Draw ${trimNumber(plannedMl)} mL (planned)")
                }
                if (plannedMl > vial.remainingMl + EPSILON) {
                    WarningText(
                        String.format(
                            Locale.US,
                            "Planned draw exceeds remaining %.2f mL (will empty vial).",
                            vial.remainingMl
                        ),
                        severity = WarningSeverity.ADVISORY
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                        customMl?.let {
                            onDraw(it)
                            drawInput = ""
                        }
                    },
                    enabled = customMl != null,
                    shape = RoundedCornerShape(12.dp)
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
            if (customOverRemaining) {
                WarningText(
                    String.format(
                        Locale.US,
                        "More than %.2f mL left (will clamp to 0.00 mL).",
                        vial.remainingMl
                    ),
                    severity = WarningSeverity.ADVISORY
                )
            }
        }
    }
}
