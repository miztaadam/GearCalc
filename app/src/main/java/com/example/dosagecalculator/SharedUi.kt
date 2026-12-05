package com.example.dosagecalculator

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dosagecalculator.ui.theme.LocalGearColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private const val MIN_HEIGHT_FOR_GRAPHIC_DP = 460

// ────────────────────────────────────────────────
// Brand Mark
// ────────────────────────────────────────────────

@Composable
fun GearLogoMark(modifier: Modifier = Modifier.size(28.dp)) {
    val ink = MaterialTheme.colorScheme.onSurface
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier = modifier) {
        val sx = size.width / 32f
        val sy = size.height / 32f
        rotate(degrees = -45f, pivot = Offset(size.width / 2f, size.height / 2f)) {
            drawRoundRect(
                color = accent,
                topLeft = Offset(8f * sx, 13.5f * sy),
                size = Size(8f * sx, 5f * sy),
                cornerRadius = CornerRadius(1f * sx, 1f * sy)
            )
            drawRoundRect(
                color = ink,
                topLeft = Offset(6.5f * sx, 12f * sy),
                size = Size(16f * sx, 8f * sy),
                cornerRadius = CornerRadius(2f * sx, 2f * sy),
                style = Stroke(width = 1.6f * sx)
            )
            drawLine(
                color = ink,
                start = Offset(1.5f * sx, 16f * sy),
                end = Offset(6.5f * sx, 16f * sy),
                strokeWidth = 1.6f * sx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = ink,
                start = Offset(22.5f * sx, 16f * sy),
                end = Offset(28.5f * sx, 16f * sy),
                strokeWidth = 1.6f * sx,
                cap = StrokeCap.Round
            )
            drawLine(
                color = ink,
                start = Offset(28.5f * sx, 12.5f * sy),
                end = Offset(28.5f * sx, 19.5f * sy),
                strokeWidth = 1.6f * sx,
                cap = StrokeCap.Round
            )
        }
    }
}

// ────────────────────────────────────────────────
// Messages
// ────────────────────────────────────────────────

/** Runs in the app-wide scope, so an Undo stays available after leaving the screen it came from. */
class AppMessages(private val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(message: String) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            host.showSnackbar(message)
        }
    }

    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(
                message = message,
                actionLabel = "Undo",
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}

val LocalMessages = staticCompositionLocalOf<AppMessages> {
    error("No AppMessages provided")
}

@Composable
fun WarningText(
    message: String,
    severity: WarningSeverity? = null,
    modifier: Modifier = Modifier
) {
    val gear = LocalGearColors.current
    val resolved = severity ?: classifyWarning(message)
    val ink = if (resolved == WarningSeverity.CRITICAL) MaterialTheme.colorScheme.error else gear.warn
    val icon = if (resolved == WarningSeverity.CRITICAL) Icons.Default.WarningAmber else Icons.Default.Info
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(ink.copy(alpha = 0.12f))
            .border(1.dp, ink.copy(alpha = 0.32f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = ink,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp)
        )
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
fun StatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

// ────────────────────────────────────────────────
// Inputs
// ────────────────────────────────────────────────

/**
 * Bad input gets a red outline and the reason goes in the result bar, so errors never shift the
 * layout. Turn off [flagEmpty] for optional fields, or forms that start out blank.
 */
@Composable
fun DecimalField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    flagEmpty: Boolean = true
) {
    val error = fieldError(value)?.takeIf { flagEmpty || value.isNotEmpty() }
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(sanitizeDecimalInput(it)) },
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        isError = error != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.semantics { if (error != null) error(error) }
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
    modifier: Modifier = Modifier,
    selectedLabel: (T) -> String = optionLabel
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier
    ) {
        OutlinedTextField(
            value = selectedLabel(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = true)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerAlert(initialMillis: Long, onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = localDayToUtcMillis(initialMillis)
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onConfirm(utcDayToLocalMillis(it)) }
                onDismiss()
            }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerAlert(
    initialHour: Int,
    initialMinute: Int,
    onConfirm: (hour: Int, minute: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val state = rememberTimePickerState(initialHour = initialHour, initialMinute = initialMinute)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                onConfirm(state.hour, state.minute)
                onDismiss()
            }) {
                Text("OK")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        text = { TimePicker(state = state) }
    )
}

