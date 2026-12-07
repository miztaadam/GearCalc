package com.example.dosagecalculator

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * The app's one shared data layer. Everything that reads or writes saved data gets it from here,
 * so screens, the reminder receiver and backups all see the same in-memory state.
 */
class AppContainer(val store: AppStore, val alarms: ReminderAlarms, val db: AppDatabase? = null) {
    val settings = SettingsRepository(store)
    val calculators = CalculatorRepository(store)
    val tracking = TrackingRepository(store, db)
    val backup = BackupManager(store, tracking, alarms)

    init {
        Migrations.run(store)
    }

    companion object {
        fun create(context: Context): AppContainer {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val db = AppDatabase.getInstance(context)
            val dataStore = PreferenceDataStoreFactory.create(
                // Copies everything from the old SharedPreferences file on first launch, then deletes it.
                migrations = listOf(SharedPreferencesMigration(context, StoreKeys.LEGACY_PREFS)),
                scope = scope,
                produceFile = { context.preferencesDataStoreFile("dosage") }
            )
            val store = AppStore(dataStore, scope) { Log.w("AppStore", "Saved data could not be written", it) }
            return AppContainer(store, AndroidReminderAlarms(context), db)
        }
    }
}

class DosageApp : Application() {
    val container: AppContainer by lazy { AppContainer.create(this) }

    override fun onCreate() {
        super.onCreate()
        ReminderScheduler.ensureChannel(this)
        container.tracking.reminders().items.forEach(container.alarms::schedule)
    }
}

val Context.appContainer: AppContainer get() = (applicationContext as DosageApp).container

private val CreationExtras.container: AppContainer
    get() = (this[APPLICATION_KEY] as DosageApp).container

/** Builds every ViewModel with its dependencies from the [AppContainer]. */
val AppViewModelFactory = viewModelFactory {
    initializer { StackViewModel(container.calculators) }
    initializer { PeptideViewModel(container.calculators) }
    initializer { BlendViewModel(container.calculators) }
    initializer { TrackerViewModel(container.tracking, container.alarms) }
}
