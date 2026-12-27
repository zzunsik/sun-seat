package com.sunseat.app.data.update

import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 바뀐 점 기록(#221): 닫으면 지금 버전을 본 것으로 남겨 다시 띄우지 않고, 처음 설치는 띄우지 않고 남기기만 한다. */
class WhatsNewTrackerTest {
    private class Memory(initial: Settings) : SettingsRepository {
        override val settings = MutableStateFlow(initial)
        override val loaded = MutableStateFlow(true)
        override suspend fun update(transform: (Settings) -> Settings) = settings.update(transform)
    }

    private fun tracker(store: Memory, installed: String = "0.2.0", asUpdate: Boolean = false) =
        WhatsNewTracker(store, installed, asUpdate, listOf("0.2.0"))

    @Test fun upgradeShowsOnceAndClosingStopsIt() = runTest {
        val store = Memory(Settings(whatsNewSeenVersion = "0.1.0"))
        val first = tracker(store)
        assertEquals("0.2.0", first.onLaunch())
        // 닫기 전에 다시 열면(앱이 끝났다) 또 보인다.
        assertEquals("0.1.0", store.settings.value.whatsNewSeenVersion)
        assertEquals("0.2.0", tracker(store).onLaunch())

        first.markSeen()
        assertEquals("0.2.0", store.settings.value.whatsNewSeenVersion)
        assertNull(first.onLaunch())
        // 다음에 앱을 열어도 다시 뜨지 않는다.
        assertNull(tracker(store).onLaunch())
    }

    @Test fun freshInstallRecordsWithoutShowing() = runTest {
        val store = Memory(Settings())
        assertNull(tracker(store).onLaunch())
        assertEquals("0.2.0", store.settings.value.whatsNewSeenVersion)
    }

    @Test fun updateFromAVersionWithoutTheRecordShows() = runTest {
        val store = Memory(Settings())
        assertEquals("0.2.0", tracker(store, asUpdate = true).onLaunch())
        assertNull(store.settings.value.whatsNewSeenVersion)
    }

    @Test fun lowerVersionKeepsTheHigherRecord() = runTest {
        val store = Memory(Settings(whatsNewSeenVersion = "0.3.0"))
        assertNull(tracker(store).onLaunch())
        assertEquals("0.3.0", store.settings.value.whatsNewSeenVersion)
    }

    @Test fun closingBeforeTheRecordIsSavedStillStopsIt() = runTest {
        val store = Memory(Settings(whatsNewSeenVersion = "0.1.0"))
        val shown = tracker(store)
        assertEquals("0.2.0", shown.onLaunch())
        shown.markSeen()
        // 화면이 다시 만들어져 같은 기록기에 다시 물어도 뜨지 않는다.
        assertNull(shown.onLaunch())
    }
}
