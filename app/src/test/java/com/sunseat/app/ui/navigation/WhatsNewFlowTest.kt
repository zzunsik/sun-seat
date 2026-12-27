package com.sunseat.app.ui.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.SunSeatContent
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.settings.SETTINGS_WHATS_NEW_TAG
import com.sunseat.app.ui.update.WHATS_NEW_DIALOG_TAG
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 업데이트 뒤 바뀐 점(#221): 앱을 열 때 한 번 → 닫으면 저장, 처음 설치는 띄우지 않음, 설정에서 다시 보기. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class WhatsNewFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var graph: FlowTestGraph? = null

    @After fun close() { graph?.close() }

    private fun text(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun launch(settings: Settings, installed: String = "0.2.0", asUpdate: Boolean = false): FlowTestGraph {
        val created = FlowTestGraph(ApplicationProvider.getApplicationContext(), temporary.newFolder(), FakeKakaoServer(), InMemorySettings(settings),
            installedVersionName = installed, installedAsUpdate = asUpdate)
        graph = created
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) { SunSeatContent(created, compose.activity.window) }
        }
        compose.waitForIdle()
        return created
    }

    private fun dialogShown() = compose.onAllNodesWithTag(WHATS_NEW_DIALOG_TAG).fetchSemanticsNodes().isNotEmpty()

    @Test fun upgradeShowsWhatChangedOnceAndClosingSavesIt() {
        val graph = launch(Settings(whatsNewSeenVersion = "0.1.0"))
        compose.waitUntil(10_000) { dialogShown() }
        compose.onNodeWithText(text(R.string.whats_new_title, "0.2.0")).assertExists()
        compose.onNodeWithText(compose.activity.resources.getStringArray(R.array.whats_new_0_2_0).first()).assertExists()

        compose.onNodeWithText(text(R.string.whats_new_close)).performClick()
        compose.waitUntil(10_000) { graph.settings.settings.value.whatsNewSeenVersion == "0.2.0" }
        compose.onNodeWithTag(WHATS_NEW_DIALOG_TAG).assertDoesNotExist()
        // 첫 화면은 그대로 쓴다.
        compose.onNodeWithText(text(R.string.input_origin_placeholder)).assertExists()
    }

    @Test fun updatingFromAVersionWithoutTheRecordShows() {
        launch(Settings(), asUpdate = true)
        compose.waitUntil(10_000) { dialogShown() }
    }

    @Test fun freshInstallShowsNothingAndRecordsTheVersion() {
        val graph = launch(Settings())
        compose.waitUntil(10_000) { graph.settings.settings.value.whatsNewSeenVersion == "0.2.0" }
        compose.waitForIdle()
        compose.onNodeWithTag(WHATS_NEW_DIALOG_TAG).assertDoesNotExist()
    }

    @Test fun alreadySeenShowsNothing() {
        launch(Settings(whatsNewSeenVersion = "0.2.0"))
        compose.waitForIdle()
        compose.onNodeWithTag(WHATS_NEW_DIALOG_TAG).assertDoesNotExist()
    }

    @Test fun settingsShowsItAgain() {
        val graph = launch(Settings(whatsNewSeenVersion = "0.2.0"))
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.onNodeWithTag(SETTINGS_WHATS_NEW_TAG).performScrollTo().performClick()
        compose.waitUntil(10_000) { dialogShown() }
        compose.onNodeWithText(text(R.string.whats_new_title, "0.2.0")).assertExists()
        compose.onNodeWithText(text(R.string.whats_new_close)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(WHATS_NEW_DIALOG_TAG).assertDoesNotExist()
        compose.onNodeWithTag(SETTINGS_WHATS_NEW_TAG).assertExists()
        assertEquals("0.2.0", graph.settings.settings.value.whatsNewSeenVersion)
    }

    /** 바뀐 점 내용이 없는 버전(0.1.0)에서는 설정에 행을 두지 않는다. */
    @Test fun settingsHasNoRowWithoutNotes() {
        launch(Settings(), installed = "0.1.0")
        compose.onNodeWithContentDescription(text(R.string.settings_title)).performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(SETTINGS_WHATS_NEW_TAG).assertDoesNotExist()
    }
}
