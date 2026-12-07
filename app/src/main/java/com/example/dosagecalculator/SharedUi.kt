package com.example.dosagecalculator

import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import com.example.dosagecalculator.ui.theme.AbaSteel
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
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
import kotlin.math.abs

private const val MIN_HEIGHT_FOR_GRAPHIC_DP = 460

// ────────────────────────────────────────────────
// Brand Mark
// ────────────────────────────────────────────────

/** AppsbyAdam tag mark (res/drawable/aba_mark.xml, shared with the launcher icon and widget). */
@Composable
fun AppsByAdamMark(modifier: Modifier = Modifier, size: Dp = 32.dp) {
    Image(
        painter = painterResource(R.drawable.aba_mark),
        contentDescription = null,
        modifier = modifier.size(size)
    )
}

/** "by AppsbyAdam" maker byline, styled like the web header. */
@Composable
fun AppsByAdamByline(modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onSurface
    val description = stringResource(R.string.byline_description)
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Normal)) {
                append("by ")
            }
            withStyle(SpanStyle(color = ink)) { append("Apps") }
            withStyle(SpanStyle(color = AbaSteel)) { append("by") }
            withStyle(SpanStyle(color = ink)) { append("Adam") }
        },
        fontSize = 13.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = (-0.2).sp,
        maxLines = 1,
        modifier = modifier.semantics { contentDescription = description }
    )
}

// ────────────────────────────────────────────────
// Messages
// ────────────────────────────────────────────────

/** Runs in the app-wide scope, so an Undo stays available after leaving the screen it came from. */
class AppMessages(
    private val host: SnackbarHostState,
    private val scope: CoroutineScope,
    private val undoLabel: String
) {
    fun show(message: String) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            host.showSnackbar(message)
        }
    }

    fun offerUndo(message: String, undo: () -> Unit) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(message = message, actionLabel = undoLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}

val LocalMessages = staticCompositionLocalOf<AppMessages> { error("No AppMessages provided") }

@Composable
fun WarningText(
    message: String,
    severity: WarningSeverity? = null,
    modifier: Modifier = Modifier
) {
    val gear = LocalGearColors.current
    val resolved = severity ?: classifyWarning(message)
    val ink = if (resolved == WarningSeverity.CRITICAL) MaterialTheme.colorScheme.error else gear.warn
    val icon = if (resolved == WarningSeverity.CRITICAL) Icons.Outlined.WarningAmber else Icons.Outlined.Info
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
            message,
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
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }, modifier = modifier) {
        OutlinedTextField(
            value = selectedLabel(selected),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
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

/** Syringe size plus the spacing of the marks printed on it. */
@Composable
fun SyringePicker(
    syringe: SyringeOption,
    options: List<SyringeOption>,
    onSelect: (SyringeOption) -> Unit,
    onMarkSpacingChange: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OptionDropdown(
            label = stringResource(R.string.syringe),
            selected = syringe,
            options = options,
            optionLabel = { it.label },
            onSelect = onSelect,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.marks_every),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            markSpacingOptions(syringe).forEach { spacing ->
                FilterChip(
                    selected = abs(syringe.markMl - spacing) < 1e-9,
                    onClick = { onMarkSpacingChange(spacing) },
                    label = { Text(markSpacingLabel(syringe, spacing)) },
                    shape = RoundedCornerShape(10.dp)
                )
            }
        }
        Text(
            stringResource(R.string.marks_assumption, markSpacingLabel(syringe, syringe.markMl)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickerAlert(initialMillis: Long, onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    val state = rememberDatePickerState(initialSelectedDateMillis = localDayToUtcMillis(initialMillis))
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onConfirm(utcDayToLocalMillis(it)) }
                onDismiss()
            }) {
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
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
                Text(stringResource(R.string.ok))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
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
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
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
                        title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.semantics { heading() }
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
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(modifier = Modifier.padding(bottom = 4.dp), contentAlignment = Alignment.Center) {
            visual()
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        actions()
    }
}

@Composable
fun EmptyMessage(
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                modifier = Modifier.size(40.dp)
            )
        }
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

// ────────────────────────────────────────────────
// Result bar
// ────────────────────────────────────────────────

/** Pinned clinical instrument bar under each calculator, keeping answer & syringe live in view. */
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
    } else null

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
            val windowHeightDp = with(LocalDensity.current) {
                LocalWindowInfo.current.containerSize.height.toDp().value
            }
            val showGraphic = windowHeightDp >= MIN_HEIGHT_FOR_GRAPHIC_DP

            if (reading == null) {
                if (showGraphic) {
                    SyringeGraphic(syringe = syringe, segments = emptyList(), compact = true)
                }
                Text(
                    stringResource(R.string.cannot_calculate),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
                val first = problems.firstOrNull().orEmpty()
                Text(
                    if (problems.size > 1) {
                        pluralStringResource(R.plurals.problems_more, problems.size - 1, first, problems.size - 1)
                    } else {
                        first
                    },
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
                        AnimatedContent(
                            targetState = reading.exactMl,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(130)) },
                            label = "resultVolume"
                        ) { exactMl ->
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = if (syringe.isU100) {
                                        formatUnits(exactMl * 100.0)
                                    } else {
                                        trimNumber(exactMl)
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
                                        text = "${trimNumber(exactMl)} mL",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            "▼ ${formatMark(reading.markMl, syringe)}  •  ${roundingLabel(reading, syringe)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (reading.direction == Rounding.Up) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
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
                        Text(stringResource(R.string.log_dose), fontWeight = FontWeight.SemiBold)
                    }
                }
                // The bar is pinned over the form, so keep it short: critical warnings keep their full
                // card, while advisory ones and the syringe suggestion share one slim row.
                val (critical, advisory) = activeWarnings.partition {
                    classifyWarning(it) == WarningSeverity.CRITICAL
                }
                critical.forEach { WarningText(it, WarningSeverity.CRITICAL) }
                val suggestion = if (recommended != null && onSelectSyringe != null) recommended else null
                if (advisory.isNotEmpty() || suggestion != null) {
                    ResultNotesRow(
                        advisory = advisory,
                        suggestion = suggestion,
                        onSelectSyringe = { onSelectSyringe?.invoke(it) }
                    )
                }
            }
        }
    }
}

