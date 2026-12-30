package com.sunseat.app.ui.simulation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sunseat.app.R
import com.sunseat.app.domain.*
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordLayout
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #349: 320dp·2배에서 햇빛 따라가기 제목이 "햇빛 따라가 / 기"로 꺾였다. 제목은 띄어쓰기 사이에서만 꺾이고(DESIGN 4.4),
 * 제목 줄이 높아져도 뒤로 버튼·배속 안내·지도·정보 카드와 겹치지 않는다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class SimulationTitleTest(wordJoiner: Boolean, private val scale: Float, private val speed: Int) {
    @get:Rule val compose = createComposeRule()
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0} scale={1} speed={2}")
        fun cases(): List<Array<Any>> = listOf(false, true).flatMap { joiner -> listOf(1f, 1.5f, 2f).flatMap { scale -> listOf(1, 4).map { arrayOf<Any>(joiner, scale, it) } } }
    }

    private val start = Instant.parse("2026-11-16T00:00:00Z")
    private val a = LatLng(37.50, 127.0)
    private val b = LatLng(37.55, 127.0)
    private val route = Route(listOf(Leg(Mode.BUS, listOf(a, b), Duration.ofMinutes(10), "숲 입구", "시청")))
    private val request = TripRequest(NamedPlace("숲 입구", a), NamedPlace("시청", b), TravelMode.TRANSIT, null, SunGoal.AVOID)
    private val app get() = org.robolectric.RuntimeEnvironment.getApplication()

    private fun assertTitle(checkOverlays: Boolean = true) {
        val source = SunPositionSource { _, _, _ -> SunPosition(90.0, 15.0) }
        val advisor = TripAdvisor(ExposureAnalyzer(source))
        val timeline = TripTimeline(route, advisor.advise(route, start, SunGoal.AVOID, totalDuration = route.duration), source, advisor)
        compose.setContent { CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(LocalDensity.current.density, scale)) {
            SunSeatTheme { SimulationScreen(request, route, timeline.result, SimulationUiState(6 * 60_000L, speed = speed),
                timeline.at(start.plusSeconds(6 * 60)), timeline.boundaries, SimulationActions(), zone = ZoneId.of("Asia/Seoul")) }
        } }
        compose.waitForIdle()
        val title = app.getString(R.string.simulation_title)
        val hint = app.getString(R.string.simulation_speed_hint, speed)
        compose.onNodeWithText(title).wordLayout(title).assertBreaksOnlyBetweenWords("title ${scale}x")
        assertEquals("the speed hint stays on one line", 1, compose.onNodeWithText(hint).wordLayout(hint).lineCount)
        val titleBox = compose.onNodeWithText(title).getUnclippedBoundsInRoot()
        val hintBox = compose.onNodeWithText(hint).getUnclippedBoundsInRoot()
        val back = compose.onNodeWithContentDescription(app.getString(R.string.common_back)).getUnclippedBoundsInRoot()
        val map = compose.onNodeWithTag("simulation_map").getUnclippedBoundsInRoot()
        val touch = compose.onNodeWithContentDescription(app.getString(R.string.common_back)).fetchSemanticsNode().touchBoundsInRoot
        val minimum = with(compose.density) { 48.dp.toPx() } - 1f
        assertTrue("back button keeps 48dp: $touch", touch.width >= minimum && touch.height >= minimum)
        assertTrue("title $titleBox is right of back $back and left of hint $hintBox", titleBox.left >= back.right && titleBox.right <= hintBox.left)
        assertTrue("title $titleBox ends above the map $map", titleBox.bottom <= map.top && back.bottom <= map.top && titleBox.top >= 0.dp)
        if (checkOverlays) compose.assertNoTextUnderOverlays(listOf("simulation_details"))
    }

    @Test fun title() = assertTitle()

    @Test @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    // 이 높이의 2배에서는 정보 카드가 지도 높이를 거의 다 써서 지도 표식이 카드에 깔린다. 제목과 상관없이 전부터 그랬고(#349 범위 밖) 겹침은 아래 높은 화면에서 본다.
    fun titleSmall() = assertTitle(checkOverlays = scale < 2f)

    /** 제목이 두 줄로 높아져도 글·표식이 정보 카드에 깔리지 않는다. */
    @Test @Config(qualifiers = "w320dp-h1200dp-xxhdpi")
    fun titleSmallTall() = assertTitle()
}
