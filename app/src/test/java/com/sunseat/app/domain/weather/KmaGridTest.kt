package com.sunseat.app.domain.weather

import com.sunseat.app.domain.LatLng
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 위경도→단기예보 격자(요구사항 WTH-09). 기대 격자는 단기예보 조회서비스 활용가이드 격자 목록의 그 지역 번호이고,
 * 좌표는 그 지역 관공서 근처(공개 장소, 소수 넷째 자리)다.
 */
class KmaGridTest {
    @Test fun guideExamplePointsMapToTheirGrids() {
        val cases = listOf(
            LatLng(37.5610, 126.9975) to KmaGrid(60, 127), // 서울특별시 중구
            LatLng(35.1032, 129.0345) to KmaGrid(97, 74), // 부산광역시 중구
            LatLng(35.8668, 128.6064) to KmaGrid(89, 90), // 대구광역시 중구
            LatLng(35.1597, 126.8531) to KmaGrid(58, 74), // 광주광역시
            LatLng(36.3522, 127.3836) to KmaGrid(67, 100), // 대전광역시
            LatLng(33.4963, 126.5312) to KmaGrid(53, 38), // 제주특별자치도 제주시
        )
        for ((point, grid) in cases) assertEquals("$point", grid, KmaGrid.of(point))
    }

    @Test fun originOfTheProjectionIsTheReferenceGridPoint() {
        // 기준점(북위 38°, 동경 126°)은 기준 격자 (43, 136)이다.
        assertEquals(KmaGrid(43, 136), KmaGrid.of(LatLng(38.0, 126.0)))
    }

    @Test fun nearbyPointsShareAGridAndFarPointsDoNot() {
        // 5km 격자: 수백 m 떨어진 두 점은 대개 같은 격자, 10km 넘게 떨어지면 다른 격자다.
        assertEquals(KmaGrid.of(LatLng(37.5610, 126.9975)), KmaGrid.of(LatLng(37.5630, 126.9990)))
        assertTrue(KmaGrid.of(LatLng(37.56, 127.0)) != KmaGrid.of(LatLng(37.45, 127.0)))
    }

    @Test fun pointsFarFromKoreaAreOutsideTheForecastArea() {
        assertTrue(KmaGrid.of(LatLng(37.56, 126.99)).inForecastArea)
        assertFalse(KmaGrid.of(LatLng(35.68, 139.69)).inForecastArea) // 도쿄
        assertFalse(KmaGrid.of(LatLng(51.5, -0.12)).inForecastArea) // 런던
        assertFalse(KmaGrid(0, 10).inForecastArea)
        assertFalse(KmaGrid(150, 10).inForecastArea)
        assertFalse(KmaGrid(10, 254).inForecastArea)
        assertTrue(KmaGrid(1, 1).inForecastArea)
        assertTrue(KmaGrid(KmaGrid.MAX_NX, KmaGrid.MAX_NY).inForecastArea)
    }
}
