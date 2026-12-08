package com.sunseat.app.ui.navigation

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.SunSeatContent
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.update.ReleaseRepository
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.settings.SETTINGS_UPDATE_CHECK_TAG
import com.sunseat.app.ui.update.UPDATE_NOTICE_TAG
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 새 버전 확인 흐름(#219, UPD-01~UPD-06): 앱을 열 때 확인 → 첫 화면 안내 → 릴리스 페이지/건너뛰기, 설정에서 직접 확인. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class UpdateFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val now = Instant.parse("2026-11-17T01:00:00Z")
    private var graph: FlowTestGraph? = null
    private val calls = AtomicInteger()

    @After fun close() { graph?.close() }

    private fun text(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun launch(tag: String?, settings: Settings = Settings.DEFAULT): FlowTestGraph {
        val created = FlowTestGraph(ApplicationProvider.getApplicationContext(), temporary.newFolder(), FakeKakaoServer(), InMemorySettings(settings), now,
            releases = ReleaseRepository { calls.incrementAndGet(); tag }, installedVersionName = "0.1.0")
        graph = created
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) { SunSeatContent(created, compose.activity.window) }
        }
        compose.waitForIdle()
        return created
    }

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(10_000) { condition() }
    private fun hasNotice() = compose.onAllNodesWithText(text(R.string.update_notice, "0.2.0", "이")).fetchSemanticsNodes().isNotEmpty()

    @Test fun openingTheAppShowsTheNewVersionAndOpensItsReleasePage() {
        val graph = launch("v0.2.0")
        waitUntil { hasNotice() }
        assertEquals(now, graph.settings.settings.value.updateCheckedAt)

        compose.onNodeWithTag(UPDATE_NOTICE_TAG).performClick()
        compose.onNodeWithText(text(R.string.update_dialog_open)).performClick()
        compose.waitForIdle()

        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://github.com/zzunsik/sun-seat/releases/tag/v0.2.0", opened.dataString)
        compose.onNodeWithText(text(R.string.update_dialog_open)).assertDoesNotExist()
    }

    /** UPD-07(#260): "설치 파일 바로 받기"는 그 버전의 APK 주소를 브라우저로 연다. 앱이 내려받지 않는다. */
    @Test fun downloadOpensTheApkAddressInTheBrowser() {
        launch("v0.2.0")
        waitUntil { hasNotice() }

        compose.onNodeWithTag(UPDATE_NOTICE_TAG).performClick()
        compose.onNodeWithText(text(R.string.update_dialog_download)).performClick()
        compose.waitForIdle()

        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://github.com/zzunsik/sun-seat/releases/download/v0.2.0/sun-seat-v0.2.0.apk", opened.dataString)
        compose.onNodeWithText(text(R.string.update_dialog_download)).assertDoesNotExist()
        // 받으러 간 것만으로는 건너뛰지 않는다. 설치하기 전까지 안내가 남는다.
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertExists()
    }

    /** 설정에서 직접 확인한 대화상자에도 "설치 파일 바로 받기"와 릴리스 페이지 열기가 함께 있다(#260). */
    @Test fun settingsCheckOffersTheApkAndTheReleasePage() {
        launch("v0.2.0", Settings(updateCheckEnabled = false))
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithTag(SETTINGS_UPDATE_CHECK_TAG).performScrollTo().performClick()
        waitUntil { compose.onAllNodesWithText(text(R.string.update_dialog_download)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(text(R.string.update_dialog_open)).assertExists()
        compose.onNodeWithText(text(R.string.update_dialog_skip)).assertDoesNotExist()

        compose.onNodeWithText(text(R.string.update_dialog_download)).performClick()
        compose.waitForIdle()
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://github.com/zzunsik/sun-seat/releases/download/v0.2.0/sun-seat-v0.2.0.apk", opened.dataString)
        compose.onNodeWithText(text(R.string.update_dialog_download)).assertDoesNotExist()
    }

    @Test fun settingsCheckCanStillOpenTheReleasePage() {
        launch("v0.2.0", Settings(updateCheckEnabled = false))
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithTag(SETTINGS_UPDATE_CHECK_TAG).performScrollTo().performClick()
        waitUntil { compose.onAllNodesWithText(text(R.string.update_dialog_open)).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText(text(R.string.update_dialog_open)).performClick()
        compose.waitForIdle()
        val opened = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertEquals("https://github.com/zzunsik/sun-seat/releases/tag/v0.2.0", opened.dataString)
    }

    @Test fun skippingAVersionHidesItForGood() {
        val graph = launch("v0.2.0")
        waitUntil { hasNotice() }

        compose.onNodeWithTag(UPDATE_NOTICE_TAG).performClick()
        compose.onNodeWithText(text(R.string.update_dialog_skip)).performClick()

        waitUntil { !hasNotice() }
        assertEquals("0.2.0", graph.settings.settings.value.skippedReleaseVersion)
        assertNull(shadowOf(compose.activity).nextStartedActivity)
    }

    @Test fun closingTheDialogKeepsTheNotice() {
        launch("v0.2.0")
        waitUntil { hasNotice() }
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).performClick()
        compose.onNodeWithText(text(R.string.update_dialog_close)).performClick()
        compose.onNodeWithText(text(R.string.update_dialog_open)).assertDoesNotExist()
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertExists()
    }

    @Test fun offlineOpenShowsNothing() {
        val graph = launch(null)
        waitUntil { calls.get() == 1 }
        compose.waitForIdle()
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertDoesNotExist()
        assertNull(graph.settings.settings.value.updateCheckedAt)
        // 첫 화면은 그대로 쓴다.
        compose.onNodeWithText(text(R.string.input_origin_placeholder)).assertExists()
    }

    @Test fun autoCheckOffDoesNotContactGitHub() {
        launch("v0.2.0", Settings(updateCheckEnabled = false))
        compose.waitForIdle()
        assertEquals(0, calls.get())
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertDoesNotExist()
    }

    @Test fun checkedWithinADayDoesNotCheckAgain() {
        launch("v0.2.0", Settings(updateCheckedAt = now.minus(Duration.ofHours(1)), latestReleaseVersion = "0.1.0"))
        compose.waitForIdle()
        assertEquals(0, calls.get())
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertDoesNotExist()
    }

    @Test fun settingsCheckWorksEvenWithAutoCheckOffAndReportsTheResult() {
        launch(null, Settings(updateCheckEnabled = false))
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithText(text(R.string.settings_version, "0.1.0")).performScrollTo()
        compose.onNodeWithTag(SETTINGS_UPDATE_CHECK_TAG).performClick()
        waitUntil { compose.onAllNodesWithText(text(R.string.settings_update_failed)).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, calls.get())
    }

    @Test fun settingsCheckSaysUpToDate() {
        launch("v0.1.0", Settings(updateCheckEnabled = false))
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithTag(SETTINGS_UPDATE_CHECK_TAG).performScrollTo().performClick()
        waitUntil { compose.onAllNodesWithText(text(R.string.settings_update_latest)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun turningAutoCheckOffIsSaved() {
        val graph = launch(null)
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithText(text(R.string.settings_off)).performScrollTo().performClick()
        waitUntil { !graph.settings.settings.value.updateCheckEnabled }
    }
}
