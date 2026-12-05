package com.example.dosagecalculator

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The active HGH kit on the Vials tab, or a prompt to start one. */
@Composable
fun HghKitSection(viewModel: TrackerViewModel) {
    val messages = LocalMessages.current
    val resources = LocalResources.current
    var sheetFor by remember { mutableStateOf<KitSheetMode?>(null) }
    val kit = viewModel.activeKit

    if (kit == null) {
        OutlinedButton(onClick = { sheetFor = KitSheetMode.New }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text(stringResource(R.string.kit_track))
        }
    } else {
        HghKitCard(
            status = viewModel.kitStatus(kit),
            nowMillis = System.currentTimeMillis(),
            onToggleDay = { viewModel.toggleKitDay(kit, it) },
            onDoseChange = { viewModel.updateKit(kit.copy(dailyDoseIu = it)) },
            onCadenceChange = { viewModel.updateKit(kit.copy(cadence = it)) },
            onEdit = { sheetFor = KitSheetMode.Edit(kit) },
            onStartNew = { sheetFor = KitSheetMode.New },
            onDelete = {
                val undo = viewModel.deleteKit(kit)
                messages.offerUndo(resources.getString(R.string.item_deleted, kit.name), undo)
            }
        )
    }

    sheetFor?.let { mode ->
        KitSheet(
            mode = mode,
            onSave = { name, vials, capacity, dose, cadence, bacWater ->
                when (mode) {
                    is KitSheetMode.Edit -> viewModel.updateKit(
                        mode.kit.copy(
                            name = name.trim().ifBlank { defaultKitName(vials, capacity) },
                            totalVials = vials,
                            vialCapacityIu = capacity,
                            dailyDoseIu = dose,
                            cadence = cadence,
                            bacWaterMl = bacWater
                        )
                    )
                    KitSheetMode.New -> viewModel.startKit(viewModel.newKit(name, vials, capacity, dose, cadence, bacWater))
                }
                sheetFor = null
            },
            onClose = { sheetFor = null }
        )
    }
}

private sealed interface KitSheetMode {
    data object New : KitSheetMode
    data class Edit(val kit: HghKit) : KitSheetMode
}

