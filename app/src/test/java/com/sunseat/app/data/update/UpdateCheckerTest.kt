package com.sunseat.app.data.update

import com.sunseat.app.data.settings.Settings
import com.sunseat.app.domain.update.ReleaseVersion
import com.sunseat.app.ui.navigation.InMemorySettings
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 앱을 열 때와 설정에서 직접 하는 새 버전 확인(#219, UPD-01~UPD-06). */
class UpdateCheckerTest {
    private val now = Instant.parse("2026-12-01T09:00:00Z")

    private class FakeReleases(var tag: String?) : ReleaseRepository {
        var calls = 0

        override suspend fun latestReleaseTag(): String? {
            calls++
            return tag
        }
    }

    private fun checker(settings: InMemorySettings, releases: FakeReleases, installed: String = "0.1.0", at: Instant = now) =
        UpdateChecker(settings, releases, installed) { at }

    @Test
    fun firstOpenChecksAndKeepsTheLatestVersion() = runTest {
        val settings = InMemorySettings()
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(1, releases.calls)
        assertEquals(now, settings.settings.value.updateCheckedAt)
        assertEquals("0.2.0", settings.settings.value.latestReleaseVersion)
    }

    @Test
    fun doesNotCheckAgainWithin24Hours() = runTest {
        val settings = InMemorySettings(Settings(updateCheckedAt = now.minus(Duration.ofHours(23))))
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(0, releases.calls)
    }

    @Test
    fun checksAgainAfter24HoursOrWhenTheClockMovedBack() = runTest {
        val releases = FakeReleases("v0.2.0")
        checker(InMemorySettings(Settings(updateCheckedAt = now.minus(Duration.ofHours(24)))), releases).checkIfDue()
        assertEquals(1, releases.calls)

        val movedBack = InMemorySettings(Settings(updateCheckedAt = now.plus(Duration.ofDays(2))))
        checker(movedBack, releases).checkIfDue()
        assertEquals(2, releases.calls)
        assertEquals(now, movedBack.settings.value.updateCheckedAt)
    }

    @Test
    fun doesNotCheckWhenAutoCheckIsOff() = runTest {
        val settings = InMemorySettings(Settings(updateCheckEnabled = false))
        val releases = FakeReleases("v0.2.0")

        checker(settings, releases).checkIfDue()

        assertEquals(0, releases.calls)
        assertNull(settings.settings.value.latestReleaseVersion)
    }

    @Test
    fun offlineLeavesNothingAndRetriesOnTheNextOpen() = runTest {
        val settings = InMemorySettings()
        val releases = FakeReleases(null)
        val checker = checker(settings, releases)

        checker.checkIfDue()
        assertNull(settings.settings.value.updateCheckedAt)
        assertNull(settings.settings.value.latestReleaseVersion)

        releases.tag = "v0.2.0"
        checker.checkIfDue()
        assertEquals(2, releases.calls)
        assertEquals("0.2.0", settings.settings.value.latestReleaseVersion)
    }

    @Test
    fun aTagOutsideTheVersionRuleCountsAsAFailure() = runTest {
        val settings = InMemorySettings()

        assertEquals(UpdateCheckResult.Failed, checker(settings, FakeReleases("nightly")).checkNow())
        assertNull(settings.settings.value.updateCheckedAt)
    }

    @Test
    fun manualCheckIgnoresTheAutoCheckSettingAndInterval() = runTest {
        val settings = InMemorySettings(Settings(updateCheckEnabled = false, updateCheckedAt = now.minusSeconds(60)))
        val releases = FakeReleases("v0.2.0")

        val result = checker(settings, releases).checkNow()

        assertEquals(UpdateCheckResult.Available(ReleaseVersion(0, 2, 0)), result)
        assertEquals(1, releases.calls)
        assertEquals("0.2.0", settings.settings.value.latestReleaseVersion)
    }

    @Test
    fun manualCheckReportsUpToDateAndFailure() = runTest {
        assertEquals(UpdateCheckResult.UpToDate, checker(InMemorySettings(), FakeReleases("v0.1.0")).checkNow())
        assertEquals(UpdateCheckResult.UpToDate, checker(InMemorySettings(), FakeReleases("v0.2.0-rc.1")).checkNow())
        assertEquals(UpdateCheckResult.Failed, checker(InMemorySettings(), FakeReleases(null)).checkNow())
    }

    @Test
    fun manualCheckStillReportsASkippedVersion() = runTest {
        val settings = InMemorySettings(Settings(skippedReleaseVersion = "0.2.0"))

        val result = checker(settings, FakeReleases("v0.2.0")).checkNow()

        assertEquals(UpdateCheckResult.Available(ReleaseVersion(0, 2, 0)), result)
    }

    @Test
    fun aSaveFailureDoesNotBreakTheCheck() = runTest {
        val broken = object : com.sunseat.app.data.settings.SettingsRepository {
            override val settings = kotlinx.coroutines.flow.MutableStateFlow(Settings())
            override val loaded = kotlinx.coroutines.flow.MutableStateFlow(true)
            override suspend fun update(transform: (Settings) -> Settings) = throw java.io.IOException("disk")
        }
        val result = UpdateChecker(broken, FakeReleases("v0.2.0"), "0.1.0") { now }.checkNow()
        assertEquals(UpdateCheckResult.Available(ReleaseVersion(0, 2, 0)), result)
    }
}
