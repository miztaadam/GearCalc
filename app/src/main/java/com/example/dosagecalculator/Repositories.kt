package com.example.dosagecalculator

import org.json.JSONException
import org.json.JSONObject

/** Device settings. None of these go into backups. */
class SettingsRepository(private val store: AppStore) {
    var darkMode: Boolean
        get() = store.boolean(StoreKeys.DARK_MODE, true)
        set(value) = store.putBoolean(StoreKeys.DARK_MODE, value)

    var appLock: Boolean
        get() = store.boolean(StoreKeys.APP_LOCK, false)
        set(value) = store.putBoolean(StoreKeys.APP_LOCK, value)

    var onboardingDone: Boolean
        get() = store.boolean(StoreKeys.ONBOARDING_DONE, false)
        set(value) = store.putBoolean(StoreKeys.ONBOARDING_DONE, value)

    /** Where the app was left, so it reopens there. Stored by enum name. */
    var lastDestination: String?
        get() = store.string(StoreKeys.LAST_DESTINATION)
        set(value) = store.putString(StoreKeys.LAST_DESTINATION, value)

    var lastCalculator: String?
        get() = store.string(StoreKeys.LAST_CALCULATOR)
        set(value) = store.putString(StoreKeys.LAST_CALCULATOR, value)

    var lastLogSection: String?
        get() = store.string(StoreKeys.LAST_LOG_SECTION)
        set(value) = store.putString(StoreKeys.LAST_LOG_SECTION, value)
}

/** Active calculator inputs, presets and per-syringe settings. */
class CalculatorRepository(private val store: AppStore) {

    /** Runs a save, reporting failure to the caller instead of losing it silently. */
    private inline fun saved(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (_: JSONException) {
        false
    }

    private inline fun <T> readOrNull(key: String, parse: (String) -> T): T? {
        val json = store.string(key) ?: return null
        return try {
            parse(json)
        } catch (_: JSONException) {
            null
        }
    }

    // Syringes

    fun syringeMarks(): Map<String, Double> = syringeMarksFromJson(store.string(StoreKeys.SYRINGE_MARKS))

    fun saveSyringeMark(label: String, markMl: Double) {
        store.putString(StoreKeys.SYRINGE_MARKS, syringeMarksToJson(syringeMarks() + (label to markMl)))
    }

    // Oil stack

    fun activeStack(): List<CompoundInput>? = readOrNull(StoreKeys.ACTIVE_STACK, ::compoundsFromJson)

    fun saveActiveStack(compounds: List<CompoundInput>) {
        store.putString(StoreKeys.ACTIVE_STACK, compoundsToJson(compounds).toString())
    }

    fun stackSettings(): StackSettings? =
        readOrNull(StoreKeys.STACK_SETTINGS) { stackSettingsFromJson(JSONObject(it)) }

    fun saveStackSettings(settings: StackSettings) {
        store.putString(StoreKeys.STACK_SETTINGS, settings.toJson().toString())
    }

    fun cycles(): Loaded<SavedCycleDto> = parseJsonList(store.string(StoreKeys.SAVED_CYCLES), ::cycleFromJson)

    fun saveCycle(cycle: SavedCycleDto): Boolean = saved {
        store.putString(
            StoreKeys.SAVED_CYCLES,
            upsertByName(store.string(StoreKeys.SAVED_CYCLES), "cycleName", cycle.toJson())
        )
    }

    /** Returns the removed preset's JSON for undo, or null if nothing was removed. */
    fun deleteCycle(name: String): String? = removeFromList(StoreKeys.SAVED_CYCLES, "cycleName", name)

    fun restoreCycle(json: String): Boolean = restoreToList(StoreKeys.SAVED_CYCLES, "cycleName", json)

    // Peptide

    fun activePeptide(): SavedPeptideDto? =
        readOrNull(StoreKeys.ACTIVE_PEPTIDE) { peptideFromJson("", JSONObject(it)) }

    fun saveActivePeptide(peptide: SavedPeptideDto) {
        store.putString(StoreKeys.ACTIVE_PEPTIDE, peptide.toJson().toString())
    }

    fun peptides(): Loaded<SavedPeptideDto> = parsePeptides(store.string(StoreKeys.SAVED_PEPTIDES))

    fun savePeptide(peptide: SavedPeptideDto): Boolean = saved {
        val root = JSONObject(store.string(StoreKeys.SAVED_PEPTIDES) ?: "{}")
        root.keys().asSequence().toList()
            .filter { it.equals(peptide.presetName, ignoreCase = true) }
            .forEach { root.remove(it) }
        root.put(peptide.presetName, peptide.toJson())
        store.putString(StoreKeys.SAVED_PEPTIDES, root.toString())
    }

    fun deletePeptide(presetName: String): String? {
        var removed: String? = null
        saved {
            val root = JSONObject(store.string(StoreKeys.SAVED_PEPTIDES) ?: "{}")
            removed = root.optJSONObject(presetName)?.toString()
            root.remove(presetName)
            store.putString(StoreKeys.SAVED_PEPTIDES, root.toString())
        }
        return removed
    }

    fun restorePeptide(presetName: String, json: String): Boolean = saved {
        val root = JSONObject(store.string(StoreKeys.SAVED_PEPTIDES) ?: "{}")
        root.put(presetName, JSONObject(json))
        store.putString(StoreKeys.SAVED_PEPTIDES, root.toString())
    }

    // Blend

    fun activeBlend(): SavedBlendDto? = readOrNull(StoreKeys.ACTIVE_BLEND) { blendFromJson(JSONObject(it)) }

    fun saveActiveBlend(blend: SavedBlendDto) {
        store.putString(StoreKeys.ACTIVE_BLEND, blend.toJson().toString())
    }

    fun blends(): Loaded<SavedBlendDto> = parseJsonList(store.string(StoreKeys.SAVED_BLENDS), ::blendFromJson)

    fun saveBlend(blend: SavedBlendDto): Boolean = saved {
        store.putString(
            StoreKeys.SAVED_BLENDS,
            upsertByName(store.string(StoreKeys.SAVED_BLENDS), "presetName", blend.toJson())
        )
    }

    fun deleteBlend(name: String): String? = removeFromList(StoreKeys.SAVED_BLENDS, "presetName", name)

    fun restoreBlend(json: String): Boolean = restoreToList(StoreKeys.SAVED_BLENDS, "presetName", json)

    // Shared list handling

    private fun removeFromList(key: String, nameKey: String, name: String): String? {
        var removed: String? = null
        saved {
            val (updated, match) = removeFirstByName(store.string(key), nameKey, name)
            removed = match
            store.putString(key, updated)
        }
        return removed
    }

    private fun restoreToList(key: String, nameKey: String, json: String): Boolean = saved {
        store.putString(key, upsertByName(store.string(key), nameKey, JSONObject(json)))
    }
}

/** The injection log, vials, reminders and HGH kits. */
class TrackingRepository(private val store: AppStore, private val db: AppDatabase? = null) {
    init {
        migrateDataStoreToRoom()
    }

