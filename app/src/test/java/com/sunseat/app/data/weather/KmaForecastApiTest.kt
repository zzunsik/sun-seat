package com.sunseat.app.data.weather

import com.sunseat.app.data.network.ApiError
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.network.KakaoHttp
import com.sunseat.app.data.network.closedServerUrl
import com.sunseat.app.data.network.enqueueJson
import com.sunseat.app.data.network.fixture
import com.sunseat.app.domain.weather.ForecastBase
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KmaGrid
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 게이트웨이 `kma/vilage-fcst`로 단기예보 받기(#262, 요구사항 WTH-02·WTH-09·WTH-10). 응답은 직접 만든 최소 예시다. */
class KmaForecastApiTest {
    private lateinit var server: MockWebServer
    private val grid = KmaGrid(60, 127)
    private val base = ForecastBase(LocalDate.of(2026, 12, 8), 14)

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() = server.close()

    private fun api(): ForecastApi = KmaForecastApi(
        KakaoHttp.retrofit(server.url("/" + WeatherAdvisor.GROUP_PATH).toString(), KakaoHttp.okHttpClient()),
    )

    @Test fun readsOnlySkyAndPtyPairsFromTheGatewayResponse() = runBlocking {
        server.enqueueJson(fixture("kma/vilage_fcst.json"))
        val result = api().forecast(grid, base)
        assertEquals(
            ApiResult.Success(
                listOf(
                    ForecastSlot(Instant.parse("2026-12-08T06:00:00Z"), sky = 1, pty = 0),
                    ForecastSlot(Instant.parse("2026-12-08T07:00:00Z"), sky = 4, pty = 0),
                    ForecastSlot(Instant.parse("2026-12-08T08:00:00Z"), sky = 4, pty = 1),
                    // 18시는 PTY가 없어 버린다.
                ),
            ),
            result,
        )
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertNull(request.headers["Authorization"])
        val url = request.url
        assertEquals("/kma/vilage-fcst", url.encodedPath)
        assertEquals(listOf("nx", "ny", "base_date", "base_time"), url.queryParameterNames.toList())
        assertEquals("60", url.queryParameter("nx"))
        assertEquals("127", url.queryParameter("ny"))
        assertEquals("20261208", url.queryParameter("base_date"))
        assertEquals("1400", url.queryParameter("base_time"))
    }

    @Test fun requestMatchesTheGatewayAllowList() = runBlocking {
        // 게이트웨이 허용 목록(workers/api/src/index.ts GROUPS.kma)과 앱이 보내는 경로·파라미터·형식이 어긋나면 실패한다.
        server.enqueueJson(fixture("kma/vilage_fcst.json"))
        api().forecast(KmaGrid(1, 1), ForecastBase(LocalDate.of(2026, 1, 1), 2))
        server.enqueueJson(fixture("kma/vilage_fcst.json"))
        api().forecast(KmaGrid(KmaGrid.MAX_NX, KmaGrid.MAX_NY), ForecastBase(LocalDate.of(2026, 12, 31), 23))
        val gateway = gatewayKmaRoute()
        repeat(2) {
            val url = server.takeRequest().url
            assertEquals("/${gateway.group}/${gateway.route}", url.encodedPath)
            assertEquals(gateway.params, url.queryParameterNames)
            assertTrue(url.queryParameterNames.containsAll(gateway.required))
            for (name in url.queryParameterNames) {
                val value = url.queryParameter(name)!!
                assertTrue("$name=$value", gateway.formats.getValue(name).matches(value))
            }
        }
        assertEquals(WeatherAdvisor.GROUP_PATH, "${gateway.group}/")
        assertEquals(KmaForecastApi.ROUTE, gateway.route)
    }

    private data class GatewayRoute(
        val group: String, val route: String, val params: Set<String>, val required: Set<String>, val formats: Map<String, Regex>,
    )

    /** 게이트웨이 소스에서 kma 묶음의 경로 하나를 읽는다. 테스트 작업 폴더는 app/이다. */
    private fun gatewayKmaRoute(): GatewayRoute {
        val source = java.io.File("../workers/api/src/index.ts").readText()
        val block = Regex("""\n  (kma): \{\n    routes: \{\n(?:.*?\n)??      "(${KmaForecastApi.ROUTE})": \{\n(.*?)\n      \},""", RegexOption.DOT_MATCHES_ALL)
            .find(source) ?: error("게이트웨이 GROUPS.kma를 찾지 못함")
        val body = block.groupValues[3]
        val list = { key: String ->
            val inner = Regex("""\b$key: \[([^\]]*)\]""").find(body)?.groupValues?.get(1) ?: error("$key 없음")
            Regex("\"([a-z_]+)\"").findAll(inner).map { it.groupValues[1] }.toSet()
        }
        val formatsText = Regex("""formats: \{(.*?)\},""").find(body)?.groupValues?.get(1) ?: error("formats 없음")
        val formats = Regex("""([a-z_]+): /\^(.*?)\$/""").findAll(formatsText)
            .associate { it.groupValues[1] to Regex(it.groupValues[2]) }
        return GatewayRoute(block.groupValues[1], block.groupValues[2], list("params"), list("required"), formats)
            .also { assertEquals(it.params, formats.keys) }
    }

    @Test fun nonOkResultCodeIsAFailureEvenWithHttp200() = runBlocking {
        server.enqueueJson("""{"response":{"header":{"resultCode":"03","resultMsg":"NO_DATA"}}}""")
        assertTrue(api().forecast(grid, base) is ApiResult.Failure)
        server.enqueueJson("""{"response":{"header":{"resultCode":"10","resultMsg":"INVALID_REQUEST_PARAMETER_ERROR"},"body":{"items":{"item":[{"category":"SKY","fcstDate":"20261208","fcstTime":"1500","fcstValue":"4"}]}}}""")
        assertTrue(api().forecast(grid, base) is ApiResult.Failure)
        server.enqueueJson("""{}""")
        assertTrue(api().forecast(grid, base) is ApiResult.Failure)
        // 정상 코드여도 SKY·PTY 쌍이 하나도 없으면 실패다.
        server.enqueueJson("""{"response":{"header":{"resultCode":"00"},"body":{"items":{"item":[{"category":"TMP","fcstDate":"20261208","fcstTime":"1500","fcstValue":"5"}]}}}}""")
        assertEquals(ApiResult.Failure(ApiError.UNKNOWN, 200), api().forecast(grid, base))
    }

    @Test fun gatewayAndNetworkErrorsAreFailures() = runBlocking {
        server.enqueueJson("""{"error":"rate_limited"}""", code = 429)
        assertEquals(ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 429), api().forecast(grid, base))
        for (code in listOf(403, 404, 502, 503)) {
            server.enqueueJson("""{"error":"x"}""", code = code)
            assertTrue("$code", api().forecast(grid, base) is ApiResult.Failure)
        }
        // XML 오류 본문(기상청 인증 오류 형식)·잘린 본문
        server.enqueueJson("<OpenAPI_ServiceResponse><cmmMsgHeader><errMsg>SERVICE ERROR</errMsg></cmmMsgHeader></OpenAPI_ServiceResponse>")
        assertTrue(api().forecast(grid, base) is ApiResult.Failure)
        server.enqueueJson("""{"response":{"header":{"resultCode":"00"},"body":{"items":{"item":[{"category":""")
        assertTrue(api().forecast(grid, base) is ApiResult.Failure)

        val closed = KmaForecastApi(KakaoHttp.retrofit(closedServerUrl() + WeatherAdvisor.GROUP_PATH, KakaoHttp.okHttpClient()))
        assertEquals(ApiResult.Failure(ApiError.NETWORK), closed.forecast(grid, base))
    }

    @Test fun unusableValuesAreSkipped() {
        val slots = KmaForecastApi.slots(
            listOf(
                KmaItem("SKY", "20261208", "1500", "x"),
                KmaItem("PTY", "20261208", "1500", "0"),
                KmaItem("SKY", "20261208", "1600", "4"),
                KmaItem("PTY", "20261208", "1600", " 2 "),
                KmaItem("SKY", "2026120", "1700", "4"),
                KmaItem("PTY", "2026120", "1700", "0"),
                KmaItem("SKY", null, "1800", "4"),
            ),
        )
        assertEquals(listOf(ForecastSlot(Instant.parse("2026-12-08T07:00:00Z"), 4, 2)), slots)
    }
}