// ────────────────────────────────────────────────
// Layout
// ────────────────────────────────────────────────

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    accentStripColor: Color? = null,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val gear = LocalGearColors.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, gear.hairline)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            if (accentStripColor != null) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .padding(vertical = 14.dp)
                        .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                        .background(accentStripColor)
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    headerAction?.invoke()
                }
                content()
            }
        }
    }
}

@Composable
fun EmptyStateCard(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    visual: @Composable () -> Unit,
    actions: @Composable () -> Unit = {}
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier.padding(bottom = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            visual()
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        actions()
    }
}

@Composable
fun EmptyMessage(message: String, modifier: Modifier = Modifier) {
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(16.dp)
    )
}

fun formatDate(millis: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(millis))

fun formatTime(millis: Long): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))

// ────────────────────────────────────────────────
// Result bar
// ────────────────────────────────────────────────

/** Pinned clinical instrument bar under each calculator, keeping the answer & syringe live in view. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResultBar(
    syringe: SyringeOption,
    reading: SyringeReading?,
    segments: List<SyringeSegment>,
    problems: List<String>,
    onLogDose: () -> Unit,
    warnings: List<String>? = null,
    onSelectSyringe: ((SyringeOption) -> Unit)? = null
) {
    val gear = LocalGearColors.current
    val logInteraction = remember { MutableInteractionSource() }
    val activeWarnings = if (reading == null) emptyList() else (warnings ?: readingWarnings(reading, syringe))
    val recommended = if (reading != null && onSelectSyringe != null) {
        recommendSyringe(reading.exactMl, syringe)
    } else {
        null
    }

    Surface(
        color = gear.surfaceElevated,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        border = BorderStroke(1.dp, gear.hairline),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val hasRoom = LocalConfiguration.current.screenHeightDp >= MIN_HEIGHT_FOR_GRAPHIC_DP
            val showGraphic = hasRoom && !WindowInsets.isImeVisible

            if (reading == null) {
                if (showGraphic) {
                    SyringeGraphic(
                        syringe = syringe,
                        segments = emptyList(),
                        compact = true
                    )
                }
                Text(
                    "Can't calculate yet",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
                val summary = problems.take(2).joinToString("  •  ") +
                    if (problems.size > 2) " (+${problems.size - 2} more)" else ""
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                if (showGraphic) {
                    SyringeGraphic(
                        syringe = syringe,
                        segments = segments,
                        markMl = reading.markMl,
                        compact = true
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val readoutColor = if (reading.overCapacity) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (syringe.isU100) {
                                    String.format(Locale.US, "%.1f", reading.exactMl * 100.0)
                                } else {
                                    String.format(Locale.US, "%.3f", reading.exactMl)
                                },
                                fontSize = 28.sp,
                                lineHeight = 30.sp,
                                fontWeight = FontWeight.Bold,
                                color = readoutColor,
                                style = MaterialTheme.typography.displaySmall
                            )
                            Text(
                                text = if (syringe.isU100) "u" else "mL",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = readoutColor,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                            if (syringe.isU100) {
                                Text(
                                    text = String.format(Locale.US, "%.3f mL", reading.exactMl),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                                )
                            }
                        }
                        Text(
                            text = "▼ Nearest mark ${formatMark(reading.markMl, syringe)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = onLogDose,
                        interactionSource = logInteraction,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 44.dp)
                            .tactilePress(logInteraction)
                    ) {
                        Text("Log Dose", fontWeight = FontWeight.SemiBold)
                    }
                }
                activeWarnings.forEach { WarningText(it) }
                if (recommended != null && onSelectSyringe != null) {
                    val switchInteraction = remember { MutableInteractionSource() }
                    OutlinedButton(
                        onClick = { onSelectSyringe(recommended) },
                        interactionSource = switchInteraction,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactilePress(switchInteraction)
                    ) {
                        Icon(
                            Icons.Default.SwapHoriz,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Switch to ${recommended.label}")
                    }
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// Presets
// ────────────────────────────────────────────────

data class PresetRow(val name: String, val detail: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PresetButton(
    title: String,
    nameLabel: String,
    presets: List<PresetRow>,
    unreadable: Int,
    nameInput: String,
    onNameChange: (String) -> Unit,
    onSave: () -> Boolean,
    onLoad: (String) -> Unit,
    onDelete: (String) -> (() -> Unit)?,
    currentLasts: String? = null,
    activePreset: String? = null
) {
    val messages = LocalMessages.current
    var sheetOpen by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var confirmOverwrite by rememberSaveable { mutableStateOf(false) }
    val loadInteraction = remember { MutableInteractionSource() }
    val saveInteraction = remember { MutableInteractionSource() }

    fun save() {
        if (onSave()) {
            messages.show("Preset saved")
        } else {
            messages.show("Couldn't save that preset.")
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { sheetOpen = true },
                interactionSource = loadInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .tactilePress(loadInteraction)
            ) {
                Icon(
                    Icons.Default.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text("Presets (${presets.size})")
            }
            OutlinedButton(
                onClick = { naming = true },
                interactionSource = saveInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .tactilePress(saveInteraction)
            ) {
                Icon(
                    Icons.Default.Save,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text("Save Preset")
            }
        }

        if (!activePreset.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.Bookmarks,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Loaded: $activePreset",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (sheetOpen) {
        ModalBottomSheet(
            onDismissRequest = { sheetOpen = false },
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
                Text(title, style = MaterialTheme.typography.titleMedium)

                if (unreadable > 0) {
                    WarningText("$unreadable saved preset(s) couldn't be read and were skipped.")
                }

                if (presets.isEmpty()) {
                    Text(
                        "Nothing saved yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                presets.forEach { preset ->
                    val isActive = preset.name.equals(activePreset, ignoreCase = true)
                    ListItem(
                        headlineContent = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(preset.name, fontWeight = FontWeight.SemiBold)
                                if (isActive) {
                                    StatusPill(
                                        text = "Active",
                                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        contentColor = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        },
                        supportingContent = { Text(preset.detail) },
                        trailingContent = {
                            IconButton(onClick = {
                                onDelete(preset.name)?.let { undo ->
                                    sheetOpen = false
                                    messages.offerUndo("${preset.name} deleted", undo)
                                }
                            }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete ${preset.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        },
                        colors = ListItemDefaults.colors(
                            containerColor = if (isActive) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            } else {
                                Color.Transparent
                            }
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                onLoad(preset.name)
                                sheetOpen = false
                            }
                    )
                }
            }
        }
    }

    if (naming) {
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) { focusRequester.requestFocus() }

        fun cancelNaming() {
            naming = false
            onNameChange("")
        }

        AlertDialog(
            onDismissRequest = ::cancelNaming,
            title = { Text("Save Preset") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = onNameChange,
                        label = { Text(nameLabel) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                    )
                    currentLasts?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        naming = false
                        val name = nameInput.trim()
                        if (presets.any { it.name.equals(name, ignoreCase = true) }) {
                            confirmOverwrite = true
                        } else {
                            save()
                        }
                    },
                    enabled = nameInput.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = ::cancelNaming) { Text("Cancel") }
            }
        )
    }

    if (confirmOverwrite) {
        fun backToNaming() {
            confirmOverwrite = false
            naming = true
        }

        AlertDialog(
            onDismissRequest = ::backToNaming,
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
                TextButton(onClick = ::backToNaming) { Text("Cancel") }
            }
        )
    }
}
