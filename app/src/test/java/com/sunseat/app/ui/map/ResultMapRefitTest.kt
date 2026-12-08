package com.sunseat.app.ui.map

import androidx.compose.ui.unit.dp
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import java.time.Duration
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #247: 결과 화면을 연 채로 글자 크기를 바꾸면(화면 재구성) 이동 경로 지도가 경로에서 벗어났다.
 *
 * 원인(에뮬레이터 로그로 확인): 재구성으로 새로 만든 카카오 지도에서 첫 배율을 잴 때 SDK가 돌려준 줌(`cameraPosition.zoomLevel`)과
 * 화면 투영(`fromScreenPoint`)이 아직 같은 카메라가 아니어서 배율이 틀렸고(잰 값 1255, 실제 939), 정책은 그 배율로 맞췄다.
 * 카메라 이동이 끝나면 렌더러가 배율을 다시 재지만, 맞춤 요청은 이미 꺼내 썼으므로 카메라가 틀린 자리에 남았다.
 * 글자 크기만 바뀌어 같은 지도에서 표식 크기가 커질 때도 마찬가지로 다시 맞추지 않았다.
 *
 * 렌더러가 넘기는 입력(뷰 크기·배율·발자국)을 정책에 차례로 넣는 순수 함수 수준에서, 임의 경로·결과 지도 크기·글자 크기마다
 * 마지막 카메라에서 표식이 보이는 영역 안에 들고 가장 큰 정수 줌인지 본다(고정 시드).
 */
class ResultMapRefitTest {
    private val density = 3f
    private val scale = MapScale(PREVIEW_WORLD_DP * density)
    private val inset = 40f * density
    private val edge = 8f * density
    private val seoul = LatLng(37.5547, 126.9707)

    private fun dp(value: Float) = value * density

    /** 결과 카드 지도(폭 = 화면 − 카드 바깥·안쪽 여백, 높이 Sizes.mapHeight 240dp)와 그 밖의 크기. 덮는 부품은 없다. */
    private val areas = listOf(
        Viewport(dp(296f), dp(240f)), Viewport(dp(358f), dp(240f)), Viewport(dp(390f), dp(240f)),
        Viewport(dp(800f), dp(240f)), Viewport(dp(320f), dp(180f)), Viewport(dp(600f), dp(400f)),
    )

    private fun inside(box: ScreenBox, v: Viewport, gap: Float, slack: Float = 0.5f) =
        box.left >= v.visibleLeft + gap - slack && box.right <= v.visibleRight - gap + slack &&
            box.top >= v.visibleTop + gap - slack && box.bottom <= v.visibleBottom - gap + slack

    private fun gap(v: Viewport) = fitGap(v, inset, edge, dp(36f))

    /** 글자 크기 [fontScale]에서의 발자국 크기(px). 이름표 폭은 글자 수에 비례한 어림값이다. */
    private fun sizes(fontScale: Float) = MarkerSizes(
        markerHeight = dp(32f + 4f),
        originWidth = dp(40f * fontScale), destinationWidth = dp(40f * fontScale),
        stopRadius = dp(7f),
        labelHeight = dp(maxOf(20f, 16f * fontScale) + 8f),
        boardClearance = dp(20f * fontScale + 4f),
        labelWidth = { stop -> dp((stop.lines.firstOrNull()?.length ?: 2) * 8f * fontScale + 12f) },
    )

    /** 정류장 [stops]개, 길이 약 [km]km의 탑승 경로(버스·지하철 번갈아, 방향 임의). */
    private fun randomState(random: Random): MapState {
        val stops = random.nextInt(1, 21)
        val km = random.nextDouble(0.5, 40.0)
        val step = km / 111.0 / stops
        val heading = random.nextDouble(0.0, 2 * Math.PI)
        val start = LatLng(seoul.latitude + random.nextDouble(-0.05, 0.05), seoul.longitude + random.nextDouble(-0.05, 0.05))
        val points = (0..stops).map { i ->
            val wobble = random.nextDouble(-step, step) / 3
            LatLng(start.latitude + i * step * kotlin.math.cos(heading) + wobble, start.longitude + i * step * kotlin.math.sin(heading) * 1.26 + wobble)
        }
        val lines = listOf("402", "2호선", "N16", "간선 470", "신분당선")
        val legs = points.zipWithNext().mapIndexed { i, (a, b) ->
            Leg(if (i % 2 == 1) Mode.SUBWAY else Mode.BUS, listOf(a, b), Duration.ofMinutes(5), "정류장 $i", "정류장 ${i + 1}", transitStepIndex = i, lineName = lines[i % lines.size])
        }
        val origin = NamedPlace("출발지", LatLng(points.first().latitude - 0.0004, points.first().longitude - 0.0004))
        val destination = NamedPlace("도착지", LatLng(points.last().latitude + 0.0004, points.last().longitude + 0.0004))
        val route = Route(listOf(Leg(Mode.WALK, listOf(origin.location, points.first()), Duration.ofMinutes(2), "출발지", "정류장 0")) + legs)
        // 결과 화면 지도와 같은 상태(ResultScreen): 경로 하나와 출발·도착, 다시 맞춤 켬.
        return MapState(routes = listOf(route), origin = origin, destination = destination, refitOnMeasure = true)
    }