/** One slim row under the reading: advisory warnings inline, plus a compact syringe-switch chip. */
@Composable
private fun ResultNotesRow(
    advisory: List<String>,
    suggestion: SyringeOption?,
    onSelectSyringe: (SyringeOption) -> Unit
) {
    val ink = LocalGearColors.current.warn
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (advisory.isNotEmpty()) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(15.dp)
            )
            Text(
                advisory.joinToString("  ·  "),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } else {
            Spacer(modifier = Modifier.weight(1f))
        }
        if (suggestion != null) {
            val switchInteraction = remember { MutableInteractionSource() }
            val switchLabel = "Switch to ${suggestion.label}"
            OutlinedButton(
                onClick = { onSelectSyringe(suggestion) },
                interactionSource = switchInteraction,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 36.dp)
                    .widthIn(max = 200.dp)
                    .tactilePress(switchInteraction)
                    .semantics { contentDescription = switchLabel }
            ) {
                Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    suggestion.label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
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
    val resources = LocalResources.current
    var sheetOpen by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var confirmOverwrite by rememberSaveable { mutableStateOf(false) }
    val loadInteraction = remember { MutableInteractionSource() }
    val saveInteraction = remember { MutableInteractionSource() }

    fun save() {
        messages.show(resources.getString(if (onSave()) R.string.preset_saved else R.string.preset_save_failed))
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { sheetOpen = true },
                interactionSource = loadInteraction,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .tactilePress(loadInteraction)
            ) {
                Icon(
                    Icons.Outlined.Bookmarks,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.presets_count, presets.size))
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
                    Icons.Outlined.Save,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(ButtonDefaults.IconSize)
                )
                Spacer(modifier = Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.save_preset))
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
                        Icons.Outlined.Bookmarks,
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
                    WarningText(pluralStringResource(R.plurals.unreadable_presets, unreadable, unreadable))
                }

                if (presets.isEmpty()) {
                    Text(
                        stringResource(R.string.nothing_saved),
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
                                    messages.offerUndo(resources.getString(R.string.item_deleted, preset.name), undo)
                                }
                            }) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.delete_item, preset.name),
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
            title = { Text(stringResource(R.string.save_preset)) },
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
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        naming = false
                        val name = nameInput.trim()
                        if (presets.any { it.name.equals(name, ignoreCase = true) }) confirmOverwrite = true else save()
                    },
                    enabled = nameInput.isNotBlank()
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = { TextButton(onClick = ::cancelNaming) { Text(stringResource(R.string.cancel)) } }
        )
    }

    if (confirmOverwrite) {
        fun backToNaming() {
            confirmOverwrite = false
            naming = true
        }

        AlertDialog(
            onDismissRequest = ::backToNaming,
            title = { Text(stringResource(R.string.replace_preset_title)) },
            text = { Text(stringResource(R.string.replace_preset_body, nameInput.trim())) },
            confirmButton = {
                TextButton(onClick = {
                    confirmOverwrite = false
                    save()
                }) {
                    Text(stringResource(R.string.replace))
                }
            },
            dismissButton = { TextButton(onClick = ::backToNaming) { Text(stringResource(R.string.cancel)) } }
        )
    }
}
