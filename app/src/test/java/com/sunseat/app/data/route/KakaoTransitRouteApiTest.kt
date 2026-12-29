package com.sunseat.app.data.route

import com.sunseat.app.data.network.ApiError
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.network.enqueueJson
import com.sunseat.app.data.network.fixture
import com.sunseat.app.data.network.kakaoRetrofit
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Mode
import java.time.Duration
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class KakaoTransitRouteApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TransitRouteApi

    private val origin = LatLng(37.50, 127.00)
    private val destination = LatLng(37.53, 127.04)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = KakaoTransitRouteApi(server.kakaoRetrofit())
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun success(result: ApiResult<TransitRoutes>) = (result as ApiResult.Success).value

    @Test
    fun sendsCoordinatesAsStartEndXY() = runBlocking {
        server.enqueueJson(fixture("kakao/transit_routes.json"))
        api.search(origin, destination)

        val url = server.takeRequest().url
        assertEquals("/kakao/routing/publictraffic", url.encodedPath)
        assertEquals("127.0", url.queryParameter("start_x"))
        assertEquals("37.5", url.queryParameter("start_y"))
        assertEquals("127.04", url.queryParameter("end_x"))
        assertEquals("37.53", url.queryParameter("end_y"))
    }

    @Test
    fun convertsSubwayTransferRoute() = runBlocking {
        server.enqueueJson(fixture("kakao/transit_routes.json"))
        val routes = success(api.search(origin, destination))

        assertNull(routes.noRouteReason)
        // 알 수 없는 단계 종류(FERRY)가 있는 세 번째 경로는 건너뛴다.
        assertEquals(2, routes.options.size)

        val subway = routes.options[0]
        assertEquals(TransitRouteType.SUBWAY, subway.type)
        assertEquals(listOf(Mode.SUBWAY, Mode.WALK, Mode.SUBWAY), subway.route.legs.map { it.mode })
        assertEquals(Duration.ofSeconds(1800), subway.totalDuration)
        // 구간 합은 대기·접근 시간을 뺀 이동 시간이다.
        assertEquals(Duration.ofSeconds(600 + 90 + 720), subway.route.duration)
        assertEquals(1, subway.transfers)
        assertEquals(1500, subway.fare)
        assertEquals(9000, subway.distanceMeters)

        val first = subway.route.legs[0]
        // [경도, 위도] → LatLng(위도, 경도)
        assertEquals(
            listOf(LatLng(37.50, 127.00), LatLng(37.51, 127.01), LatLng(37.52, 127.02)),
            first.path,
        )
        assertEquals("갑역", first.startName)
        assertEquals("을역", first.endName)
        assertEquals(listOf("갑역", "중간역", "을역"), subway.legDetails[0].stops)
        assertEquals(listOf(TransitVehicle("가상1호선", "일반")), subway.legDetails[0].vehicles)

        val walk = subway.route.legs[1]
        assertEquals(Duration.ofSeconds(90), walk.duration)
        assertEquals(emptyList<TransitVehicle>(), subway.legDetails[1].vehicles)
        assertEquals(subway.route.legs.size, subway.legDetails.size)
    }

    @Test
    fun convertsBusAndSubwayRoute() = runBlocking {
        server.enqueueJson(fixture("kakao/transit_routes.json"))
        val option = success(api.search(origin, destination)).options[1]

        assertEquals(TransitRouteType.BUS_AND_SUBWAY, option.type)
        assertEquals(listOf(Mode.BUS, Mode.WALK, Mode.SUBWAY), option.route.legs.map { it.mode })
        assertNull(option.fare)
        assertEquals(10500, option.distanceMeters)

        val bus = option.route.legs[0]
        assertEquals("정류장A", bus.startName)
        assertEquals("정류장B", bus.endName)
        assertEquals(Duration.ofSeconds(1200), bus.duration)
        // 세 번째 값(고도 등)이 붙은 좌표도 앞의 두 값만 쓴다.
        assertEquals(LatLng(37.53, 127.00), bus.path.last())
        assertEquals(listOf("100", "200"), option.legDetails[0].vehicles.map { it.name })
    }

    // 지방 지하철도 노선 이름이 "1호선"으로 온다(#317). 좌표는 공개된 역의 소수점 둘째 자리 값이다.
    private val seoul = listOf(LatLng(37.55, 126.97), LatLng(37.57, 126.98))
    private val busan = listOf(LatLng(35.17, 129.07), LatLng(35.19, 129.08))
    private val daejeon = listOf(LatLng(36.34, 127.39), LatLng(36.36, 127.38))
    private val gwangju = listOf(LatLng(35.12, 126.77), LatLng(35.14, 126.79))

    /** 단계를 나눈 뒤 모든 구간에 나온 판정. 나뉘어 판정이 섞이면 둘 이상이다. */
    private fun groundLevels(line: String, path: List<LatLng>, vararg stops: String) = PtRoute(steps = listOf(PtStep(
        properties = PtStepProperties(type = "SUBWAY", stops = stops.map { PtStop(it) }, vehicles = listOf(PtVehicle(line))),
        path = PtPath(path.map { listOf(it.longitude, it.latitude) }),
    ))).toOption()!!.route.legs.map { it.groundLevel }.toSet()

    private fun groundLevel(line: String, path: List<LatLng>, vararg stops: String) = groundLevels(line, path, *stops).single()

    @Test
    fun busanLine1DoesNotUseCapitalData() {
        assertEquals(GroundLevel.UNKNOWN, groundLevel("1호선", busan, "시청", "시청"))
        assertEquals(GroundLevel.UNKNOWN, groundLevel("1호선", busan, "양정", "시청", "연산"))
    }

    /** 역 사이로 나눌 때도 그 단계의 지역을 쓴다(#327). 수도권으로 보면 시청 앞뒤만 지하로 나뉜다. */
    @Test
    fun busanLine1StaysUnknownBetweenEveryStation() {
        val path = listOf(LatLng(35.12, 129.04), LatLng(35.16, 129.06), LatLng(35.19, 129.08)) // 부산역, 부전, 연산
        assertEquals(
            setOf(GroundLevel.UNKNOWN),
            groundLevels("1호선", path, "부산역", "초량", "부전", "양정", "시청(연제)", "연산"),
        )
    }

    @Test
    fun daejeonLine1DoesNotUseCapitalData() {
        assertEquals(GroundLevel.UNKNOWN, groundLevel("1호선", daejeon, "시청", "시청"))
        assertEquals(GroundLevel.UNKNOWN, groundLevel("1호선", daejeon, "탄방", "시청", "정부청사"))
    }

    /** 지역이 없는 경로를 역 사이로 나눌 때 수도권으로 대신하지 않는다(#334). 대신하면 시청 앞뒤만 지하로 나뉜다. */
    @Test
    fun daejeonLine1StaysUnknownBetweenEveryStation() {
        assertEquals(setOf(GroundLevel.UNKNOWN), groundLevels("1호선", daejeon, "탄방", "시청", "정부청사", "갈마"))
    }

    /** 두 지역에 걸친 경로는 역 사이로 나눌 때도 어느 한쪽 지역으로 보지 않는다(#334). 첫 점만, 마지막 점만 보는 잘못은 각각 한 방향에서만 드러난다. */
    @Test
    fun pathAcrossTwoRegionsStaysUnknownBetweenEveryStation() {
        val stops = arrayOf("서울역", "시청", "초량", "부산역")
        assertEquals("수도권에서 시작", setOf(GroundLevel.UNKNOWN), groundLevels("1호선", seoul + busan, *stops))
        assertEquals("수도권에서 끝", setOf(GroundLevel.UNKNOWN), groundLevels("1호선", busan + seoul, *stops.reversedArray()))
    }

    @Test
    fun seoulLine1KeepsCapitalData() {
        assertEquals(GroundLevel.BELOW, groundLevel("1호선", seoul, "시청", "시청"))
        assertEquals(GroundLevel.BELOW, groundLevel("1호선", seoul, "서울역", "시청", "종각"))
    }

    @Test
    fun gwangjuLine1UsesGwangjuData() {
        assertEquals(GroundLevel.ABOVE, groundLevel("1호선", gwangju, "평동", "평동"))
        assertEquals(GroundLevel.BELOW, groundLevel("1호선", gwangju, "도산", "광주송정역"))
    }

    @Test
    fun subwayWithoutCoordinatesIsUnknown() {
        assertEquals(GroundLevel.UNKNOWN, groundLevel("1호선", emptyList(), "서울역", "시청"))
        assertEquals(GroundLevel.UNKNOWN, groundLevel("2호선", emptyList(), "성수", "건대입구"))
    }

    /** 내장 데이터의 모든 행을, 그 노선이 실제로 닿는 끝 좌표마다 판정해 파일에 적힌 값과 대조한다. */
    @Test
    fun everyBundledLineKeepsItsLevelAtItsOutermostStations() {
        val rows = checkNotNull(javaClass.getResourceAsStream("/subway_ground.csv")).bufferedReader()
            .useLines { lines -> lines.drop(1).filter { it.isNotBlank() }.map { it.split(',') }.toList() }
        assertEquals(rows.map { it[0] }.toSet(), outermostStations.keys)
        val changed = rows.flatMap { (line, station, level) ->
            outermostStations.getValue(line).filter { at ->
                groundLevel(line, listOf(at, at), station, station) != GroundLevel.valueOf(level)
            }.map { "$line $station $it" }
        }
        assertEquals(emptyList<String>(), changed)
    }

    /** 내장 데이터에 있는 노선마다 양 끝과 바깥쪽 역의 좌표(소수점 둘째 자리). */
    private val outermostStations = mapOf(
        "1호선" to listOf(LatLng(38.10, 127.07), LatLng(36.77, 126.95), LatLng(37.48, 126.62), LatLng(36.81, 127.15)), // 연천, 신창, 인천, 천안
        "2호선" to listOf(LatLng(37.57, 127.02), LatLng(37.48, 126.98), LatLng(37.53, 126.85), LatLng(37.51, 127.10)), // 신설동, 사당, 까치산, 잠실
        "3호선" to listOf(LatLng(37.68, 126.75), LatLng(37.50, 127.13)), // 대화, 오금
        "4호선" to listOf(LatLng(37.67, 127.08), LatLng(37.36, 126.74)), // 당고개, 오이도
        "5호선" to listOf(LatLng(37.58, 126.81), LatLng(37.54, 127.22), LatLng(37.50, 127.15)), // 방화, 하남검단산, 마천
        "6호선" to listOf(LatLng(37.60, 126.92), LatLng(37.61, 127.10)), // 응암, 신내
        "7호선" to listOf(LatLng(37.70, 127.05), LatLng(37.51, 126.68)), // 장암, 석남
        "8호선" to listOf(LatLng(37.56, 127.14), LatLng(37.43, 127.13)), // 암사역사공원, 모란
        "경강선" to listOf(LatLng(37.39, 127.11), LatLng(37.28, 127.63)), // 판교, 여주
        "경의중앙선" to listOf(LatLng(37.88, 126.77), LatLng(37.48, 127.63)), // 운천, 지평
        "경춘선" to listOf(LatLng(37.58, 127.05), LatLng(37.88, 127.72)), // 청량리, 춘천
        "서해선" to listOf(LatLng(37.68, 126.77), LatLng(37.52, 126.80)), // 일산, 원종
        "수인분당선" to listOf(LatLng(37.56, 127.04), LatLng(37.27, 127.00), LatLng(37.48, 126.62)), // 왕십리, 수원, 인천
        "인천1호선" to listOf(LatLng(37.57, 126.74), LatLng(37.40, 126.63)), // 계양, 국제업무지구
        "인천2호선" to listOf(LatLng(37.59, 126.63), LatLng(37.44, 126.76)), // 검단오류, 운연
        "광주1호선" to listOf(LatLng(35.12, 126.77), LatLng(35.11, 126.93)), // 평동, 녹동
        "대경선" to listOf(LatLng(36.10, 128.36), LatLng(35.82, 128.73)), // 사곡, 경산
        "동해선" to listOf(LatLng(35.16, 129.06), LatLng(35.51, 129.32)), // 부전, 개운포
    )

    @Test
    fun marksSubwayPlatformsFromBundledData() {
        fun option(line: String, vararg stops: String) = PtRoute(steps = listOf(PtStep(
            properties = PtStepProperties(type = "SUBWAY", stops = stops.map { PtStop(it) }, vehicles = listOf(PtVehicle(line))),
            path = PtPath(seoul.map { listOf(it.longitude, it.latitude) }),
        ))).toOption()!!.route.legs.single().groundLevel
        assertEquals(com.sunseat.app.domain.GroundLevel.ABOVE, option("2호선", "성수", "건대입구", "구의"))
        assertEquals(com.sunseat.app.domain.GroundLevel.BELOW, option("2호선", "시청", "을지로입구"))
        assertEquals(com.sunseat.app.domain.GroundLevel.UNKNOWN, option("가상노선", "갑역", "을역"))
    }

    @Test
    fun splitsMixedGroundRouteAndPreservesDurationAndGeometry() {
        val option = PtRoute(steps = listOf(PtStep(properties = PtStepProperties(
            type = "SUBWAY", time = 1200.0,
            stops = listOf("왕십리", "한양대", "뚝섬", "성수", "건대입구").map { PtStop(it) },
            vehicles = listOf(PtVehicle("2호선")),
        ), path = PtPath(listOf(listOf(127.0, 37.0), listOf(127.1, 37.1), listOf(127.2, 37.0)))))).toOption()!!
        org.junit.Assert.assertTrue(option.route.legs.size > 1)
        org.junit.Assert.assertTrue(option.route.legs.any { it.groundLevel == com.sunseat.app.domain.GroundLevel.ABOVE })
        org.junit.Assert.assertTrue(option.route.legs.any { it.groundLevel == com.sunseat.app.domain.GroundLevel.BELOW })
        assertEquals(Duration.ofSeconds(1200), option.route.duration)
        assertEquals(option.route.legs.size, option.legDetails.size)
        option.route.legs.zipWithNext().forEach { (a, b) -> assertEquals(a.path.last(), b.path.first()) }
        org.junit.Assert.assertTrue(option.route.legs.all { it.estimatedStationTiming })
        assertEquals(listOf(0), option.route.legs.map { it.transitStepIndex }.distinct())
    }

    @Test fun originalBoardingIdentitySurvivesEstimatedSplitting() {
        val step = PtStep(properties = PtStepProperties(type = "SUBWAY", time = 1200.0,
            stops = listOf("왕십리", "한양대", "뚝섬", "성수", "건대입구").map { PtStop(it) },
            vehicles = listOf(PtVehicle("2호선"))),
            path = PtPath(listOf(listOf(127.0, 37.0), listOf(127.1, 37.1))))
        val option = PtRoute(steps = listOf(step, step)).toOption()!!
        assertEquals(setOf(0, 1), option.route.legs.map { it.transitStepIndex }.toSet())
        assertEquals(4, option.route.legs.count { it.transitStepIndex == 0 })
        assertEquals(4, option.route.legs.count { it.transitStepIndex == 1 })
    }

    @Test
    fun noResults() = runBlocking {
        server.enqueueJson(
            """{"status":"NO_RESULTS","properties":{"total":0,"bus":0,"subway":0,"busAndSubway":0},"routes":[]}""",
        )
        assertEquals(
            TransitRoutes(emptyList(), NoRouteReason.NO_RESULTS),
            success(api.search(origin, destination)),
        )
    }

    @Test
    fun noRouteStatuses() = runBlocking {
        val cases = mapOf(
            "STARTNODES_NULL" to NoRouteReason.NO_START_STOP,
            "ENDNODES_NULL" to NoRouteReason.NO_END_STOP,
            "EQUAL_POINTS" to NoRouteReason.SAME_POINTS,
        )
        for ((status, reason) in cases) {
            server.enqueueJson("""{"status":"$status","properties":{"total":0}}""")
            assertEquals(reason, success(api.search(origin, destination)).noRouteReason)
        }
    }

    @Test
    fun okWithoutUsableRoutesIsNoResults() = runBlocking {
        server.enqueueJson("""{"status":"OK","routes":[{"properties":{"type":"BUS"},"steps":[]}]}""")
        assertEquals(
            TransitRoutes(emptyList(), NoRouteReason.NO_RESULTS),
            success(api.search(origin, destination)),
        )
    }

    @Test
    fun invalidRequestIsUnknownError() = runBlocking {
        server.enqueueJson("""{"status":"INVALID_REQUEST","properties":{"total":0}}""")
        assertEquals(ApiResult.Failure(ApiError.UNKNOWN), api.search(origin, destination))
    }

    @Test
    fun errorClassification() = runBlocking {
        server.enqueueJson("""{"errorType":"AccessDeniedError","message":"wrong appKey"}""", 401)
        assertEquals(ApiResult.Failure(ApiError.UNAUTHORIZED, 401), api.search(origin, destination))

        server.enqueueJson("""{"code":-10,"msg":"limit exceeded"}""", 400)
        assertEquals(ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 400), api.search(origin, destination))

        val noKey = KakaoTransitRouteApi(server.kakaoRetrofit(apiConfigured = false))
        assertEquals(ApiResult.Failure(ApiError.MISSING_KEY), noKey.search(origin, destination))
        assertEquals(2, server.requestCount)
    }
}
