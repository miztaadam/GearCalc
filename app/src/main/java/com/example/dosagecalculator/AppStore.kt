package com.example.dosagecalculator

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** Every key the app stores. Names match the SharedPreferences ones so old data and backups still load. */
object StoreKeys {
    /** The SharedPreferences file that held everything before DataStore. */
    const val LEGACY_PREFS = "DosageAppPrefsV24"

    const val SCHEMA_VERSION = "schema_version"

    const val ACTIVE_STACK = "active_compound_stack"
    const val STACK_SETTINGS = "stack_settings"
    const val ACTIVE_PEPTIDE = "active_peptide"
    const val ACTIVE_BLEND = "active_blend"
    const val SAVED_CYCLES = "saved_cycles_list"
    const val SAVED_BLENDS = "saved_blend_presets_v2"
    const val SAVED_PEPTIDES = "saved_peptide_presets"
    const val SYRINGE_MARKS = "syringe_mark_spacing"

    const val LOG = "injection_log"
    const val VIALS = "tracked_vials"
    const val REMINDERS = "injection_reminders"
    const val HGH_KITS = "hgh_kits"
    /** The single kit tracked before kits were driven by the log; migrated, then removed. */
    const val LEGACY_HGH_KIT = "hgh_kit_tracker_data"

    const val DARK_MODE = "is_dark_mode"
    const val APP_LOCK = "app_lock_enabled"
    const val ONBOARDING_DONE = "onboarding_done"
    const val LAST_DESTINATION = "last_destination"
    const val LAST_CALCULATOR = "last_calculator_mode"
    const val LAST_LOG_SECTION = "last_log_section"

    /** What a backup file holds: the user's data, not device settings like the app lock. */
    val backupKeys = listOf(
        ACTIVE_STACK, STACK_SETTINGS, SYRINGE_MARKS, ACTIVE_PEPTIDE, ACTIVE_BLEND,
        SAVED_CYCLES, SAVED_BLENDS, SAVED_PEPTIDES, HGH_KITS, LOG, VIALS, REMINDERS
    )

    /** Older backups can still carry the legacy kit, which is migrated after restoring. */
    val restorableKeys = backupKeys + LEGACY_HGH_KIT
}

/**
 * The app's single store. Reads come from an in-memory copy, so screens and the reminder receiver
 * can read synchronously; every edit updates that copy at once and is then written to DataStore in
 * order. Writes are conflated: if several edits land while one is being written, only the newest
 * copy is written next, which is what debouncing used to do by hand, but nothing is ever dropped.
 *
 * The first read blocks the caller once, at startup. The file is a few KB, so this costs a few ms
 * and keeps every screen free of loading states.
 */
class AppStore(
    private val dataStore: DataStore<Preferences>,
    scope: CoroutineScope,
    private val onWriteError: (Throwable) -> Unit = {}
) {
    private val snapshot = MutableStateFlow(runBlocking { dataStore.data.first() })
    private val written = MutableStateFlow(0L)
    private val writes = Channel<Pair<Long, Preferences>>(Channel.CONFLATED)
    private var version = 0L

    init {
        scope.launch {
            for ((writeVersion, prefs) in writes) {
                try {
                    dataStore.updateData { prefs }
                } catch (e: Exception) {
                    onWriteError(e)
                } finally {
                    written.value = writeVersion
                }
            }
        }
    }

    val current: Preferences get() = snapshot.value

    fun string(key: String): String? = snapshot.value[stringPreferencesKey(key)]

    fun boolean(key: String, default: Boolean): Boolean =
        snapshot.value[booleanPreferencesKey(key)] ?: default

    fun int(key: String): Int? = snapshot.value[intPreferencesKey(key)]

    /** Applies [block] to the in-memory copy now and queues it for disk. */
    @Synchronized
    fun edit(block: (MutablePreferences) -> Unit) {
        val next = snapshot.value.toMutablePreferences().apply(block).toPreferences()
        snapshot.value = next
        version++
        writes.trySend(version to next)
    }

    fun putString(key: String, value: String?) = edit { prefs ->
        val prefKey = stringPreferencesKey(key)
        if (value == null) prefs.remove(prefKey) else prefs[prefKey] = value
    }

    fun putBoolean(key: String, value: Boolean) = edit { it[booleanPreferencesKey(key)] = value }

    /** Suspends until every edit made so far is on disk. */
    suspend fun flush() {
        val target = synchronized(this) { version }
        written.first { it >= target }
    }
}
