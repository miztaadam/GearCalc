package com.example.dosagecalculator

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Calendar
import java.util.TimeZone

/**
 * The ViewModels against a real store: what the user enters, through the ViewModel, to the dose
 * shown and what gets saved. The IU bug lived in exactly this step, which the calculator tests
 * couldn't see.
 */
class ViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var testStore: TestStore
    private val store get() = testStore.store
    private val calculators get() = CalculatorRepository(store)
    private val tracking get() = TrackingRepository(store)
    private val alarms = FakeAlarms()
    private val originalZone = TimeZone.getDefault()

    /** Wednesday 4 November 2026, midday UTC. */
    private val now = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(2026, Calendar.NOVEMBER, 4, 12, 0)
    }.timeInMillis

    @Before
    fun setUp() {
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        testStore = TestStore(folder.root)
    }

    @After
    fun tearDown() {
        testStore.close()
        TimeZone.setDefault(originalZone)
    }

    private fun tracker() = TrackerViewModel(tracking, alarms, clock = { now }, newId = sequentialIds())

    private fun ok(result: CalcResult<PeptideResult>) = (result as CalcResult.Ok).value

    // Peptide

    @Test
    fun hghQuickPresetDrawsTwoTenthsOfAMillilitre() {
        val vm = PeptideViewModel(calculators)
        vm.applyQuickPreset(HGH_QUICK_PRESETS.first { it.id == "hgh_10iu" })
        val result = ok(vm.result)
        assertEquals(PeptideUnit.IU, vm.unit)
        assertEquals(0.2, result.drawMl, 1e-9)
        assertEquals("20 u (0.2 mL)", formatVolume(result.drawMl, vm.selectedSyringe))
        assertEquals("≈ 667 mcg", vm.doseEquivalenceText)
    }

    @Test
    fun everyQuickPresetGivesADrawInsideTheSyringe() {
        val vm = PeptideViewModel(calculators)
        HGH_QUICK_PRESETS.forEach { preset ->
            vm.applyQuickPreset(preset)
            val result = ok(vm.result)
            assertFalse("${preset.id} is over capacity", result.reading.overCapacity)
            assertTrue("${preset.id} draws ${result.drawMl} mL", result.drawMl in 0.02..1.0)
        }
    }

    @Test
    fun loggingAnHghDoseKeepsItsIuUnit() {
        val vm = PeptideViewModel(calculators)
        vm.applyQuickPreset(HGH_QUICK_PRESETS.first { it.id == "hgh_36iu" })
        val request = vm.inputs.logRequest(ok(vm.result))
        assertEquals(HGH_COMPOUND, request.compound)
        assertEquals("2.0", request.doseAmount)
        assertEquals("IU", request.doseUnit)
        assertEquals(2.0 / 12.0, request.volumeMl, 1e-9)
    }

    @Test
    fun iuEquivalenceIsOnlyShownForSomatropin() {
        val vm = PeptideViewModel(calculators)
        vm.applyQuickPreset(HGH_QUICK_PRESETS.first { it.id == "bpc_5mg" })
        assertNull(vm.doseEquivalenceText)
        assertEquals(0.1, ok(vm.result).drawMl, 1e-9)
    }

    @Test
    fun editingAFieldClearsTheQuickPresetAndIsSaved() {
        val vm = PeptideViewModel(calculators)
        vm.applyQuickPreset(HGH_QUICK_PRESETS.first())
        vm.desiredDoseMcgInput = "3"
        vm.onInputEdited()
        assertNull(vm.activeQuickPresetId)

        val reopened = PeptideViewModel(calculators)
        assertEquals("3", reopened.desiredDoseMcgInput)
        assertEquals(PeptideUnit.IU, reopened.unit)
        assertEquals(0.3, ok(reopened.result).drawMl, 1e-9)
    }

    @Test
    fun badInputIsReportedNotCalculated() {
        val vm = PeptideViewModel(calculators)
        vm.bacWaterMlInput = ""
        assertTrue(vm.result is CalcResult.Invalid)
    }

    @Test
    fun peptidePresetsSaveLoadAndUndoDelete() {
        val vm = PeptideViewModel(calculators)
        vm.applyQuickPreset(HGH_QUICK_PRESETS.first())
        vm.presetNameInput = "Morning HGH"
        assertTrue(vm.savePreset())
        vm.applyQuickPreset(HGH_QUICK_PRESETS.last())
        vm.loadPreset("Morning HGH")
        assertEquals(PeptideUnit.IU, vm.unit)

        val undo = vm.deletePreset("Morning HGH")!!
        assertTrue(vm.savedPresets.isEmpty())
        undo()
        assertEquals(listOf("Morning HGH"), vm.savedPresets.map { it.presetName })
    }

    // Oil stack

    @Test
    fun newStackStartsWithTheDefaultAndSavesIt() {
        val vm = StackViewModel(calculators)
        val result = (vm.result as CalcResult.Ok).value
        // 300 mg/week of 250 mg/mL is 1.2 mL a week, split across the default schedule.
        assertEquals(1.2 / DEFAULT_FREQUENCY.pinsPerWeek, result.total.exactMl, 1e-9)
        assertNotNull("the starting stack is persisted for backups", store.string(StoreKeys.ACTIVE_STACK))
    }

    @Test
    fun stackEditsAndPresetsSurviveReopening() {
        val vm = StackViewModel(calculators)
        vm.addCompound()
        vm.compounds[1].weeklyDoseInput = "200"
        vm.saveActive()
        vm.presetNameInput = "Bulk"
        assertTrue(vm.savePreset())

        val reopened = StackViewModel(calculators)
        assertEquals(2, reopened.compounds.size)
        assertEquals("200", reopened.compounds[1].weeklyDoseInput)
        assertEquals(listOf("Bulk"), reopened.savedPresets.map { it.cycleName })
    }

    @Test
    fun markSpacingIsRememberedPerSyringe() {
        val vm = StackViewModel(calculators)
        vm.setMarkSpacing(0.2)
        val label = vm.selectedSyringe.label
        assertEquals(0.2, StackViewModel(calculators).selectedSyringe.markMl, 1e-9)
        assertEquals(0.2, calculators.syringeMarks()[label]!!, 1e-9)
    }

    // Blend

    @Test
    fun removingTheBasisPeptideFallsBackToTheFirst() {
        val vm = BlendViewModel(calculators)
        vm.primaryIndex = 1
        assertTrue(vm.removePeptide(1))
        assertEquals(0, vm.primaryIndex)
        assertTrue(vm.result is CalcResult.Ok)
    }

    @Test
    fun blendPresetsSaveLoadAndUndoDelete() {
        val vm = BlendViewModel(calculators)
        vm.presetNameInput = "Glow Blend"
        vm.bacWaterMlInput = "3.0"
        assertTrue(vm.savePreset())

        vm.bacWaterMlInput = "1.0"
        vm.loadPreset("Glow Blend")
        assertEquals("3.0", vm.bacWaterMlInput)

        val undo = vm.deletePreset("Glow Blend")!!
        assertTrue(vm.savedPresets.isEmpty())
        undo()
        assertEquals(listOf("Glow Blend"), vm.savedPresets.map { it.presetName })
    }

    @Test
    fun addingPeptidesAndSavingActiveState() {
        val vm = BlendViewModel(calculators)
        val initialSize = vm.blendPeptides.size
        vm.addPeptide()
        assertEquals(initialSize + 1, vm.blendPeptides.size)

        val reopened = BlendViewModel(calculators)
        assertEquals(initialSize + 1, reopened.blendPeptides.size)
    }

    // Log, vials and kits

    private fun startKit(vm: TrackerViewModel): HghKit {
        val kit = vm.newKit("", 10, 10.0, 2.0, HghCadence.EVERY_DAY)
        vm.startKit(kit)
        return kit
    }

    private fun today(): KitDay = kitDays(HghCadence.EVERY_DAY, now).first { it.dayMillis == startOfDay(now) }

    @Test
    fun tickingAKitDayLogsTheDoseAndUntickingRemovesIt() {
        val vm = tracker()
        val kit = startKit(vm)
        vm.toggleKitDay(kit, today())
        val entry = vm.entries.single()
        assertEquals(kit.id, entry.kitId)
        assertEquals("2", entry.doseAmount)
        assertEquals("IU", entry.doseUnit)
        assertEquals(now, entry.takenAtMillis)
        assertEquals(2.0, vm.kitStatus(kit).usedIu, 1e-9)

        vm.toggleKitDay(kit, today())
        assertTrue(vm.entries.isEmpty())
        assertEquals(0.0, vm.kitStatus(kit).usedIu, 1e-9)
    }

    @Test
    fun futureDaysCantBeTicked() {
        val vm = tracker()
        val kit = startKit(vm)
        vm.toggleKitDay(kit, kitDays(kit.cadence, now).first { it.isFuture })
        assertTrue(vm.entries.isEmpty())
    }

    @Test
    fun changingTheDailyDoseLeavesLoggedDaysAlone() {
        val vm = tracker()
        val kit = startKit(vm)
        val days = kitDays(kit.cadence, now)
        vm.toggleKitDay(kit, days[0])
        vm.updateKit(kit.copy(dailyDoseIu = 4.0))
        vm.toggleKitDay(vm.activeKit!!, days[1])
        assertEquals(6.0, vm.kitStatus(vm.activeKit!!).usedIu, 1e-9)
    }

    @Test
    fun anHghDoseLoggedInIuCountsTowardTheKit() {
        val vm = tracker()
        val kit = startKit(vm)
        vm.startDraft(compound = HGH_COMPOUND, doseAmount = "2.5", doseUnit = "IU", volumeMl = 0.25)
        assertEquals(kit.id, vm.draft!!.kitId)
        vm.saveDraft("Left abdomen")
        assertEquals(2.5, vm.kitStatus(kit).usedIu, 1e-9)

        vm.startDraft(compound = HGH_COMPOUND, doseAmount = "1", doseUnit = "mg")
        assertNull("other units don't count", vm.draft!!.kitId)
        vm.startDraft(compound = "BPC-157", doseAmount = "250", doseUnit = "IU")
        assertNull("other compounds don't count", vm.draft!!.kitId)
    }

    @Test
    fun deletingALoggedDoseTakesItOffTheKit() {
        val vm = tracker()
        val kit = startKit(vm)
        vm.toggleKitDay(kit, today())
        val undo = vm.deleteEntry(vm.entries.single())
        assertEquals(0.0, vm.kitStatus(kit).usedIu, 1e-9)
        undo()
        assertEquals(2.0, vm.kitStatus(kit).usedIu, 1e-9)
    }

    @Test
    fun startingANewKitFinishesTheOldOne() {
        val vm = tracker()
        val first = startKit(vm)
        val second = vm.newKit("Second", 5, 36.0, 3.0, HghCadence.FIVE_TWO)
        vm.startKit(second)
        assertEquals(second.id, vm.activeKit!!.id)
        assertEquals(now, vm.kits.first { it.id == first.id }.finishedAtMillis)

        val undo = vm.deleteKit(second)
        assertEquals("deleting the active kit leaves none active", null, vm.activeKit)
        undo()
        assertEquals(second.id, vm.activeKit!!.id)
    }

    @Test
    fun logEntriesDrawFromVialsAndGiveItBackWhenDeleted() {
        val vm = tracker()
        vm.addVial(vm.newVial("Test E", 10.0, now, 0.5, DEFAULT_FREQUENCY.label))
        vm.startDraft(compound = "Test E", doseAmount = "125", doseUnit = "mg", volumeMl = 0.5)
        vm.saveDraft("Left glute")
        assertEquals(9.5, vm.vials.single().remainingMl, 1e-9)
        vm.deleteEntry(vm.entries.single())
        assertEquals(10.0, vm.vials.single().remainingMl, 1e-9)
    }

    @Test
    fun remindersScheduleAndCancelAlarms() {
        val vm = tracker()
        vm.addReminder("Test E", DEFAULT_FREQUENCY, startOfDay(now), 9, 0, "125", "mg", 12.0)
        val reminder = vm.reminders.single()
        assertEquals(listOf(reminder.id), alarms.scheduled)
        vm.deleteReminder(reminder)
        assertEquals(listOf(reminder.id), alarms.cancelled)
    }

    @Test
    fun trackingSurvivesReopening() {
        val vm = tracker()
        val kit = startKit(vm)
        vm.toggleKitDay(kit, today())
        val reopened = tracker()
        assertEquals(1, reopened.entries.size)
        assertEquals(kit.id, reopened.activeKit!!.id)
        assertEquals(2.0, reopened.kitStatus(reopened.activeKit!!).usedIu, 1e-9)
    }
}
