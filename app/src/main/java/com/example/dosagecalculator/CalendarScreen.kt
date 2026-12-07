package com.example.dosagecalculator

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosagecalculator.ui.theme.LocalGearColors
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date

private const val OVERDUE_LOOKBACK_DAYS = 8
private const val MAX_PIP_COUNT = 120

@Composable
private fun DoseStatus.label(): String = stringResource(
    when (this) {
        DoseStatus.TAKEN -> R.string.status_taken
        DoseStatus.DUE -> R.string.status_due
        DoseStatus.MISSED -> R.string.status_missed
        DoseStatus.UPCOMING -> R.string.status_upcoming
    }
)

@Composable
private fun DoseStatus.color(): Color {
    val gear = LocalGearColors.current
    return when (this) {
        DoseStatus.TAKEN -> gear.taken
        DoseStatus.DUE -> gear.due
        DoseStatus.MISSED -> MaterialTheme.colorScheme.error
        DoseStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@Composable
fun DoseCalendar(viewModel: TrackerViewModel) {
    val gear = LocalGearColors.current
    val locale = LocalConfiguration.current.locales[0]
    val now = System.currentTimeMillis()
    val today = startOfDay(now)
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableLongStateOf(today) }

    val reminders = viewModel.reminders.filter { it.enabled }
    val entries = viewModel.entries

    val month = remember(monthOffset, today) {
        Calendar.getInstance().apply {
            timeInMillis = today
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, monthOffset)
        }
    }
    val monthStart = month.timeInMillis
    val monthEnd = (month.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis

    val monthDoses = reminders.flatMap { scheduledDoses(it, entries, monthStart, monthEnd, now) }
    val dosesByDay = monthDoses.groupBy { startOfDay(it.atMillis) }
    val entriesByDay = entries.groupBy { startOfDay(it.takenAtMillis) }
    val dueNow = reminders
        .flatMap {
            scheduledDoses(it, entries, addDays(today, -OVERDUE_LOOKBACK_DAYS), addDays(today, 1), now)
        }
        .filter { it.status == DoseStatus.DUE }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (reminders.isEmpty()) {
            Text(
                stringResource(R.string.calendar_no_reminders),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        if (dueNow.isNotEmpty()) {
            SectionCard(title = stringResource(R.string.calendar_due_now), accentStripColor = gear.due) {
                dueNow.forEach { dose ->
                    DoseRow(
                        dose = dose,
                        onLog = { viewModel.startDraftForReminder(dose.reminderId, dose.atMillis) }
                    )
                }
            }
        }

        val cycles = reminders.mapNotNull { reminder ->
            val total = reminder.totalDoses() ?: return@mapNotNull null
            val doses = scheduledDoses(reminder, entries, Long.MIN_VALUE, Long.MAX_VALUE, now)
            val progress = CycleProgress(
                taken = doses.count { it.status == DoseStatus.TAKEN },
                missed = doses.count { it.status == DoseStatus.MISSED },
                total = total
            )
            Triple(reminder, progress, doses)
        }
        if (cycles.isNotEmpty()) {
            SectionCard(stringResource(R.string.calendar_cycle_progress)) {
                cycles.forEach { (reminder, progress, doses) ->
                    CycleRow(reminder.label, progress, doses)
                }
            }
        }

        SectionCard(stringResource(R.string.calendar_title)) {
            MonthHeader(
                title = SimpleDateFormat("LLLL yyyy", locale).format(Date(monthStart)),
                showTodayButton = monthOffset != 0,
                onToday = {
                    monthOffset = 0
                    selectedDay = today
                },
                onPrevious = { monthOffset-- },
                onNext = { monthOffset++ }
            )
            AnimatedContent(
                targetState = monthOffset,
                transitionSpec = {
                    val dir = if (targetState >= initialState) 1 else -1
                    GearMotion.directionalSlide(dir)
                },
                label = "CalendarMonthSlide"
            ) { offset ->
                val activeMonth = remember(offset, today) {
                    Calendar.getInstance().apply {
                        timeInMillis = today
                        set(Calendar.DAY_OF_MONTH, 1)
                        add(Calendar.MONTH, offset)
                    }
                }
                val activeStart = activeMonth.timeInMillis
                val activeEnd = (activeMonth.clone() as Calendar).apply { add(Calendar.MONTH, 1) }.timeInMillis
                val activeDosesByDay = reminders
                    .flatMap { scheduledDoses(it, entries, activeStart, activeEnd, now) }
                    .groupBy { startOfDay(it.atMillis) }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MonthGrid(
                        month = activeMonth,
                        today = today,
                        selectedDay = selectedDay,
                        dosesByDay = activeDosesByDay,
                        entriesByDay = entriesByDay,
                        onSelect = { selectedDay = it }
                    )
                }
            }
            HorizontalDivider(color = gear.hairline)
            Legend()
        }

        val dayDoses = dosesByDay[selectedDay].orEmpty()
        val dayEntries = entriesByDay[selectedDay].orEmpty()
        val selectedTitle = SimpleDateFormat("EEEE, MMM d", locale).format(Date(selectedDay))
        SectionCard(selectedTitle) {
            if (dayDoses.isEmpty() && dayEntries.isEmpty()) {
                Text(
                    stringResource(R.string.calendar_nothing),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            dayDoses.forEach { dose ->
                DoseRow(
                    dose = dose,
                    onLog = {
                        viewModel.startDraftForReminder(dose.reminderId, dose.atMillis)
                    }.takeIf { dose.status == DoseStatus.DUE || dose.status == DoseStatus.MISSED }
                )
            }
            dayEntries.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { viewModel.startEditing(entry) }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = formatTime(entry.takenAtMillis),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(62.dp)
                    )
                    Text(
                        text = entry.compound,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    StatusPill(
                        text = "${entry.doseAmount} ${entry.doseUnit}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun DoseRow(dose: ScheduledDose, onLog: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StatusDot(dose.status.color(), size = 10)
        Column(modifier = Modifier.weight(1f)) {
            Text(dose.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                stringResource(R.string.calendar_dose_status, dose.status.label(), formatDate(dose.atMillis), formatTime(dose.atMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onLog != null) {
            TextButton(onClick = onLog) { Text(stringResource(R.string.nav_log)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CycleRow(label: String, progress: CycleProgress, doses: List<ScheduledDose>) {
    val gear = LocalGearColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                if (progress.missed > 0) {
                    pluralStringResource(R.plurals.cycle_progress_missed, progress.total, progress.taken, progress.total, progress.missed)
                } else {
                    pluralStringResource(R.plurals.cycle_progress, progress.total, progress.taken, progress.total)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (doses.isNotEmpty() && doses.size <= MAX_PIP_COUNT) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = "$label: ${progress.taken} of ${progress.total} doses taken"
                    },
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                doses.forEach { dose ->
                    val pipColor = when (dose.status) {
                        DoseStatus.TAKEN -> gear.taken
                        DoseStatus.DUE -> gear.due
                        DoseStatus.MISSED -> MaterialTheme.colorScheme.error
                        DoseStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.22f)
                    }
                    Box(
                        modifier = Modifier
                            .width(12.dp)
                            .height(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(pipColor)
                    )
                }
            }
        } else {
            LinearProgressIndicator(
                progress = { if (progress.total > 0) progress.taken.toFloat() / progress.total else 0f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun MonthHeader(
    title: String,
    showTodayButton: Boolean,
    onToday: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = stringResource(R.string.calendar_previous_month)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (showTodayButton) {
                Surface(
                    onClick = onToday,
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Text(
                        "Today",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        IconButton(onClick = onNext) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.calendar_next_month)
            )
        }
    }
}

@Composable
private fun MonthGrid(
    month: Calendar,
    today: Long,
    selectedDay: Long,
    dosesByDay: Map<Long, List<ScheduledDose>>,
    entriesByDay: Map<Long, List<InjectionEntry>>,
    onSelect: (Long) -> Unit
) {
    val firstDayOfWeek = month.firstDayOfWeek
    val weekdayNames = remember(firstDayOfWeek) {
        val names = DateFormatSymbols.getInstance().shortWeekdays
        (0 until 7).map { names[(firstDayOfWeek - 1 + it) % 7 + 1] }
    }
    val weeks = monthWeeks(month.get(Calendar.YEAR), month.get(Calendar.MONTH), firstDayOfWeek)

    Row(modifier = Modifier.fillMaxWidth()) {
        weekdayNames.forEach { name ->
            Text(
                name,
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    weeks.forEach { week ->
        Row(modifier = Modifier.fillMaxWidth()) {
            week.forEach { dayOfMonth ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1.15f),
                    contentAlignment = Alignment.Center
                ) {
                    if (dayOfMonth != null) {
                        val day = (month.clone() as Calendar).apply {
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                        }.timeInMillis
                        DayCell(
                            dayOfMonth = dayOfMonth,
                            isToday = day == today,
                            isSelected = day == selectedDay,
                            doses = dosesByDay[day].orEmpty(),
                            hasEntry = entriesByDay.containsKey(day),
                            onClick = { onSelect(day) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(
    dayOfMonth: Int,
    isToday: Boolean,
    isSelected: Boolean,
    doses: List<ScheduledDose>,
    hasEntry: Boolean,
    onClick: () -> Unit
) {
    val statuses = doses.map { it.status }.distinct()
    val summary = (listOf("$dayOfMonth") + statuses.map { it.label() } +
        listOfNotNull(stringResource(R.string.status_logged).takeIf { hasEntry && DoseStatus.TAKEN !in statuses }))
        .joinToString(", ")
    val cellModifier = if (isSelected) {
        Modifier
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), RoundedCornerShape(12.dp))
            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
    } else Modifier

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(cellModifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = summary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
    ) {
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "$dayOfMonth",
                fontSize = 13.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            )
        }
        Row(
            modifier = Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            statuses.forEach { StatusDot(it.color(), size = 5) }
            if (hasEntry && DoseStatus.TAKEN !in statuses) {
                StatusDot(MaterialTheme.colorScheme.primary, size = 5)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend() {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        DoseStatus.entries.forEach { status ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StatusDot(status.color(), size = 8)
                Text(
                    status.label(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            StatusDot(MaterialTheme.colorScheme.primary, size = 8)
            Text(
                stringResource(R.string.status_logged),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StatusDot(color: Color, size: Int) {
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(color)
    )
}
