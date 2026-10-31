package com.example.dosagecalculator

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val TAKEN_COLOR = Color(0xFF34D399)
private val DUE_COLOR = Color(0xFFFBBF24)
private const val OVERDUE_LOOKBACK_DAYS = 8

private fun DoseStatus.label(): String = when (this) {
    DoseStatus.TAKEN -> "Taken"
    DoseStatus.DUE -> "Due"
    DoseStatus.MISSED -> "Missed"
    DoseStatus.UPCOMING -> "Upcoming"
}

@Composable
private fun DoseStatus.color(): Color = when (this) {
    DoseStatus.TAKEN -> TAKEN_COLOR
    DoseStatus.DUE -> DUE_COLOR
    DoseStatus.MISSED -> MaterialTheme.colorScheme.error
    DoseStatus.UPCOMING -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun DoseCalendar(viewModel: TrackerViewModel) {
    val now = System.currentTimeMillis()
    val today = startOfDay(now)
    var monthOffset by rememberSaveable { mutableIntStateOf(0) }
    var selectedDay by rememberSaveable { mutableLongStateOf(today) }

    val reminders = viewModel.reminders.filter { it.enabled }
    val entries = viewModel.entries

    val month = remember(monthOffset) {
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
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (reminders.isEmpty()) {
            Text(
                "Add a reminder to see scheduled doses here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (dueNow.isNotEmpty()) {
            SectionCard("DUE NOW") {
                dueNow.forEach { dose ->
                    DoseRow(
                        dose,
                        onLog = { viewModel.startDraftForReminder(dose.reminderId) }
                    )
                }
            }
        }

        val cycles = reminders.mapNotNull { reminder ->
            cycleProgress(reminder, entries, now)?.let { reminder to it }
        }
        if (cycles.isNotEmpty()) {
            SectionCard("CYCLE PROGRESS") {
                cycles.forEach { (reminder, progress) -> CycleRow(reminder.label, progress) }
            }
        }

        SectionCard("CALENDAR") {
            MonthHeader(
                title = SimpleDateFormat("LLLL yyyy", Locale.getDefault()).format(Date(monthStart)),
                onPrevious = { monthOffset-- },
                onNext = { monthOffset++ }
            )
            MonthGrid(
                month = month,
                today = today,
                selectedDay = selectedDay,
                dosesByDay = dosesByDay,
                entriesByDay = entriesByDay,
                onSelect = { selectedDay = it }
            )
            Legend()
        }

        val dayDoses = dosesByDay[selectedDay].orEmpty()
        val dayEntries = entriesByDay[selectedDay].orEmpty()
        SectionCard(formatDate(selectedDay).uppercase()) {
            if (dayDoses.isEmpty() && dayEntries.isEmpty()) {
                Text(
                    "Nothing scheduled or logged.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            dayDoses.forEach { dose ->
                DoseRow(
                    dose,
                    onLog = {
                        viewModel.startDraftForReminder(dose.reminderId, dose.atMillis)
                    }.takeIf { dose.status == DoseStatus.DUE || dose.status == DoseStatus.MISSED }
                )
            }
            dayEntries.forEach { entry ->
                Text(
                    "${formatTime(entry.takenAtMillis)}  ${entry.compound}: " +
                        "${entry.doseAmount} ${entry.doseUnit}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.startEditing(entry) }
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun DoseRow(dose: ScheduledDose, onLog: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        StatusDot(dose.status.color(), size = 10)
        Column(modifier = Modifier.weight(1f)) {
            Text(dose.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
                "${dose.status.label()}  •  ${formatDate(dose.atMillis)}, ${formatTime(dose.atMillis)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (onLog != null) {
            TextButton(onClick = onLog) { Text("Log") }
        }
    }
}

@Composable
private fun CycleRow(label: String, progress: CycleProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        LinearProgressIndicator(
            progress = {
                if (progress.total > 0) progress.taken.toFloat() / progress.total else 0f
            },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            "${progress.taken} of ${progress.total} doses" +
                if (progress.missed > 0) ", ${progress.missed} missed" else "",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun MonthHeader(title: String, onPrevious: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        IconButton(onClick = onPrevious) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                contentDescription = "Previous month"
            )
        }
        Text(title, style = MaterialTheme.typography.titleSmall)
        IconButton(onClick = onNext) {
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Next month"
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
                fontSize = 11.sp,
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
                        .aspectRatio(1.2f),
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
        listOfNotNull("Logged".takeIf { hasEntry && DoseStatus.TAKEN !in statuses }))
        .joinToString(", ")
    val selectedModifier = if (isSelected) {
        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
            .clip(CircleShape)
            .then(selectedModifier)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = summary },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            "$dayOfMonth",
            fontSize = 13.sp,
            fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
            color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
        Row(
            modifier = Modifier.height(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            statuses.forEach { StatusDot(it.color(), size = 5) }
            if (hasEntry && DoseStatus.TAKEN !in statuses) {
                StatusDot(MaterialTheme.colorScheme.primary, size = 5)
            }
        }
    }
}

@Composable
private fun Legend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        DoseStatus.entries.forEach { status ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                StatusDot(status.color(), size = 8)
                Text(
                    status.label(),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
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