    private fun input(state: MapState, v: Viewport, scale: MapScale, fontScale: Float, current: CameraPosition?) =
        CameraInput(v, scale, state.footprints(sizes(fontScale)), state.fitTarget, gap(v), current)

    /** 마지막 카메라가 참 배율·지금 글자 크기의 발자국을 모두 보이는 영역에 담고, 그런 정수 줌 중 가장 크다. */
    private fun assertFitted(camera: CameraPosition, state: MapState, v: Viewport, fontScale: Float, case: String) {
        val footprints = state.footprints(sizes(fontScale))
        val boxes = footprints.map { camera.screenBox(it, v.width, v.height, scale) }
        assertTrue("$case: all footprints inside the visible area at zoom ${camera.zoom}", boxes.all { inside(it, v, gap(v)) })
        val best = fitCamera(footprints, v, scale, gap(v))!!
        assertEquals("$case: largest integer zoom", best.zoom, camera.zoom)
    }

    /** 렌더러처럼 정책에 상태를 넣고, 카메라가 옮겨지면 그 카메라를 다음 입력의 지금 카메라로 넘긴다. */
    private fun MapFitPolicy.apply(state: MapState, input: CameraInput, camera: CameraPosition?): CameraPosition? =
        update(state, input.copy(current = camera)) ?: camera

    @Test fun recreatedMapRefitsOnceTheScaleIsMeasuredAgain() {
        // 글자 크기 1.0 → 1.5로 화면이 다시 구성됨: 새 지도·새 정책. 첫 배율은 아직 자리 잡지 않은 SDK 카메라에서 잰 틀린 값이다
        // (에뮬레이터 1255 / 939 ≈ 1.34). 카메라 이동이 끝나 다시 잰 참 배율이 들어오면 맞춤이 바로잡혀야 한다.
        val random = Random(247)
        val staleFactors = listOf(0.25, 0.5, 0.75, 1.337, 2.0, 4.0)
        var checked = 0
        repeat(200) {
            val state = randomState(random)
            val v = areas[random.nextInt(areas.size)]
            val fontScale = listOf(1.5f, 1.3f, 2f)[random.nextInt(3)]
            val stale = MapScale(scale.worldPxAtZero * staleFactors[random.nextInt(staleFactors.size)])
            val policy = MapFitPolicy()
            var camera = policy.apply(state, input(state, v, stale, fontScale, null), null)
            assertNotNull(camera)
            // 카메라 이동이 끝날 때마다 다시 잰 참 배율로 갱신한다(몇 번이든 같은 값).
            repeat(3) { camera = policy.apply(state, input(state, v, scale, fontScale, camera), camera) }
            assertFitted(camera!!, state, v, fontScale, "stale=${stale.worldPxAtZero / scale.worldPxAtZero} font=$fontScale viewport=$v")
            assertEquals(CameraMode.Fitted(FitTarget.SELECTED_ROUTE), policy.mode)
            checked++
        }
        assertEquals(200, checked)
    }

    @Test fun fontScaleChangeOnTheSameMapRefitsTheLargerMarks() {
        // 같은 지도(정책 유지)에서 글자 크기만 바뀌어 출발·도착 표식과 노선 이름표가 커진다. 테스트 지도(PREVIEW) 경로다:
        // 카카오 지도는 글자 크기가 바뀌면 지도를 새로 만든다(recreatedMapRefitsOnceTheScaleIsMeasuredAgain).
        val random = Random(2471)
        repeat(200) {
            val state = randomState(random)
            val v = areas[random.nextInt(areas.size)]
            val policy = MapFitPolicy()
            var camera = policy.apply(state, input(state, v, scale, 1f, null), null)
            assertFitted(camera!!, state, v, 1f, "font=1.0 viewport=$v")
            for (fontScale in listOf(1.5f, 2f, 1f)) {
                camera = policy.apply(state, input(state, v, scale, fontScale, camera), camera)
                assertFitted(camera!!, state, v, fontScale, "font=$fontScale viewport=$v")
            }
        }
    }