@Composable
fun HghKitCard(
    status: KitStatus,
    nowMillis: Long,
    onToggleDay: (KitDay) -> Unit,
    onDoseChange: (Double) -> Unit,
    onCadenceChange: (HghCadence) -> Unit,
    onEdit: () -> Unit,
    onStartNew: () -> Unit,
    onDelete: () -> Unit
) {
    val kit = status.kit
    val capacity = trimNumber(kit.vialCapacityIu)
    val finishDay = projectedFinishDay(status, nowMillis)
    val days = remember(kit.cadence, nowMillis / 3_600_000L) { kitDays(kit.cadence, nowMillis) }

    SectionCard(kit.name.uppercase()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (status.isFinished) {
                    stringResource(R.string.kit_complete, kit.totalVials, kit.totalVials)
                } else {
                    stringResource(R.string.kit_vial_of, status.activeVialNumber, kit.totalVials)
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Row {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Outlined.Edit, contentDescription = stringResource(R.string.kit_edit))
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.delete_item, kit.name),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Text(
            stringResource(R.string.kit_active_vial_progress, trimNumber(status.currentVialUsedIu), capacity),
            style = MaterialTheme.typography.bodySmall
        )
        LinearProgressIndicator(
            progress = { (status.currentVialUsedIu / kit.vialCapacityIu).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )

        Text(
            stringResource(R.string.kit_inventory, kit.totalVials, capacity),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            for (vialNumber in 1..kit.totalVials) {
                VialTile(vialNumber, status, capacity)
            }
        }

        Text(
            stringResource(R.string.kit_cadence),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HghCadence.entries.forEach { cadence ->
                FilterChip(
                    selected = kit.cadence == cadence,
                    onClick = { onCadenceChange(cadence) },
                    label = { Text(stringResource(cadence.labelRes()), style = MaterialTheme.typography.bodySmall) }
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            val dailyDoseMl = (kit.bacWaterMl / kit.vialCapacityIu) * kit.dailyDoseIu
            Text(
                "${stringResource(R.string.kit_daily_dose, trimNumber(kit.dailyDoseIu))} (${formatFixed(dailyDoseMl, 2)} mL)",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val decrease = stringResource(R.string.kit_dose_decrease)
                val increase = stringResource(R.string.kit_dose_increase)
                OutlinedButton(
                    onClick = { onDoseChange((kit.dailyDoseIu - 0.5).coerceAtLeast(0.5)) },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.semantics { contentDescription = decrease }
                ) { Text("- 0.5") }
                OutlinedButton(
                    onClick = { onDoseChange((kit.dailyDoseIu + 0.5).coerceAtMost(10.0)) },
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.semantics { contentDescription = increase }
                ) { Text("+ 0.5") }
            }
        }
        Text(
            stringResource(R.string.kit_dose_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.CalendarToday,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.semantics(mergeDescendants = true) {}) {
                    Text(
                        stringResource(R.string.kit_run_out),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        finishDay?.let(::formatDate) ?: stringResource(R.string.kit_used_up),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.kit_remaining, trimNumber(status.remainingIu)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Text(
            stringResource(R.string.kit_check_off),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            days.forEach { day -> DayTile(day, status.isDosed(day.isoDate), onToggle = { onToggleDay(day) }) }
        }

        if (status.isFinished) {
            Button(onClick = onStartNew, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.kit_start_new))
            }
        } else {
            TextButton(onClick = onStartNew) { Text(stringResource(R.string.kit_start_new)) }
        }
    }
}

@Composable
private fun VialTile(vialNumber: Int, status: KitStatus, capacity: String) {
    val isCompleted = vialNumber <= status.completedVials
    val isActive = vialNumber == status.activeVialNumber && !status.isFinished
    val used = trimNumber(status.currentVialUsedIu)
    val spoken = when {
        isCompleted -> stringResource(R.string.kit_vial_spoken_done, vialNumber)
        isActive -> stringResource(R.string.kit_vial_spoken_active, vialNumber, used, capacity)
        else -> stringResource(R.string.kit_vial_spoken_unopened, vialNumber)
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = when {
            isCompleted -> MaterialTheme.colorScheme.primaryContainer
            isActive -> MaterialTheme.colorScheme.surfaceVariant
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (isCompleted || isActive) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        modifier = Modifier
            .width(64.dp)
            .clearAndSetSemantics { contentDescription = spoken }
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
            Text(
                stringResource(R.string.kit_vial_number, vialNumber),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (isCompleted || isActive) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                when {
                    isCompleted -> "✓ $capacity IU"
                    isActive -> "$used/$capacity"
                    else -> "$capacity IU"
                },
                style = MaterialTheme.typography.bodySmall,
                fontSize = 10.sp
            )
        }
    }
}

/**
 * One day of the check-off strip. To a screen reader it's a checkbox named with the full date,
 * saying whether the dose is logged and whether it's a rest day, not just a colour and a symbol.
 */
@Composable
private fun DayTile(day: KitDay, isDone: Boolean, onToggle: () -> Unit) {
    // A day ticked before switching to 5/2 must still be untickable.
    val enabled = !day.isFuture && (!day.isRest || isDone)
    val spoken = buildString {
        append(formatSpokenDay(day.dayMillis))
        if (day.isRest) append(", ").append(stringResource(R.string.kit_rest_day))
        if (day.isFuture) append(", ").append(stringResource(R.string.kit_upcoming_day))
    }
    val state = stringResource(if (isDone) R.string.kit_dose_logged else R.string.kit_dose_not_logged)

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = when {
            isDone -> MaterialTheme.colorScheme.primaryContainer
            day.isRest -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
            else -> MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
        ),
        modifier = Modifier
            .width(58.dp)
            .toggleable(value = isDone, enabled = enabled, role = Role.Checkbox, onValueChange = { onToggle() })
            .semantics {
                contentDescription = spoken
                stateDescription = state
            }
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .padding(vertical = 8.dp, horizontal = 4.dp)
                .clearAndSetSemantics {}
        ) {
            Text(
                formatShortWeekday(day.dayMillis).uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp,
                color = if (day.isRest) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
            )
            Text(formatDayOfMonth(day.dayMillis), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                when {
                    isDone -> "✓"
                    day.isRest -> stringResource(R.string.kit_off)
                    else -> stringResource(R.string.kit_pin)
                },
                style = if (isDone) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall,
                fontSize = if (isDone) 14.sp else 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (isDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun HghCadence.labelRes(): Int = when (this) {
    HghCadence.EVERY_DAY -> R.string.kit_cadence_every_day
    HghCadence.FIVE_TWO -> R.string.kit_cadence_five_two
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KitSheet(
    mode: KitSheetMode,
    onSave: (name: String, vials: Int, capacityIu: Double, doseIu: Double, cadence: HghCadence, bacWaterMl: Double) -> Unit,
    onClose: () -> Unit
) {
    val existing = (mode as? KitSheetMode.Edit)?.kit
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var vialsInput by rememberSaveable { mutableStateOf((existing?.totalVials ?: 10).toString()) }
    var capacityInput by rememberSaveable { mutableStateOf(trimNumber(existing?.vialCapacityIu ?: 10.0)) }
    var doseInput by rememberSaveable { mutableStateOf(trimNumber(existing?.dailyDoseIu ?: 2.0)) }
    var bacWaterInput by rememberSaveable { mutableStateOf(trimNumber(existing?.bacWaterMl ?: 1.0)) }
    var cadence by rememberSaveable { mutableStateOf(existing?.cadence ?: HghCadence.EVERY_DAY) }

    val vials = vialsInput.toIntOrNull()?.takeIf { it in 1..100 }
    val capacity = (parsePositive(capacityInput) as? DecimalInput.Valid)?.value
    val dose = (parsePositive(doseInput) as? DecimalInput.Valid)?.value
    val bacWater = (parsePositive(bacWaterInput) as? DecimalInput.Valid)?.value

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
                stringResource(if (existing == null) R.string.kit_new_title else R.string.kit_edit),
                style = MaterialTheme.typography.titleMedium
            )
            if (existing == null) {
                Text(
                    stringResource(R.string.kit_new_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.kit_name_optional)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(
                    value = vialsInput,
                    onValueChange = { vialsInput = it.filter(Char::isDigit) },
                    label = stringResource(R.string.kit_vial_count),
                    modifier = Modifier.weight(1f)
                )
                DecimalField(
                    value = capacityInput,
                    onValueChange = { capacityInput = it },
                    label = stringResource(R.string.kit_iu_per_vial),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DecimalField(
                    value = doseInput,
                    onValueChange = { doseInput = it },
                    label = stringResource(R.string.kit_daily_dose_field),
                    modifier = Modifier.weight(1f)
                )
                DecimalField(
                    value = bacWaterInput,
                    onValueChange = { bacWaterInput = it },
                    label = stringResource(R.string.bac_water),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HghCadence.entries.forEach {
                    FilterChip(
                        selected = cadence == it,
                        onClick = { cadence = it },
                        label = { Text(stringResource(it.labelRes()), style = MaterialTheme.typography.bodySmall) }
                    )
                }
            }
            Button(
                onClick = { onSave(name, vials!!, capacity!!, dose!!, cadence, bacWater!!) },
                enabled = vials != null && capacity != null && dose != null && bacWater != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (existing == null) R.string.kit_start else R.string.save))
            }
        }
    }
}
