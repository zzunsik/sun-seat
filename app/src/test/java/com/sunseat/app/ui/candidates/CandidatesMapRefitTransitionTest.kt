package com.sunseat.app.ui.candidates

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.sunseat.app.ui.map.MapFootprintBoxesKey
import com.sunseat.app.ui.map.MapRefitOnMeasureKey
import com.sunseat.app.ui.map.MapVisibleAreaKey
import com.sunseat.app.ui.map.RefitTransitionHarness
import com.sunseat.app.ui.map.RefitTransitionHarness.Companion.contains
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #255 전환 테스트: 후보 목록을 연 채로 글자 크기를 1.0 → 1.5 → 2.0으로 키운다. 따로 세로 → 가로 → 세로로 돌린다.
 * 지도 띠가 맞출 만큼 보이는 동안(맞춤 대기가 아닌 동안) 모든 표식이 보이는 띠 안에 든다. 시트 위치는 글자 크기에 따라 바뀌지만
 * 시트가 끌리지는 않는다(#148은 [CandidatesMapCameraTest]가 본다).
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = RefitTransitionHarness.WINDOW)
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
class CandidatesMapRefitTransitionTest {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })

    private fun settle() { compose.mainClock.advanceTimeBy(5000); compose.waitForIdle() }

    @Test fun candidatesMapRefitsAfterFontScaleChange() = transition(RefitTransitionHarness.FONT_STEPS, minChecked = 2, recreate = false)

    /**
     * 회전은 화면을 다시 구성한 경로로 본다(실제 앱과 같다). 같은 지도를 남긴 채 뷰 크기만 바꾸면, 시트가 자리 잡기 전의 보이는 영역으로 다시 맞춘 뒤
     * 시트가 올라와 보이는 영역만 바뀌므로 #148(덮는 부품만 바뀌면 카메라를 옮기지 않음)이 이겨 경로가 시트 뒤에 남는다. 앱은 회전마다 지도를 새로 만들고,
     * 새 지도는 시트가 멈춘 뒤 맞춤 요청(CAMERA_SETTLE_MS)으로 다시 맞춘다.
     */
    @Test fun candidatesMapFitsAfterRotation() = transition(RefitTransitionHarness.ROTATION_STEPS, minChecked = 3, recreate = true)

    /** #148: 시트를 끌어 올린 동안(헤더가 축약 여정 바로 바뀌어 지도 뷰 크기가 바뀜)은 다시 맞춤을 끄고, 기본 높이로 돌아오면 다시 켠다. */
    @Test fun refitPausesWhileTheSheetIsPulledUp() {
        val harness = RefitTransitionHarness(compose)
        val state = CandidatesState.Options(CandidatesFixtures.options.toUi(java.time.LocalDateTime.of(2026, 11, 15, 9, 0)))
        harness.setContent { CandidatesScreen(CandidatesFixtures.transitRequest, state, CandidatesActions()) }
        settle()
        assertTrue("at rest", harness.map().config[MapRefitOnMeasureKey])
        compose.onNodeWithTag("candidates_sheet_handle", useUnmergedTree = true).performTouchInput { swipe(center, center + Offset(0f, -2000f), 600) }
        settle()
        assertFalse("pulled up", harness.map().config[MapRefitOnMeasureKey])
        compose.onNodeWithTag("candidates_sheet_handle", useUnmergedTree = true).performTouchInput { swipe(center, center + Offset(0f, 2000f), 600) }
        settle()
        assertTrue("back at rest", harness.map().config[MapRefitOnMeasureKey])
    }

    /**
     * #148: 시트가 애니메이션 없이 한 번에 움직여도(시스템 애니메이션 끔, 코드의 expand·partialExpand) 시트 이동만으로는 카메라가 그대로다.
     * 헤더가 축약 여정 바와 펼친 헤더 사이를 오가며 지도 뷰 크기가 바뀌지만, 그 변화는 시트가 기본 높이에 돌아온 프레임보다 늦게 지도에 닿는다.
     */
    @Test fun instantSheetJumpsLeaveTheMapContentInPlace() {
        val harness = RefitTransitionHarness(compose)
        val state = CandidatesState.Options(CandidatesFixtures.options.toUi(java.time.LocalDateTime.of(2026, 11, 15, 9, 0)))
        var sheet: androidx.compose.material3.BottomSheetScaffoldState? = null
        var scope: kotlinx.coroutines.CoroutineScope? = null
        harness.setContent {
            val scaffold = androidx.compose.material3.rememberBottomSheetScaffoldState()
            sheet = scaffold; scope = androidx.compose.runtime.rememberCoroutineScope()
            CandidatesScreen(CandidatesFixtures.transitRequest, state, CandidatesActions(), scaffoldState = scaffold)
        }
        settle()
        val before = harness.map().config[MapFootprintBoxesKey]
        repeat(2) {
            scope!!.launch { sheet!!.bottomSheetState.expand() }
            settle()
            assertFalse("expanded: refit paused", harness.map().config[MapRefitOnMeasureKey])
            scope!!.launch { sheet!!.bottomSheetState.partialExpand() }
            settle()
            assertTrue("back at rest: refit on", harness.map().config[MapRefitOnMeasureKey])
            assertEquals("an instant sheet jump leaves the map content in place", before, harness.map().config[MapFootprintBoxesKey])
        }
    }

    /**
     * #276: 후보 목록 첫 진입(시트 기본 높이, 고른 후보 없음)의 낮은 지도 띠(390×776dp에서 86dp, 이슈의 87dp 띠와 비슷).
     * 남북으로 짧은 경로라 출발·도착 표식이 화면에서 겹쳐 위아래로 비켜 놓이고(#170), 그 발자국은 어느 줌에서도 띠보다 높다.
     * 그래도 경로 상자(경로·끝점 좌표)가 띠 안 세로 가운데에 들고, 경로 상자가 드는 가장 큰 줌이라 띠를 반 넘게 쓴다
     * (고치기 전에는 가장 작은 줌에서 발자국 묶음을 가운데에 둬 경로가 점이 됐다).
     */
    @Test fun firstEntryOnALowStripKeepsTheRouteInside() {
        val north = com.sunseat.app.domain.NamedPlace("출발지", com.sunseat.app.domain.LatLng(37.5547, 126.9707))
        val south = com.sunseat.app.domain.NamedPlace("도착지", com.sunseat.app.domain.LatLng(37.5277, 126.9725))
        val request = CandidatesFixtures.transitRequest.copy(origin = north, destination = south)
        val option = CandidatesFixtures.busOnly.copy(route = com.sunseat.app.domain.Route(listOf(
            com.sunseat.app.domain.Leg(com.sunseat.app.domain.Mode.BUS, listOf(north.location, south.location), java.time.Duration.ofMinutes(20), "북쪽 정류장", "남쪽 정류장"))))
        val step = RefitTransitionHarness.Step(390, 776, 1f)
        val harness = RefitTransitionHarness(compose, initial = step)
        val state = CandidatesState.Options(listOf(option).toUi(java.time.LocalDateTime.of(2026, 11, 15, 9, 0)))
        harness.setContent { CandidatesScreen(request, state, CandidatesActions()) }
        settle()
        val config = harness.map().config
        val area = config[MapVisibleAreaKey]
        val boxes = config[MapFootprintBoxesKey]
        val density = compose.density.density
        assertTrue("$step: a low strip that still fits (${area.bottom - area.top}px)", area.bottom - area.top in 2 * 40f * density..100f * density)
        assertTrue("$step: footprints present", boxes.isNotEmpty())
        val gap = 8f * density
        val points = boxes.filter { it.left == it.right && it.top == it.bottom }
        val route = com.sunseat.app.ui.map.ScreenBox(points.minOf { it.left }, points.minOf { it.top }, points.maxOf { it.right }, points.maxOf { it.bottom })
        assertTrue("$step: route box $route inside the strip $area", area.contains(route))
        assertEquals("$step: route box centred vertically", (area.top + area.bottom) / 2, (route.top + route.bottom) / 2, 1f)
        assertTrue("$step: route box uses over half the strip (largest zoom where it fits): $route in $area",
            route.right - route.left > (area.right - area.left - 2 * gap) / 2 || route.bottom - route.top > (area.bottom - area.top - 2 * gap) / 2)
        // 이 띠에서는 표식이 띠를 넘친다(경로 상자만 맞춘 단계를 본다는 확인).
        assertFalse("$step: the markers overflow this strip (the case under test): $boxes in $area", boxes.all { area.contains(it) })
    }

    private fun transition(steps: List<RefitTransitionHarness.Step>, minChecked: Int, recreate: Boolean) {
        val harness = RefitTransitionHarness(compose)
        val state = CandidatesState.Options(CandidatesFixtures.options.toUi(java.time.LocalDateTime.of(2026, 11, 15, 9, 0)))
        harness.setContent(recreate) { CandidatesScreen(CandidatesFixtures.transitRequest, state, CandidatesActions()) }
        var checked = 0
        harness.run(steps, ::settle) { step ->
            val config = harness.map().config
            val area = config[MapVisibleAreaKey]
            val boxes = config[MapFootprintBoxesKey]
            assertTrue("$step: the screen turns refitting on (#255)", config[MapRefitOnMeasureKey])
            // 띠가 맞춤 여백 두 배보다 낮으면 맞춤을 미룬다(CandidatesScreen fitEnabled).
            if (area.bottom - area.top > 2 * 40f * compose.density.density) {
                assertTrue("$step: footprints present", boxes.isNotEmpty())
                assertTrue("$step: every footprint inside the visible strip $area: $boxes", boxes.all { area.contains(it) })
                checked++
            }
        }
        assertTrue("$steps: steps with a strip tall enough to fit ($checked)", checked >= minChecked)
    }
}
