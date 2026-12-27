package com.sunseat.app.ui.map

import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import java.time.Duration
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #276: 낮은 지도 띠(후보 목록 기본 시트 위 약 87dp = 261px, 입력 화면 도착지 고르는 동안 192px)에서의 맞춤.
 *
 * 원인(이 테스트로 확정): 띠 261px에서 맞춤 틈은 24px([fitGap])라 발자국이 쓸 높이는 213px다. 낮은 줌에서 출발·도착 표식이 겹치면
 * 표식 배치(#170)가 둘을 위·아래로 비켜 놓아 표식 발자국 높이만 216px(표식 96 + 틈 12를 위아래로)가 된다. 높은 줌에서는 경로 높이가
 * 더해져 더 크다. 그래서 어느 줌에서도 발자국이 띠에 들지 않고, 정책은 줌 [FIT_MIN_ZOOM](1)을 요청했다. 카카오 지도는 자기 최소 줌(에뮬레이터 6)에서
 * 멈추고, 가운데 보정(뷰 가운데와 보이는 영역 가운데의 차이)은 줌 1 기준이라 줌 6에서는 경로가 띠 위쪽 밖으로 밀렸다.
 *
 * 테스트는 카카오 지도처럼 요청 줌을 지도 최소 줌으로 끌어올리고 가운데 좌표는 그대로 두는 적용([applied])으로 본다. 렌더러 크기는
 * 카카오 렌더러(NativeMap)의 측정 규칙(밀도 3, 표식 32dp, 꼬리 6dp, 틈 4dp)을 따른다. 배율은 테스트 지도(256dp)와, 이슈 로그(서울역→강남역
 * 경로가 줌 6에서 약 26px)에서 어림한 카카오 배율 둘이다.
 */
class LowStripFitTest {
    private val density = 3f
    private fun dp(value: Float) = value * density
    private val inset = dp(40f)
    private val edge = dp(8f)
    private val testMapScale = MapScale(PREVIEW_WORLD_DP * density)
    private val kakaoScale = MapScale(2570.0)
    /** 에뮬레이터(Android 16)에서 카카오 지도가 멈춘 줌(이슈 로그). */
    private val kakaoMinZoom = 6

    private val markerSizes = MarkerSizes(
        markerHeight = dp(32f + 4f),
        originWidth = dp(40f), destinationWidth = dp(40f),
        stopRadius = dp(7f),
        labelHeight = dp(20f + 8f),
        boardClearance = dp(20f + 4f),
        labelWidth = { stop -> dp((stop.lines.firstOrNull()?.length ?: 2) * 8f + 12f) },
    )
    private val markSizes = MarkSizes(
        marker = dp(32f), tail = dp(6f), gap = dp(4f),
        originWidth = dp(40f), destinationWidth = dp(40f),
        stopRadius = dp(7f), labelHeight = dp(20f),
        vehicle = dp(32f), currentLocation = dp(32f) * 2 / 3,
        labelWidth = { stop -> dp((stop.lines.firstOrNull()?.length ?: 2) * 8f + 8f) },
    )

    private fun gap(v: Viewport) = fitGap(v, inset, edge, markerSizes.markerHeight)

    /** 정책이 처음 맞출 때 요청하는 카메라(렌더러와 같은 입력). */
    private fun request(state: MapState, v: Viewport, scale: MapScale, mapMinZoom: Int): CameraPosition {
        val input = CameraInput(v, scale, state.footprints(markerSizes), state.fitTarget, gap(v), footprintsAt = state.layoutFootprints(markSizes, scale), minZoom = mapMinZoom)
        val decision = cameraPolicy(CameraMode.Unset, CameraRequest.Fit(FitReason.INITIAL), input)
        val move = decision.move
        assertNotNull("policy moves the camera", move)
        return move!!
    }

    /** 카카오 지도가 실제로 적용하는 카메라: 요청 줌이 지도 최소 줌보다 작으면 최소 줌에서 멈추고 가운데 좌표는 그대로다(이슈 로그). */
    private fun applied(camera: CameraPosition, mapMinZoom: Int) = camera.copy(zoom = camera.zoom.coerceAtLeast(mapMinZoom))

    private fun ScreenBox.union(other: ScreenBox) = ScreenBox(minOf(left, other.left), minOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))
    private fun box(camera: CameraPosition, footprints: List<Footprint>, v: Viewport, scale: MapScale) =
        footprints.map { camera.screenBox(it, v.width, v.height, scale) }.reduce { a, b -> a.union(b) }

    /** 경로 상자: 경로 좌표(점 발자국)의 화면 상자. */
    private fun routeBox(camera: CameraPosition, state: MapState, v: Viewport, scale: MapScale) = box(camera, state.points().map { Footprint(it) }, v, scale)

    private fun inside(box: ScreenBox, v: Viewport, gap: Float, slack: Float = 0.5f) =
        box.left >= v.visibleLeft + gap - slack && box.right <= v.visibleRight - gap + slack &&
            box.top >= v.visibleTop + gap - slack && box.bottom <= v.visibleBottom - gap + slack

    /** 줌 [zoom]에서 경로 상자가 맞춤 틈 안쪽에 들 만큼 작은지(자리와 무관). */
    private fun routeFits(state: MapState, v: Viewport, scale: MapScale, zoom: Int): Boolean {
        val camera = CameraPosition(state.points().first(), zoom)
        val b = routeBox(camera, state, v, scale)
        val g = gap(v)
        return b.right - b.left <= v.visibleWidth - 2 * g && b.bottom - b.top <= v.visibleHeight - 2 * g
    }

    private fun allFit(state: MapState, v: Viewport, scale: MapScale, zoom: Int): Boolean {
        val camera = CameraPosition(state.points().first(), zoom)
        val b = box(camera, state.layoutFootprints(markSizes, scale)(zoom), v, scale)
        val g = gap(v)
        return b.right - b.left <= v.visibleWidth - 2 * g && b.bottom - b.top <= v.visibleHeight - 2 * g
    }

    private fun centered(box: ScreenBox, v: Viewport, slack: Float = 1f) =
        abs((box.left + box.right) / 2 - (v.visibleLeft + v.visibleRight) / 2) <= slack &&
            abs((box.top + box.bottom) / 2 - (v.visibleTop + v.visibleBottom) / 2) <= slack

    /**
     * 낮은 띠 맞춤의 성질: 요청 줌은 지도가 갈 수 있는 범위([mapMinZoom]~[FIT_MAX_ZOOM])이고, 적용된 카메라에서
     * ① 발자국이 모두 드는 줌이 있으면 그중 가장 큰 줌에서 발자국이 모두 들고(기존 규칙),
     * ② 없으면 경로 상자가 맞춤 틈 안쪽에 드는 가장 큰 줌에서 경로 상자가 보이는 영역 가운데에 들고,
     * ③ 경로 상자마저 들지 않으면 지도 최소 줌에서 경로 상자 가운데가 보이는 영역 가운데다.
     */
    /** 성질 테스트가 지난 분기(① 모두 듦, ② 경로 상자만 듦, ③ 최소 줌 가운데) 횟수. */
    private val branches = IntArray(3)

    private fun assertLowStripFit(state: MapState, v: Viewport, scale: MapScale, mapMinZoom: Int, case: String) {
        val requested = request(state, v, scale, mapMinZoom)
        assertTrue("$case: requested zoom ${requested.zoom} within the map's reachable range $mapMinZoom..$FIT_MAX_ZOOM", requested.zoom in mapMinZoom..FIT_MAX_ZOOM)
        val camera = applied(requested, mapMinZoom)
        val route = routeBox(camera, state, v, scale)
        val allFitZoom = (FIT_MAX_ZOOM downTo mapMinZoom).firstOrNull { allFit(state, v, scale, it) }
        val routeFitZoom = (FIT_MAX_ZOOM downTo mapMinZoom).firstOrNull { routeFits(state, v, scale, it) }
        when {
            allFitZoom != null -> {
                branches[0]++
                assertEquals("$case: largest zoom where every footprint fits", allFitZoom, camera.zoom)
                val boxes = state.layoutFootprints(markSizes, scale)(camera.zoom).map { camera.screenBox(it, v.width, v.height, scale) }
                assertTrue("$case: every footprint inside at zoom ${camera.zoom}", boxes.all { inside(it, v, gap(v)) })
            }
            routeFitZoom != null -> {
                branches[1]++
                assertEquals("$case: largest zoom where the route box fits", routeFitZoom, camera.zoom)
                assertTrue("$case: route box $route inside visible ${v.visibleTop}..${v.visibleBottom} at zoom ${camera.zoom}", inside(route, v, gap(v)))
                assertTrue("$case: route box $route centred in the visible area", centered(route, v))
            }
            else -> {
                branches[2]++
                assertEquals("$case: farthest reachable zoom", mapMinZoom, camera.zoom)
                assertTrue("$case: route box $route centred in the visible area", centered(route, v))
            }
        }
    }

    // ---------- 경로 ----------

    private val seoulStation = NamedPlace("서울역", LatLng(37.5547, 126.9707))
    private val gangnam = NamedPlace("강남역", LatLng(37.4979, 127.0276))

    /** [a]에서 [b]까지 [stops]개 구간 탑승 경로. [bend]만큼 옆으로 휜다. */
    private fun route(a: LatLng, b: LatLng, stops: Int, bend: Double): Route {
        val points = (0..stops).map { i ->
            val t = i.toDouble() / stops
            val side = kotlin.math.sin(t * Math.PI) * bend
            LatLng(a.latitude + (b.latitude - a.latitude) * t - (b.longitude - a.longitude) * side / 1.26, a.longitude + (b.longitude - a.longitude) * t + (b.latitude - a.latitude) * side * 1.26)
        }
        val lines = listOf("402", "2호선", "N16", "간선 470", "신분당선")
        return Route(points.zipWithNext().mapIndexed { i, (p, q) ->
            Leg(if (i % 2 == 1) Mode.SUBWAY else Mode.BUS, listOf(p, q), Duration.ofMinutes(5), "정류장 $i", "정류장 ${i + 1}", transitStepIndex = i, lineName = lines[i % lines.size])
        })
    }

    /** 후보 목록 첫 진입: 고른 후보 없이 모든 후보(ALL_ROUTES). */
    private fun candidates(origin: NamedPlace, destination: NamedPlace, routes: List<Route>) =
        MapState(routes = routes, selectedRoute = -1, origin = origin, destination = destination, showDecorations = false, automaticFit = false, fitReason = FitReason.SELECTION)

    // ---------- 이슈 수치 ----------

    /** 이슈 로그: 후보 목록 첫 진입 view=1080x1581, visible=0,0,1080,261(시트가 아래 1320px를 덮음), 서울역→강남역 대중교통 후보. */
    @Test fun candidatesFirstEntryOnTheIssueStripKeepsTheRouteInsideTheStrip() {
        val v = Viewport(1080f, 1581f, bottom = 1320f)
        assertEquals("issue numbers: room 213px", 24f, gap(v), 0.01f)
        val state = candidates(seoulStation, gangnam, listOf(
            route(seoulStation.location, gangnam.location, 6, 0.1),
            route(seoulStation.location, gangnam.location, 4, -0.15),
            route(seoulStation.location, gangnam.location, 8, 0.0),
        ))
        // 원인 확정: 카카오 배율에서는 어느 줌에서도 발자국(경로 + 배치한 출발·도착 표식)이 213px에 들지 않는다.
        // (테스트 지도 배율에서는 이 경로가 줌 9에서 표식이 나란히 놓여 든다. 정수 줌 단계가 배율마다 다르게 걸린다.)
        assertTrue("no zoom fits every footprint: ${(FIT_MAX_ZOOM downTo FIT_MIN_ZOOM).filter { allFit(state, v, kakaoScale, it) }}",
            (FIT_MAX_ZOOM downTo FIT_MIN_ZOOM).none { allFit(state, v, kakaoScale, it) })
        assertLowStripFit(state, v, kakaoScale, kakaoMinZoom, "issue strip, kakao")
        assertLowStripFit(state, v, testMapScale, FIT_MIN_ZOOM, "issue strip, test map")
    }

    /** 이슈: 입력 화면에서 도착지를 고르는 동안 보이는 높이가 192px일 때도 같은 줌 1 요청이 나왔다(출발·도착만, ENDPOINTS). */
    @Test fun inputScreenWithA192pxVisibleHeightKeepsTheEndpointsInside() {
        val v = Viewport(1080f, 2000f, top = 1520f, bottom = 288f)
        assertEquals(192f, v.visibleHeight, 0.01f)
        val state = MapState(origin = seoulStation, destination = gangnam, showDecorations = false, automaticFit = false)
        assertLowStripFit(state, v, kakaoScale, kakaoMinZoom, "input 192px, kakao")
        assertLowStripFit(state, v, testMapScale, FIT_MIN_ZOOM, "input 192px, test map")
    }

    // ---------- 성질 테스트(고정 시드) ----------

    @Test fun randomRoutesOnLowStripsStayInsideTheStripAtAReachableZoom() {
        val random = Random(276)
        repeat(300) { n ->
            val width = listOf(960f, 1080f, 1440f)[random.nextInt(3)]
            val visible = listOf(192f, 261f, random.nextInt(150, 360).toFloat())[random.nextInt(3)]
            val height = 1581f
            val top = if (random.nextBoolean()) 0f else random.nextInt(0, (height - visible).toInt()).toFloat()
            val v = Viewport(width, height, top = top, bottom = height - visible - top)
            val km = listOf(random.nextDouble(0.3, 5.0), random.nextDouble(5.0, 60.0), random.nextDouble(60.0, 450.0))[random.nextInt(3)]
            val heading = random.nextDouble(0.0, 2 * Math.PI)
            val start = LatLng(seoulStation.location.latitude + random.nextDouble(-0.05, 0.05), seoulStation.location.longitude + random.nextDouble(-0.05, 0.05))
            val end = LatLng(start.latitude + km / 111.0 * kotlin.math.cos(heading), start.longitude + km / 111.0 * kotlin.math.sin(heading) * 1.26)
            val origin = NamedPlace("출발지", start); val destination = NamedPlace("도착지", end)
            val routes = List(random.nextInt(1, 4)) { route(start, end, random.nextInt(1, 10), random.nextDouble(-0.3, 0.3)) }
            val state = when (random.nextInt(3)) {
                0 -> candidates(origin, destination, routes)
                1 -> candidates(origin, destination, routes).copy(selectedRoute = random.nextInt(routes.size))
                else -> MapState(origin = origin, destination = destination, showDecorations = false, automaticFit = false)
            }
            val kakao = random.nextBoolean()
            assertLowStripFit(state, v, if (kakao) kakaoScale else testMapScale, if (kakao) kakaoMinZoom else FIT_MIN_ZOOM,
                "case $n (${v.visibleHeight.toInt()}px strip, ${"%.1f".format(km)}km, ${if (kakao) "kakao" else "test map"})")
        }
        assertTrue("every branch exercised (all fit, route only, farthest zoom): ${branches.toList()}", branches.all { it > 0 })
    }

    /** 지도 최소 줌이 맞춤 상한보다 크면 상한 대신 최소 줌을 요청한다(지도가 갈 수 없는 줌은 요청하지 않는다). */
    @Test fun aMapMinimumAboveTheFitCeilingIsStillRespected() {
        val v = Viewport(1080f, 1581f, bottom = 1320f)
        val state = MapState(origin = seoulStation, destination = gangnam, showDecorations = false, automaticFit = false)
        val input = CameraInput(v, kakaoScale, state.footprints(markerSizes), state.fitTarget, gap(v), footprintsAt = state.layoutFootprints(markSizes, kakaoScale), minZoom = FIT_MAX_ZOOM + 2)
        assertEquals(FIT_MAX_ZOOM + 2, cameraPolicy(CameraMode.Unset, CameraRequest.Fit(FitReason.INITIAL), input).move?.zoom)
    }
}
