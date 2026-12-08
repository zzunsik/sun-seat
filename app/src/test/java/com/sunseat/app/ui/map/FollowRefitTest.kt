package com.sunseat.app.ui.map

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
 * #277: 햇빛 따라가기는 기본이 따라가기 켬(`CameraMode.Following`)이다. 화면을 다시 구성하면(글자 크기·회전) 카카오 지도를 새로 만들고,
 * 새 지도의 첫 배율은 틀릴 수 있다(#247·#255). 따라가기 시작(FollowStart)은 그 배율로 차량 둘레 줌을 정하고 이후 이동(FollowTo)은 가운데만 옮기므로
 * 틀린 줌이 남았다. 카메라 이동 끝에 다시 잰 배율이 따라가기를 맞춘 배율과 다르면 따라가는 중에도 차량 둘레를 다시 맞춘다(FRAME_FOLLOW).
 *
 * 렌더러 입력 순서(첫 배율로 시작 → 이동 끝에 다시 잰 배율로 다음 갱신)를 정책에 넣고, 임의 경로·지도 크기·글자 크기(고정 시드)에서
 * 마지막 카메라의 줌이 참 배율로 계산한 차량 둘레 맞춤 줌과 같고 차량이 보이는 영역 안에 있는지 본다.
 */
class FollowRefitTest {
    private val density = 3f
    private val scale = MapScale(PREVIEW_WORLD_DP * density)
    private val seoul = LatLng(37.5547, 126.9707)
    private val staleFactors = listOf(0.25, 0.5, 0.75, 0.81, 1.19, 1.337, 2.0, 4.0)

    private fun dp(value: Float) = value * density

    private fun sizes(fontScale: Float) = MarkerSizes(
        markerHeight = dp(36f), originWidth = dp(40f * fontScale), destinationWidth = dp(40f * fontScale), stopRadius = dp(7f),
        labelHeight = dp(maxOf(20f, 16f * fontScale) + 8f), boardClearance = dp(20f * fontScale + 4f),
        labelWidth = { stop -> dp((stop.lines.firstOrNull()?.length ?: 2) * 8f * fontScale + 12f) },
    )

    /** 출발에서 도착까지 정류장 몇 개를 지나는 탑승 경로. */
    private fun route(random: Random): Route {
        val km = random.nextDouble(0.5, 30.0)
        val heading = random.nextDouble(0.0, 2 * Math.PI)
        val a = LatLng(seoul.latitude + random.nextDouble(-0.05, 0.05), seoul.longitude + random.nextDouble(-0.05, 0.05))
        val b = LatLng(a.latitude + km / 111.0 * kotlin.math.cos(heading), a.longitude + km / 111.0 * kotlin.math.sin(heading) * 1.26)
        val stops = random.nextInt(2, 12)
        val points = (0..stops).map { i -> val t = i.toDouble() / stops; LatLng(a.latitude + (b.latitude - a.latitude) * t, a.longitude + (b.longitude - a.longitude) * t) }
        return Route(points.zipWithNext().mapIndexed { i, (p, q) ->
            Leg(if (i % 2 == 1) Mode.SUBWAY else Mode.BUS, listOf(p, q), Duration.ofMinutes(5), "정류장 $i", "정류장 ${i + 1}", transitStepIndex = i, lineName = "402")
        })
    }

    /** 햇빛 따라가기 지도(SimulationScreen): 재생 중, 따라가기 켬, 정보 카드가 위를 덮음, 다시 맞춤 켬(#255). */
    private fun following(route: Route, progress: Float): MapState {
        val path = route.legs.flatMap { it.path }
        val at = path[(progress * (path.size - 1)).toInt()]
        return MapState(routes = listOf(route), origin = NamedPlace("출발지", path.first()), destination = NamedPlace("도착지", path.last()),
            cursor = MapCursor(at, 0.0, 90.0, 15.0), followCursor = true, routeProgress = progress, showDecorations = false, refitOnMeasure = true)
    }

    private fun viewport(random: Random): Viewport {
        val (w, h) = listOf(390f to 300f, 320f to 220f, 832f to 200f, 412f to 360f)[random.nextInt(4)]
        return Viewport(dp(w), dp(h), top = dp(random.nextInt(84, 150).toFloat()), bottom = dp(8f))
    }

    private fun input(state: MapState, v: Viewport, scale: MapScale, fontScale: Float, current: CameraPosition?) =
        CameraInput(v, scale, state.footprints(sizes(fontScale)), state.fitTarget, 0f, current)

    private fun MapFitPolicy.apply(state: MapState, input: CameraInput, camera: CameraPosition?): CameraPosition? =
        update(state, input.copy(current = camera)) ?: camera

    /** 참 배율로 계산한 차량 둘레 맞춤 줌. */
    private fun trueZoom(at: LatLng, v: Viewport) = fitCamera(followBounds(at).map { Footprint(it) }, v, scale, 0f)!!.zoom

    private fun assertFramed(camera: CameraPosition, state: MapState, v: Viewport, case: String) {
        val vehicle = state.followTarget!!
        assertEquals("$case: zoom framing 2×250m around the vehicle at the true scale", trueZoom(vehicle, v), camera.zoom)
        val (x, y) = camera.toScreen(vehicle, v.width, v.height, scale)
        assertTrue("$case: vehicle inside the visible area ($x, $y)", x >= v.visibleLeft && x <= v.visibleRight && y >= v.visibleTop && y <= v.visibleBottom)
    }

    @Test fun recreatedFollowingMapRefitsAroundTheVehicleOnceTheScaleIsRemeasured() {
        val random = Random(2771)
        repeat(300) {
            val route = route(random)
            val v = viewport(random)
            val fontScale = listOf(1f, 1.3f, 1.5f, 2f)[random.nextInt(4)]
            val stale = MapScale(scale.worldPxAtZero * staleFactors[random.nextInt(staleFactors.size)])
            val moving = random.nextBoolean()
            var progress = random.nextDouble(0.0, 0.8).toFloat()
            var state = following(route, progress)
            val policy = MapFitPolicy()
            // 재구성 뒤 새 지도: 첫 배율(틀림)로 따라가기 시작.
            var camera = policy.apply(state, input(state, v, stale, fontScale, null), null)
            assertNotNull(camera)
            assertEquals(CameraMode.Following, policy.mode)
            // 이동 끝에 다시 잰 참 배율로 다음 갱신: 재생 중이면 차량이 움직이고(FollowTo), 멈춰 있으면 같은 상태로 다시 부른다(렌더러의 이동 끝 갱신).
            repeat(3) {
                if (moving) { progress = (progress + 0.05f).coerceAtMost(0.98f); state = following(route, progress) }
                camera = policy.apply(state, input(state, v, scale, fontScale, camera), camera)
            }
            val case = "stale=${stale.worldPxAtZero / scale.worldPxAtZero} moving=$moving font=$fontScale viewport=$v"
            assertFramed(camera!!, state, v, case)
            assertEquals(case, CameraMode.Following, policy.mode)
        }
    }

    @Test fun sameScaleKeepsTheFollowZoom() {
        // 배율이 같으면(잴 때마다 생기는 아주 작은 차이 포함) 다시 맞추지 않는다: 따라가는 동안 가운데만 옮기고 줌은 그대로다(#146, 줌 요동 없음).
        val random = Random(2772)
        repeat(200) {
            val route = route(random)
            val v = viewport(random)
            var progress = random.nextDouble(0.0, 0.8).toFloat()
            var state = following(route, progress)
            val policy = MapFitPolicy()
            var camera = policy.apply(state, input(state, v, scale, 1f, null), null)!!
            val zoom = camera.zoom
            for (fontScale in listOf(1.5f, 1f, 2f)) {
                val jitter = MapScale(scale.worldPxAtZero * (1 + random.nextDouble(-0.009, 0.009)))
                // 같은 차량 위치·같은 배율(글자 크기만 바뀜): 카메라를 옮기지 않는다. 차량 위치가 그대로면 앞 배율로 둔 가운데라 보이는 영역 가운데와 몇 px 차이가 난다.
                assertNull("font=$fontScale", policy.update(state, input(state, v, jitter, fontScale, camera)))
                progress = (progress + 0.05f).coerceAtMost(0.98f); state = following(route, progress)
                camera = policy.apply(state, input(state, v, jitter, fontScale, camera), camera)!!
                assertEquals("font=$fontScale: follow keeps its zoom", zoom, camera.zoom)
                val (x, y) = camera.toScreen(state.followTarget!!, v.width, v.height, jitter)
                assertEquals("font=$fontScale: vehicle at the visible centre x", (v.visibleLeft + v.visibleRight) / 2, x, 5f)
                assertEquals("font=$fontScale: vehicle at the visible centre y", (v.visibleTop + v.visibleBottom) / 2, y, 5f)
            }
            assertEquals(CameraMode.Following, policy.mode)
        }
    }

    @Test fun stoppedFollowingIsNotRefitted() {
        // 사용자가 지도를 끌어 따라가기를 끄면(UserMoved) 배율이 바뀌어도 다시 맞추지 않는다(DESIGN 12.3).
        val random = Random(2773)
        repeat(100) {
            val route = route(random)
            val v = viewport(random)
            val state = following(route, random.nextDouble(0.0, 0.8).toFloat())
            val policy = MapFitPolicy()
            val camera = policy.apply(state, input(state, v, MapScale(scale.worldPxAtZero * 2), 1f, null), null)
            policy.gesture()
            // 렌더러는 제스처를 정책에 먼저 알리고, 화면이 따라가기를 끈 상태(followCursor 거짓)는 그 뒤에 온다. 그 사이의 갱신도 다시 맞추지 않는다.
            assertNull(policy.update(state, input(state, v, scale, 1f, camera)))
            val stopped = state.copy(followCursor = false)
            assertNull(policy.update(stopped, input(stopped, v, scale, 1f, camera)))
            assertNull(policy.update(stopped, input(stopped, v, scale, 1.5f, camera)))
            assertEquals(CameraMode.UserMoved, policy.mode)
        }
    }
}
