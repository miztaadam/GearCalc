package com.example.dosagecalculator

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.dosagecalculator.ui.theme.DosagecalculatorTheme
import kotlinx.coroutines.delay
import android.graphics.Color as AndroidColor

class MainActivity : FragmentActivity() {
    private val settings: SettingsRepository get() = appContainer.settings

    private var openLogRequest by mutableStateOf<OpenLogRequest?>(null)
    private var isLocked by mutableStateOf(false)
    private var lockEnabled by mutableStateOf(false)
    private var enablingLock = false
    private lateinit var biometricPrompt: BiometricPrompt

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        biometricPrompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    // Cancelling the prompt while turning the lock on must not leave it half-enabled.
                    enablingLock = false
                }
            }
        )
        lockEnabled = settings.appLock
        updateSecureFlag()
        if (savedInstanceState == null) handleIntent(intent)

        setContent {
            var isDarkMode by remember { mutableStateOf(settings.darkMode) }

            DisposableEffect(isDarkMode) {
                val barStyle = if (isDarkMode) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
                onDispose {}
            }

            var splashVisible by remember { mutableStateOf(true) }
            LaunchedEffect(Unit) { delay(900); splashVisible = false }
            var onboardingDone by remember { mutableStateOf(settings.onboardingDone) }

            DosagecalculatorTheme(darkTheme = isDarkMode, dynamicColor = false) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                        if (isLocked) {
                            LockScreen(onUnlock = ::promptForAuthentication)
                        } else if (!onboardingDone) {
                            OnboardingScreen(onFinish = {
                                settings.onboardingDone = true
                                onboardingDone = true
                            })
                        } else {
                            MainAppScreen(
                                settings = settings,
                                isDarkMode = isDarkMode,
                                onThemeToggle = { newMode ->
                                    isDarkMode = newMode
                                    settings.darkMode = newMode
                                },
                                lockEnabled = lockEnabled,
                                onLockToggle = ::toggleLock,
                                openLogRequest = openLogRequest,
                                onOpenLogHandled = { openLogRequest = null }
                            )
                        }
                    }
                    AnimatedVisibility(visible = splashVisible, exit = fadeOut(tween(320))) {
                        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                AppsByAdamMark(size = 56.dp)
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    stringResource(R.string.app_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    stringResource(R.string.app_tagline),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isLocked = AppLock.needsUnlock(this, settings.appLock)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) AppLock.markStopped()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val action = intent?.action
        if (action != ACTION_OPEN_LOG && action != ACTION_LOG_DOSE) return
        val reminderId = intent.getStringExtra(EXTRA_REMINDER_ID)
        reminderId?.let { NotificationManagerCompat.from(this).cancel(reminderNotificationId(it)) }
        openLogRequest = OpenLogRequest(reminderId.takeIf { action == ACTION_LOG_DOSE })
    }

    private fun toggleLock() {
        if (lockEnabled) {
            saveLockSetting(false)
        } else {
            enablingLock = true
            promptForAuthentication()
        }
    }

    private fun promptForAuthentication() {
        biometricPrompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.unlock_prompt_title))
                .setAllowedAuthenticators(AppLock.ALLOWED_AUTHENTICATORS)
                .build()
        )
    }

    private fun onAuthenticated() {
        if (enablingLock) {
            enablingLock = false
            saveLockSetting(true)
        }
        AppLock.markUnlocked()
        isLocked = false
    }

    private fun saveLockSetting(enabled: Boolean) {
        lockEnabled = enabled
        settings.appLock = enabled
        updateSecureFlag()
    }

    /** Keeps the locked app's contents out of the recent apps screen. */
    private fun updateSecureFlag() {
        if (lockEnabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}
