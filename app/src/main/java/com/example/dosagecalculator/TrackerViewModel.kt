package com.example.dosagecalculator

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import java.util.UUID

/** The log, vials, reminders and HGH kits. */
class TrackerViewModel(
    private val repository: TrackingRepository,
    private val alarms: ReminderAlarms,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() }
) : ViewModel() {
    var entries by mutableStateOf<List<InjectionEntry>>(emptyList())
        private set
    var vials by mutableStateOf<List<VialRecord>>(emptyList())
        private set
    var reminders by mutableStateOf<List<ReminderRecord>>(emptyList())
        private set
    var kits by mutableStateOf<List<HghKit>>(emptyList())
        private set
    var unreadableRecords by mutableIntStateOf(0)
        private set
    var draft by mutableStateOf<LogDraft?>(null)
    var vialDraft by mutableStateOf<VialDraft?>(null)
    var presets by mutableStateOf<List<SavedCycleDto>>(emptyList())
        private set

    init {
        reload()
    }

    fun reload() {
        val log = repository.log()
        val storedVials = repository.vials()
        val storedReminders = repository.reminders()
        val storedKits = repository.kits()
        entries = log.items.sortedByDescending { it.takenAtMillis }
        vials = storedVials.items
        reminders = storedReminders.items
        kits = storedKits.items
        unreadableRecords = log.skipped + storedVials.skipped + storedReminders.skipped + storedKits.skipped
    }

    // ────────────────────────────────────────────────
    // Log
    // ────────────────────────────────────────────────

    fun startDraft(
        compound: String = "",
        doseAmount: String = "",
        doseUnit: String = DOSE_UNITS[0],
        volumeMl: Double? = null,
        takenAtMillis: Long = clock(),
        reminderId: String? = null,
        vialName: String = compound,
        vialDraws: List<Pair<String, Double>> = emptyList()
    ) {
        val name = compound.trim()
        draft = LogDraft(
            compound = name,
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            volumeInput = volumeMl?.let(::trimNumber).orEmpty(),
            takenAtMillis = takenAtMillis,
            site = null,
            vialId = if (vialDraws.isEmpty()) matchVial(vials, vialName)?.id else null,
            reminderId = reminderId
                ?: reminders.find { it.label.equals(name, ignoreCase = true) }?.id
                ?: reminders.find { logRequestFor(it)?.compound.equals(name, ignoreCase = true) }?.id,
            stackDraws = vialDraws.mapNotNull { (vialLabel, ml) ->
                matchVial(vials, vialLabel)?.let { VialDraw(it.id, ml) }
            },
            kitId = kitFor(name, doseUnit)?.id
        )
    }

    /** An IU dose of somatropin counts toward the active kit unless the user turns that off. */
    fun kitFor(compound: String, doseUnit: String): HghKit? =
        activeKit?.takeIf {
            doseUnit.equals(PeptideUnit.IU.doseUnit, ignoreCase = true) &&
                (compound.equals(it.compound, ignoreCase = true) || isSomatropin(compound))
        }

    /** Logging a past dose keeps its scheduled time, so it lands on the right day. */
    fun startDraftForReminder(reminderId: String, atMillis: Long? = null) {
        val reminder = reminders.find { it.id == reminderId } ?: return
        val takenAtMillis = minOf(atMillis ?: Long.MAX_VALUE, clock())
        val request = logRequestFor(reminder)
        if (request != null) {
            startDraft(
                compound = request.compound,
                doseAmount = request.doseAmount,
                doseUnit = request.doseUnit,
                volumeMl = request.volumeMl,
                takenAtMillis = takenAtMillis,
                reminderId = reminder.id,
                vialDraws = request.vialDraws
            )
        } else {
            startDraft(
                compound = reminder.label,
                doseAmount = reminder.doseAmount,
                doseUnit = reminder.doseUnit,
                takenAtMillis = takenAtMillis,
                reminderId = reminder.id
            )
        }
    }

    private fun presetFor(reminder: ReminderRecord): SavedCycleDto? =
        reminder.presetName?.let { name -> presets.find { it.cycleName.equals(name, ignoreCase = true) } }

    private fun logRequestFor(reminder: ReminderRecord): LogDoseRequest? {
        val frequency = reminder.frequency() ?: return null
        return presetFor(reminder)?.logRequest(frequency)
    }

    /** Keeps linked reminders matching their presets. A deleted preset leaves its reminder as it was. */
    fun syncPresets(updated: List<SavedCycleDto>) {
        presets = updated
        val synced = reminders.map { reminder -> presetFor(reminder)?.let(reminder::syncedWith) ?: reminder }
        if (synced == reminders) return
        val changed = synced.filter { it !in reminders }
        updateReminders(synced)
        changed.forEach(alarms::schedule)
    }

    fun startCycle(preset: SavedCycleDto, start: CycleStart) {
        val reminder = ReminderRecord(
            id = newId(),
            label = preset.cycleName,
            frequencyLabel = preset.frequencyLabel,
            startMillis = start.startMillis,
            enabled = true,
            weekOffsets = start.weekOffsets
        ).syncedWith(preset)
        updateReminders(reminders + reminder)
        alarms.schedule(reminder)
    }

    fun startEditing(entry: InjectionEntry) {
        draft = LogDraft(
            compound = entry.compound,
            doseAmount = entry.doseAmount,
            doseUnit = entry.doseUnit,
            volumeInput = entry.volumeMl?.let(::trimNumber).orEmpty(),
            takenAtMillis = entry.takenAtMillis,
            site = entry.site,
            vialId = entry.vialId,
            reminderId = entry.reminderId,
            editingId = entry.id,
            stackDraws = entry.stackDraws,
            kitId = entry.kitId
        )
    }

    /** Returns the vial the dose came from, if logging it left that vial running low. */
    fun saveDraft(site: String): VialRecord? {
        val current = draft ?: return null
        val editing = entries.find { it.id == current.editingId }
        editing?.let(::restoreVolume)

        val volumeMl = (parsePositive(current.volumeInput) as? DecimalInput.Valid)?.value
        val entry = InjectionEntry(
            id = editing?.id ?: newId(),
            takenAtMillis = current.takenAtMillis,
            compound = current.compound.trim(),
            doseAmount = current.doseAmount,
            doseUnit = current.doseUnit,
            site = site,
            vialId = current.vialId,
            volumeMl = volumeMl,
            reminderId = current.reminderId,
            stackDraws = current.stackDraws,
            kitId = current.kitId
        )
        updateEntries(entries.filter { it.id != entry.id } + entry)
        applyDraws(entry)
        draft = null
        val usedVials = entry.draws().mapNotNull { draw -> vials.find { it.id == draw.vialId } }
        return usedVials.firstOrNull { forecast(it)?.isLow == true }
    }

    fun forecast(vial: VialRecord): VialForecast? = forecastVial(vial, reminders, entries, clock())

    /** Returns an undo action. Any volume the entry took from a vial goes back with it. */
    fun deleteEntry(entry: InjectionEntry): () -> Unit {
        updateEntries(entries.filter { it.id != entry.id })
        restoreVolume(entry)
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateEntries(entries.filter { it.id != entry.id } + entry)
                applyDraws(entry)
            }
        }
    }

    /** Applies every draw of [entry] in one vial update, so a stack drawing twice from a vial saves once. */
    private fun applyVialChanges(entry: InjectionEntry, change: (VialRecord, Double) -> VialRecord) {
        val entryDraws = entry.draws()
        if (entryDraws.isEmpty()) return
        val nextVials = vials.map { vial ->
            entryDraws.fold(vial) { acc, draw ->
                if (draw.vialId == acc.id) change(acc, draw.volumeMl) else acc
            }
        }
        updateVials(nextVials)
    }

    private fun applyDraws(entry: InjectionEntry) {
        applyVialChanges(entry) { vial, ml -> vial.afterDraw(ml) }
    }

    private fun restoreVolume(entry: InjectionEntry) {
        applyVialChanges(entry) { vial, ml -> vial.afterRestore(ml) }
    }

    // ────────────────────────────────────────────────
    // HGH kits
    // ────────────────────────────────────────────────

    /** The kit being used now: the newest one not replaced by another. */
    val activeKit: HghKit? get() = kits.lastOrNull { it.finishedAtMillis == null }

    fun kitStatus(kit: HghKit): KitStatus = kitStatus(kit, entries)

    /**
     * Ticking a day logs the kit's daily dose for it; unticking removes that day's kit doses from
     * the log. Future days can't be ticked, like any other log entry.
     */
    fun toggleKitDay(kit: HghKit, day: KitDay) {
        if (day.isFuture) return
        val dayEntries = entries.filter { it.kitId == kit.id && isoDay(it.takenAtMillis) == day.isoDate }
        if (dayEntries.isNotEmpty()) {
            updateEntries(entries - dayEntries.toSet())
        } else {
            updateEntries(entries + kit.logEntry(newId(), kitDoseTime(day.dayMillis, clock())))
        }
    }

    fun newKit(
        name: String,
        totalVials: Int,
        vialCapacityIu: Double,
        dailyDoseIu: Double,
        cadence: HghCadence,
        bacWaterMl: Double = 1.0
    ) = HghKit(
        id = newId(),
        name = name.trim().ifBlank { defaultKitName(totalVials, vialCapacityIu) },
        totalVials = totalVials,
        vialCapacityIu = vialCapacityIu,
        dailyDoseIu = dailyDoseIu,
        cadence = cadence,
        startedAtMillis = clock(),
        bacWaterMl = bacWaterMl
    )

    /** Starts [kit] as the active one; the kit it replaces is kept, marked finished. */
    fun startKit(kit: HghKit) {
        val now = clock()
        updateKits(kits.map { if (it.finishedAtMillis == null) it.copy(finishedAtMillis = now) else it } + kit)
    }

    fun updateKit(kit: HghKit) {
        updateKits(kits.map { if (it.id == kit.id) kit else it })
    }

    /** Returns an undo action. Logged doses stay in the log; they just no longer count toward a kit. */
    fun deleteKit(kit: HghKit): () -> Unit {
        val before = kits
        updateKits(kits - kit)
        return { updateKits(before) }
    }

    // ────────────────────────────────────────────────
    // Vials
    // ────────────────────────────────────────────────

    fun newVial(
        name: String,
        totalMl: Double,
        mixedAtMillis: Long,
        plannedDrawMl: Double?,
        frequencyLabel: String,
        discardAtMillis: Long? = null
    ) = VialRecord(
        id = newId(),
        name = name.trim(),
        totalMl = totalMl,
        remainingMl = totalMl,
        mixedAtMillis = mixedAtMillis,
        discardAtMillis = discardAtMillis,
        plannedDrawMl = plannedDrawMl,
        plannedFrequencyLabel = frequencyLabel
    )

    fun addVial(vial: VialRecord) = updateVials(vials + vial)

    fun updateVialRecord(updated: VialRecord) {
        updateVials(vials.map { if (it.id == updated.id) updated else it })
    }

    fun recordDraw(vial: VialRecord, ml: Double) = updateVial(vial.id) { it.afterDraw(ml) }

    fun recordDrawWithUndo(vial: VialRecord, ml: Double): () -> Unit {
        val before = vial.remainingMl
        updateVial(vial.id) { it.afterDraw(ml) }
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateVial(vial.id) { it.copy(remainingMl = before) }
            }
        }
    }

    /** Returns an undo action. */
    fun deleteVial(vial: VialRecord): () -> Unit {
        updateVials(vials.filter { it.id != vial.id })
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateVials(vials.filter { it.id != vial.id } + vial)
            }
        }
    }

    // ────────────────────────────────────────────────
    // Reminders
    // ────────────────────────────────────────────────

    fun addReminder(
        label: String,
        frequency: FrequencyOption,
        startDayMillis: Long,
        hour: Int,
        minute: Int,
        doseAmount: String,
        doseUnit: String,
        cycleWeeks: Double?,
        start: CycleStart? = null
    ) {
        val reminder = ReminderRecord(
            id = newId(),
            label = label.trim(),
            frequencyLabel = frequency.label,
            startMillis = start?.startMillis ?: firstReminderTime(startDayMillis, hour, minute, clock()),
            enabled = true,
            doseAmount = doseAmount,
            doseUnit = doseUnit,
            cycleWeeks = cycleWeeks,
            weekOffsets = start?.weekOffsets.orEmpty()
        )
        updateReminders(reminders + reminder)
        alarms.schedule(reminder)
    }

    fun updateReminder(updated: ReminderRecord) {
        updateReminders(reminders.map { if (it.id == updated.id) updated else it })
        if (updated.enabled) alarms.schedule(updated) else alarms.cancel(updated.id)
    }

    fun setReminderEnabled(reminder: ReminderRecord, enabled: Boolean) {
        val updated = reminder.copy(enabled = enabled)
        updateReminders(reminders.map { if (it.id == reminder.id) updated else it })
        alarms.schedule(updated)
    }

    /** Returns an undo action. */
    fun deleteReminder(reminder: ReminderRecord): () -> Unit {
        updateReminders(reminders.filter { it.id != reminder.id })
        alarms.cancel(reminder.id)
        var undone = false
        return {
            if (!undone) {
                undone = true
                updateReminders(reminders.filter { it.id != reminder.id } + reminder)
                alarms.schedule(reminder)
            }
        }
    }

    // ────────────────────────────────────────────────
    // Saving
    // ────────────────────────────────────────────────

    private fun updateEntries(updated: List<InjectionEntry>) {
        entries = updated.sortedByDescending { it.takenAtMillis }
        repository.saveLog(entries)
    }

    private fun updateVials(updated: List<VialRecord>) {
        vials = updated
        repository.saveVials(updated)
    }

    private fun updateVial(id: String, change: (VialRecord) -> VialRecord) {
        updateVials(vials.map { if (it.id == id) change(it) else it })
    }

    private fun updateReminders(updated: List<ReminderRecord>) {
        reminders = updated
        repository.saveReminders(updated)
    }

    private fun updateKits(updated: List<HghKit>) {
        kits = updated
        repository.saveKits(updated)
    }
}
