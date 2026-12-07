package com.sunseat.app.data.settings

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.Path.Companion.toPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 바뀐 점을 마지막으로 본 버전(#221)도 DataStore 설정에 남고, 처음에는 비어 있다. */
class SettingsWhatsNewFieldTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun store(file: File, scope: CoroutineScope) = PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.absolutePath.toPath() },
        scope = scope,
    )

    @Test
    fun seenVersionPersists() = runTest {
        val file = File(temporary.root, "settings.preferences_pb")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val firstScope = CoroutineScope(SupervisorJob() + dispatcher)
        val first = DataStoreSettingsRepository(store(file, firstScope), firstScope)
        first.loaded.first { it }
        assertNull(first.settings.value.whatsNewSeenVersion)
        first.update { it.copy(whatsNewSeenVersion = "0.2.0") }
        first.settings.first { it.whatsNewSeenVersion == "0.2.0" }
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val secondScope = CoroutineScope(SupervisorJob() + dispatcher)
        val second = DataStoreSettingsRepository(store(file, secondScope), secondScope)
        second.loaded.first { it }
        assertEquals("0.2.0", second.settings.value.whatsNewSeenVersion)
        secondScope.coroutineContext[Job]!!.cancelAndJoin()
    }
}
