package com.example.dosagecalculator

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.max
import kotlin.math.min

// ────────────────────────────────────────────────
// Models
// ────────────────────────────────────────────────

/** Items that parsed, plus a count of the ones that didn't, so callers can report them. */
data class Loaded<T>(val items: List<T>, val skipped: Int = 0)

data class VialDraw(val vialId: String, val volumeMl: Double)

data class InjectionEntry(
    val id: String,
    val takenAtMillis: Long,
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val site: String,
    val vialId: String? = null,
    val volumeMl: Double? = null,
    val reminderId: String? = null,
    val stackDraws: List<VialDraw> = emptyList()
)

data class VialRecord(
    val id: String,
    val name: String,
    val totalMl: Double,
    val remainingMl: Double,
    val mixedAtMillis: Long,
    val discardAtMillis: Long? = null,
    val plannedDrawMl: Double? = null,
    val plannedFrequencyLabel: String? = null
)

data class ReminderRecord(
    val id: String,
    val label: String,
    val frequencyLabel: String,
    val startMillis: Long,
    val enabled: Boolean,
    val doseAmount: String = "",
    val doseUnit: String = DOSE_UNITS[0],
    val cycleWeeks: Double? = null,
    val presetName: String? = null,
    /** Days after the first dose in each repeating week. Empty means evenly spaced doses. */
    val weekOffsets: List<Int> = emptyList()
)

/** The injection being added or edited. It's held in the ViewModel so it survives rotation. */
data class LogDraft(
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val volumeInput: String,
    val takenAtMillis: Long,
    val site: String?,
    val vialId: String?,
    val reminderId: String?,
    val editingId: String? = null,
    val stackDraws: List<VialDraw> = emptyList()
)

/** What a calculator hands to the log form. A multi-compound stack lists one draw per compound. */
data class LogDoseRequest(
    val compound: String,
    val doseAmount: String,
    val doseUnit: String,
    val volumeMl: Double,
    val vialName: String = compound,
    val vialDraws: List<Pair<String, Double>> = emptyList()
)

/** The Add Vial form's starting values, held in the ViewModel so a calculator can prefill it. */
data class VialDraft(
    val name: String = "",
    val totalMlInput: String = "",
    val drawMlInput: String = "",
    val frequencyLabel: String = DEFAULT_FREQUENCY.label
)

val INJECTION_SITES = listOf(
    "Left glute", "Right glute",
    "Left delt", "Right delt",
    "Left quad", "Right quad",
    "Left abdomen", "Right abdomen"
)

val DOSE_UNITS = listOf("mg", "mcg")

// ────────────────────────────────────────────────
// Vial and date helpers
// ────────────────────────────────────────────────

/** One entry per vial used: a stack draws from several, anything else from at most one. */
fun InjectionEntry.draws(): List<VialDraw> = when {
    stackDraws.isNotEmpty() -> stackDraws
    vialId != null && volumeMl != null -> listOf(VialDraw(vialId, volumeMl))
    else -> emptyList()
}

/** An old vial can share a name with its replacement, so prefer the newest with some left. */
fun matchVial(vials: List<VialRecord>, name: String): VialRecord? {
    val named = vials.filter { it.name.equals(name.trim(), ignoreCase = true) }
    return named.lastOrNull { it.remainingMl > 0.0 } ?: named.lastOrNull()
}

fun VialRecord.afterDraw(ml: Double): VialRecord =
    copy(remainingMl = max(0.0, remainingMl - ml))

fun VialRecord.afterRestore(ml: Double): VialRecord =
    copy(remainingMl = min(totalMl, remainingMl + ml))

fun VialRecord.isPastDiscard(nowMillis: Long): Boolean =
    discardAtMillis != null && nowMillis >= discardAtMillis

fun addDays(startMillis: Long, days: Int, timeZone: TimeZone = TimeZone.getDefault()): Long =
    Calendar.getInstance(timeZone).apply {
        timeInMillis = startMillis
        add(Calendar.DAY_OF_YEAR, days)
    }.timeInMillis

