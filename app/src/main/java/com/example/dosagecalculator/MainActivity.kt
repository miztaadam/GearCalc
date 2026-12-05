package com.example.dosagecalculator

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.AndroidViewModel
import com.example.dosagecalculator.ui.theme.DosagecalculatorTheme
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import android.graphics.Color as AndroidColor

// ────────────────────────────────────────────────
// Models
// ────────────────────────────────────────────────

class CompoundState(
    initialName: String,
    initialConc: String,
    initialWeeklyDose: String,
    initialVialMl: String,
    val color: Color
) {
    var name by mutableStateOf(initialName)
    var concInput by mutableStateOf(initialConc)
    var weeklyDoseInput by mutableStateOf(initialWeeklyDose)
    var vialMlInput by mutableStateOf(initialVialMl)
}

class BlendPeptideState(initialName: String, initialMg: String, val color: Color) {
    var name by mutableStateOf(initialName)
    var mgInput by mutableStateOf(initialMg)
}

data class SavedCycleDto(
    val cycleName: String,
    val syringeLabel: String,
    val frequencyLabel: String,
    val lengthWeeks: String,
    val compounds: List<CompoundDataDto>
)

data class BlendPeptideDto(val name: String, val mg: String)

data class SavedBlendDto(
    val presetName: String,
    val bacWater: String,
    val targetDose: String,
    val primaryIndex: Int,
    val frequencyLabel: String,
    val syringeLabel: String,
    val peptides: List<BlendPeptideDto>
)

data class SavedPeptideDto(
    val presetName: String,
    val name: String,
    val vial: String,
    val bac: String,
    val dose: String,
    val syringeLabel: String,
    val frequencyLabel: String
)

data class CompoundDataDto(val name: String, val conc: String, val dose: String, val vialMl: String)

data class StackSettings(val syringeLabel: String, val frequencyLabel: String, val lengthWeeks: String)

private val PALETTE = listOf(
    Color(0xFFECE9E2), Color(0xFFB9A9D9), Color(0xFFA8C4A0),
    Color(0xFFD9B872), Color(0xFFD79AAE)
)

// ────────────────────────────────────────────────
// ViewModel for Oil Stack
// ────────────────────────────────────────────────

class StackViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    val palette = PALETTE
    val syringeOptions = SYRINGE_OPTIONS
    val frequencies = FREQUENCY_OPTIONS

    var compounds = mutableStateListOf<CompoundState>()
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
    var cycleWeeksInput by mutableStateOf("12")

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedCycleDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<StackResult>
        get() = calculateStack(
            compounds.map {
                CompoundInput(it.name, it.concInput, it.weeklyDoseInput, it.vialMlInput)
            },
            selectedSyringe,
            selectedFrequency,
            cycleWeeksInput
        )

    init {
        reload()
    }

    fun reload() {
        compounds.clear()
        compounds.addAll(StorageHelper.loadActiveStack(app, palette))
        val settings = StorageHelper.loadStackSettings(app)
        selectedSyringe = syringeOptions.find { it.label == settings?.syringeLabel } ?: DEFAULT_SYRINGE
        selectedFrequency = frequencies.find { it.label == settings?.frequencyLabel } ?: DEFAULT_FREQUENCY
        cycleWeeksInput = settings?.lengthWeeks ?: "12"
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadSavedCycles(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    fun saveActive() {
        activePreset = null
        StorageHelper.saveActiveStack(app, compounds)
    }

    fun saveSettings() {
        activePreset = null
        StorageHelper.saveStackSettings(
            app,
            StackSettings(selectedSyringe.label, selectedFrequency.label, cycleWeeksInput)
        )
    }

    fun addCompound() {
        val nextIndex = compounds.size
        compounds.add(
            CompoundState(
                "Compound ${nextIndex + 1}",
                "200",
                "150",
                "10",
                palette[nextIndex % palette.size]
            )
        )
        saveActive()
    }

    fun removeCompound(index: Int) {
        if (compounds.size > 1) {
            compounds.removeAt(index)
            recolorCompounds()
            saveActive()
        }
    }

    fun moveCompound(index: Int, delta: Int) {
        val target = index + delta
        if (index !in compounds.indices || target !in compounds.indices) return
        val moved = compounds.removeAt(index)
        compounds.add(target, moved)
        recolorCompounds()
        saveActive()
    }

    private fun recolorCompounds() {
        val rebuilt = compounds.mapIndexed { idx, c ->
            CompoundState(c.name, c.concInput, c.weeklyDoseInput, c.vialMlInput, palette[idx % palette.size])
        }
        compounds.clear()
        compounds.addAll(rebuilt)
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = StorageHelper.saveCyclePreset(
            app,
            name,
            compounds,
            selectedSyringe.label,
            selectedFrequency.label,
            cycleWeeksInput
        )
        refreshPresets()
        if (saved) {
            presetNameInput = ""
            activePreset = name
        }
        return saved
    }

    fun loadPreset(cycleName: String) {
        val preset = savedPresets.firstOrNull { it.cycleName == cycleName } ?: return
        compounds.clear()
        preset.compounds.forEachIndexed { idx, dto ->
            compounds.add(
                CompoundState(
                    dto.name,
                    dto.conc,
                    dto.dose,
                    dto.vialMl,
                    palette[idx % palette.size]
                )
            )
        }
        StorageHelper.saveActiveStack(app, compounds)

        syringeOptions.find { it.label == preset.syringeLabel }?.let { selectedSyringe = it }
        frequencies.find { it.label == preset.frequencyLabel }?.let { selectedFrequency = it }
        if (preset.lengthWeeks.isNotBlank()) cycleWeeksInput = preset.lengthWeeks
        StorageHelper.saveStackSettings(
            app,
            StackSettings(selectedSyringe.label, selectedFrequency.label, cycleWeeksInput)
        )
        activePreset = preset.cycleName
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(cycleName: String): (() -> Unit)? {
        val removed = StorageHelper.deleteCyclePreset(app, cycleName) ?: return null
        if (activePreset.equals(cycleName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                StorageHelper.restoreCyclePreset(app, removed)
                refreshPresets()
            }
        }
    }
}

// ────────────────────────────────────────────────
// ViewModel for Peptides
// ────────────────────────────────────────────────

class PeptideViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    var peptideName by mutableStateOf("BPC-157")
    var vialMgInput by mutableStateOf("5")
    var bacWaterMlInput by mutableStateOf("2.0")
    var desiredDoseMcgInput by mutableStateOf("250")
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedPeptideDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<PeptideResult>
        get() = calculatePeptide(
            vialMgInput,
            bacWaterMlInput,
            desiredDoseMcgInput,
            selectedSyringe,
            selectedFrequency.pinsPerWeek
        )

    init {
        reload()
    }

    fun reload() {
        val active = StorageHelper.loadActivePeptide(app)
        if (active != null) {
            apply(active)
        } else {
            peptideName = "BPC-157"
            vialMgInput = "5"
            bacWaterMlInput = "2.0"
            desiredDoseMcgInput = "250"
            selectedSyringe = DEFAULT_SYRINGE
            selectedFrequency = DEFAULT_FREQUENCY
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadPeptidePresets(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    private fun apply(peptide: SavedPeptideDto) {
        peptideName = peptide.name
        vialMgInput = peptide.vial
        bacWaterMlInput = peptide.bac
        desiredDoseMcgInput = peptide.dose
        SYRINGE_OPTIONS.find { it.label == peptide.syringeLabel }?.let { selectedSyringe = it }
        FREQUENCY_OPTIONS.find { it.label == peptide.frequencyLabel }?.let { selectedFrequency = it }
    }

    private fun snapshot(presetName: String) = SavedPeptideDto(
        presetName,
        peptideName,
        vialMgInput,
        bacWaterMlInput,
        desiredDoseMcgInput,
        selectedSyringe.label,
        selectedFrequency.label
    )

    fun saveActive() {
        activePreset = null
        StorageHelper.saveActivePeptide(app, snapshot(""))
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = StorageHelper.savePeptidePreset(app, snapshot(name))
        refreshPresets()
        if (saved) {
            presetNameInput = ""
            activePreset = name
        }
        return saved
    }

    fun loadPreset(presetName: String) {
        savedPresets.firstOrNull { it.presetName == presetName }?.let {
            apply(it)
            StorageHelper.saveActivePeptide(app, snapshot(""))
            activePreset = it.presetName
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = StorageHelper.deletePeptidePreset(app, presetName) ?: return null
        if (activePreset.equals(presetName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                StorageHelper.restorePeptidePreset(app, presetName, removed)
                refreshPresets()
            }
        }
    }
}

// ────────────────────────────────────────────────
// ViewModel for Blends
// ────────────────────────────────────────────────

class BlendViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    val blendPeptides = mutableStateListOf<BlendPeptideState>()
    var bacWaterMlInput by mutableStateOf("2.0")
    var targetDoseInput by mutableStateOf("250")
    var primaryIndex by mutableIntStateOf(0)
    var selectedFrequency by mutableStateOf(DEFAULT_FREQUENCY)
    var selectedSyringe by mutableStateOf(DEFAULT_SYRINGE)

    var presetNameInput by mutableStateOf("")
    var activePreset by mutableStateOf<String?>(null)
        private set
    var savedPresets by mutableStateOf<List<SavedBlendDto>>(emptyList())
    var unreadablePresets by mutableIntStateOf(0)

    val result: CalcResult<BlendResult>
        get() = calculateBlend(
            blendPeptides.map { BlendInput(it.name, it.mgInput) },
            bacWaterMlInput,
            targetDoseInput,
            primaryIndex,
            selectedSyringe,
            selectedFrequency.pinsPerWeek
        )

    init {
        reload()
    }

    fun reload() {
        val active = StorageHelper.loadActiveBlend(app)
        if (active != null && active.peptides.isNotEmpty()) {
            apply(active)
        } else {
            blendPeptides.clear()
            blendPeptides.add(BlendPeptideState("BPC-157", "5", PALETTE[0]))
            blendPeptides.add(BlendPeptideState("TB-500", "5", PALETTE[1]))
            bacWaterMlInput = "2.0"
            targetDoseInput = "250"
            primaryIndex = 0
            selectedFrequency = DEFAULT_FREQUENCY
            selectedSyringe = DEFAULT_SYRINGE
        }
        refreshPresets()
    }

    private fun refreshPresets() {
        val loaded = StorageHelper.loadBlendPresets(app)
        savedPresets = loaded.items
        unreadablePresets = loaded.skipped
    }

    /** Builds fresh state objects, so edits never reach back into the saved preset. */
    private fun apply(blend: SavedBlendDto) {
        blendPeptides.clear()
        blend.peptides.forEachIndexed { idx, peptide ->
            blendPeptides.add(
                BlendPeptideState(peptide.name, peptide.mg, PALETTE[idx % PALETTE.size])
            )
        }
        if (blend.bacWater.isNotBlank()) bacWaterMlInput = blend.bacWater
        if (blend.targetDose.isNotBlank()) targetDoseInput = blend.targetDose
        primaryIndex = blend.primaryIndex.coerceAtMost(blendPeptides.lastIndex).coerceAtLeast(0)
        FREQUENCY_OPTIONS.find { it.label == blend.frequencyLabel }?.let { selectedFrequency = it }
        SYRINGE_OPTIONS.find { it.label == blend.syringeLabel }?.let { selectedSyringe = it }
    }

    private fun snapshot(presetName: String) = SavedBlendDto(
        presetName,
        bacWaterMlInput,
        targetDoseInput,
        primaryIndex,
        selectedFrequency.label,
        selectedSyringe.label,
        blendPeptides.map { BlendPeptideDto(it.name, it.mgInput) }
    )

    fun saveActive() {
        activePreset = null
        StorageHelper.saveActiveBlend(app, snapshot(""))
    }

    fun addPeptide() {
        val nextIdx = blendPeptides.size
        blendPeptides.add(
            BlendPeptideState("Peptide ${nextIdx + 1}", "5", PALETTE[nextIdx % PALETTE.size])
        )
        saveActive()
    }

    /** Returns true if the removed peptide was the dose basis, which then falls back to the first one. */
    fun removePeptide(index: Int): Boolean {
        val nextPrimary = primaryIndexAfterRemoval(primaryIndex, index)
        blendPeptides.removeAt(index)
        primaryIndex = nextPrimary.coerceAtLeast(0)
        saveActive()
        return nextPrimary < 0
    }

    fun savePreset(): Boolean {
        val name = presetNameInput.trim()
        if (name.isBlank()) return false
        val saved = StorageHelper.saveBlendPreset(app, snapshot(name))
        refreshPresets()
        if (saved) {
            presetNameInput = ""
            activePreset = name
        }
        return saved
    }

    fun loadPreset(presetName: String) {
        savedPresets.firstOrNull { it.presetName == presetName }?.let {
            apply(it)
            StorageHelper.saveActiveBlend(app, snapshot(""))
            activePreset = it.presetName
        }
    }

    /** Returns an undo action, or null if there was nothing to delete. */
    fun deletePreset(presetName: String): (() -> Unit)? {
        val removed = StorageHelper.deleteBlendPreset(app, presetName) ?: return null
        if (activePreset.equals(presetName, ignoreCase = true)) activePreset = null
        refreshPresets()
        var undone = false
        return {
            if (!undone) {
                undone = true
                StorageHelper.restoreBlendPreset(app, removed)
                refreshPresets()
            }
        }
    }
}

// ────────────────────────────────────────────────
// Main Activity
// ────────────────────────────────────────────────

class MainActivity : FragmentActivity() {
    private var openLogRequest by mutableStateOf<OpenLogRequest?>(null)
    private var isLocked by mutableStateOf(false)
    private var lockEnabled by mutableStateOf(false)
    private var enablingLock = false
    private lateinit var biometricPrompt: BiometricPrompt

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    enablingLock = false
                }
            }
        )
        lockEnabled = StorageHelper.loadAppLock(this)
        updateSecureFlag()
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            val context = applicationContext
            var isDarkMode by remember { mutableStateOf(StorageHelper.loadDarkMode(context)) }

            DisposableEffect(isDarkMode) {
                val barStyle = if (isDarkMode) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose {}
            }

            DosagecalculatorTheme(darkTheme = isDarkMode, dynamicColor = false) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    if (isLocked) {
                        LockScreen(onUnlock = ::promptForAuthentication)
                    } else {
                        MainAppScreen(
                            isDarkMode = isDarkMode,
                            onThemeToggle = { newMode ->
                                isDarkMode = newMode
                                StorageHelper.saveDarkMode(context, newMode)
                            },
                            lockEnabled = lockEnabled,
                            onLockToggle = ::toggleLock,
                            openLogRequest = openLogRequest,
                            onOpenLogHandled = { openLogRequest = null }
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isLocked = AppLock.needsUnlock(this)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.markStopped()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action
        if (action != ACTION_OPEN_LOG && action != ACTION_LOG_DOSE) return
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID)
        reminderId?.let {
            NotificationManagerCompat.from(this).cancel(reminderNotificationId(it))
        }
        openLogRequest = OpenLogRequest(reminderId.takeIf { action == ACTION_LOG_DOSE })
    }

    private fun toggleLock() {
        if (lockEnabled) {
            saveLockSetting(false)
        } else {
            enablingLock = true
            promptForAuthentication()
        }
    }

    private fun promptForAuthentication() {
        biometricPrompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock GearCalc")
                .setAllowedAuthenticators(AppLock.ALLOWED_AUTHENTICATORS)
                .build()
        )
    }

    private fun onAuthenticated() {
        if (enablingLock) {
            enablingLock = false
            saveLockSetting(true)
        }
        AppLock.markUnlocked()
        isLocked = false
    }

    private fun saveLockSetting(enabled: Boolean) {
        lockEnabled = enabled
        StorageHelper.saveAppLock(this, enabled)
        updateSecureFlag()
    }

    /** Keeps the locked app's contents out of the recent apps screen. */
    private fun updateSecureFlag() {
        if (lockEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

// ────────────────────────────────────────────────
// Storage Helper
// ────────────────────────────────────────────────

object StorageHelper {
    private const val TAG = "StorageHelper"
    private const val PREF_NAME = "DosageAppPrefsV24"
    private const val KEY_ACTIVE_STACK = "active_compound_stack"
    private const val KEY_STACK_SETTINGS = "stack_settings"
    private const val KEY_ACTIVE_PEPTIDE = "active_peptide"
    private const val KEY_ACTIVE_BLEND = "active_blend"
    private const val KEY_SAVED_CYCLES = "saved_cycles_list"
    private const val KEY_SAVED_BLENDS = "saved_blend_presets_v2"
    private const val KEY_SAVED_PEPTIDES = "saved_peptide_presets"
    private const val KEY_DARK_MODE = "is_dark_mode"
    private const val KEY_APP_LOCK = "app_lock_enabled"

    val backupKeys = listOf(
        KEY_ACTIVE_STACK,
        KEY_STACK_SETTINGS,
        KEY_ACTIVE_PEPTIDE,
        KEY_ACTIVE_BLEND,
        KEY_SAVED_CYCLES,
        KEY_SAVED_BLENDS,
        KEY_SAVED_PEPTIDES,
        TrackingStore.KEY_LOG,
        TrackingStore.KEY_VIALS,
        TrackingStore.KEY_REMINDERS
    )

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    /** Runs a save, reporting failure to the caller instead of losing it silently. */
    private inline fun saved(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (e: JSONException) {
        Log.w(TAG, "Saved data could not be updated", e)
        false
    }

    fun saveDarkMode(context: Context, isDark: Boolean) {
        prefs(context).edit { putBoolean(KEY_DARK_MODE, isDark) }
    }

    fun loadDarkMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DARK_MODE, true)

    fun saveAppLock(context: Context, enabled: Boolean) {
        prefs(context).edit { putBoolean(KEY_APP_LOCK, enabled) }
    }

    fun loadAppLock(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_LOCK, false)

    // Active stack

    fun saveActiveStack(context: Context, compounds: List<CompoundState>) {
        saved {
            prefs(context).edit { putString(KEY_ACTIVE_STACK, compoundsToJson(compounds).toString()) }
        }
    }

    fun loadActiveStack(context: Context, palette: List<Color>): MutableList<CompoundState> {
        val list = mutableStateListOf<CompoundState>()
        try {
            val jsonStr = prefs(context).getString(KEY_ACTIVE_STACK, null)
            if (jsonStr != null) {
                val jsonArray = JSONArray(jsonStr)
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    list.add(
                        CompoundState(
                            obj.optString("name"),
                            obj.optString("conc", "250"),
                            obj.optString("dose", "300"),
                            obj.optString("vialMl", "10"),
                            palette[i % palette.size]
                        )
                    )
                }
            }
        } catch (e: JSONException) {
            Log.w(TAG, "Active stack could not be read", e)
        }
        if (list.isEmpty()) {
            list.add(CompoundState("Testosterone E", "250", "300", "10", palette[0]))
        }
        return list
    }

    private fun compoundsToJson(compounds: List<CompoundState>) = JSONArray().apply {
        for (c in compounds) {
            put(
                JSONObject()
                    .put("name", c.name)
                    .put("conc", c.concInput)
                    .put("dose", c.weeklyDoseInput)
                    .put("vialMl", c.vialMlInput)
            )
        }
    }

    fun saveStackSettings(context: Context, settings: StackSettings) {
        saved {
            val json = JSONObject()
                .put("syringeLabel", settings.syringeLabel)
                .put("frequencyLabel", settings.frequencyLabel)
                .put("lengthWeeks", settings.lengthWeeks)
            prefs(context).edit { putString(KEY_STACK_SETTINGS, json.toString()) }
        }
    }

    fun loadStackSettings(context: Context): StackSettings? {
        val json = prefs(context).getString(KEY_STACK_SETTINGS, null) ?: return null
        return try {
            val obj = JSONObject(json)
            StackSettings(
                obj.getString("syringeLabel"),
                obj.getString("frequencyLabel"),
                obj.getString("lengthWeeks")
            )
        } catch (e: JSONException) {
            Log.w(TAG, "Stack settings could not be read", e)
            null
        }
    }

    // Stack presets

    fun saveCyclePreset(
        context: Context,
        cycleName: String,
        compounds: List<CompoundState>,
        syringeLabel: String,
        frequencyLabel: String,
        lengthWeeks: String
    ): Boolean = saved {
        val cycleObj = JSONObject().apply {
            put("cycleName", cycleName)
            put("syringeLabel", syringeLabel)
            put("frequencyLabel", frequencyLabel)
            put("lengthWeeks", lengthWeeks)
            put("compounds", compoundsToJson(compounds))
        }
        val prefs = prefs(context)
        val updated = upsertByName(prefs.getString(KEY_SAVED_CYCLES, null), "cycleName", cycleObj)
        prefs.edit { putString(KEY_SAVED_CYCLES, updated) }
    }

    fun loadSavedCycles(context: Context): Loaded<SavedCycleDto> =
        parseJsonList(prefs(context).getString(KEY_SAVED_CYCLES, null), ::cycleFromJson)

    internal fun cycleFromJson(obj: JSONObject): SavedCycleDto {
        val comps = mutableListOf<CompoundDataDto>()
        val cArr = obj.getJSONArray("compounds")
        for (j in 0 until cArr.length()) {
            val c = cArr.getJSONObject(j)
            comps.add(
                CompoundDataDto(
                    c.getString("name"),
                    c.getString("conc"),
                    c.getString("dose"),
                    c.getString("vialMl")
                )
            )
        }
        return SavedCycleDto(
            cycleName = obj.getString("cycleName"),
            syringeLabel = obj.optString("syringeLabel", ""),
            frequencyLabel = obj.optString("frequencyLabel", ""),
            lengthWeeks = obj.optString("lengthWeeks", ""),
            compounds = comps
        )
    }

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deleteCyclePreset(context: Context, cycleName: String): String? =
        removeFromList(context, KEY_SAVED_CYCLES, "cycleName", cycleName)

    fun restoreCyclePreset(context: Context, json: String): Boolean =
        restoreToList(context, KEY_SAVED_CYCLES, "cycleName", json)

    // Blends

    private fun blendToJson(blend: SavedBlendDto) = JSONObject().apply {
        put("presetName", blend.presetName)
        put("bacWater", blend.bacWater)
        put("targetDose", blend.targetDose)
        put("primaryIndex", blend.primaryIndex)
        put("frequencyLabel", blend.frequencyLabel)
        put("syringeLabel", blend.syringeLabel)
        put("peptides", JSONArray().apply {
            for (p in blend.peptides) {
                put(JSONObject().put("name", p.name).put("mg", p.mg))
            }
        })
    }

    internal fun blendFromJson(obj: JSONObject): SavedBlendDto {
        val pList = mutableListOf<BlendPeptideDto>()
        val pArr = obj.getJSONArray("peptides")
        for (j in 0 until pArr.length()) {
            val p = pArr.getJSONObject(j)
            pList.add(BlendPeptideDto(p.getString("name"), p.getString("mg")))
        }
        return SavedBlendDto(
            presetName = obj.getString("presetName"),
            bacWater = obj.optString("bacWater", "2.0"),
            targetDose = obj.optString("targetDose", "250"),
            primaryIndex = obj.optInt("primaryIndex", 0),
            frequencyLabel = obj.optString("frequencyLabel", ""),
            syringeLabel = obj.optString("syringeLabel", ""),
            peptides = pList
        )
    }

    fun saveActiveBlend(context: Context, blend: SavedBlendDto) {
        saved { prefs(context).edit { putString(KEY_ACTIVE_BLEND, blendToJson(blend).toString()) } }
    }

    fun loadActiveBlend(context: Context): SavedBlendDto? {
        val json = prefs(context).getString(KEY_ACTIVE_BLEND, null) ?: return null
        return try {
            blendFromJson(JSONObject(json))
        } catch (e: JSONException) {
            Log.w(TAG, "Active blend could not be read", e)
            null
        }
    }

    fun saveBlendPreset(context: Context, blend: SavedBlendDto): Boolean = saved {
        val prefs = prefs(context)
        val updated = upsertByName(
            prefs.getString(KEY_SAVED_BLENDS, null),
            "presetName",
            blendToJson(blend)
        )
        prefs.edit { putString(KEY_SAVED_BLENDS, updated) }
    }

    fun loadBlendPresets(context: Context): Loaded<SavedBlendDto> =
        parseJsonList(prefs(context).getString(KEY_SAVED_BLENDS, null), ::blendFromJson)

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deleteBlendPreset(context: Context, presetName: String): String? =
        removeFromList(context, KEY_SAVED_BLENDS, "presetName", presetName)

    fun restoreBlendPreset(context: Context, json: String): Boolean =
        restoreToList(context, KEY_SAVED_BLENDS, "presetName", json)

    // Peptides

    private fun peptideToJson(peptide: SavedPeptideDto) = JSONObject()
        .put("name", peptide.name)
        .put("vial", peptide.vial)
        .put("bac", peptide.bac)
        .put("dose", peptide.dose)
        .put("syringeLabel", peptide.syringeLabel)
        .put("frequencyLabel", peptide.frequencyLabel)

    internal fun peptideFromJson(presetName: String, obj: JSONObject) = SavedPeptideDto(
        presetName = presetName,
        name = obj.getString("name"),
        vial = obj.getString("vial"),
        bac = obj.getString("bac"),
        dose = obj.getString("dose"),
        syringeLabel = obj.optString("syringeLabel", ""),
        frequencyLabel = obj.optString("frequencyLabel", "")
    )

    fun saveActivePeptide(context: Context, peptide: SavedPeptideDto) {
        saved {
            prefs(context).edit { putString(KEY_ACTIVE_PEPTIDE, peptideToJson(peptide).toString()) }
        }
    }

    fun loadActivePeptide(context: Context): SavedPeptideDto? {
        val json = prefs(context).getString(KEY_ACTIVE_PEPTIDE, null) ?: return null
        return try {
            peptideFromJson("", JSONObject(json))
        } catch (e: JSONException) {
            Log.w(TAG, "Active peptide could not be read", e)
            null
        }
    }

    fun savePeptidePreset(context: Context, peptide: SavedPeptideDto): Boolean = saved {
        val prefs = prefs(context)
        val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
        rootObj.keys().asSequence().toList()
            .filter { it.equals(peptide.presetName, ignoreCase = true) }
            .forEach { rootObj.remove(it) }
        rootObj.put(peptide.presetName, peptideToJson(peptide))
        prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
    }

    fun loadPeptidePresets(context: Context): Loaded<SavedPeptideDto> =
        parsePeptides(prefs(context).getString(KEY_SAVED_PEPTIDES, null))

    internal fun parsePeptides(json: String?): Loaded<SavedPeptideDto> {
        if (json.isNullOrBlank()) return Loaded(emptyList())
        val rootObj = try {
            JSONObject(json)
        } catch (_: JSONException) {
            return Loaded(emptyList(), skipped = 1)
        }
        val items = mutableListOf<SavedPeptideDto>()
        var skipped = 0
        rootObj.keys().forEach { key ->
            try {
                items += peptideFromJson(key, rootObj.getJSONObject(key))
            } catch (_: JSONException) {
                skipped++
            }
        }
        return Loaded(items, skipped)
    }

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deletePeptidePreset(context: Context, presetName: String): String? {
        var removed: String? = null
        saved {
            val prefs = prefs(context)
            val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
            removed = rootObj.optJSONObject(presetName)?.toString()
            rootObj.remove(presetName)
            prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
        }
        return removed
    }

    fun restorePeptidePreset(context: Context, presetName: String, json: String): Boolean = saved {
        val prefs = prefs(context)
        val rootObj = JSONObject(prefs.getString(KEY_SAVED_PEPTIDES, "{}") ?: "{}")
        rootObj.put(presetName, JSONObject(json))
        prefs.edit { putString(KEY_SAVED_PEPTIDES, rootObj.toString()) }
    }

    // Shared list handling

    private fun removeFromList(
        context: Context,
        key: String,
        nameKey: String,
        name: String
    ): String? {
        var removed: String? = null
        saved {
            val prefs = prefs(context)
            val (updated, match) = removeFirstByName(prefs.getString(key, null), nameKey, name)
            removed = match
            prefs.edit { putString(key, updated) }
        }
        return removed
    }

    private fun restoreToList(context: Context, key: String, nameKey: String, json: String): Boolean =
        saved {
            val prefs = prefs(context)
            val updated = upsertByName(prefs.getString(key, null), nameKey, JSONObject(json))
            prefs.edit { putString(key, updated) }
        }

    /** Replaces any preset with the same name, ignoring case, so names stay unique. */
    internal fun upsertByName(arrayJson: String?, nameKey: String, item: JSONObject): String {
        val existing = JSONArray(arrayJson ?: "[]")
        val name = item.getString(nameKey)
        val updated = JSONArray()
        var placed = false
        for (i in 0 until existing.length()) {
            val current = existing.getJSONObject(i)
            if (current.optString(nameKey).equals(name, ignoreCase = true)) {
                if (!placed) {
                    updated.put(item)
                    placed = true
                }
            } else {
                updated.put(current)
            }
        }
        if (!placed) updated.put(item)
        return updated.toString()
    }

    /** Removes only the first match, so an older duplicate name can't take a second preset with it. */
    internal fun removeFirstByName(
        arrayJson: String?,
        nameKey: String,
        name: String
    ): Pair<String, String?> {
        val existing = JSONArray(arrayJson ?: "[]")
        val updated = JSONArray()
        var removed: String? = null
        for (i in 0 until existing.length()) {
            val current = existing.getJSONObject(i)
            if (removed == null && current.optString(nameKey) == name) {
                removed = current.toString()
            } else {
                updated.put(current)
            }
        }
        return updated.toString() to removed
    }
}
