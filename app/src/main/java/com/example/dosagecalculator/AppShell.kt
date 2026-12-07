package com.example.dosagecalculator

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.LocalGearColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val NAV_OVERDUE_LOOKBACK_DAYS = 8

enum class AppDestination(val label: String, val icon: ImageVector) {
    CALCULATE("Calculate", Icons.Default.Calculate),
    LOG("Log", Icons.Default.CalendarMonth),
    VIALS("Vials", Icons.Default.Science)
}

enum class CalculatorMode(val label: String) {
    STACK("Oil Stack"),
    PEPTIDE("Peptide"),
    BLEND("Blend")
}

/** A notification asking to open the log, optionally with a form ready for [reminderId]. */
data class OpenLogRequest(val reminderId: String?)

private data class PendingRestore(
    val values: Map<String, String>,
    val summary: BackupSummary
)

private fun backupFilename(nowMillis: Long): String =
    "gearcalc-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))}.json"

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    LaunchedEffect(Unit) { onUnlock() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        AppsByAdamMark(size = 56.dp)
        Icon(
            Icons.Default.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp)
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("GearCalc is locked", style = MaterialTheme.typography.titleMedium)
            AppsByAdamByline()
        }
        Button(
            onClick = onUnlock,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.tactilePress(interaction)
        ) {
            Text("Unlock")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainAppScreen(
    isDarkMode: Boolean,
    onThemeToggle: (Boolean) -> Unit,
    lockEnabled: Boolean,
    onLockToggle: () -> Unit,
    openLogRequest: OpenLogRequest?,
    onOpenLogHandled: () -> Unit
) {
    val gear = LocalGearColors.current
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val messages = remember(snackbar, scope) { AppMessages(snackbar, scope) }

    val stackViewModel: StackViewModel = viewModel()
    val peptideViewModel: PeptideViewModel = viewModel()
    val blendViewModel: BlendViewModel = viewModel()
    val trackerViewModel: TrackerViewModel = viewModel()

    var destination by rememberSaveable { mutableStateOf(AppDestination.CALCULATE) }
    var calculatorMode by rememberSaveable { mutableStateOf(CalculatorMode.STACK) }
    var logSection by rememberSaveable { mutableStateOf(LogSection.HISTORY) }
    var menuExpanded by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    val isKeyboardOpen = WindowInsets.isImeVisible
    val topBarScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()

    // Live nav status badges: due doses (Log) and low/expired vials (Vials).
    val now = System.currentTimeMillis()
    val dueCount = remember(trackerViewModel.reminders, trackerViewModel.entries, now / 60_000L) {
        val today = startOfDay(now)
        trackerViewModel.reminders
            .filter { it.enabled }
            .flatMap {
                scheduledDoses(
                    it,
                    trackerViewModel.entries,
                    addDays(today, -NAV_OVERDUE_LOOKBACK_DAYS),
                    addDays(today, 1),
                    now
                )
            }
            .count { it.status == DoseStatus.DUE }
    }
    val vialAlertCount = remember(trackerViewModel.vials, trackerViewModel.reminders, trackerViewModel.entries, now / 60_000L) {
        trackerViewModel.vials.count { vial ->
            vial.isPastDiscard(now) || trackerViewModel.forecast(vial)?.isLow == true
        }
    }

    // A screen too short to scroll couldn't bring a hidden top bar back, and the menu lives there.
    LaunchedEffect(destination, calculatorMode, logSection) {
        topBarScroll.state.heightOffset = 0f
    }

    LaunchedEffect(stackViewModel.savedPresets) {
        trackerViewModel.syncPresets(stackViewModel.savedPresets)
    }

    LaunchedEffect(openLogRequest) {
        val request = openLogRequest ?: return@LaunchedEffect
        destination = AppDestination.LOG
        logSection = LogSection.HISTORY
        request.reminderId?.let(trackerViewModel::startDraftForReminder)
        onOpenLogHandled()
    }

    val logDose: LogDoseAction = { request ->
        trackerViewModel.startDraft(
            compound = request.compound,
            doseAmount = request.doseAmount,
            doseUnit = request.doseUnit,
            volumeMl = request.volumeMl,
            vialName = request.vialName,
            vialDraws = request.vialDraws
        )
        logSection = LogSection.HISTORY
        destination = AppDestination.LOG
    }

    val addVial: AddVialAction = { name, totalMlInput, drawMl, frequency ->
        trackerViewModel.vialDraft = VialDraft(
            name,
            totalMlInput,
            trimNumber(drawMl),
            frequency.label
        )
        destination = AppDestination.VIALS
    }

    fun reloadAll() {
        stackViewModel.reload()
        peptideViewModel.reload()
        blendViewModel.reload()
        trackerViewModel.reload()
    }

    val exportBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val saved = BackupManager.exportTo(context, uri)
                messages.show(if (saved) "Backup saved" else "Couldn't save the backup.")
            }
        }
    }

    val importBackup = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                when (val read = BackupManager.readFrom(context, uri)) {
                    is BackupRead.Valid -> pendingRestore = PendingRestore(
                        values = read.values,
                        summary = summarizeBackup(read.values, read.exportedAtMillis)
                    )
                    is BackupRead.Failed -> messages.show(read.message)
                }
            }
        }
    }

    CompositionLocalProvider(LocalMessages provides messages) {
        Scaffold(
            modifier = Modifier.nestedScroll(topBarScroll.nestedScrollConnection),
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            AppsByAdamMark(size = 34.dp)
                            Column {
                                Text(
                                    "GearCalc",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    lineHeight = 22.sp
                                )
                                AppsByAdamByline()
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { onThemeToggle(!isDarkMode) }) {
                            Icon(
                                imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = if (isDarkMode) "Switch to light theme" else "Switch to dark theme"
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "More Options")
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("App Lock") },
                                    trailingIcon = {
                                        if (lockEnabled) {
                                            Icon(Icons.Default.Check, contentDescription = "On")
                                        }
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        if (lockEnabled || AppLock.isAvailable(context)) {
                                            onLockToggle()
                                        } else {
                                            messages.show("Set up a screen lock on this device first.")
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export Backup") },
                                    onClick = {
                                        menuExpanded = false
                                        exportBackup.launch(backupFilename(System.currentTimeMillis()))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Import Backup") },
                                    onClick = {
                                        menuExpanded = false
                                        importBackup.launch(arrayOf("application/json"))
                                    }
                                )
                            }
                        }
                    },
                    expandedHeight = 56.dp,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    scrollBehavior = topBarScroll
                )
            },
            bottomBar = {
                if (!isKeyboardOpen) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, gear.hairline)
                    ) {
                        ShortNavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            AppDestination.entries.forEach { item ->
                                val badge = when (item) {
                                    AppDestination.LOG -> dueCount
                                    AppDestination.VIALS -> vialAlertCount
                                    AppDestination.CALCULATE -> 0
                                }
                                ShortNavigationBarItem(
                                    selected = destination == item,
                                    onClick = { destination = item },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (badge > 0) {
                                                    Badge(
                                                        containerColor = gear.due,
                                                        contentColor = gear.onDue
                                                    ) {
                                                        Text(
                                                            if (badge > 9) "9+" else "$badge",
                                                            fontSize = 10.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        ) {
                                            Icon(item.icon, contentDescription = null)
                                        }
                                    },
                                    label = { Text(item.label) }
                                )
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            AnimatedContent(
                targetState = destination,
                transitionSpec = {
                    val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                    GearMotion.directionalSlide(dir)
                },
                label = "DestinationTransition",
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) { current ->
                when (current) {
                    AppDestination.CALCULATE -> Column(modifier = Modifier.fillMaxSize()) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            CalculatorMode.entries.forEachIndexed { index, mode ->
                                SegmentedButton(
                                    selected = calculatorMode == mode,
                                    onClick = { calculatorMode = mode },
                                    shape = SegmentedButtonDefaults.itemShape(
                                        index,
                                        CalculatorMode.entries.size
                                    ),
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        AnimatedContent(
                            targetState = calculatorMode,
                            transitionSpec = {
                                val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                GearMotion.directionalSlide(dir)
                            },
                            label = "CalculatorModeTransition",
                            modifier = Modifier.weight(1f)
                        ) { activeMode ->
                            when (activeMode) {
                                CalculatorMode.STACK -> MultiCompoundStackScreen(stackViewModel, logDose, addVial)
                                CalculatorMode.PEPTIDE -> PeptideReconstitutionScreen(peptideViewModel, logDose, addVial)
                                CalculatorMode.BLEND -> MultiPeptideBlendScreen(blendViewModel, logDose, addVial)
                            }
                        }
                    }
                    AppDestination.LOG -> LogScreen(
                        viewModel = trackerViewModel,
                        section = logSection,
                        onSectionChange = { logSection = it }
                    )
                    AppDestination.VIALS -> VialTrackingScreen(trackerViewModel)
                }
            }
        }
    }

    pendingRestore?.let { restore ->
        val summary = restore.summary
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Replace all data?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This replaces your presets, log, vials and reminders with the backup.")
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, gear.hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            summary.exportedAtMillis?.let {
                                Text(
                                    "Exported ${formatDate(it)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                "${summary.presets} presets  •  ${summary.logEntries} log entries",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "${summary.vials} vials  •  ${summary.reminders} reminders",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val previous = BackupManager.currentValues(context)
                    BackupManager.replaceAll(context, restore.values)
                    reloadAll()
                    pendingRestore = null
                    var undone = false
                    messages.offerUndo("Backup restored") {
                        if (undone) return@offerUndo
                        undone = true
                        BackupManager.replaceAll(context, previous)
                        reloadAll()
                    }
                }) {
                    Text("Replace")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text("Cancel") }
            }
        )
    }
}