/** Material date pickers work in UTC midnights; this keeps the calendar day the user actually chose. */
fun utcDayToLocalMillis(utcMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    convertDay(utcMillis, TimeZone.getTimeZone("UTC"), timeZone)

fun localDayToUtcMillis(localMillis: Long, timeZone: TimeZone = TimeZone.getDefault()): Long =
    convertDay(localMillis, timeZone, TimeZone.getTimeZone("UTC"))

private fun convertDay(millis: Long, from: TimeZone, to: TimeZone): Long {
    val source = Calendar.getInstance(from).apply { timeInMillis = millis }
    return Calendar.getInstance(to).apply {
        clear()
        set(
            source.get(Calendar.YEAR),
            source.get(Calendar.MONTH),
            source.get(Calendar.DAY_OF_MONTH)
        )
    }.timeInMillis
}

// ────────────────────────────────────────────────
// JSON
// ────────────────────────────────────────────────

internal fun InjectionEntry.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("takenAt", takenAtMillis)
    .put("compound", compound)
    .put("doseAmount", doseAmount)
    .put("doseUnit", doseUnit)
    .put("site", site)
    .apply {
        vialId?.let { put("vialId", it) }
        volumeMl?.let { put("volumeMl", it) }
        reminderId?.let { put("reminderId", it) }
        if (stackDraws.isNotEmpty()) {
            put("stackDraws", JSONArray().apply {
                stackDraws.forEach {
                    put(JSONObject().put("vialId", it.vialId).put("volumeMl", it.volumeMl))
                }
            })
        }
    }

internal fun injectionFromJson(obj: JSONObject) = InjectionEntry(
    id = obj.getString("id"),
    takenAtMillis = obj.getLong("takenAt"),
    compound = obj.getString("compound"),
    doseAmount = obj.getString("doseAmount"),
    doseUnit = obj.getString("doseUnit"),
    site = obj.optString("site", ""),
    vialId = if (!obj.isNull("vialId")) obj.getString("vialId") else null,
    volumeMl = if (!obj.isNull("volumeMl")) obj.getDouble("volumeMl") else null,
    reminderId = if (!obj.isNull("reminderId")) obj.getString("reminderId") else null,
    stackDraws = obj.optJSONArray("stackDraws")?.let { array ->
        (0 until array.length()).map { index ->
            val draw = array.getJSONObject(index)
            VialDraw(draw.getString("vialId"), draw.getDouble("volumeMl"))
        }
    }.orEmpty()
)

internal fun VialRecord.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("totalMl", totalMl)
    .put("remainingMl", remainingMl)
    .put("mixedAt", mixedAtMillis)
    .apply {
        discardAtMillis?.let { put("discardAt", it) }
        plannedDrawMl?.let { put("plannedDrawMl", it) }
        plannedFrequencyLabel?.let { put("plannedFrequencyLabel", it) }
    }

internal fun vialFromJson(obj: JSONObject) = VialRecord(
    id = obj.getString("id"),
    name = obj.getString("name"),
    totalMl = obj.getDouble("totalMl"),
    remainingMl = obj.getDouble("remainingMl"),
    mixedAtMillis = obj.getLong("mixedAt"),
    discardAtMillis = if (!obj.isNull("discardAt")) obj.getLong("discardAt") else null,
    plannedDrawMl = if (!obj.isNull("plannedDrawMl")) obj.getDouble("plannedDrawMl") else null,
    plannedFrequencyLabel =
        if (!obj.isNull("plannedFrequencyLabel")) obj.getString("plannedFrequencyLabel") else null
)

internal fun ReminderRecord.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("label", label)
    .put("frequencyLabel", frequencyLabel)
    .put("startMillis", startMillis)
    .put("enabled", enabled)
    .put("doseAmount", doseAmount)
    .put("doseUnit", doseUnit)
    .apply {
        cycleWeeks?.let { put("cycleWeeks", it) }
        presetName?.let { put("presetName", it) }
        if (weekOffsets.isNotEmpty()) put("weekOffsets", JSONArray(weekOffsets))
    }

internal fun reminderFromJson(obj: JSONObject) = ReminderRecord(
    id = obj.getString("id"),
    label = obj.getString("label"),
    frequencyLabel = obj.getString("frequencyLabel"),
    startMillis = obj.getLong("startMillis"),
    enabled = obj.optBoolean("enabled", true),
    doseAmount = obj.optString("doseAmount", ""),
    doseUnit = obj.optString("doseUnit", DOSE_UNITS[0]),
    cycleWeeks = if (!obj.isNull("cycleWeeks")) obj.getDouble("cycleWeeks") else null,
    presetName = if (!obj.isNull("presetName")) obj.getString("presetName") else null,
    weekOffsets = obj.optJSONArray("weekOffsets")?.let { array ->
        (0 until array.length()).map(array::getInt)
    }.orEmpty()
)

internal fun <T> parseJsonList(json: String?, parse: (JSONObject) -> T): Loaded<T> {
    if (json.isNullOrBlank()) return Loaded(emptyList())
    val array = try {
        JSONArray(json)
    } catch (_: JSONException) {
        return Loaded(emptyList(), skipped = 1)
    }
    val items = mutableListOf<T>()
    var skipped = 0
    for (i in 0 until array.length()) {
        try {
            items += parse(array.getJSONObject(i))
        } catch (_: JSONException) {
            skipped++
        }
    }
    return Loaded(items, skipped)
}

internal fun <T> listToJson(items: List<T>, toJson: (T) -> JSONObject): String =
    JSONArray().apply { items.forEach { put(toJson(it)) } }.toString()

// ────────────────────────────────────────────────
// Storage
// ────────────────────────────────────────────────

object TrackingStore {
    internal const val KEY_LOG = "injection_log"
    internal const val KEY_VIALS = "tracked_vials"
    internal const val KEY_REMINDERS = "injection_reminders"

    fun loadLog(context: Context) = load(context, KEY_LOG, ::injectionFromJson)
    fun loadVials(context: Context) = load(context, KEY_VIALS, ::vialFromJson)
    fun loadReminders(context: Context) = load(context, KEY_REMINDERS, ::reminderFromJson)

    fun saveLog(context: Context, entries: List<InjectionEntry>) =
        save(context, KEY_LOG, entries) { it.toJson() }

    fun saveVials(context: Context, vials: List<VialRecord>) =
        save(context, KEY_VIALS, vials) { it.toJson() }

    fun saveReminders(context: Context, reminders: List<ReminderRecord>) =
        save(context, KEY_REMINDERS, reminders) { it.toJson() }

    private fun <T> load(context: Context, key: String, parse: (JSONObject) -> T): Loaded<T> {
        val prefs = StorageHelper.prefs(context)
        val raw = prefs.getString(key, null)
        val loaded = parseJsonList(raw, parse)
        // Lists are rewritten whole, so set aside anything unreadable before the next save drops it.
        if (loaded.skipped > 0) keepUnreadableCopy(prefs, key, raw)
        return loaded
    }

    private fun keepUnreadableCopy(prefs: SharedPreferences, key: String, raw: String?) {
        prefs.edit { putString("${key}_unreadable", raw) }
    }

    private fun <T> save(
        context: Context,
        key: String,
        items: List<T>,
        toJson: (T) -> JSONObject
    ) {
        StorageHelper.prefs(context).edit { putString(key, listToJson(items, toJson)) }
    }
}
