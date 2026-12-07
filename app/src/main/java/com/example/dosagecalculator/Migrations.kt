package com.example.dosagecalculator

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Brings stored data up to the current format. Each step is keyed on the old data being present
 * rather than only on [StoreKeys.SCHEMA_VERSION], so it also upgrades data restored from an old
 * backup, and running it twice changes nothing.
 *
 * Moving from SharedPreferences to DataStore isn't a step here: DataStore's own
 * SharedPreferencesMigration copies every key across on first launch.
 */
object Migrations {
    /** 1: the single HGH kit became log-driven kits. */
    const val CURRENT_VERSION = 1

    fun run(store: AppStore, timeZone: TimeZone = TimeZone.getDefault()) {
        val legacyKit = store.string(StoreKeys.LEGACY_HGH_KIT)
        val version = store.int(StoreKeys.SCHEMA_VERSION) ?: 0
        if (legacyKit == null && version >= CURRENT_VERSION) return

        val tracking = TrackingRepository(store)
        val migrated = legacyKit?.let {
            migrateLegacyKit(it, tracking.kits().items, tracking.log().items, timeZone)
        }
        store.edit { prefs ->
            if (migrated != null) {
                prefs[stringPreferencesKey(StoreKeys.HGH_KITS)] = listToJson(migrated.kits) { it.toJson() }
                prefs[stringPreferencesKey(StoreKeys.LOG)] = listToJson(migrated.log) { it.toJson() }
                prefs.remove(stringPreferencesKey(StoreKeys.LEGACY_HGH_KIT))
            }
            prefs[intPreferencesKey(StoreKeys.SCHEMA_VERSION)] = CURRENT_VERSION
        }
    }
}

data class KitMigration(val kits: List<HghKit>, val log: List<InjectionEntry>)

/**
 * The old kit kept its own date → IU map (or, older still, just ticked dates at the daily dose).
 * Each ticked day becomes a real log entry at 9:00 that day, tagged with the kit, so the dose shows
 * in the history and calendar and the kit's usage comes from the log like any other kit's.
 */
fun migrateLegacyKit(
    legacyJson: String,
    kits: List<HghKit>,
    log: List<InjectionEntry>,
    timeZone: TimeZone = TimeZone.getDefault()
): KitMigration {
    val obj = try {
        JSONObject(legacyJson)
    } catch (_: JSONException) {
        return KitMigration(kits, log)
    }
    val dailyDose = obj.optDouble("dailyDoseIu", 2.0)
    val doses = mutableMapOf<String, Double>()
    obj.optJSONObject("doseLog")?.let { logObj ->
        logObj.keys().forEach { date -> doses[date] = logObj.optDouble(date, dailyDose) }
    } ?: obj.optJSONArray("completedDates")?.let { dates ->
        for (i in 0 until dates.length()) doses[dates.getString(i)] = dailyDose
    }

    val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
    fun nineAm(date: String): Long? = try {
        val day = dayFormat.parse(date) ?: return null
        Calendar.getInstance(timeZone).apply {
            time = day
            set(Calendar.HOUR_OF_DAY, 9)
        }.timeInMillis
    } catch (_: Exception) {
        null
    }

    val doseTimes = doses.mapNotNull { (date, iu) -> nineAm(date)?.let { Triple(date, it, iu) } }
    val totalVials = obj.optInt("totalVials", 10)
    val capacity = obj.optDouble("vialCapacityIu", 10.0)
    val kit = kits.find { it.id == obj.optString("id", "default_hgh_kit") } ?: HghKit(
        id = obj.optString("id", "default_hgh_kit"),
        name = obj.optString("name", defaultKitName(totalVials, capacity)),
        totalVials = totalVials,
        vialCapacityIu = capacity,
        dailyDoseIu = dailyDose,
        cadence = HghCadence.fromKey(obj.optString("cadence")),
        startedAtMillis = doseTimes.minOfOrNull { it.second } ?: System.currentTimeMillis()
    )

    val existingIds = log.map { it.id }.toSet()
    val added = doseTimes
        .map { (date, at, iu) -> kit.logEntry("kit-${kit.id}-$date", at, iu) }
        .filter { it.id !in existingIds }
    return KitMigration(
        kits = if (kits.any { it.id == kit.id }) kits else kits + kit,
        log = (log + added).sortedByDescending { it.takenAtMillis }
    )
}
