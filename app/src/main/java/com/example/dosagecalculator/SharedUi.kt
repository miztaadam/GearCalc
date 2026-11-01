package com.example.dosagecalculator

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val MIN_HEIGHT_FOR_GRAPHIC_DP = 480

// ────────────────────────────────────────────────
// Messages
// ────────────────────────────────────────────────

/** Runs in the app-wide scope, so an Undo stays available after leaving the screen it came from. */
class AppMessages(private val host: SnackbarHostState, private val scope: CoroutineScope) {
    fun show(message: String) {
        scope.launch { host.showSnackbar(message) }
    }

    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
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
fun WarningText(message: String) {
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.error
    )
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
        label = { Text(label) },
        isError = error != null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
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
            singleLine = true,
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
    content: @Composable ColumnScope.() -> Unit
) {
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
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            content()
        }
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

/** Pinned under each calculator, so the answer stays in view while the inputs above it change. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResultBar(
    syringe: SyringeOption,
    reading: SyringeReading?,
    segments: List<SyringeSegment>,
    problems: List<String>,
    onLogDose: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (reading == null) {
                Text(
                    "Can't calculate yet",
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    problems.firstOrNull().orEmpty() +
                        if (problems.size > 1) " (+${problems.size - 1} more)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                val hasRoom = LocalConfiguration.current.screenHeightDp >= MIN_HEIGHT_FOR_GRAPHIC_DP
                if (hasRoom && !WindowInsets.isImeVisible) {
                    SyringeGraphic(syringe, segments)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "PULL TO",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            formatVolume(reading.exactMl, syringe),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "Nearest mark ${formatMark(reading.markMl, syringe)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = onLogDose) { Text("Log Dose") }
                }
                readingWarnings(reading, syringe).forEach { WarningText(it) }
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
    currentLasts: String? = null
) {
    val messages = LocalMessages.current
    var sheetOpen by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var confirmOverwrite by rememberSaveable { mutableStateOf(false) }

    fun save() {
        if (onSave()) {
            messages.show("Preset saved")
        } else {
            messages.show("Couldn't save that preset.")
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(onClick = { sheetOpen = true }, modifier = Modifier.weight(1f)) {
            Icon(
                Icons.Default.Bookmarks,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text("Presets (${presets.size})")
        }
        Button(onClick = { naming = true }, modifier = Modifier.weight(1f)) {
            Icon(
                Icons.Default.Save,
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize)
            )
            Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
            Text("Save Preset")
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
                    ListItem(
                        headlineContent = { Text(preset.name) },
                        supportingContent = { Text(preset.detail) },
                        trailingContent = {
                            IconButton(onClick = {
                                onDelete(preset.name)?.let { undo ->
                                    // The snackbar sits behind this sheet, so close it to show Undo.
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
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable {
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
