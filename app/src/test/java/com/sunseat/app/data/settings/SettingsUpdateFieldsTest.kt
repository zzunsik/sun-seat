package com.sunseat.app.data.settings

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import java.io.File
import java.time.Instant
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
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 새 버전 확인 값(#219)도 기존 DataStore 설정에 저장되고, 처음 값은 자동 확인 켬이다. */
class SettingsUpdateFieldsTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun store(file: File, scope: CoroutineScope) = PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { file.absolutePath.toPath() },
        scope = scope,
    )

    @Test
    fun updateValuesPersistAndClear() = runTest {
        val file = File(temporary.root, "settings.preferences_pb")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val firstScope = CoroutineScope(SupervisorJob() + dispatcher)
        val first = DataStoreSettingsRepository(store(file, firstScope), firstScope)
        first.loaded.first { it }
        assertTrue(first.settings.value.updateCheckEnabled)
        assertNull(first.settings.value.updateCheckedAt)

        val at = Instant.parse("2026-12-01T09:00:00Z")
        first.update { it.copy(updateCheckEnabled = false, updateCheckedAt = at, latestReleaseVersion = "0.2.0", skippedReleaseVersion = "0.2.0") }
        first.settings.first { it.updateCheckedAt == at }
        firstScope.coroutineContext[Job]!!.cancelAndJoin()

        val secondScope = CoroutineScope(SupervisorJob() + dispatcher)
        val second = DataStoreSettingsRepository(store(file, secondScope), secondScope)
        second.loaded.first { it }
        val saved = second.settings.value
        assertEquals(false, saved.updateCheckEnabled)
        assertEquals(at, saved.updateCheckedAt)
        assertEquals("0.2.0", saved.latestReleaseVersion)
        assertEquals("0.2.0", saved.skippedReleaseVersion)

        second.update { it.copy(skippedReleaseVersion = null) }
        assertNull(second.settings.first { it.skippedReleaseVersion == null }.skippedReleaseVersion)
        secondScope.coroutineContext[Job]!!.cancelAndJoin()
    }
}
