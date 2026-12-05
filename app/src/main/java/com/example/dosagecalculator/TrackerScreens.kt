package com.example.dosagecalculator

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.dosagecalculator.ui.theme.LocalGearColors
import java.text.DateFormatSymbols
import java.util.Calendar
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

enum class LogSection(@StringRes val label: Int) {
    HISTORY(R.string.log_history),
    CALENDAR(R.string.log_calendar),
    REMINDERS(R.string.log_reminders)
}

// ────────────────────────────────────────────────
// Log Screen
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen(viewModel: TrackerViewModel, section: LogSection, onSectionChange: (LogSection) -> Unit) {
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
                    label = { Text(stringResource(option.label)) }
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
                    Icons.Outlined.Add,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.cycle_start_from_preset))
            }
        }

        if (viewModel.unreadableRecords > 0) {
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                WarningText(
                    pluralStringResource(R.plurals.unreadable_records, viewModel.unreadableRecords, viewModel.unreadableRecords)
                )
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
                    label = stringResource(R.string.reminder_add),
                    onClick = { reminderSheetOpen = true },
                    modifier = Modifier.align(Alignment.BottomEnd)
                )
            } else {
                AddButton(
                    label = stringResource(R.string.log_dose),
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
        icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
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
                } else gear.hairline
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
                        color = if (isNext) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
    val resources = LocalResources.current
    val now = System.currentTimeMillis()
    var filter by rememberSaveable { mutableStateOf("ALL") }

    if (viewModel.entries.isEmpty()) {
        val ctaInteraction = remember { MutableInteractionSource() }
        EmptyStateCard(
            title = stringResource(R.string.log_empty),
            subtitle = "Log one here, or tap Log Dose on a calculator result and the details come prefilled.",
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
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Log First Dose")
                }
            }
        )
        return
    }

    val compounds = remember(viewModel.entries) { viewModel.entries.map { it.compound }.distinct() }
    val activeFilter = if (filter != "ALL" && filter in compounds) filter else "ALL"
    val visibleEntries = if (activeFilter == "ALL") viewModel.entries else viewModel.entries.filter { it.compound == activeFilter }
    val today = startOfDay(now)
    val yesterday = addDays(today, -1)
    val entriesByDay = visibleEntries.groupBy { startOfDay(it.takenAtMillis) }
    val series = doseSeries(visibleEntries).firstOrNull()

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "site_rotation") {
            SiteRotationStrip(entries = viewModel.entries, now = now)
        }

        item(key = "history_actions") {
            val context = LocalContext.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (compounds.size > 1) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = activeFilter == "ALL",
                            onClick = { filter = "ALL" },
                            leadingIcon = if (activeFilter == "ALL") {
                                { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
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
                                    { Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                } else null,
                                label = { Text(compound) },
                                shape = RoundedCornerShape(10.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                } else {
                    Spacer(Modifier.weight(1f))
                }
                OutlinedButton(
                    onClick = {
                        val repo = TrackingRepository(AppContainer.create(context).store)
                        val csv = repo.exportLogsToCsv(viewModel.entries)
                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(android.content.Intent.EXTRA_SUBJECT, "Dose Log Export")
                            putExtra(android.content.Intent.EXTRA_TEXT, csv)
                        }
                        context.startActivity(android.content.Intent.createChooser(intent, "Export Dose Log CSV"))
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CSV")
                }
            }
        }

        if (series != null && series.points.size >= 2) {
            item(key = "chart") {
                SectionCard(stringResource(R.string.log_dose_history, series.compound, series.unit)) {
                    DoseChart(series.points)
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
                                messages.offerUndo(resources.getString(R.string.log_entry_deleted), undo)
                            }) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.log_delete_entry, entry.compound),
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

@Composable
private fun DoseChart(points: List<Pair<Long, Double>>) {
    val lineColor = MaterialTheme.colorScheme.primary
    val baselineColor = LocalGearColors.current.hairline
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(96.dp)
    ) {
        val minT = points.first().first.toDouble()
        val maxT = points.last().first.toDouble()
        val minV = points.minOf { it.second }
        val maxV = points.maxOf { it.second }
        val rangeT = (maxT - minT).coerceAtLeast(1.0)
        val rangeV = (maxV - minV).coerceAtLeast(0.001)
        val padY = 8.dp.toPx()
        val drawH = (size.height - padY * 2).coerceAtLeast(1f)
        val offsets = points.map { (t, v) ->
            Offset(
                ((t - minT) / rangeT * size.width).toFloat(),
                padY + (drawH - ((v - minV) / rangeV * drawH)).toFloat()
            )
        }
        drawLine(baselineColor, Offset(0f, size.height - 2f), Offset(size.width, size.height - 2f), strokeWidth = 1.5f)
        offsets.zipWithNext { a, b -> drawLine(lineColor, a, b, strokeWidth = 2.5.dp.toPx()) }
        offsets.forEach { drawCircle(lineColor, radius = 3.5.dp.toPx(), center = it) }
    }
}

