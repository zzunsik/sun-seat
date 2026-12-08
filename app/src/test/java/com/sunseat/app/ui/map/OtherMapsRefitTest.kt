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
 * #255: #247의 다시 맞춤(배율·뷰 크기·발자국이 바뀌면 다시 맞춤)을 후보 목록·입력·햇빛 따라가기 지도에도 켠다.
 * 세 지도도 결과 지도처럼 화면 재구성(글자 크기·회전) 뒤 새로 만든 카카오 지도에서 첫 배율을 재므로, 틀린 첫 배율로 맞춘 카메라가 그대로 남을 수 있었다.
 *
 * 화면마다 그 화면이 넘기는 지도 상태 모양(후보 목록: 여러 후보·시트가 덮는 낮은 띠, 입력: 출발·도착만·헤더가 덮는 위쪽,
 * 햇빛 따라가기: 따라가기를 끈 재생 중 차량 둘레 맞춤 #183)으로 정책에 렌더러 입력 순서를 넣고, 임의 경로·지도 크기·글자 크기(고정 시드)에서
 * 마지막 카메라의 표식이 보이는 영역 안에 들고 가장 큰 정수 줌인지 본다. 화면별 맞춤 규칙(DESIGN 12.3 사용자 이동, #148 시트 끌기,
 * #146 따라가기, #68 현재 위치 가운데)이 이기는지도 본다.
 */
class OtherMapsRefitTest {
    private val density = 3f
    private val scale = MapScale(PREVIEW_WORLD_DP * density)
    private val inset = 40f * density
    private val edge = 8f * density
    private val seoul = LatLng(37.5547, 126.9707)
    private val staleFactors = listOf(0.25, 0.5, 0.75, 1.337, 2.0, 4.0)

    private fun dp(value: Float) = value * density
    private fun gap(v: Viewport) = fitGap(v, inset, edge, dp(36f))

    private fun inside(box: ScreenBox, v: Viewport, gap: Float, slack: Float = 0.5f) =
        box.left >= v.visibleLeft + gap - slack && box.right <= v.visibleRight - gap + slack &&
            box.top >= v.visibleTop + gap - slack && box.bottom <= v.visibleBottom - gap + slack

    /** 글자 크기 [fontScale]에서의 발자국 크기(px). 이름표 폭은 글자 수에 비례한 어림값이다. */
    private fun sizes(fontScale: Float) = MarkerSizes(
        markerHeight = dp(32f + 4f),
        originWidth = dp(40f * fontScale), destinationWidth = dp(40f * fontScale),
        stopRadius = dp(7f),
        labelHeight = dp(maxOf(20f, 16f * fontScale) + 8f),
        boardClearance = dp(20f * fontScale + 4f),
        labelWidth = { stop -> dp((stop.lines.firstOrNull()?.length ?: 2) * 8f * fontScale + 12f) },
    )

    private fun endpoints(random: Random): Pair<NamedPlace, NamedPlace> {
        val km = random.nextDouble(0.3, 40.0)
        val heading = random.nextDouble(0.0, 2 * Math.PI)
        val start = LatLng(seoul.latitude + random.nextDouble(-0.05, 0.05), seoul.longitude + random.nextDouble(-0.05, 0.05))
        val end = LatLng(start.latitude + km / 111.0 * kotlin.math.cos(heading), start.longitude + km / 111.0 * kotlin.math.sin(heading) * 1.26)
        return NamedPlace("출발지", start) to NamedPlace("도착지", end)
    }

    /** [origin]에서 [destination]까지 정류장 몇 개를 지나는 탑승 경로(버스·지하철 번갈아, 옆으로 흔들림 임의). */
    private fun route(random: Random, origin: NamedPlace, destination: NamedPlace): Route {
        val stops = random.nextInt(1, 12)
        val bend = random.nextDouble(-0.3, 0.3)
        val a = origin.location
        val b = destination.location
        val points = (0..stops).map { i ->
            val t = i.toDouble() / stops
            val side = kotlin.math.sin(t * Math.PI) * bend
            LatLng(a.latitude + (b.latitude - a.latitude) * t - (b.longitude - a.longitude) * side / 1.26, a.longitude + (b.longitude - a.longitude) * t + (b.latitude - a.latitude) * side * 1.26)
        }
        val lines = listOf("402", "2호선", "N16", "간선 470", "신분당선")
        val legs = points.zipWithNext().mapIndexed { i, (p, q) ->
            Leg(if (i % 2 == 1) Mode.SUBWAY else Mode.BUS, listOf(p, q), Duration.ofMinutes(5), "정류장 $i", "정류장 ${i + 1}", transitStepIndex = i, lineName = lines[i % lines.size])
        }
        return Route(legs)
    }

    /** 후보 목록 지도(CandidatesScreen): 후보 여럿, 고른 후보가 없으면 모든 후보, 꾸밈 없음, 자동 맞춤 끔, 시트가 아래를 덮음. */
    private fun candidatesState(random: Random): MapState {
        val (origin, destination) = endpoints(random)
        val routes = List(random.nextInt(1, 5)) { route(random, origin, destination) }
        val selected = if (random.nextBoolean()) -1 else random.nextInt(routes.size)
        return MapState(routes = routes, selectedRoute = selected, origin = origin, destination = destination, showDecorations = false,
            automaticFit = false, fitReason = FitReason.SELECTION, refitOnMeasure = true)
    }

    /** 후보 목록 지도 뷰: 세로(상단 막대 아래 전체, 시트가 아래를 덮어 낮은 띠가 남음)와 가로(헤더 아래, 시트는 옆). */
    private fun candidatesViewport(random: Random): Viewport {
        val portrait = listOf(320f to 560f, 390f to 760f, 412f to 820f)
        return if (random.nextInt(4) == 0) Viewport(dp(832f), dp(300f), left = dp(random.nextInt(0, 2) * 400f))
        else portrait[random.nextInt(portrait.size)].let { (w, h) -> Viewport(dp(w), dp(h), bottom = dp(h - random.nextInt(110, 420))) }
    }

    /** 입력 지도(InputScreen): 출발·도착만, 헤더가 위를, 현재 위치 버튼 줄이 아래를 덮음. */
    private fun inputState(random: Random): MapState {
        val (origin, destination) = endpoints(random)
        return MapState(origin = origin, destination = destination, showDecorations = false, automaticFit = false, refitOnMeasure = true)
    }

    private fun inputViewport(random: Random): Viewport {
        val (w, h) = listOf(320f to 640f, 390f to 844f, 832f to 384f)[random.nextInt(3)]
        val header = random.nextInt(150, (h * 0.6f).toInt())
        return Viewport(dp(w), dp(h), top = dp(header.toFloat()), bottom = if (h >= w) dp(96f) else 0f)
    }

    /** 햇빛 따라가기 지도(SimulationScreen): 재생 중, 따라가기를 끔(#183 차량 둘레 맞춤), 정보 카드가 위를 덮음. */
    private fun simulationState(random: Random, following: Boolean = false): MapState {
        val (origin, destination) = endpoints(random)
        val route = route(random, origin, destination)
        val progress = random.nextDouble(0.0, 0.99).toFloat()
        val path = route.legs.flatMap { it.path }
        val at = path[(progress * (path.size - 1)).toInt()]
        return MapState(routes = listOf(route), origin = origin, destination = destination, cursor = MapCursor(at, 0.0, 90.0, 15.0),
            followCursor = following, routeProgress = progress, showDecorations = false, refitOnMeasure = true)
    }

    private fun simulationViewport(random: Random): Viewport {
        val (w, h) = listOf(390f to 300f, 320f to 220f, 832f to 200f, 412f to 360f)[random.nextInt(4)]
        return Viewport(dp(w), dp(h), top = dp(random.nextInt(84, 150).toFloat()), bottom = dp(8f))
    }

    private fun input(state: MapState, v: Viewport, scale: MapScale, fontScale: Float, current: CameraPosition?) =
        CameraInput(v, scale, state.footprints(sizes(fontScale)), state.fitTarget, gap(v), current)

    private fun MapFitPolicy.apply(state: MapState, input: CameraInput, camera: CameraPosition?): CameraPosition? =
        update(state, input.copy(current = camera)) ?: camera

    /** 경로·끝점 맞춤: 참 배율·지금 글자 크기의 발자국이 모두 보이는 영역에 들고, 그런 정수 줌 중 가장 크다(더 들지 않는 낮은 띠는 가장 작은 줌). */
    private fun assertFitted(camera: CameraPosition, state: MapState, v: Viewport, fontScale: Float, case: String) {
        val footprints = state.footprints(sizes(fontScale))
        val best = fitCamera(footprints, v, scale, gap(v))!!
        assertEquals("$case: largest integer zoom", best.zoom, camera.zoom)
        if (best.zoom > FIT_MIN_ZOOM || footprints.map { best.screenBox(it, v.width, v.height, scale) }.all { inside(it, v, gap(v)) }) {
            val boxes = footprints.map { camera.screenBox(it, v.width, v.height, scale) }
            assertTrue("$case: all footprints inside the visible area at zoom ${camera.zoom}", boxes.all { inside(it, v, gap(v)) })
        }
    }

    /** 차량 둘레 맞춤(#183): 차량 둘레 범위가 보이는 영역에 드는 가장 큰 줌이고, 차량이 보이는 영역 안(가운데)에 있다. */
    private fun assertFramed(camera: CameraPosition, state: MapState, v: Viewport, case: String) {
        val vehicle = state.fitAround!!
        val best = fitCamera(followBounds(vehicle).map { Footprint(it) }, v, scale, 0f)!!
        assertEquals("$case: largest zoom around the vehicle", best.zoom, camera.zoom)
        val (x, y) = camera.toScreen(vehicle, v.width, v.height, scale)
        assertTrue("$case: vehicle inside the visible area ($x, $y)", x >= v.visibleLeft && x <= v.visibleRight && y >= v.visibleTop && y <= v.visibleBottom)
    }

    private fun recreatedMapsRefit(seed: Int, state: (Random) -> MapState, viewport: (Random) -> Viewport, check: (CameraPosition, MapState, Viewport, Float, String) -> Unit, mode: (MapState) -> CameraMode) {
        val random = Random(seed)
        repeat(200) {
            val s = state(random)
            val v = viewport(random)
            val fontScale = listOf(1f, 1.3f, 1.5f, 2f)[random.nextInt(4)]
            val stale = MapScale(scale.worldPxAtZero * staleFactors[random.nextInt(staleFactors.size)])
            val policy = MapFitPolicy()
            var camera = policy.apply(s, input(s, v, stale, fontScale, null), null)
            assertNotNull(camera)
            repeat(3) { camera = policy.apply(s, input(s, v, scale, fontScale, camera), camera) }
            check(camera!!, s, v, fontScale, "stale=${stale.worldPxAtZero / scale.worldPxAtZero} font=$fontScale viewport=$v")
            assertEquals(mode(s), policy.mode)
        }
    }

    private fun fontScaleChangesRefit(seed: Int, state: (Random) -> MapState, viewport: (Random) -> Viewport, check: (CameraPosition, MapState, Viewport, Float, String) -> Unit) {
        val random = Random(seed)
        repeat(200) {
            val s = state(random)
            val v = viewport(random)
            val policy = MapFitPolicy()
            var camera = policy.apply(s, input(s, v, scale, 1f, null), null)
            // 맞춤 요청 하나에 다시 맞춤은 최대 3번이다(#247 MAX_REFITS): 글자 크기 두 번 + 회전 한 번.
            for (fontScale in listOf(1.5f, 2f)) {
                camera = policy.apply(s, input(s, v, scale, fontScale, camera), camera)
                check(camera!!, s, v, fontScale, "font=$fontScale viewport=$v")
            }
            // 회전: 뷰 크기가 바뀐다(같은 지도가 남는 테스트 지도 경로). 덮는 부품만 바뀐 경우는 #148이라 고르지 않는다.
            var rotated = viewport(random)
            while (rotated.width == v.width && rotated.height == v.height) rotated = viewport(random)
            camera = policy.apply(s, input(s, rotated, scale, 2f, camera), camera)
            check(camera!!, s, rotated, 2f, "rotated $v -> $rotated")
        }
    }

    private val fitted: (CameraPosition, MapState, Viewport, Float, String) -> Unit = { c, s, v, f, case -> assertFitted(c, s, v, f, case) }
    private val framed: (CameraPosition, MapState, Viewport, Float, String) -> Unit = { c, s, v, _, case -> assertFramed(c, s, v, case) }

    @Test fun recreatedCandidatesMapRefits() = recreatedMapsRefit(2551, ::candidatesState, ::candidatesViewport, fitted) { CameraMode.Fitted(it.fitTarget) }
    @Test fun recreatedInputMapRefits() = recreatedMapsRefit(2552, ::inputState, ::inputViewport, fitted) { CameraMode.Fitted(FitTarget.ENDPOINTS) }
    @Test fun recreatedSimulationMapRefitsAroundTheVehicle() = recreatedMapsRefit(2553, { simulationState(it) }, ::simulationViewport, framed) { CameraMode.Fitted(FitTarget.VEHICLE) }

    @Test fun candidatesMapRefitsAfterFontScaleAndRotation() = fontScaleChangesRefit(2554, ::candidatesState, ::candidatesViewport, fitted)
    @Test fun inputMapRefitsAfterFontScaleAndRotation() = fontScaleChangesRefit(2555, ::inputState, ::inputViewport, fitted)
    @Test fun simulationMapRefitsAfterRotation() = fontScaleChangesRefit(2556, { simulationState(it) }, ::simulationViewport, framed)

    @Test fun candidatesSheetDragDoesNotMoveTheCamera() {
        // #148: 시트를 끌어 보이는 영역만 바뀌면 다시 맞추지 않는다(배율·뷰 크기·발자국은 그대로).
        val random = Random(2557)
        repeat(50) {
            val s = candidatesState(random)
            val v = Viewport(dp(390f), dp(760f), bottom = dp(500f))
            val policy = MapFitPolicy()
            val camera = policy.apply(s.copy(padding = MapPadding(bottom = 500.dp)), input(s, v, scale, 1f, null), null)
            assertNotNull(camera)
            for (bottom in listOf(560f, 620f, 440f, 500f)) {
                val dragged = Viewport(dp(390f), dp(760f), bottom = dp(bottom))
                assertNull(policy.update(s.copy(padding = MapPadding(bottom = bottom.dp)), input(s, dragged, scale, 1f, camera)))
            }
        }
    }

    @Test fun userMovedCandidatesMapIsNotRefitted() {
        // DESIGN 12.3: 사용자가 옮긴 뒤에는 배율·크기·글자 크기가 바뀌어도 카메라를 옮기지 않는다("지도 맞춤"·선택 변경만 맞춘다).
        val random = Random(2558)
        repeat(50) {
            val s = candidatesState(random)
            val v = candidatesViewport(random)
            val policy = MapFitPolicy()
            val camera = policy.apply(s, input(s, v, MapScale(scale.worldPxAtZero * 2), 1f, null), null)
            policy.gesture()
            assertNull(policy.update(s, input(s, v, scale, 1f, camera)))
            assertNull(policy.update(s, input(s, candidatesViewport(random), scale, 1.5f, camera)))
            assertEquals(CameraMode.UserMoved, policy.mode)
        }
    }

    @Test fun centeredInputMapIsNotRefitted() {
        // #68: 현재 위치로 옮긴(가운데 둔) 입력 지도는 다시 맞추지 않는다. 다시 맞춤은 정책이 맞춘 카메라만 바로잡는다.
        val random = Random(2559)
        repeat(50) {
            val s = inputState(random)
            val v = inputViewport(random)
            val policy = MapFitPolicy()
            var camera = policy.apply(s, input(s, v, MapScale(scale.worldPxAtZero * 2), 1f, null), null)
            val centered = s.copy(focus = MapFocus(seoul, 1))
            camera = policy.apply(centered, input(centered, v, scale, 1f, camera), camera)
            assertEquals(CameraMode.Centered, policy.mode)
            assertNull(policy.update(centered, input(centered, v, scale, 1.5f, camera)))
            assertNull(policy.update(centered, input(centered, inputViewport(random), scale, 2f, camera)))
        }
    }

    @Test fun followingSimulationMapKeepsFollowing() {
        // #146: 따라가는 동안은 차량 둘레를 따라가기 규칙대로 둔다(모드는 Following 그대로).
        // 테스트 기대값 변경(#277): 다시 잰 배율이 따라가기를 맞춘 배율과 다르면 따라가는 중에도 차량 둘레를 그 배율로 다시 맞춘다(FRAME_FOLLOW).
        // 재구성 뒤 첫 배율이 틀리면 따라가기 줌이 틀린 채 남았기 때문이다. 배율이 같고 글자 크기만 바뀌면 옮기지 않는다(차량 둘레는 표식 발자국을 쓰지 않는다).
        val random = Random(2560)
        repeat(50) {
            val s = simulationState(random, following = true)
            val v = simulationViewport(random)
            val policy = MapFitPolicy()
            val camera = policy.apply(s, input(s, v, scale, 1f, null), null)
            assertEquals(CameraMode.Following, policy.mode)
            assertNull(policy.update(s, input(s, v, scale, 1.5f, camera)))
            val remeasured = MapScale(scale.worldPxAtZero * 2)
            val vehicle = s.followTarget!!
            val expected = centerCamera(vehicle, fitCamera(followBounds(vehicle).map { Footprint(it) }, v, remeasured, 0f)!!.zoom, v, remeasured)
            assertEquals(expected, policy.update(s, input(s, v, remeasured, 1.5f, camera)))
            assertEquals(CameraMode.Following, policy.mode)
        }
    }
}
