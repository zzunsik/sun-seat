package com.sunseat.app.ui.simulation

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import com.sunseat.app.domain.*
import com.sunseat.app.ui.map.MapMarkBoxesKey
import com.sunseat.app.ui.map.MapRefitOnMeasureKey
import com.sunseat.app.ui.map.MapVisibleAreaKey
import com.sunseat.app.ui.map.RefitTransitionHarness
import com.sunseat.app.ui.map.RefitTransitionHarness.Companion.contains
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #255 전환 테스트: 따라가기를 끈 햇빛 따라가기(#183 차량 둘레 맞춤)를 연 채로 글자 크기를 1.0 → 1.5 → 2.0으로 키운다. 따로 세로 → 가로 → 세로로 돌린다.
 * 정보 카드가 커져 보이는 영역이 줄어도 차량 표식이 카드 아래 보이는 지도 안에 든다.
 * 따라가는 동안(#146)은 따라가기 규칙이 보이는 영역 변화마다 차량 둘레를 다시 맞춘다(다시 맞춤과 무관, [com.sunseat.app.ui.map.OtherMapsRefitTest]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = RefitTransitionHarness.WINDOW)
class SimulationMapRefitTransitionTest {
    @get:Rule val compose = createComposeRule()
    private val start = Instant.parse("2026-11-16T00:00:00Z")
    private val a = LatLng(37.50, 127.0)
    private val b = LatLng(37.55, 127.0)
    private val c = LatLng(37.55, 127.001)
    private val d = LatLng(37.60, 127.001)
    private val route = Route(listOf(
        Leg(Mode.BUS, listOf(a, b), Duration.ofMinutes(10), "숲 입구", "시청"),
        Leg(Mode.WALK, listOf(b, c), Duration.ofMinutes(3), "시청", "환승역"),
        Leg(Mode.SUBWAY, listOf(c, d), Duration.ofMinutes(10), "환승역", "공원", GroundLevel.ABOVE),
    ))
    private val request = TripRequest(NamedPlace("숲 입구", a), NamedPlace("공원", d), TravelMode.TRANSIT, null, SunGoal.AVOID)

    @Test fun pausedSimulationMapKeepsTheVehicleVisibleAfterFontScaleChange() = transition(RefitTransitionHarness.FONT_STEPS, minChecked = 3)
    @Test fun pausedSimulationMapKeepsTheVehicleVisibleAfterRotation() = transition(RefitTransitionHarness.ROTATION_STEPS, minChecked = 3)

    private fun transition(steps: List<RefitTransitionHarness.Step>, minChecked: Int) {
        val source = SunPositionSource { _, _, _ -> SunPosition(90.0, 15.0) }
        val advisor = TripAdvisor(ExposureAnalyzer(source))
        val timeline = TripTimeline(route, advisor.advise(route, start, SunGoal.AVOID, totalDuration = route.duration.plusMinutes(2)), source, advisor)
        val minute = 6L
        val harness = RefitTransitionHarness(compose)
        harness.setContent {
            SimulationScreen(request, route, timeline.result, SimulationUiState(minute * 60_000, following = false),
                timeline.at(start.plusSeconds(minute * 60)), timeline.boundaries, SimulationActions(), zone = ZoneId.of("Asia/Seoul"))
        }
        var checked = 0
        harness.run(steps, { compose.waitForIdle() }) { step ->
            val config = harness.map("simulation_map").config
            val area = config[MapVisibleAreaKey]
            assertTrue("$step: the screen turns refitting on (#255)", config[MapRefitOnMeasureKey])
            val vehicle = config[MapMarkBoxesKey].filter { it.first == "VEHICLE" }.map { it.second }
            assertEquals("$step: vehicle drawn", 1, vehicle.size)
            // 보이는 영역이 차량 표식보다 낮은 단계는 다시 맞춤으로 풀 수 없어 건너뛴다. 390dp·2배 글자에서는 정보 카드가 지도 밖으로 옮겨져(#352) 건너뛰지 않는다.
            if (area.bottom - area.top >= vehicle.first().let { it.bottom - it.top }) {
                assertTrue("$step: vehicle ${vehicle.first()} inside the visible map $area", area.contains(vehicle.first()))
                checked++
            }
        }
        assertTrue("$steps: steps showing the vehicle ($checked)", checked >= minChecked)
    }
}