// ────────────────────────────────────────────────
// Log Entry Sheet
// ────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogEntrySheet(viewModel: TrackerViewModel) {
    val messages = LocalMessages.current
    val resources = LocalResources.current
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
    val canSave = draft.compound.isNotBlank() && fieldError(draft.doseAmount) == null && hasValidVolume && !isFuture
    val takenAt = Calendar.getInstance().apply { timeInMillis = draft.takenAtMillis }
    val kit = viewModel.kits.find { it.id == draft.kitId } ?: viewModel.kitFor(draft.compound, draft.doseUnit)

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
                stringResource(if (draft.editingId == null) R.string.log_injection else R.string.log_edit_injection),
                style = MaterialTheme.typography.titleMedium
            )
            if (viewModel.reminders.isNotEmpty()) {
                val none = stringResource(R.string.none)
                OptionDropdown(
                    label = stringResource(R.string.log_scheduled_dose),
                    selected = selectedReminder,
                    options = listOf<ReminderRecord?>(null) + viewModel.reminders,
                    optionLabel = { it?.label ?: none },
                    onSelect = { viewModel.draft = draft.copy(reminderId = it?.id) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (draft.stackDraws.isNotEmpty()) {
                Text(
                    stringResource(R.string.log_draws_from),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                draft.stackDraws.forEach { draw ->
                    viewModel.vials.find { it.id == draw.vialId }?.let { vial ->
                        Text(
                            stringResource(R.string.log_draw_line, vial.name, trimNumber(draw.volumeMl)),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val alreadyDrawn = viewModel.entries
                            .find { it.id == draft.editingId }
                            ?.draws().orEmpty()
                            .filter { it.vialId == vial.id }
                            .sumOf { it.volumeMl }
                        if (draw.volumeMl > vial.remainingMl + alreadyDrawn + EPSILON) {
                            WarningText(stringResource(R.string.log_more_than_named_vial, vial.name))
                        }
                        if (vial.isPastDiscard(draft.takenAtMillis)) {
                            WarningText(stringResource(R.string.log_past_discard))
                        }
                    }
                }
            } else if (viewModel.vials.isNotEmpty()) {
                val none = stringResource(R.string.none)
                OptionDropdown(
                    label = stringResource(R.string.log_from_vial),
                    selected = selectedVial,
                    options = listOf<VialRecord?>(null) + viewModel.vials,
                    optionLabel = { it?.name ?: none },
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
                label = { Text(stringResource(R.string.compound)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(
                    value = draft.doseAmount,
                    onValueChange = { viewModel.draft = draft.copy(doseAmount = it) },
                    label = stringResource(R.string.dose),
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
                )
                OptionDropdown(
                    label = stringResource(R.string.unit),
                    selected = draft.doseUnit,
                    options = DOSE_UNITS,
                    optionLabel = { it },
                    onSelect = { unit ->
                        viewModel.draft = draft.copy(doseUnit = unit, kitId = viewModel.kitFor(draft.compound, unit)?.id)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
            kit?.let {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        stringResource(R.string.kit_counts_toward, it.name),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = draft.kitId == it.id,
                        onCheckedChange = { on -> viewModel.draft = draft.copy(kitId = if (on) it.id else null) }
                    )
                }
            }
            DecimalField(
                value = draft.volumeInput,
                onValueChange = { viewModel.draft = draft.copy(volumeInput = it) },
                label = stringResource(if (selectedVial == null) R.string.log_volume_optional else R.string.log_volume_drawn),
                modifier = Modifier.fillMaxWidth(),
                flagEmpty = false
            )
            selectedVial?.let { vial ->
                val alreadyDrawn = viewModel.entries.find { it.id == draft.editingId && it.vialId == vial.id }?.volumeMl ?: 0.0
                if (volumeMl != null && volumeMl > vial.remainingMl + alreadyDrawn + EPSILON) {
                    WarningText(stringResource(R.string.log_more_than_vial))
                }
                if (vial.isPastDiscard(draft.takenAtMillis)) WarningText(stringResource(R.string.log_past_discard))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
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
            if (isFuture) WarningText(stringResource(R.string.log_future_time))
            OptionDropdown(
                label = stringResource(R.string.site),
                selected = site,
                options = INJECTION_SITES,
                optionLabel = { it },
                onSelect = { viewModel.draft = draft.copy(site = it) },
                modifier = Modifier.fillMaxWidth()
            )
            suggestedSite?.takeIf { draft.editingId == null }?.let {
                Text(
                    stringResource(R.string.log_least_recent_site, it),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(
                onClick = {
                    viewModel.saveDraft(site)?.let { messages.show(resources.getString(R.string.vial_running_low, it.name)) }
                },
                enabled = canSave,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (draft.editingId == null) R.string.log_injection else R.string.save_changes))
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(
            initialMillis = draft.takenAtMillis,
            onConfirm = { viewModel.draft = draft.copy(takenAtMillis = withDate(draft.takenAtMillis, it)) },
            onDismiss = { showDatePicker = false }
        )
    }
    if (showTimePicker) {
        TimePickerAlert(
            initialHour = takenAt.get(Calendar.HOUR_OF_DAY),
            initialMinute = takenAt.get(Calendar.MINUTE),
            onConfirm = { hour, minute ->
                viewModel.draft = draft.copy(takenAtMillis = withTime(draft.takenAtMillis, hour, minute))
            },
            onDismiss = { showTimePicker = false }
        )
    }
}

// ────────────────────────────────────────────────
// Reminders
// ────────────────────────────────────────────────

@Composable
private fun rememberNotificationPermission(onFinished: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val messages = LocalMessages.current
    val resources = LocalResources.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) messages.show(resources.getString(R.string.reminder_notifications_off))
        onFinished()
    }
    return {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) launcher.launch(Manifest.permission.POST_NOTIFICATIONS) else onFinished()
    }
}

private fun cycleSummary(resources: Resources, preset: SavedCycleDto, start: CycleStart): String? {
    val frequency = FREQUENCY_OPTIONS.find { it.label == preset.frequencyLabel } ?: return null
    val reminder = ReminderRecord(
        "",
        preset.cycleName,
        frequency.label,
        start.startMillis,
        true,
        weekOffsets = start.weekOffsets
    ).syncedWith(preset)
    val first = resources.getString(R.string.cycle_first_on, formatDate(start.startMillis))
    val total = reminder.totalDoses() ?: return resources.getString(R.string.cycle_no_end, first)
    if (total < 1) return null
    val lastDose = occurrenceAt(start.startMillis, frequency.pinsPerWeek, total - 1, weekOffsets = start.weekOffsets)
    return resources.getQuantityString(R.plurals.cycle_summary, total, first, total, formatDate(lastDose))
}

private fun weekdayOf(millis: Long): Int = Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_WEEK)

private fun weekdayNames(reminder: ReminderRecord): String {
    val names = DateFormatSymbols.getInstance().shortWeekdays
    return reminder.weekOffsets.joinToString(", ") { offset -> names[weekdayOf(addDays(reminder.startMillis, offset))] }
}

@Composable
private fun WeekdayPicker(label: String, selected: Int, onSelect: (Int) -> Unit, unavailable: Int? = null) {
    val firstDayOfWeek = Calendar.getInstance().firstDayOfWeek
    val names = DateFormatSymbols.getInstance().shortWeekdays
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            (0 until 7).map { (firstDayOfWeek - 1 + it) % 7 + 1 }.forEach { weekday ->
                val isSelected = weekday == selected
                val isEnabled = weekday != unavailable
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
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
    val resources = LocalResources.current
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
    val summary = preset?.let { cycleSummary(resources, it, start) }
    val alreadyRunning = viewModel.reminders.any { it.enabled && it.presetName.equals(presetName, ignoreCase = true) }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(stringResource(R.string.cycle_start_from_preset), style = MaterialTheme.typography.titleMedium)

            if (viewModel.presets.isEmpty()) {
                Text(
                    stringResource(R.string.cycle_no_presets),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val choose = stringResource(R.string.cycle_choose_preset)
                OptionDropdown(
                    label = stringResource(R.string.cycle_preset),
                    selected = preset,
                    options = viewModel.presets,
                    optionLabel = { it?.cycleName ?: choose },
                    onSelect = { presetName = it?.cycleName },
                    modifier = Modifier.fillMaxWidth()
                )
                if (weekdayCount > 0) {
                    WeekdayPicker(
                        label = stringResource(if (weekdayCount > 1) R.string.cycle_first_day else R.string.cycle_day),
                        selected = firstWeekday,
                        onSelect = {
                            firstWeekday = it
                            secondWeekday = pairedWeekday(it)
                        }
                    )
                }
                if (weekdayCount > 1) {
                    WeekdayPicker(
                        label = stringResource(R.string.cycle_second_day),
                        selected = secondWeekday,
                        onSelect = { secondWeekday = it },
                        unavailable = firstWeekday
                    )
                }
                if (frequency != null && weekdayCount == 0) {
                    Text(
                        stringResource(R.string.cycle_drifts, frequency.shortLabel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { showDatePicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            if (weekdayCount > 0) {
                                stringResource(R.string.cycle_from_date, formatDate(startDay))
                            } else {
                                stringResource(R.string.starts_date, formatDate(start.startMillis))
                            }
                        )
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(0.7f)
                    ) {
                        Text(formatClock(hour, minute))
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
                    WarningText(stringResource(R.string.cycle_needs_schedule))
                }
                if (alreadyRunning) {
                    WarningText(stringResource(R.string.cycle_already_running), severity = WarningSeverity.ADVISORY)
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
                    Text(stringResource(R.string.cycle_start))
                }
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(initialMillis = startDay, onConfirm = { startDay = it }, onDismiss = { showDatePicker = false })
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
    val resources = LocalResources.current

    if (viewModel.reminders.isEmpty()) {
        EmptyStateCard(
            title = "No reminders yet",
            subtitle = stringResource(R.string.reminder_empty),
            visual = {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.Notifications,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(34.dp)
                    )
                }
            },
            actions = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onAddReminder, shape = RoundedCornerShape(12.dp)) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.reminder_add))
                    }
                    if (viewModel.presets.isNotEmpty()) {
                        OutlinedButton(onClick = onStartCycle, shape = RoundedCornerShape(12.dp)) {
                            Text(stringResource(R.string.cycle_start))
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
                        Text(reminder.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            listOfNotNull(
                                reminder.weekOffsets.takeIf { it.isNotEmpty() }?.let { weekdayNames(reminder) }
                                    ?: reminder.frequencyLabel,
                                stringResource(R.string.reminder_at_time, formatTime(reminder.startMillis)),
                                stringResource(R.string.starts_date, formatDate(reminder.startMillis)),
                                reminder.doseAmount.takeIf { it.isNotBlank() }?.let { "$it ${reminder.doseUnit}" },
                                reminder.cycleWeeks?.let { stringResource(R.string.weeks_short, trimNumber(it)) }
                            ).joinToString("  •  "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { onEditReminder(reminder) }) {
                        Icon(Icons.Outlined.Edit, contentDescription = "Edit ${reminder.label} reminder")
                    }
                    Switch(
                        checked = reminder.enabled,
                        onCheckedChange = { viewModel.setReminderEnabled(reminder, it) }
                    )
                    IconButton(onClick = {
                        val undo = viewModel.deleteReminder(reminder)
                        messages.offerUndo(resources.getString(R.string.reminder_deleted), undo)
                    }) {
                        Icon(
                            Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.reminder_delete, reminder.label),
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
    } else pairedWeekday(initialFirstDay)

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

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (editing == null) stringResource(R.string.reminder_add) else "Edit Reminder",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text(stringResource(R.string.compound)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            OptionDropdown(
                label = stringResource(R.string.schedule),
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
                    Switch(checked = useFixedDays, onCheckedChange = { useFixedDays = it })
                }
            }
            if (useFixedDays && weekdayCount > 0) {
                WeekdayPicker(
                    label = stringResource(if (weekdayCount > 1) R.string.cycle_first_day else R.string.cycle_day),
                    selected = firstWeekday,
                    onSelect = {
                        firstWeekday = it
                        secondWeekday = pairedWeekday(it)
                    }
                )
            }
            if (useFixedDays && weekdayCount > 1) {
                WeekdayPicker(
                    label = stringResource(R.string.cycle_second_day),
                    selected = secondWeekday,
                    onSelect = { secondWeekday = it },
                    unavailable = firstWeekday
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        if (useFixedDays && weekdayCount > 0) {
                            stringResource(R.string.cycle_from_date, formatDate(startDay))
                        } else {
                            stringResource(R.string.starts_date, formatDate(startDay))
                        }
                    )
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(0.7f)
                ) {
                    Text(formatClock(hour, minute))
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(
                    value = doseAmount,
                    onValueChange = { doseAmount = it },
                    label = stringResource(R.string.dose_optional),
                    modifier = Modifier.weight(1f),
                    flagEmpty = false
                )
                OptionDropdown(
                    label = stringResource(R.string.unit),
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
                label = stringResource(R.string.reminder_cycle_length),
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
                            label,
                            frequency,
                            startDay,
                            hour,
                            minute,
                            doseAmount,
                            doseUnit,
                            parsedWeeks,
                            nextStart
                        )
                        requestPermissionThenClose()
                    }
                },
                enabled = canAdd,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (editing == null) stringResource(R.string.reminder_add) else "Save Reminder")
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(initialMillis = startDay, onConfirm = { startDay = it }, onDismiss = { showDatePicker = false })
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

// ────────────────────────────────────────────────
// Vial Tracking Screen
// ────────────────────────────────────────────────

private fun vialDurationSummary(resources: Resources, forecast: VialForecast): String =
    listOfNotNull(
        resources.getString(R.string.vial_doses_left, formatDoseCount(forecast.dosesLeft)),
        forecast.weeksLeft?.let { resources.getString(R.string.vial_lasts_weeks, formatFixed(it, 1)) },
        forecast.runOutMillis?.let { resources.getString(R.string.vial_runs_out, formatDate(it)) }
    ).joinToString(", ")

@Composable
fun VialTrackingScreen(viewModel: TrackerViewModel) {
    val gear = LocalGearColors.current
    val messages = LocalMessages.current
    val resources = LocalResources.current
    var editingVialId by rememberSaveable { mutableStateOf<String?>(null) }
    val editingVial = editingVialId?.let { id -> viewModel.vials.find { it.id == id } }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HghKitSection(viewModel)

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
                            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.vial_add))
                        }
                    }
                )
            } else {
                viewModel.vials.forEachIndexed { idx, vial ->
                    VialCard(
                        vial = vial,
                        color = gear.compoundAt(idx),
                        forecast = viewModel.forecast(vial),
                        onDraw = { ml ->
                            val undo = viewModel.recordDrawWithUndo(vial, ml)
                            messages.offerUndo("Drew ${trimNumber(ml)} mL from ${vial.name}", undo)
                        },
                        onEdit = { editingVialId = vial.id },
                        onRemove = {
                            val undo = viewModel.deleteVial(vial)
                            messages.offerUndo(resources.getString(R.string.vial_removed, vial.name), undo)
                        }
                    )
                }
            }
        }

        AddButton(
            label = stringResource(R.string.vial_add),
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
    val resources = LocalResources.current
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
    val remainingParsed = parseNonNegative(remainingMlInput)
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

    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                if (editing == null) stringResource(R.string.vial_add) else "Edit Vial",
                style = MaterialTheme.typography.titleMedium
            )
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(
                    value = totalMlInput,
                    onValueChange = { totalMlInput = it },
                    label = stringResource(R.string.vial_volume),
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
                        label = stringResource(R.string.vial_ml_per_dose),
                        modifier = Modifier.weight(1f),
                        flagEmpty = false
                    )
                }
            }
            if (editing != null) {
                DecimalField(
                    value = drawMlInput,
                    onValueChange = { drawMlInput = it },
                    label = stringResource(R.string.vial_ml_per_dose),
                    modifier = Modifier.fillMaxWidth(),
                    flagEmpty = false
                )
            }
            OptionDropdown(
                label = stringResource(R.string.schedule),
                selected = frequencyLabel,
                options = FREQUENCY_OPTIONS.map { it.label },
                optionLabel = { it },
                onSelect = { frequencyLabel = it },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                forecast?.let { vialDurationSummary(resources, it) } ?: stringResource(R.string.vial_forecast_hint),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (forecast != null) FontWeight.SemiBold else FontWeight.Normal,
                color = if (forecast != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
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
                Text(if (editing == null) stringResource(R.string.vial_add) else "Save Vial")
            }
        }
    }

    if (showDatePicker) {
        DatePickerAlert(initialMillis = mixedAtMillis, onConfirm = { mixedAtMillis = it }, onDismiss = { showDatePicker = false })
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
    val resources = LocalResources.current
    var drawInput by rememberSaveable(vial.id) { mutableStateOf("") }
    val isPastDiscard = vial.isPastDiscard(System.currentTimeMillis())
    val isEmpty = vial.remainingMl <= EPSILON
    val plannedMl = vial.plannedDrawMl?.takeIf { it > 0.0 }
    val customMl = positiveOrNull(drawInput)
    val customOverRemaining = customMl != null && customMl > vial.remainingMl + EPSILON
    val fraction = if (vial.totalMl > 0.0) (vial.remainingMl / vial.totalMl).toFloat().coerceIn(0f, 1f) else 0f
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
                            Icon(Icons.Outlined.Edit, contentDescription = "Edit ${vial.name}")
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = formatFixed(vial.remainingMl, 2),
                            fontSize = 26.sp,
                            lineHeight = 28.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isPastDiscard || forecast?.isLow == true) {
                                MaterialTheme.colorScheme.error
                            } else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineSmall
                        )
                        Text(
                            text = "of ${formatFixed(vial.totalMl, 2)} mL left",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }

                    forecast?.let {
                        Text(
                            vialDurationSummary(resources, it),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        stringResource(R.string.vial_mixed_on, formatDate(vial.mixedAtMillis)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    vial.discardAtMillis?.let { discard ->
                        if (!isPastDiscard) {
                            Text(
                                stringResource(R.string.vial_discard_on, formatDate(discard)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (isPastDiscard) {
                vial.discardAtMillis?.let {
                    WarningText(stringResource(R.string.vial_past_discard, formatDate(it)), severity = WarningSeverity.CRITICAL)
                }
            }
            if (forecast?.isLow == true) {
                WarningText(stringResource(R.string.vial_low), severity = WarningSeverity.ADVISORY)
            }
            if (forecast?.discardComesFirst == true) {
                WarningText(stringResource(R.string.vial_discard_first), severity = WarningSeverity.ADVISORY)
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
                        Icons.Outlined.Science,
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
                    label = stringResource(R.string.vial_draw),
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
                    Text(stringResource(R.string.vial_record))
                }
                IconButton(onClick = onRemove) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.vial_remove, vial.name),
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
