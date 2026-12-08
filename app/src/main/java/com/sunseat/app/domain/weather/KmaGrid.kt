package com.sunseat.app.domain.weather

import com.sunseat.app.domain.LatLng
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/**
 * 기상청 단기예보 5km 격자 번호(요구사항 WTH-09). 위경도는 기기 안에서 이 번호로 바꾸고 게이트웨이에는 번호만 보낸다.
 * 단기예보 격자는 동서 [MAX_NX]칸, 남북 [MAX_NY]칸이다.
 */
data class KmaGrid(val nx: Int, val ny: Int) {
    /** 단기예보 격자 안인지. 밖이면(한반도에서 먼 좌표) 예보가 없으므로 부르지 않는다. */
    val inForecastArea: Boolean get() = nx in 1..MAX_NX && ny in 1..MAX_NY

    companion object {
        const val MAX_NX = 149
        const val MAX_NY = 253

        /**
         * 단기예보 조회서비스 활용가이드의 위경도→격자 변환(Lambert 정각원추 도법).
         * 지구 반경 6371.00877km, 격자 5km, 표준 위도 30°·60°, 기준점 경도 126°·위도 38°, 기준점 격자 (43, 136).
         * 가이드 예시 코드처럼 소수 격자 좌표에 0.5를 더해 내림한다.
         */
        fun of(point: LatLng): KmaGrid {
            val re = EARTH_RADIUS_KM / GRID_KM
            val slat1 = Math.toRadians(STANDARD_LAT_1)
            val slat2 = Math.toRadians(STANDARD_LAT_2)
            val olon = Math.toRadians(ORIGIN_LON)
            val olat = Math.toRadians(ORIGIN_LAT)

            val sn = ln(cos(slat1) / cos(slat2)) / ln(tan(PI / 4 + slat2 / 2) / tan(PI / 4 + slat1 / 2))
            val sf = tan(PI / 4 + slat1 / 2).pow(sn) * cos(slat1) / sn
            val ro = re * sf / tan(PI / 4 + olat / 2).pow(sn)

            val ra = re * sf / tan(PI / 4 + Math.toRadians(point.latitude) / 2).pow(sn)
            var theta = Math.toRadians(point.longitude) - olon
            if (theta > PI) theta -= 2 * PI
            if (theta < -PI) theta += 2 * PI
            theta *= sn
            val nx = floor(ra * sin(theta) + ORIGIN_X + 0.5).toInt()
            val ny = floor(ro - ra * cos(theta) + ORIGIN_Y + 0.5).toInt()
            return KmaGrid(nx, ny)
        }

        private const val EARTH_RADIUS_KM = 6371.00877
        private const val GRID_KM = 5.0
        private const val STANDARD_LAT_1 = 30.0
        private const val STANDARD_LAT_2 = 60.0
        private const val ORIGIN_LON = 126.0
        private const val ORIGIN_LAT = 38.0
        private const val ORIGIN_X = 43.0
        private const val ORIGIN_Y = 136.0
    }
}
