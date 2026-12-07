package com.sunseat.app.ui.update

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sunseat.app.R
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.ThemeMode
import com.sunseat.app.domain.update.ReleaseVersion
import com.sunseat.app.ui.settings.SETTINGS_WHATS_NEW_TAG
import com.sunseat.app.ui.settings.SettingsScreen
import com.sunseat.app.ui.settings.SettingsUpdateUi
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.RobolectricTestRunner

/**
 * 업데이트 뒤 바뀐 점(#221): 대화상자와 설정의 "바뀐 점 보기" 행.
 * 밝음·어두움·큰 글자(320dp·1.5배) 기준 이미지와 접근성 검사.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class WhatsNewScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val items get() = RuntimeEnvironment.getApplication().resources.getStringArray(R.array.whats_new_0_2_0)

    private fun render(dark: Boolean, fontScale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme(darkTheme = dark) { Box { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun dialog(dark: Boolean, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        RuntimeEnvironment.setFontScale(fontScale)
        render(dark, fontScale) { WhatsNewDialog("0.2.0", onDismiss = {}) }
        compose.onNodeWithText("0.2.0에서 바뀐 점").assertIsDisplayed()
        items.forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        compose.onNodeWithText("닫기").assertIsDisplayed().assertHasClickAction()
        compose.onRoot().tryPerformAccessibilityChecks()
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun dialogLight() = dialog(false, name = "whats_new_dialog_light")
    @Test fun dialogDark() = dialog(true, name = "whats_new_dialog_dark")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun dialogSmallLargeLight() = dialog(false, 1.5f, "whats_new_dialog_small_large_light")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun dialogSmallLargeDark() = dialog(true, 1.5f, "whats_new_dialog_small_large_dark")

    /** 가로 화면(832×384dp)·1.5배 글자: 높이가 모자라면 본문만 스크롤하고 제목과 닫기는 보인다. 마지막 항목까지 스크롤로 닿는다. */
    @OptIn(ExperimentalRoborazziApi::class)
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun dialogLandscapeLargeScrolls() {
        RuntimeEnvironment.setFontScale(1.5f)
        render(false, 1.5f) { WhatsNewDialog("0.2.0", onDismiss = {}) }
        compose.onNodeWithText("0.2.0에서 바뀐 점").assertIsDisplayed()
        compose.onNodeWithText("닫기").assertIsDisplayed()
        compose.onNodeWithText(items.last()).performScrollTo().assertIsDisplayed()
        captureScreenRoboImage("src/test/screenshots/whats_new_dialog_landscape_large_light.png")
    }

    private fun settings(dark: Boolean, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        render(dark, fontScale) {
            SettingsScreen(Settings(theme = if (dark) ThemeMode.DARK else ThemeMode.LIGHT), {}, {}, {},
                updateUi = SettingsUpdateUi(installedVersion = "0.2.0"), onWhatsNew = {})
        }
        compose.onNodeWithTag(SETTINGS_WHATS_NEW_TAG).performScrollTo().assertHasClickAction()
        compose.onNodeWithText("바뀐 점 보기").assertIsDisplayed()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsLight() = settings(false, name = "whats_new_settings_light")
    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsDark() = settings(true, name = "whats_new_settings_dark")
    @Config(qualifiers = "w320dp-h1600dp-xxhdpi")
    @Test fun settingsSmallLargeLight() = settings(false, 1.5f, "whats_new_settings_small_large_light")
    @Config(qualifiers = "w320dp-h1600dp-xxhdpi")
    @Test fun settingsSmallLargeDark() = settings(true, 1.5f, "whats_new_settings_small_large_dark")

    /** 등록한 버전은 모두 정식판 버전 이름이고 내용이 비어 있지 않다. */
    @Test fun everyNotedVersionIsAReleaseWithContent() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertTrue(WhatsNewNotes.versions.isNotEmpty())
        WhatsNewNotes.versions.forEach { version ->
            val parsed = ReleaseVersion.parse(version)
            assertNotNull(version, parsed)
            assertTrue(version, !parsed!!.isPrerelease)
            val lines = resources.getStringArray(WhatsNewNotes.arrayFor(version)!!)
            assertTrue(version, lines.isNotEmpty() && lines.all { it.isNotBlank() })
        }
    }
}
