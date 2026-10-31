package com.example.dosagecalculator

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators

private const val RELOCK_AFTER_MILLIS = 30_000L

/**
 * Keeps the unlocked state in memory, so a new process always asks again. The grace period stops
 * the file picker and the prompt itself from relocking the app.
 */
object AppLock {
    val ALLOWED_AUTHENTICATORS =
        Authenticators.BIOMETRIC_WEAK or Authenticators.DEVICE_CREDENTIAL

    private var unlocked = false
    private var stoppedAt: Long? = null

    fun isAvailable(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS) ==
            BiometricManager.BIOMETRIC_SUCCESS

    /** If the device's screen lock was removed the app opens, rather than shutting the user out for good. */
    fun needsUnlock(context: Context): Boolean {
        if (!StorageHelper.loadAppLock(context) || !isAvailable(context)) return false
        val stopped = stoppedAt
        return !unlocked ||
            (stopped != null && SystemClock.elapsedRealtime() - stopped > RELOCK_AFTER_MILLIS)
    }

    fun markUnlocked() {
        unlocked = true
        stoppedAt = null
    }

    fun markStopped() {
        stoppedAt = SystemClock.elapsedRealtime()
    }
}