    @Test fun resizedResultMapRefits() {
        // 결과 지도 뷰의 크기가 바뀜(재구성 중 배치가 바뀜, 가로·세로 폭 변화). 맞춘 상태면 새 크기에 다시 맞춘다.
        val random = Random(2472)
        repeat(200) {
            val state = randomState(random)
            val first = areas[random.nextInt(areas.size)]
            val next = areas[random.nextInt(areas.size)]
            val policy = MapFitPolicy()
            var camera = policy.apply(state, input(state, first, scale, 1.5f, null), null)
            camera = policy.apply(state, input(state, next, scale, 1.5f, camera), camera)
            assertFitted(camera!!, state, next, 1.5f, "$first -> $next")
        }
    }

    @Test fun correctedFitSettles() {
        // 바로잡은 뒤에는 같은 입력으로 다시 옮기지 않는다(카메라 이동 끝 → 다시 잼 → 같은 값의 반복).
        val random = Random(2473)
        repeat(50) {
            val state = randomState(random)
            val v = areas[random.nextInt(areas.size)]
            val policy = MapFitPolicy()
            var camera = policy.apply(state, input(state, v, MapScale(scale.worldPxAtZero * 1.337), 1.5f, null), null)
            camera = policy.apply(state, input(state, v, scale, 1.5f, camera), camera)
            assertNull(policy.update(state, input(state, v, scale, 1.5f, camera)))
            assertNull(policy.update(state, input(state, v, MapScale(scale.worldPxAtZero * (1 + 1e-9)), 1.5f, camera)))
        }
    }

    @Test fun userMovedMapIsNotRefitted() {
        // 사용자가 지도를 옮긴 뒤에는(#71) 배율·크기·글자 크기가 바뀌어도 카메라를 옮기지 않는다.
        val state = randomState(Random(2474))
        val v = areas[0]
        val policy = MapFitPolicy()
        val camera = policy.apply(state, input(state, v, MapScale(scale.worldPxAtZero * 2), 1f, null), null)
        policy.gesture()
        assertNull(policy.update(state, input(state, v, scale, 1f, camera)))
        assertNull(policy.update(state, input(state, areas[1], scale, 1.5f, camera)))
        assertEquals(CameraMode.UserMoved, policy.mode)
    }

    @Test fun coverChangeAloneStillDoesNotMoveTheCamera() {
        // #148: 덮는 부품(보이는 영역)만 바뀌면 카메라는 그대로다. 뷰 크기·배율·발자국이 같으면 다시 맞추지 않는다.
        val state = randomState(Random(2475))
        val policy = MapFitPolicy()
        val base = Viewport(dp(390f), dp(600f), bottom = dp(300f))
        val camera = policy.apply(state.copy(padding = MapPadding(bottom = 300.dp)), input(state, base, scale, 1f, null), null)
        for (bottom in listOf(280f, 240f, 300f, 360f)) {
            val v = Viewport(dp(390f), dp(600f), bottom = dp(bottom))
            assertNull(policy.update(state.copy(padding = MapPadding(bottom = bottom.dp)), input(state, v, scale, 1f, camera)))
        }
    }

    @Test fun otherMapsKeepTheirCameraUntilCheckedOnDevice() {
        // 다른 지도(후보 목록·입력·지도 선택·햇빛 따라가기)는 기본값(refitOnMeasure = false)으로 지금 동작(다시 맞추지 않음)을 지킨다(#247 범위 밖).
        val state = randomState(Random(2476)).copy(refitOnMeasure = MapState().refitOnMeasure)
        val v = areas[0]
        val policy = MapFitPolicy()
        val camera = policy.apply(state, input(state, v, MapScale(scale.worldPxAtZero * 2), 1f, null), null)
        assertNotNull(camera)
        assertNull(policy.update(state, input(state, v, scale, 1.5f, camera)))
        assertNull(policy.update(state, input(state, areas[3], scale, 1.5f, camera)))
    }
}
