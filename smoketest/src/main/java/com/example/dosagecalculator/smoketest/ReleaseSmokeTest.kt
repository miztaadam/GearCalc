package com.example.dosagecalculator.smoketest

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val PACKAGE = "com.example.dosagecalculator.qa"
private const val ACTIVITY = "com.example.dosagecalculator.MainActivity"
private const val TIMEOUT = 10_000L

/**
 * Launches the optimised app from a clean install and checks the doses it shows and that the log,
 * the HGH kit and saving all work. Text matches the app's English strings, so run it on a device
 * set to English.
 */
@RunWith(AndroidJUnit4::class)
class ReleaseSmokeTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before
    fun startFresh() {
        device.executeShellCommand("pm clear $PACKAGE")
        launch()
    }

    private fun launch() {
        device.executeShellCommand("am start -W -n $PACKAGE/$ACTIVITY")
        assertNotNull("the app didn't start", device.wait(Until.hasObject(By.pkg(PACKAGE).depth(0)), TIMEOUT))
    }

    private fun find(selector: BySelector, what: String): UiObject2 =
        device.wait(Until.findObject(selector), TIMEOUT) ?: throw AssertionError("Not on screen: $what")

    private fun tap(text: String) = find(By.text(text), text).click()

    private fun expect(text: String) {
        find(By.text(text), text)
    }

    private fun expectContaining(text: String) {
        find(By.textContains(text), text)
    }

    /** A log row shows the compound and the dose as separate texts. */
    private fun expectLogEntry(compound: String, dose: String) {
        expect(compound)
        expect(dose)
    }

    /** The result bar shows the reading as separate texts: the units, "u", and the volume in mL. */
    private fun expectDose(units: String, ml: String) {
        expect(units)
        expect("$ml mL")
    }

    @Test
    fun calculatesDosesTracksAKitAndRemembersEverything() {
        // Onboarding, once.
        tap("Next")
        tap("Next")
        tap("Get started")
        expect("Calculate")

        // Oil stack: the default 300 mg/week of 250 mg/mL, twice weekly, is 0.6 mL a pin, which
        // the default 1 mL insulin syringe reads as 60 units.
        expectDose("60", "0.6")

        // Peptide doses, including the IU presets that once drew 200 mL.
        tap("Peptide")
        tap("HGH 10 IU")
        expectDose("20", "0.2")
        tap("HGH 36 IU")
        expectDose("16.7", "0.167")
        expectContaining("Rounded down 0.7 u")
        tap("BPC-157 5mg")
        expectDose("10", "0.1")

        // Start an HGH kit and tick today, which logs the dose.
        tap("Vials")
        tap("Track an HGH Kit")
        tap("Start Kit")
        val today = SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date())
        find(By.descStartsWith(today), "today's kit tile").click()
        expect("Active Vial Progress: 2 / 10 IU used")

        tap("Log")
        expectLogEntry("HGH (Somatropin)", "2 IU")

        // Everything is saved, and the app reopens where it was left.
        device.executeShellCommand("am force-stop $PACKAGE")
        launch()
        expectLogEntry("HGH (Somatropin)", "2 IU")
        tap("Vials")
        expect("Active Vial Progress: 2 / 10 IU used")
    }
}
