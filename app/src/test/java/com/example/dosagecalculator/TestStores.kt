package com.example.dosagecalculator

import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toPath
import java.io.File

/**
 * A real DataStore in a temp folder, so tests exercise the same store the app uses. Uses
 * [OkioStorage] (`Files.move(REPLACE_EXISTING)`) so repeated writes work reliably on Windows JVM
 * unit tests where `Build.VERSION.SDK_INT == 0` causes Android `FileStorage`'s `File.renameTo` to
 * fail when replacing an existing file. [close] waits for the store to shut down, which DataStore
 * requires before the same file is opened again.
 */
class TestStore(private val dir: File) {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(Dispatchers.IO + job)
    @Volatile private var writeError: Throwable? = null

    val store = AppStore(
        DataStoreFactory.create(
            storage = OkioStorage(
                fileSystem = FileSystem.SYSTEM,
                serializer = PreferencesSerializer,
                producePath = { File(dir, "test.preferences_pb").absolutePath.toPath() }
            ),
            scope = scope
        ),
        scope
    ) { err ->
        if (writeError == null) writeError = err
    }

    fun close() = runBlocking {
        store.flush()
        job.cancelAndJoin()
        writeError?.let { throw it }
    }
}

class FakeAlarms : ReminderAlarms {
    val scheduled = mutableListOf<String>()
    val cancelled = mutableListOf<String>()
    override fun schedule(reminder: ReminderRecord) {
        scheduled += reminder.id
    }

    override fun cancel(reminderId: String) {
        cancelled += reminderId
    }
}

/** Ids 1, 2, 3… so tests can refer to what they created. */
fun sequentialIds(): () -> String {
    var next = 0
    return { "id-${++next}" }
}
