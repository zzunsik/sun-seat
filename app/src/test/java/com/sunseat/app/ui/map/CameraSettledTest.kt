package com.sunseat.app.ui.map

import androidx.compose.ui.unit.dp
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #353: 카카오 지도는 `moveCamera` 뒤에도 한동안 앞 카메라로 투영한다. 그동안 정책의 모드는 이미 `Fitted`라, 점검 로그가 맞춤 전 화면 위치를
 * 맞춘 값처럼 남겼다. 요청한 카메라에 도착했는지([MapFitPolicy.settled])를 본다.
 */
class CameraSettledTest {
    private val scale = MapScale(PREVIEW_WORLD_DP * 3f)
    private val viewport = Viewport(1080f, 1682f, bottom = 1155f)
    private val opened = CameraPosition(LatLng(37.55, 126.97), 15)
    private val state = MapState(
        routes = emptyList(), selectedRoute = -1,
        origin = NamedPlace("출발지", LatLng(37.55, 126.97)), destination = NamedPlace("도착지", LatLng(37.50, 127.03)),
        automaticFit = false, cameraRevision = 1,
    )

    private fun input(camera: CameraPosition, measured: MapScale = scale) =
        CameraInput(viewport, measured, state.points().map { Footprint(it) }, FitTarget.ENDPOINTS, gap = 24f, current = camera)

    @Test fun fittedModeIsNotSettledUntilTheMapReachesTheRequestedCamera() {
        val policy = MapFitPolicy()
        val target = policy.update(state, input(opened))!!
        assertEquals(CameraMode.Fitted(FitTarget.ENDPOINTS), policy.mode)
        assertFalse("앞 카메라 그대로", policy.settled(opened, scale))
        assertFalse("줌만 도착", policy.settled(CameraPosition(opened.center, target.zoom), scale))
        assertFalse("가운데만 도착", policy.settled(CameraPosition(target.center, target.zoom - 1), scale))
        assertFalse("카메라를 모름", policy.settled(null, scale))
        assertTrue("도착", policy.settled(target, scale))
    }

    @Test fun fitMadeWithAWrongScaleIsNotSettledUntilItIsCorrected() {
        val policy = MapFitPolicy()
        val wrong = MapScale(scale.worldPxAtZero * 1.3)
        val first = policy.update(state, input(opened, wrong))!!
        assertFalse("틀린 배율로 맞춘 자리", policy.settled(first, scale))
        val corrected = policy.update(state.copy(refitOnMeasure = true), input(first))!!
        assertFalse("바로잡는 이동 중", policy.settled(first, scale))
        assertTrue("바로잡은 자리", policy.settled(corrected, scale))
    }

    @Test fun nothingToWaitForBeforeAnyRequestOrAfterTheUserMovesTheMap() {
        val policy = MapFitPolicy()
        assertTrue(policy.settled(opened, scale))
        policy.update(state, input(opened))
        policy.gesture()
        assertTrue(policy.settled(opened, scale))
    }

    @Test fun sheetDragKeepsTheMapSettled() {
        val policy = MapFitPolicy()
        val target = policy.update(state, input(opened))!!
        policy.update(state.copy(padding = MapPadding(bottom = 200.dp)), input(target))
        assertTrue(policy.settled(target, scale))
    }
}
