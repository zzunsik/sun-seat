package com.sunseat.app.ui.input

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.map.MapFootprintBoxesKey
import com.sunseat.app.ui.map.MapRefitOnMeasureKey
import com.sunseat.app.ui.map.MapVisibleAreaKey
import com.sunseat.app.ui.map.RefitTransitionHarness
import com.sunseat.app.ui.map.RefitTransitionHarness.Companion.contains
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #255 전환 테스트: 출발·도착을 고른 입력 화면을 연 채로 글자 크기를 1.0 → 1.5 → 2.0으로 키운다. 따로 세로 → 가로 → 세로로 돌린다.
 * 헤더가 커져 보이는 영역이 줄어도 출발·도착 표식이 헤더 아래 보이는 지도 안에 든다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = RefitTransitionHarness.WINDOW)
class InputMapRefitTransitionTest {
    @get:Rule val compose = createComposeRule()

    private val state = InputUiState(
        origin = Endpoint(NamedPlace("서울역", LatLng(37.5547, 126.9707))),
        destination = Endpoint(NamedPlace("강남역", LatLng(37.4979, 127.0276))),
        mode = TravelMode.TRANSIT,
        departure = java.time.LocalDateTime.of(2026, 11, 16, 9, 0),
    )

    @Test fun inputMapRefitsAfterFontScaleChange() = transition(RefitTransitionHarness.FONT_STEPS)
    @Test fun inputMapRefitsAfterRotation() = transition(RefitTransitionHarness.ROTATION_STEPS)

    private fun transition(steps: List<RefitTransitionHarness.Step>) {
        val harness = RefitTransitionHarness(compose)
        harness.setContent { InputScreen(state, InputActions(), now = java.time.LocalDateTime.of(2026, 11, 16, 8, 0)) }
        harness.run(steps, { compose.waitForIdle() }) { step ->
            val config = harness.map(INPUT_MAP_TAG).config
            val area = config[MapVisibleAreaKey]
            val boxes = config[MapFootprintBoxesKey]
            assertTrue("$step: the screen turns refitting on (#255)", config[MapRefitOnMeasureKey])
            assertTrue("$step: footprints present", boxes.isNotEmpty())
            assertTrue("$step: both endpoint markers inside the visible map $area: $boxes", boxes.all { area.contains(it) })
        }
    }
}
