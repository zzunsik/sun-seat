package com.sunseat.app.ui.update

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.ThemeMode
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.ui.input.Endpoint
import com.sunseat.app.ui.input.InputActions
import com.sunseat.app.ui.input.InputScreen
import com.sunseat.app.ui.input.InputUiState
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.settings.SETTINGS_UPDATE_CHECK_TAG
import com.sunseat.app.ui.settings.SettingsScreen
import com.sunseat.app.ui.settings.SettingsUpdateUi
import com.sunseat.app.ui.settings.UpdateCheckUi
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 새 버전 안내(#219): 첫 화면 안내 줄, 받으러 갈지 묻는 대화상자, 설정의 자동 확인·"새 버전 확인" 행.
 * 밝음·어두움·큰 글자(320dp·1.5배) 기준 이미지와 접근성 검사.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class UpdateScreenshotTest {
    @get:Rule val compose = createComposeRule()

    /** 화면의 "지금". 실제 날짜에 따라 출발 시각 글이 달라지지 않게 고정한다. 이틀 전이라 "오늘"·"내일"이 아닌 "11월 16일"로 나온다(#360). */
    private val now = java.time.LocalDateTime.of(2026, 11, 14, 9, 0)

    private val input = InputUiState(
        origin = Endpoint(NamedPlace("서울역", LatLng(37.55, 126.97))),
        destination = Endpoint(NamedPlace("강남역", LatLng(37.50, 127.03))),
        mode = TravelMode.TRANSIT,
        departure = java.time.LocalDateTime.of(2026, 11, 16, 9, 0),
    )

    private fun render(dark: Boolean, fontScale: Float = 1f, bars: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme(darkTheme = dark) { Box(if (bars) Modifier.windowInsetsPadding(WindowInsets(top = 24.dp, bottom = 24.dp)) else Modifier) { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
    }

    private fun notice(dark: Boolean, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        render(dark, fontScale) { InputScreen(input, InputActions(), now = java.time.LocalDateTime.of(2026, 11, 16, 8, 0), updateVersion = "0.2.0") }
        compose.onNodeWithText("새 버전 0.2.0이 나왔어요").assertIsDisplayed()
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertHasClickAction()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.assertNoTextUnderOverlays()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun noticeLight() = notice(false, name = "update_notice_light")
    @Test fun noticeDark() = notice(true, name = "update_notice_dark")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun noticeSmallLargeLight() = notice(false, 1.5f, "update_notice_small_large_light")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun noticeSmallLargeDark() = notice(true, 1.5f, "update_notice_small_large_dark")

    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun noticeLandscapeKeepsTheMapClear() {
        render(false, bars = true) { InputScreen(input, InputActions(), now = now, updateVersion = "0.2.0") }
        compose.assertNoTextUnderOverlays()
    }

    /**
     * 좁은 화면·큰 글자에서 안내가 쌓여 현재 위치 버튼을 덮지 않도록, 위치 안내가 떠 있는 동안 새 버전 안내는 미룬다.
     * 안내만 있을 때는 긴 장소 이름 + 1.5배 글자에서도 다른 부품을 가리지 않는다(DESIGN 4.5).
     */
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun noticeWaitsWhileALocationMessageIsShown() {
        render(false, 1.5f) { InputScreen(input.copy(locationMessageRes = com.sunseat.app.R.string.location_approximate_only), InputActions(), now = now, updateVersion = "0.2.0") }
        compose.onNodeWithText(org.robolectric.RuntimeEnvironment.getApplication().getString(com.sunseat.app.R.string.location_approximate_only)).assertExists()
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertDoesNotExist()
    }

    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun noticeWaitsWhileEndpointsAreTheSame() {
        render(false) { InputScreen(input.copy(destination = input.origin), InputActions(), now = now, updateVersion = "0.2.0") }
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertDoesNotExist()
    }

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun noticeWithLongNamesAndLargeTextCoversNothing() {
        val longNames = input.copy(
            origin = Endpoint(NamedPlace("가상구 예시동 아주 긴 이름의 견본 버스 정류장 앞", LatLng(37.55, 126.97))),
            destination = Endpoint(NamedPlace("견본시 예시로 아주 긴 이름의 견본 복합 문화 공간 정문", LatLng(37.50, 127.03))),
        )
        render(false, 1.5f) { InputScreen(longNames, InputActions(), now = now, updateVersion = "0.2.0") }
        compose.onNodeWithTag(UPDATE_NOTICE_TAG).assertExists()
        compose.assertNoTextUnderOverlays()
    }

    @OptIn(ExperimentalRoborazziApi::class)
    private fun dialog(dark: Boolean, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        render(dark, fontScale) { UpdateDialog("0.2.0", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        compose.onNodeWithText("내려받기 페이지 열기").assertIsDisplayed()
        compose.onNodeWithText("건너뛰면 다음 버전이 나올 때까지 알리지 않아요.").assertIsDisplayed()
        compose.onNodeWithText("이 버전 건너뛰기").assertIsDisplayed()
        compose.onRoot().tryPerformAccessibilityChecks()
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun dialogLight() = dialog(false, name = "update_dialog_light")
    @Test fun dialogDark() = dialog(true, name = "update_dialog_dark")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun dialogSmallLargeLight() = dialog(false, 1.5f, "update_dialog_small_large_light")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun dialogSmallLargeDark() = dialog(true, 1.5f, "update_dialog_small_large_dark")

    /** 설정에서 직접 확인했을 때의 대화상자(#260): 건너뛰기 없이 받기·페이지 열기·닫기 셋. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun settingsDialog(dark: Boolean, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        org.robolectric.RuntimeEnvironment.setFontScale(fontScale)
        render(dark, fontScale) { UpdateDialog("0.2.0", onDownload = {}, onOpen = {}, onDismiss = {}) }
        compose.onNodeWithText("설치 파일 바로 받기").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("내려받기 페이지 열기").assertIsDisplayed().assertHasClickAction()
        compose.onNodeWithText("닫기").assertIsDisplayed()
        compose.onNodeWithText("이 버전 건너뛰기").assertDoesNotExist()
        compose.onNodeWithText("건너뛰면 다음 버전이 나올 때까지 알리지 않아요.").assertDoesNotExist()
        compose.onRoot().tryPerformAccessibilityChecks()
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun settingsDialogLight() = settingsDialog(false, name = "update_dialog_settings_light")
    @Test fun settingsDialogDark() = settingsDialog(true, name = "update_dialog_settings_dark")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun settingsDialogSmallLargeLight() = settingsDialog(false, 1.5f, "update_dialog_settings_small_large_light")
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun settingsDialogSmallLargeDark() = settingsDialog(true, 1.5f, "update_dialog_settings_small_large_dark")

    private fun settingsRows(dark: Boolean, check: UpdateCheckUi, fontScale: Float = 1f, name: String) {
        compose.enableAccessibilityChecks()
        render(dark, fontScale) {
            SettingsScreen(Settings(theme = if (dark) ThemeMode.DARK else ThemeMode.LIGHT), {}, {}, {},
                updateUi = SettingsUpdateUi(installedVersion = "0.1.0", check = check))
        }
        compose.onNodeWithText("지금 버전 0.1.0").assertExists()
        compose.onNodeWithTag(SETTINGS_UPDATE_CHECK_TAG).assertHasClickAction()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsLight() = settingsRows(false, UpdateCheckUi.UpToDate, name = "update_settings_light")
    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsDark() = settingsRows(true, UpdateCheckUi.UpToDate, name = "update_settings_dark")
    @Config(qualifiers = "w320dp-h1600dp-xxhdpi")
    @Test fun settingsFailedSmallLargeLight() = settingsRows(false, UpdateCheckUi.Failed, 1.5f, "update_settings_failed_small_large_light")
    @Config(qualifiers = "w320dp-h1600dp-xxhdpi")
    @Test fun settingsFailedSmallLargeDark() = settingsRows(true, UpdateCheckUi.Failed, 1.5f, "update_settings_failed_small_large_dark")

    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsCheckingLight() = settingsRows(false, UpdateCheckUi.Checking, name = "update_settings_checking_light")
    @Config(qualifiers = "w390dp-h1200dp-xxhdpi")
    @Test fun settingsAvailableDark() = settingsRows(true, UpdateCheckUi.Available("0.2.0", dialog = false), name = "update_settings_available_dark")

    @Test fun subjectParticleFollowsTheLastDigit() {
        assertEquals("이", subjectParticle("0.2.0"))
        assertEquals("이", subjectParticle("0.2.1"))
        assertEquals("가", subjectParticle("0.2.2"))
        assertEquals("이", subjectParticle("0.2.3"))
        assertEquals("가", subjectParticle("0.2.4"))
        assertEquals("가", subjectParticle("0.2.5"))
        assertEquals("이", subjectParticle("0.2.6"))
        assertEquals("이", subjectParticle("0.2.7"))
        assertEquals("이", subjectParticle("0.2.8"))
        assertEquals("가", subjectParticle("0.2.9"))
    }
}