    private fun migrateDataStoreToRoom() {
        if (db == null) return
        try {
            val existingLogs = db.doseLogDao().getAllSync()
            if (existingLogs.isEmpty()) {
                val dsLogs = load(StoreKeys.LOG, ::injectionFromJson).items
                if (dsLogs.isNotEmpty()) {
                    db.doseLogDao().insertAllSync(dsLogs.map { DoseLogEntity.fromInjectionEntry(it) })
                }
            }

            val existingKits = db.hghKitDao().getAllSync()
            if (existingKits.isEmpty()) {
                val dsKits = load(StoreKeys.HGH_KITS, ::kitFromJson).items
                if (dsKits.isNotEmpty()) {
                    db.hghKitDao().insertAllSync(dsKits.map { HghKitEntity.fromHghKit(it) })
                }
            }
        } catch (_: Exception) {
            // Fail safe on migration, falling back seamlessly
        }
    }

    fun log(): Loaded<InjectionEntry> {
        if (db != null) {
            try {
                val roomLogs = db.doseLogDao().getAllSync().map { it.toInjectionEntry() }
                if (roomLogs.isNotEmpty()) {
                    return Loaded(roomLogs, 0)
                }
            } catch (_: Exception) {}
        }
        return load(StoreKeys.LOG, ::injectionFromJson)
    }

    fun vials() = load(StoreKeys.VIALS, ::vialFromJson)
    fun reminders() = load(StoreKeys.REMINDERS, ::reminderFromJson)

    fun kits(): Loaded<HghKit> {
        if (db != null) {
            try {
                val roomKits = db.hghKitDao().getAllSync().map { it.toHghKit() }
                if (roomKits.isNotEmpty()) {
                    return Loaded(roomKits, 0)
                }
            } catch (_: Exception) {}
        }
        return load(StoreKeys.HGH_KITS, ::kitFromJson)
    }

    fun saveLog(entries: List<InjectionEntry>) {
        if (db != null) {
            try {
                db.doseLogDao().deleteAllSync()
                db.doseLogDao().insertAllSync(entries.map { DoseLogEntity.fromInjectionEntry(it) })
            } catch (_: Exception) {}
        }
        save(StoreKeys.LOG, entries) { it.toJson() }
    }

    fun saveVials(vials: List<VialRecord>) = save(StoreKeys.VIALS, vials) { it.toJson() }
    fun saveReminders(reminders: List<ReminderRecord>) = save(StoreKeys.REMINDERS, reminders) { it.toJson() }

    fun saveKits(kits: List<HghKit>) {
        if (db != null) {
            try {
                db.hghKitDao().deleteAllSync()
                db.hghKitDao().insertAllSync(kits.map { HghKitEntity.fromHghKit(it) })
            } catch (_: Exception) {}
        }
        save(StoreKeys.HGH_KITS, kits) { it.toJson() }
    }

    fun exportLogsToCsv(entries: List<InjectionEntry>): String {
        val sb = StringBuilder()
        sb.append("Date,Time,Compound,Dose Amount,Unit,Site,Kit ID\n")
        val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val timeFormat = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US)
        entries.sortedByDescending { it.takenAtMillis }.forEach { entry ->
            val dateStr = dateFormat.format(java.util.Date(entry.takenAtMillis))
            val timeStr = timeFormat.format(java.util.Date(entry.takenAtMillis))
            val compoundClean = entry.compound.replace(",", " ")
            val siteClean = entry.site.replace(",", " ")
            val kitIdClean = entry.kitId.orEmpty().replace(",", " ")
            sb.append("$dateStr,$timeStr,$compoundClean,${entry.doseAmount},${entry.doseUnit},$siteClean,$kitIdClean\n")
        }
        return sb.toString()
    }

    private fun <T> load(key: String, parse: (JSONObject) -> T): Loaded<T> {
        val raw = store.string(key)
        val loaded = parseJsonList(raw, parse)
        // Lists are rewritten whole, so set aside anything unreadable before the next save drops it.
        val copyKey = "${key}_unreadable"
        if (loaded.skipped > 0 && store.string(copyKey) != raw) store.putString(copyKey, raw)
        return loaded
    }

    private fun <T> save(key: String, items: List<T>, toJson: (T) -> JSONObject) {
        store.putString(key, listToJson(items, toJson))
    }
}
