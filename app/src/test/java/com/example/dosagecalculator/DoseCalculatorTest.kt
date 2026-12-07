package com.example.dosagecalculator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class DoseCalculatorTest {
    private val insulin30 = SYRINGE_OPTIONS[0]
    private val insulin100 = SYRINGE_OPTIONS[2]
    private val luer3 = SYRINGE_OPTIONS[3]
    private val twiceWeekly = FREQUENCY_OPTIONS[1]
    private val every3Days = FREQUENCY_OPTIONS[2]
    private val daily = FREQUENCY_OPTIONS[4]

    private fun <T> CalcResult<T>.ok(): T = (this as CalcResult.Ok<T>).value
    private fun value(input: String) = (parsePositive(input) as DecimalInput.Valid).value

    // Input parsing

    @Test
    fun commaDecimalIsNotTurnedIntoATenfoldDose() {
        assertEquals("2,5", sanitizeDecimalInput("2,5"))
        assertEquals(2.5, value(sanitizeDecimalInput("2,5")), 0.0)
        assertEquals(0.125, value("0,125"), 0.0)
    }

    @Test
    fun thousandsGroupingIsRejectedRatherThanGuessed() {
        assertEquals("Use 1.5 or 1500", fieldError("1,500"))
        assertEquals("Use 1.5 or 1500", fieldError("2,000,000"))
    }

    @Test
    fun invalidInputIsReportedNotTreatedAsZero() {
        assertEquals("Required", fieldError(""))
        assertEquals("Required", fieldError("   "))
        assertEquals("Not a number", fieldError("1.2.3"))
        assertEquals("Not a number", fieldError("."))
        assertEquals("Not a number", fieldError("1e5"))
        assertEquals("Must be above 0", fieldError("0"))
        assertEquals("Must be above 0", fieldError("0.0"))
    }

    @Test
    fun plainNumbersParse() {
        assertNull(fieldError("250"))
        assertEquals(0.5, value(".5"), 0.0)
        assertEquals(2.0, value("2."), 0.0)
    }

    // Syringe readings

    @Test
    fun overCapacityIsFlagged() {
        assertTrue(readSyringe(0.31, insulin30).overCapacity)
        assertFalse(readSyringe(0.30, insulin30).overCapacity)
    }

    @Test
    fun readingRoundsToNearestMark() {
        val reading = readSyringe(0.137, insulin100)
        assertEquals(0.14, reading.markMl, 1e-9)
        assertFalse(reading.belowSmallestMark)
    }

    @Test
    fun doseBelowSmallestMarkIsFlagged() {
        val reading = readSyringe(0.005, insulin100)
        assertTrue(reading.belowSmallestMark)
        assertTrue(readingWarnings(reading, insulin100).single().startsWith("Too small"))
    }

    @Test
    fun largeRoundingErrorProducesWarning() {
        val reading = readSyringe(0.03, insulin100)
        assertTrue(readingWarnings(reading, insulin100).single().contains("33%"))
    }

    @Test
    fun doseBetweenTwoMarksTakesTheLowerOne() {
        assertEquals(0.04, readSyringe(0.05, insulin100).markMl, 1e-9)
        assertEquals(0.02, readSyringe(0.03, insulin100).markMl, 1e-9)
    }

    @Test
    fun u100AndLuerFormatDifferently() {
        assertEquals("12.5 u (0.125 mL)", formatVolume(0.125, insulin100))
        assertEquals("0.125 mL", formatVolume(0.125, luer3))
    }

    @Test
    fun roundingDirectionMatchesTheChosenMark() {
        assertEquals(Rounding.Exact, readSyringe(0.14, insulin100).direction)
        assertEquals(Rounding.Down, readSyringe(0.128, insulin100).direction)
        // Halfway between two marks: the lower one wins, so this counts as rounding down.
        assertEquals(Rounding.Down, readSyringe(0.03, insulin100).direction)
        assertEquals(Rounding.Up, readSyringe(0.031, insulin100).direction)
    }

    @Test
    fun roundingLabelSaysHowFarAndWhichWay() {
        assertEquals("Exactly on a mark", roundingLabel(readSyringe(0.14, insulin100), insulin100))
        assertEquals(
            "Rounded up 0.3 u — over target",
            roundingLabel(readSyringe(0.137, insulin100), insulin100)
        )
        assertEquals(
            "Rounded down 1 u — under target",
            roundingLabel(readSyringe(0.03, insulin100), insulin100)
        )
    }

    @Test
    fun finerMarkSpacingIsHonoured() {
        // 0.155 mL is nearer 0.16 with 2-unit marks but nearer 0.15 with 1-unit marks.
        val oneUnitMarks = insulin100.withMarkSpacing(0.01)
        assertEquals(0.16, readSyringe(0.155, insulin100).markMl, 1e-9)
        assertEquals(0.15, readSyringe(0.155, oneUnitMarks).markMl, 1e-9)
        assertEquals(Rounding.Down, readSyringe(0.155, oneUnitMarks).direction)
    }

    @Test
    fun markSpacingOptionsCoverRealSyringes() {
        assertEquals(listOf(0.005, 0.01), markSpacingOptions(insulin30))
        assertEquals(listOf(0.01, 0.02), markSpacingOptions(insulin100))
        assertEquals(listOf(0.1, 0.2), markSpacingOptions(luer3))
        assertEquals("2 u", markSpacingLabel(insulin100, 0.02))
        assertEquals("0.5 u", markSpacingLabel(insulin30, 0.005))
        assertEquals("0.2 mL", markSpacingLabel(luer3, 0.2))
    }

    @Test
    fun fractionalMarksAreNotRoundedAway() {
        val halfUnitMarks = insulin30.withMarkSpacing(0.005)
        assertEquals("0.5 u", formatMark(0.005, halfUnitMarks))
        assertEquals("0.5 u (0.005 mL)", formatVolume(0.005, halfUnitMarks))
    }

    // Peptide

    @Test
    fun peptideDrawMatchesHandCalculation() {
        // 5 mg in 2 mL is 2500 mcg/mL, so 250 mcg is 0.1 mL.
        val result = calculatePeptide("5", "2.0", "250", insulin100, 2.0).ok()
        assertEquals(2500.0, result.concPerMl, 1e-9)
        assertEquals(0.1, result.drawMl, 1e-9)
        assertEquals(20, result.dosesInVial)
        assertEquals(250.0, result.markDose, 1e-6)
        assertEquals(10.0, result.weeksOfSupply, 1e-9)
    }

    @Test
    fun peptideWithNoWaterIsInvalidNotZeroUnits() {
        val result = calculatePeptide("5", "", "250", insulin100, 2.0)
        assertEquals(listOf("BAC water: Required"), (result as CalcResult.Invalid).problems)
    }

    @Test
    fun hghIuConversionMatchesSomatropinMedicalStandard() {
        val targetIu = 2.0
        val targetMcg = targetIu * (1000.0 / 3.0)
        assertEquals(666.666666, targetMcg, 1e-3)

        val result = calculatePeptide("3.33", "1.0", targetMcg.toString(), insulin100, 7.0).ok()
        assertEquals(0.200, result.drawMl, 1e-2)
        assertEquals(20.0, result.drawMl * 100.0, 0.1)
    }

    @Test
    fun iuVialAndDoseNeedNoConversion() {
        // 10 IU in 1 mL is 10 IU/mL, so 2 IU is 0.2 mL (20 u on a U-100 syringe).
        val result = calculatePeptide("10", "1.0", "2", insulin100, 7.0, PeptideUnit.IU).ok()
        assertEquals(10.0, result.concPerMl, 1e-9)
        assertEquals(0.2, result.drawMl, 1e-9)
        assertEquals(2.0, result.markDose, 1e-9)
        assertEquals(5, result.dosesInVial)
    }

    @Test
    fun quickPresetsGiveSensibleDraws() {
        // Guards against vial and dose units drifting apart again (an IU preset once drew 200 mL).
        HGH_QUICK_PRESETS.forEach { preset ->
            val result = calculatePeptide(
                preset.vialMg, preset.bacWaterMl, preset.defaultDose, insulin100, 7.0, preset.unit
            ).ok()
            assertFalse("${preset.id} is over capacity", result.reading.overCapacity)
            assertTrue("${preset.id} draws ${result.drawMl} mL", result.drawMl in 0.02..1.0)
        }
    }

    @Test
    fun peptideDoseAboveCapacityIsFlagged() {
        val result = calculatePeptide("1", "1", "500", insulin30, 2.0).ok()
        assertTrue(result.reading.overCapacity)
    }

    // Vial duration on presets

    private val twiceWeeklyLabel = "Twice Weekly (2x/wk)"

    @Test
    fun peptidePresetShowsHowLongItsVialLasts() {
        val preset = SavedPeptideDto("P", "BPC-157", "5", "2.0", "250", "", twiceWeeklyLabel)
        assertEquals("Vial lasts ~10.0 wks", preset.lastsLabel())
    }

    @Test
    fun blendPresetUsesItsDoseBasis() {
        val peptides = listOf(BlendPeptideDto("A", "5"), BlendPeptideDto("B", "10"))
        val byA = SavedBlendDto("B", "2", "250", 0, twiceWeeklyLabel, "", peptides)
        assertEquals("Vial lasts ~10.0 wks", byA.lastsLabel())
        assertEquals("Vial lasts ~20.0 wks", byA.copy(primaryIndex = 1).lastsLabel())
    }

    @Test
    fun stackPresetReportsTheFirstVialToRunOut() {
        // 0.6 mL and 0.5 mL per pin from 10 mL vials: 16 and 20 whole doses, or 8 and 10 weeks.
        val compounds = listOf(
            CompoundDataDto("A", "250", "300", "10"),
            CompoundDataDto("B", "200", "200", "10")
        )
        val preset = SavedCycleDto("S", "", twiceWeeklyLabel, "", compounds)
        assertEquals("First vial lasts ~8.0 wks", preset.lastsLabel())
        assertEquals(
            "Vial lasts ~8.0 wks",
            preset.copy(compounds = compounds.take(1)).lastsLabel()
        )
    }

    @Test
    fun presetsWithoutAScheduleOrValidInputsShowNoDuration() {
        val noSchedule = SavedPeptideDto("P", "BPC-157", "5", "2.0", "250", "", "")
        assertEquals(null, noSchedule.lastsLabel())
        assertEquals(null, noSchedule.copy(frequencyLabel = twiceWeeklyLabel, bac = "").lastsLabel())
    }

    // Blend

    private val blend = listOf(BlendInput("BPC-157", "5"), BlendInput("TB-500", "10"))

    @Test
    fun blendDoseFollowsChosenPeptide() {
        val byFirst = calculateBlend(blend, "2", "250", 0, insulin100, 2.0).ok()
        assertEquals(0.1, byFirst.drawMl, 1e-9)
        assertEquals(500.0, byFirst.lines[1].deliveredMcg, 1e-6)

        val bySecond = calculateBlend(blend, "2", "250", 1, insulin100, 2.0).ok()
        assertEquals(0.05, bySecond.drawMl, 1e-9)
        assertEquals(125.0, bySecond.lines[0].deliveredMcg, 1e-6)
    }

    @Test
    fun blendSupplyUsesWholeDoses() {
        val result = calculateBlend(blend, "2", "250", 0, insulin100, 2.0).ok()
        assertEquals(20, result.dosesInVial)
        assertEquals(10.0, result.weeksOfSupply, 1e-9)
    }

    @Test
    fun blendRejectsMissingPrimary() {
        assertTrue(calculateBlend(blend, "2", "250", 5, insulin100, 2.0) is CalcResult.Invalid)
    }

    @Test
    fun removingPeptideAbovePrimaryKeepsSamePeptide() {
        assertEquals(1, primaryIndexAfterRemoval(primaryIndex = 2, removedIndex = 0))
    }

    @Test
    fun removingPeptideBelowPrimaryLeavesIndexAlone() {
        assertEquals(1, primaryIndexAfterRemoval(primaryIndex = 1, removedIndex = 2))
    }

    @Test
    fun removingPrimaryIsReported() {
        assertEquals(-1, primaryIndexAfterRemoval(primaryIndex = 1, removedIndex = 1))
    }

    // Stack

    private val stack = listOf(
        CompoundInput("A", "250", "300", "10"),
        CompoundInput("B", "200", "200", "10")
    )

    @Test
    fun stackCumulativeDrawMatchesHandCalculation() {
        // Twice weekly: A is 150 mg at 250 mg/mL (0.6 mL), B is 100 mg at 200 mg/mL (0.5 mL).
        val result = calculateStack(stack, luer3, twiceWeekly, "12").ok()
        assertEquals(0.6, result.lines[0].drawMl, 1e-9)
        assertEquals(1.1, result.lines[1].reading.exactMl, 1e-9)
        assertEquals(24, result.totalPins)
    }

    @Test
    fun stackFlagsTotalAboveSyringeCapacity() {
        val result = calculateStack(stack, insulin100, twiceWeekly, "12").ok()
        assertFalse(result.lines[0].reading.overCapacity)
        assertTrue(result.total.overCapacity)
    }

    @Test
    fun vialsForCycleRoundUp() {
        // 0.6 mL x 24 pins = 14.4 mL, which takes two 10 mL vials.
        val line = calculateStack(stack, luer3, twiceWeekly, "12").ok().lines[0]
        assertEquals(14.4, line.mlForCycle, 1e-9)
        assertEquals(2, line.vialsForCycle)
    }

    @Test
    fun vialsForCycleDoNotRoundUpOnFloatingPointNoise() {
        val exact = listOf(CompoundInput("A", "100", "100", "12"))
        // 0.5 mL x 24 pins is exactly one 12 mL vial.
        assertEquals(1, calculateStack(exact, luer3, twiceWeekly, "12").ok().lines[0].vialsForCycle)
    }

    @Test
    fun scheduleWithFractionalFrequencyKeepsExactPinCount() {
        assertEquals(28, calculateStack(stack, luer3, every3Days, "12").ok().totalPins)
    }

    @Test
    fun blankCycleLengthIsInvalidNotAssumedToBeTwelveWeeks() {
        val result = calculateStack(stack, luer3, twiceWeekly, "")
        assertEquals(listOf("Length: Required"), (result as CalcResult.Invalid).problems)
    }

    @Test
    fun blankVialIsInvalidNotAssumedToBeTenMl() {
        val blankVial = listOf(CompoundInput("A", "250", "300", ""))
        val result = calculateStack(blankVial, luer3, twiceWeekly, "12")
        assertEquals(listOf("A vial: Required"), (result as CalcResult.Invalid).problems)
    }

    @Test
    fun stackWarnsWhenCompoundIsTooSmallToMeasure() {
        val tinySecond = listOf(
            CompoundInput("Test", "250", "200", "10"),
            CompoundInput("Tiny", "250", "2", "10")
        )
        val result = calculateStack(tinySecond, luer3, twiceWeekly, "12").ok()
        val warnings = stackWarnings(result, luer3)
        assertTrue(warnings.any { it.contains("Tiny") && it.contains("too small") })
    }

    @Test
    fun stackWarnsWhenCompoundIsOffMark() {
        val offMarkSecond = listOf(
            CompoundInput("Test", "250", "200", "10"),
            CompoundInput("Deca", "200", "60", "10")
        )
        val result = calculateStack(offMarkSecond, luer3, twiceWeekly, "12").ok()
        val warnings = stackWarnings(result, luer3)
        assertTrue(warnings.any { it.contains("Deca") && it.contains("33%") })
    }

    // Scheduling

    @Test
    fun twiceWeeklyAlternatesThreeAndFourDays() {
        assertEquals(listOf(0, 3, 7, 10, 14), (0..4).map { occurrenceDayOffset(it, 2.0) })
    }

    @Test
    fun everyThreeDaysAndEveryOtherDayStayEven() {
        assertEquals(listOf(0, 3, 6, 9), (0..3).map { occurrenceDayOffset(it, 7.0 / 3.0) })
        assertEquals(listOf(0, 2, 4, 6), (0..3).map { occurrenceDayOffset(it, 3.5) })
    }

    @Test
    fun nextOccurrenceIsStrictlyAfterNow() {
        val utc = TimeZone.getTimeZone("UTC")
        val start = Calendar.getInstance(utc).apply {
            clear()
            set(2026, Calendar.JANUARY, 1, 9, 0)
        }.timeInMillis
        val dayMs = 86_400_000L
        assertEquals(start, nextOccurrence(start, daily.pinsPerWeek, start - 1, utc))
        assertEquals(start + dayMs, nextOccurrence(start, daily.pinsPerWeek, start, utc))
    }

    @Test
    fun reminderKeepsClockTimeAcrossDaylightSaving() {
        val london = TimeZone.getTimeZone("Europe/London")
        val start = Calendar.getInstance(london).apply {
            clear()
            set(2026, Calendar.MARCH, 28, 9, 0)
        }.timeInMillis
        val next = nextOccurrence(start, 7.0, start + 1000L * 60 * 60 * 25, london)
        val reminder = Calendar.getInstance(london).apply { timeInMillis = next!! }
        assertEquals(30, reminder.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, reminder.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun siteSuggestionPrefersUnusedThenOldest() {
        val sites = listOf("Left", "Right", "Abdomen")
        assertEquals("Right", suggestNextSite(sites, listOf("Left")))
        assertEquals("Left", suggestNextSite(sites, listOf("Abdomen", "Right", "Left", "Right")))
        assertEquals("Left", suggestNextSite(sites, emptyList()))
    }

    // Smart dosing helpers

    @Test
    fun recommendSyringeSuggestsLargerWhenOverCapacity() {
        val recommended = recommendSyringe(0.6, insulin30)
        assertEquals(insulin100, recommended)
    }

    @Test
    fun recommendSyringeSuggestsFinerWhenOffMark() {
        // 0.03 mL on 1.0 mL insulin (0.02 mL marks) is 33% off mark; 0.3 mL insulin has 0.01 mL marks.
        val recommended = recommendSyringe(0.03, insulin100)
        assertEquals(insulin30, recommended)
        assertNull(recommendSyringe(0.20, insulin100))
    }

    @Test
    fun suggestCleanBacWaterLandsOnPrintedMark() {
        val suggestion = suggestCleanBacWater(5.0, 250.0, insulin100)
        assertTrue(suggestion != null)
        val reading = readSyringe(suggestion!!.drawMl, insulin100)
        assertEquals(0.0, reading.offMarkFraction, 0.005)
    }

    @Test
    fun peptideAndBlendWarnWhenDoseExceedsVial() {
        val peptide = calculatePeptide("1", "1", "1500", luer3, 2.0).ok()
        val pWarnings = peptideWarnings(peptide, luer3)
        assertTrue(pWarnings.any { it.startsWith("Dose exceeds vial") })
        assertEquals(WarningSeverity.CRITICAL, classifyWarning(pWarnings.first()))

        val blendRes = calculateBlend(listOf(BlendInput("A", "1")), "1", "1500", 0, luer3, 2.0).ok()
        val bWarnings = blendWarnings(blendRes, luer3)
        assertTrue(bWarnings.any { it.startsWith("Dose exceeds vial") })
    }

    @Test
    fun cycleTooShortForOneInjectionIsRejected() {
        val result = calculateStack(stack, luer3, FREQUENCY_OPTIONS[0], "0.5")
        assertTrue(result is CalcResult.Invalid)
        assertTrue((result as CalcResult.Invalid).problems.single().contains("Too short"))
    }
}
