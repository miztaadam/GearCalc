package com.example.dosagecalculator

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// JSON for everything the app stores. The formats are unchanged from the SharedPreferences days, so
// existing data and backup files keep loading. Reads tolerate missing optional fields.

// ────────────────────────────────────────────────
// Lists
// ────────────────────────────────────────────────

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
internal fun removeFirstByName(arrayJson: String?, nameKey: String, name: String): Pair<String, String?> {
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

// ────────────────────────────────────────────────
// Calculators
// ────────────────────────────────────────────────

internal fun syringeMarksFromJson(json: String?): Map<String, Double> {
    if (json.isNullOrBlank()) return emptyMap()
    return try {
        val obj = JSONObject(json)
        obj.keys().asSequence().mapNotNull { label ->
            obj.optDouble(label, Double.NaN).takeIf { it.isFinite() && it > 0.0 }?.let { label to it }
        }.toMap()
    } catch (_: JSONException) {
        emptyMap()
    }
}

internal fun syringeMarksToJson(marks: Map<String, Double>): String =
    JSONObject().apply { marks.forEach { (label, ml) -> put(label, ml) } }.toString()

internal fun compoundsToJson(compounds: List<CompoundInput>) = JSONArray().apply {
    compounds.forEach {
        put(
            JSONObject()
                .put("name", it.name)
                .put("conc", it.concInput)
                .put("dose", it.weeklyDoseInput)
                .put("vialMl", it.vialMlInput)
        )
    }
}

internal fun compoundsFromJson(json: String): List<CompoundInput> {
    val array = JSONArray(json)
    return (0 until array.length()).map { i ->
        val obj = array.getJSONObject(i)
        CompoundInput(
            obj.optString("name"),
            obj.optString("conc", "250"),
            obj.optString("dose", "300"),
            obj.optString("vialMl", "10")
        )
    }
}

internal fun StackSettings.toJson(): JSONObject = JSONObject()
    .put("syringeLabel", syringeLabel)
    .put("frequencyLabel", frequencyLabel)
    .put("lengthWeeks", lengthWeeks)

internal fun stackSettingsFromJson(obj: JSONObject) = StackSettings(
    obj.getString("syringeLabel"),
    obj.getString("frequencyLabel"),
    obj.getString("lengthWeeks")
)

internal fun SavedCycleDto.toJson(): JSONObject = JSONObject()
    .put("cycleName", cycleName)
    .put("syringeLabel", syringeLabel)
    .put("frequencyLabel", frequencyLabel)
    .put("lengthWeeks", lengthWeeks)
    .put("compounds", compoundsToJson(compounds.map { CompoundInput(it.name, it.conc, it.dose, it.vialMl) }))

internal fun cycleFromJson(obj: JSONObject): SavedCycleDto {
    val array = obj.getJSONArray("compounds")
    val compounds = (0 until array.length()).map { j ->
        val c = array.getJSONObject(j)
        CompoundDataDto(c.getString("name"), c.getString("conc"), c.getString("dose"), c.getString("vialMl"))
    }
    return SavedCycleDto(
        cycleName = obj.getString("cycleName"),
        syringeLabel = obj.optString("syringeLabel", ""),
        frequencyLabel = obj.optString("frequencyLabel", ""),
        lengthWeeks = obj.optString("lengthWeeks", ""),
        compounds = compounds
    )
}

internal fun SavedBlendDto.toJson(): JSONObject = JSONObject()
    .put("presetName", presetName)
    .put("bacWater", bacWater)
    .put("targetDose", targetDose)
    .put("primaryIndex", primaryIndex)
    .put("frequencyLabel", frequencyLabel)
    .put("syringeLabel", syringeLabel)
    .put("peptides", JSONArray().apply {
        peptides.forEach { put(JSONObject().put("name", it.name).put("mg", it.mg)) }
    })

internal fun blendFromJson(obj: JSONObject): SavedBlendDto {
    val array = obj.getJSONArray("peptides")
    val peptides = (0 until array.length()).map { j ->
        val p = array.getJSONObject(j)
        BlendPeptideDto(p.getString("name"), p.getString("mg"))
    }
    return SavedBlendDto(
        presetName = obj.getString("presetName"),
        bacWater = obj.optString("bacWater", "2.0"),
        targetDose = obj.optString("targetDose", "250"),
        primaryIndex = obj.optInt("primaryIndex", 0),
        frequencyLabel = obj.optString("frequencyLabel", ""),
        syringeLabel = obj.optString("syringeLabel", ""),
        peptides = peptides
    )
}

/** Peptide presets are stored as an object keyed by preset name, not a list. */
internal fun SavedPeptideDto.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("vial", vial)
    .put("bac", bac)
    .put("dose", dose)
    .put("syringeLabel", syringeLabel)
    .put("frequencyLabel", frequencyLabel)
    .put("doseUnit", doseUnit)

internal fun peptideFromJson(presetName: String, obj: JSONObject) = SavedPeptideDto(
    presetName = presetName,
    name = obj.getString("name"),
    vial = obj.getString("vial"),
    bac = obj.getString("bac"),
    dose = obj.getString("dose"),
    syringeLabel = obj.optString("syringeLabel", ""),
    frequencyLabel = obj.optString("frequencyLabel", ""),
    doseUnit = obj.optString("doseUnit", PeptideUnit.MCG.key)
)

internal fun parsePeptides(json: String?): Loaded<SavedPeptideDto> {
    if (json.isNullOrBlank()) return Loaded(emptyList())
    val root = try {
        JSONObject(json)
    } catch (_: JSONException) {
        return Loaded(emptyList(), skipped = 1)
    }
    val items = mutableListOf<SavedPeptideDto>()
    var skipped = 0
    root.keys().forEach { key ->
        try {
            items += peptideFromJson(key, root.getJSONObject(key))
        } catch (_: JSONException) {
            skipped++
        }
    }
    return Loaded(items, skipped)
}

// ────────────────────────────────────────────────
// Tracking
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
        kitId?.let { put("kitId", it) }
        if (stackDraws.isNotEmpty()) {
            put("stackDraws", JSONArray().apply {
                stackDraws.forEach { put(JSONObject().put("vialId", it.vialId).put("volumeMl", it.volumeMl)) }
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
    }.orEmpty(),
    kitId = if (!obj.isNull("kitId")) obj.getString("kitId") else null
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
    plannedFrequencyLabel = if (!obj.isNull("plannedFrequencyLabel")) obj.getString("plannedFrequencyLabel") else null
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
        presetName?.let {
            put("presetName", it)
            put("presetKind", presetKind.key)
        }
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
    }.orEmpty(),
    presetKind = PresetKind.fromKey(if (!obj.isNull("presetKind")) obj.getString("presetKind") else null)
)

internal fun HghKit.toJson(): JSONObject = JSONObject()
    .put("id", id)
    .put("name", name)
    .put("totalVials", totalVials)
    .put("vialCapacityIu", vialCapacityIu)
    .put("dailyDoseIu", dailyDoseIu)
    .put("cadence", cadence.name)
    .put("startedAt", startedAtMillis)
    .put("compound", compound)
    .apply { finishedAtMillis?.let { put("finishedAt", it) } }

internal fun kitFromJson(obj: JSONObject) = HghKit(
    id = obj.getString("id"),
    name = obj.getString("name"),
    totalVials = obj.optInt("totalVials", 10),
    vialCapacityIu = obj.optDouble("vialCapacityIu", 10.0),
    dailyDoseIu = obj.optDouble("dailyDoseIu", 2.0),
    cadence = HghCadence.fromKey(obj.optString("cadence")),
    startedAtMillis = obj.getLong("startedAt"),
    finishedAtMillis = if (!obj.isNull("finishedAt")) obj.getLong("finishedAt") else null,
    compound = obj.optString("compound", HGH_COMPOUND)
)
