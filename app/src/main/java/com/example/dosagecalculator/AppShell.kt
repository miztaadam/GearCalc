package com.example.dosagecalculator

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.dosagecalculator.ui.theme.LocalGearColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val NAV_OVERDUE_LOOKBACK_DAYS = 8

private fun backupFilename(nowMillis: Long): String =
    "gearcalc-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))}.json"

enum class AppDestination(@StringRes val label: Int, val icon: ImageVector) {
    CALCULATE(R.string.nav_calculate, Icons.Outlined.Calculate),
    LOG(R.string.nav_log, Icons.Outlined.CalendarMonth),
    VIALS(R.string.nav_vials, Icons.Outlined.Science)
}

enum class CalculatorMode(@StringRes val label: Int) {
    STACK(R.string.mode_oil_stack),
    PEPTIDE(R.string.mode_peptide),
    BLEND(R.string.mode_blend)
}

/** Restores a remembered enum by name, falling back if it was renamed or never saved. */
private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
    enumValues<T>().find { it.name == name } ?: default

/** A notification asking to open the log, optionally with a form ready for [reminderId]. */
data class OpenLogRequest(val reminderId: String?)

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
            Icons.Outlined.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(32.dp)
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.lock_screen_title), style = MaterialTheme.typography.titleMedium)
            AppsByAdamByline()
        }
        Button(
            onClick = onUnlock,
            interactionSource = interaction,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.tactilePress(interaction)
        ) { Text(stringResource(R.string.unlock)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MainAppScreen(
    settings: SettingsRepository,
    isDarkMode: Boolean,
    onThemeToggle: (Boolean) -> Unit,
    lockEnabled: Boolean,
    onLockToggle: () -> Unit,
    openLogRequest: OpenLogRequest?,
    onOpenLogHandled: () -> Unit
) {
    val gear = LocalGearColors.current
    val context = LocalContext.current
    val resources = LocalResources.current
    val backup = context.appContainer.backup
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.undo)
    val messages = remember(snackbar, scope, undoLabel) { AppMessages(snackbar, scope, undoLabel) }

    val stackViewModel: StackViewModel = viewModel(factory = AppViewModelFactory)
    val peptideViewModel: PeptideViewModel = viewModel(factory = AppViewModelFactory)
    val blendViewModel: BlendViewModel = viewModel(factory = AppViewModelFactory)
    val trackerViewModel: TrackerViewModel = viewModel(factory = AppViewModelFactory)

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

    // The app reopens where it was left: the remembered tab seeds the state, and every change is saved.
    var destination by rememberSaveable {
        mutableStateOf(enumOrDefault(settings.lastDestination, AppDestination.CALCULATE))
    }
    var calculatorMode by rememberSaveable {
        mutableStateOf(enumOrDefault(settings.lastCalculator, CalculatorMode.STACK))
    }
    var logSection by rememberSaveable {
        mutableStateOf(enumOrDefault(settings.lastLogSection, LogSection.HISTORY))
    }
    LaunchedEffect(destination, calculatorMode, logSection) {
        settings.lastDestination = destination.name
        settings.lastCalculator = calculatorMode.name
        settings.lastLogSection = logSection.name
    }

    var menuExpanded by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    val isKeyboardOpen = WindowInsets.isImeVisible
    val topBarScroll = TopAppBarDefaults.enterAlwaysScrollBehavior()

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
        trackerViewModel.vialDraft = VialDraft(name, totalMlInput, trimNumber(drawMl), frequency.label)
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
                val saved = backup.exportTo(context, uri)
                messages.show(resources.getString(if (saved) R.string.backup_saved else R.string.backup_save_failed))
            }
        }
    }

    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                when (val read = backup.readFrom(context, uri)) {
                    is BackupRead.Valid -> pendingRestore = PendingRestore(
                        values = read.values,
                        summary = summarizeBackup(read.values, read.exportedAtMillis)
                    )
                    is BackupRead.Failed -> messages.show(resources.getString(read.message))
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
                                    stringResource(R.string.app_title),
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
                                imageVector = if (isDarkMode) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                contentDescription = stringResource(
                                    if (isDarkMode) R.string.switch_to_light_theme else R.string.switch_to_dark_theme
                                )
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.more_options))
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_app_lock)) },
                                    trailingIcon = {
                                        if (lockEnabled) {
                                            Icon(Icons.Outlined.Check, contentDescription = stringResource(R.string.on))
                                        }
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        if (lockEnabled || AppLock.isAvailable(context)) {
                                            onLockToggle()
                                        } else {
                                            messages.show(resources.getString(R.string.app_lock_needs_screen_lock))
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_export_backup)) },
                                    onClick = {
                                        menuExpanded = false
                                        exportBackup.launch(backupFilename(System.currentTimeMillis()))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.menu_import_backup)) },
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
                                    label = { Text(stringResource(item.label)) }
                                )
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding)
                    .imePadding()
            ) {
                val isWideScreen = maxWidth >= 600.dp
                if (isWideScreen) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f)) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                SingleChoiceSegmentedButtonRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    CalculatorMode.entries.forEachIndexed { index, mode ->
                                        SegmentedButton(
                                            selected = calculatorMode == mode,
                                            onClick = { calculatorMode = mode },
                                            shape = SegmentedButtonDefaults.itemShape(index, CalculatorMode.entries.size),
                                            label = { Text(stringResource(mode.label)) }
                                        )
                                    }
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    AnimatedContent(
                                        targetState = calculatorMode,
                                        transitionSpec = {
                                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                            GearMotion.directionalSlide(dir)
                                        },
                                        label = "CalculatorModeTransition"
                                    ) { mode ->
                                        when (mode) {
                                            CalculatorMode.STACK -> MultiCompoundStackScreen(stackViewModel, logDose, addVial)
                                            CalculatorMode.PEPTIDE -> PeptideReconstitutionScreen(peptideViewModel, logDose, addVial)
                                            CalculatorMode.BLEND -> MultiPeptideBlendScreen(blendViewModel, logDose, addVial)
                                        }
                                    }
                                }
                            }
                        }
                        VerticalDivider(modifier = Modifier.fillMaxHeight().width(1.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        Box(modifier = Modifier.weight(1f)) {
                            when (destination) {
                                AppDestination.CALCULATE, AppDestination.LOG -> LogScreen(
                                    viewModel = trackerViewModel,
                                    section = logSection,
                                    onSectionChange = { logSection = it }
                                )
                                AppDestination.VIALS -> VialTrackingScreen(trackerViewModel)
                            }
                        }
                    }
                } else {
                    AnimatedContent(
                        targetState = destination,
                        transitionSpec = {
                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                            GearMotion.directionalSlide(dir)
                        },
                        label = "DestinationTransition",
                        modifier = Modifier.fillMaxSize()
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
                                            shape = SegmentedButtonDefaults.itemShape(index, CalculatorMode.entries.size),
                                            label = { Text(stringResource(mode.label)) }
                                        )
                                    }
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    AnimatedContent(
                                        targetState = calculatorMode,
                                        transitionSpec = {
                                            val dir = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                                            GearMotion.directionalSlide(dir)
                                        },
                                        label = "CalculatorModeTransition"
                                    ) { mode ->
                                        when (mode) {
                                            CalculatorMode.STACK -> MultiCompoundStackScreen(stackViewModel, logDose, addVial)
                                            CalculatorMode.PEPTIDE -> PeptideReconstitutionScreen(peptideViewModel, logDose, addVial)
                                            CalculatorMode.BLEND -> MultiPeptideBlendScreen(blendViewModel, logDose, addVial)
                                        }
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
        }
    }

    pendingRestore?.let { restore ->
        val values = restore.values
        val summary = restore.summary
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text(stringResource(R.string.restore_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.restore_body))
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
                                    stringResource(R.string.restore_exported_on, formatDate(it)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                pluralStringResource(R.plurals.restore_presets, summary.presets, summary.presets) + "  •  " +
                                    pluralStringResource(R.plurals.restore_log_entries, summary.logEntries, summary.logEntries),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                pluralStringResource(R.plurals.restore_vials, summary.vials, summary.vials) + "  •  " +
                                    pluralStringResource(R.plurals.restore_reminders, summary.reminders, summary.reminders),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val previous = backup.currentValues()
                        val restored = backup.replaceAll(values)
                        reloadAll()
                        pendingRestore = null
                        if (restored) {
                            var undone = false
                            messages.offerUndo(resources.getString(R.string.backup_restored)) {
                                if (undone) return@offerUndo
                                undone = true
                                scope.launch {
                                    backup.replaceAll(previous)
                                    reloadAll()
                                }
                            }
                        } else {
                            messages.show(resources.getString(R.string.backup_restore_failed))
                        }
                    }
                }) {
                    Text(stringResource(R.string.replace))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

/** A backup read from disk, held with its counts until the user confirms the restore. */
private data class PendingRestore(
    val values: Map<String, String>,
    val summary: BackupSummary
)

private data class OnboardingPage(@StringRes val title: Int, @StringRes val body: Int, val icon: ImageVector)

private val ONBOARDING_PAGES = listOf(
    OnboardingPage(R.string.onboarding_marks_title, R.string.onboarding_marks_body, Icons.Outlined.Science),
    OnboardingPage(R.string.onboarding_rounding_title, R.string.onboarding_rounding_body, Icons.Outlined.Check),
    OnboardingPage(R.string.onboarding_log_title, R.string.onboarding_log_body, Icons.Outlined.CalendarMonth)
)

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { ONBOARDING_PAGES.size })
    val scope = rememberCoroutineScope()
    val lastPage = ONBOARDING_PAGES.lastIndex

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
    ) {
        HorizontalPager(state = pagerState, modifier = Modifier.weight(1f)) { page ->
            val content = ONBOARDING_PAGES[page]
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
            ) {
                Icon(content.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
                Text(stringResource(content.title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(
                    stringResource(content.body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(ONBOARDING_PAGES.size) { i ->
                Box(
                    modifier = Modifier
                        .size(if (pagerState.currentPage == i) 10.dp else 6.dp)
                        .clip(CircleShape)
                        .background(
                            if (pagerState.currentPage == i) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                )
            }
        }
        Button(
            onClick = {
                if (pagerState.currentPage < lastPage) {
                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                } else {
                    onFinish()
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(if (pagerState.currentPage < lastPage) R.string.next else R.string.get_started))
        }
        if (pagerState.currentPage > 0) {
            TextButton(onClick = { scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) } }) {
                Text(stringResource(R.string.back))
            }
        }
    }
}
