package com.sunseat.app.ui.routes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.ui.input.Endpoint
import com.sunseat.app.ui.input.InputActions
import com.sunseat.app.ui.input.InputScreen
import com.sunseat.app.ui.input.InputUiState
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.result.ResultActions
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.ResultScreen
import com.sunseat.app.ui.result.ResultUiState
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 자주 가는 경로(#222): 첫 화면 칩, 관리 화면, 결과의 저장 버튼. 밝음·어두움·큰 글자, 겹침·접근성 검사. 장소는 공개 장소·지어낸 이름이다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class SavedRoutesScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val seoul = SavedPlace("서울역", 37.55, 126.97)
    private val gangnam = SavedPlace("강남역", 37.50, 127.03)
    private val routes = listOf(
        SavedRoute("a", "출근", seoul, gangnam, TravelMode.TRANSIT, SunGoal.AVOID, 3),
        SavedRoute("b", "현재 위치 → 서울역", null, seoul, TravelMode.TRANSIT, SunGoal.SEEK, 2),
        SavedRoute("c", "주말 견본 공원 나들이 가는 길", gangnam, SavedPlace("견본 공원", 37.52, 127.0), TravelMode.CAR, SunGoal.SEEK, 1),
    )
    private val input = InputUiState(
        origin = Endpoint(NamedPlace("현재 위치", LatLng(37.55, 126.97)), isCurrentLocation = true),
        mode = TravelMode.TRANSIT,
        savedRoutes = routes,
    )

    private fun shot(name: String) = compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")

    private fun render(dark: Boolean = false, fontScale: Float = 1f, bars: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme(darkTheme = dark) { Box(if (bars) Modifier.windowInsetsPadding(WindowInsets(top = 24.dp, bottom = 24.dp)) else Modifier) { content() } }
            }
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
    }

    // --- 첫 화면 칩 ---
    @Test fun inputLight() { compose.enableAccessibilityChecks(); render { InputScreen(input, InputActions()) }; compose.onRoot().tryPerformAccessibilityChecks(); compose.assertNoTextUnderOverlays(); shot("saved_routes_input_light") }
    @Test fun inputDark() { render(dark = true) { InputScreen(input, InputActions()) }; shot("saved_routes_input_dark") }

    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun inputSmallLargeText() {
        compose.enableAccessibilityChecks()
        render(fontScale = 1.5f) { InputScreen(input, InputActions()) }
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.assertNoTextUnderOverlays()
        shot("saved_routes_input_small_large_text")
        // 표면이 넘치면 헤더와 함께 스크롤해 마지막 칩까지 닿는다.
        compose.onNodeWithTag(savedRouteChipTag("c")).performScrollTo().assertIsDisplayed()
    }

    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun inputLandscapeBars() {
        render(bars = true) { InputScreen(input, InputActions()) }
        compose.assertNoTextUnderOverlays()
        compose.onNodeWithTag(savedRouteChipTag("a")).performScrollTo().assertIsDisplayed()
    }

    // --- 관리 화면 ---
    @Config(qualifiers = "w390dp-h1000dp-xxhdpi")
    @Test fun manageLight() { compose.enableAccessibilityChecks(); render { SavedRoutesScreen(SavedRoutesUiState(routes), SavedRoutesActions()) }; compose.onRoot().tryPerformAccessibilityChecks(); shot("saved_routes_manage_light") }
    @Config(qualifiers = "w390dp-h1000dp-xxhdpi")
    @Test fun manageDark() { render(dark = true) { SavedRoutesScreen(SavedRoutesUiState(routes), SavedRoutesActions()) }; shot("saved_routes_manage_dark") }
    @Test fun manageEmptyLight() { render { SavedRoutesScreen(SavedRoutesUiState(), SavedRoutesActions()) }; shot("saved_routes_manage_empty_light") }
    @Test fun manageRenamingLight() {
        compose.enableAccessibilityChecks()
        render { SavedRoutesScreen(SavedRoutesUiState(routes, rename = routes[0]), SavedRoutesActions()) }
        compose.onRoot().tryPerformAccessibilityChecks()
        shot("saved_routes_manage_renaming_light")
    }
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun manageSmallLargeText() {
        compose.enableAccessibilityChecks()
        render(fontScale = 1.5f) { SavedRoutesScreen(SavedRoutesUiState(routes, errorRes = com.sunseat.app.R.string.saved_routes_undo_limit), SavedRoutesActions()) }
        compose.onRoot().tryPerformAccessibilityChecks()
        shot("saved_routes_manage_small_large_text")
    }

    // --- 결과의 저장 버튼 ---
    private fun result(saved: Boolean?, dark: Boolean, fontScale: Float = 1f) {
        val advice = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, SunGoal.AVOID)
        render(dark = dark, fontScale = fontScale) {
            ResultScreen(ResultFixtures.transitRequest, ResultUiState(goal = SunGoal.AVOID, departure = ResultFixtures.departure, result = advice),
                ResultActions(), animateIn = false, zone = ResultFixtures.zone, routeSaved = saved)
        }
    }
    @Test fun resultSaveLight() { compose.enableAccessibilityChecks(); result(saved = false, dark = false); compose.onRoot().tryPerformAccessibilityChecks(); shot("saved_routes_result_save_light") }
    @Test fun resultSavedDark() { result(saved = true, dark = true); shot("saved_routes_result_saved_dark") }
    /**
     * 큰 글자에서도 저장 행동이 글자 축소 없이 결론 카드 안에 보이고, 위 캡슐(여정)은 그대로다.
     * 겹침 검사(assertNoTextUnderOverlays)는 쓰지 않는다: 결론 카드가 길어져 지도 카드가 화면 아래로 밀리면 도우미가 잘린 지도의 표식을 화면 위쪽 좌표로 계산한다(별도 이슈).
     */
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun resultSaveSmallLargeText() {
        compose.enableAccessibilityChecks()
        result(saved = false, dark = false, fontScale = 1.5f)
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNodeWithTag("result_save_route").performScrollTo().assertIsDisplayed()
        // 조금만 내리면 버튼이 하단 행동 캡슐 아래에 걸리므로, 사용자가 하듯 더 내려 버튼이 캡슐 위로 올라온 상태를 찍는다(독립 리뷰).
        repeat(3) { compose.onRoot().performTouchInput { swipeUp(startY = centerY, endY = centerY - height / 3f) }; compose.waitForIdle() }
        // 글자를 줄이거나 자르지 않는다(줄바꿈만 허용): 글 전체가 버튼 안에 그려진다.
        val button = compose.onNodeWithTag("result_save_route").fetchSemanticsNode().boundsInRoot
        val label = compose.onNode(hasText(SAVE_LABEL) and !hasClickAction(), useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        label.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertFalse(layout.isLineEllipsized(layout.lineCount - 1))
        assertEquals(SAVE_LABEL.length, layout.getLineEnd(layout.lineCount - 1))
        val b = label.boundsInRoot
        assertTrue("글이 버튼 밖", b.left >= button.left && b.right <= button.right && b.top >= button.top && b.bottom <= button.bottom)
        shot("saved_routes_result_save_small_large_text")
    }

    private companion object { const val SAVE_LABEL = "이 경로 저장" }
}
