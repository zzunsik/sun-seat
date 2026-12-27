package com.sunseat.app.data.weather

import com.sunseat.app.data.network.ApiError
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.network.closedServerUrl
import com.sunseat.app.data.network.enqueueJson
import com.sunseat.app.data.network.fixture
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.LegResult
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Side
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.ForecastBase
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KmaGrid
import com.sunseat.app.domain.weather.LegWeather
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 구간별 날씨 판정(#262): 같은 격자는 한 번만 부르고(WTH-09), 받지 못하면 안내 없음이다(WTH-10). */
class WeatherAdvisorTest {
    private fun kst(d: Int, h: Int, mi: Int = 0): Instant =
        LocalDateTime.of(2026, 12, d, h, mi).atZone(ZoneId.of("Asia/Seoul")).toInstant()

    // 서울 중구(60,127) 근처 두 점과 대전(67,100)
    private val seoulA = LatLng(37.5610, 126.9975)
    private val seoulB = LatLng(37.5630, 126.9990)
    private val daejeon = LatLng(36.3522, 127.3836)
    private val departure = kst(8, 15, 50)

    private fun leg(mode: Mode, minutes: Long, start: LatLng, ground: GroundLevel = GroundLevel.UNKNOWN) =
        Leg(mode, listOf(start, LatLng(start.latitude + 0.001, start.longitude)), Duration.ofMinutes(minutes), "출발", "도착", groundLevel = ground)

    private fun result(vararg legs: Pair<Leg, LegAdvice>) = TripResult(
        departure = departure, arrival = departure + Duration.ofHours(3), goal = SunGoal.AVOID, advice = TripAdvice.Mixed,
        legs = legs.mapIndexed { i, (leg, advice) -> LegResult(i, leg, advice, Duration.ZERO, Duration.ZERO) },
        shadeIfFollowed = Duration.ZERO, sunIfFollowed = Duration.ZERO, aheadSun = Duration.ZERO,
        leftSeatSun = Duration.ZERO, rightSeatSun = Duration.ZERO, sunPlacement = null,
        leftSpans = emptyList(), rightSpans = emptyList(), walkSpans = emptyList(), glare = emptyList(),
    )

    /** 16시 흐림, 17시 비, 18시 맑음. */
    private val slots = listOf(
        ForecastSlot(kst(8, 16), sky = 4, pty = 0),
        ForecastSlot(kst(8, 17), sky = 4, pty = 1),
        ForecastSlot(kst(8, 18), sky = 1, pty = 0),
    )

    private class FakeApi(private val answer: suspend (KmaGrid, ForecastBase) -> ApiResult<List<ForecastSlot>>) : ForecastApi {
        val calls = mutableListOf<Pair<KmaGrid, ForecastBase>>()
        override suspend fun forecast(grid: KmaGrid, base: ForecastBase): ApiResult<List<ForecastSlot>> {
            calls += grid to base
            return answer(grid, base)
        }
    }

    /** 버스 16:00 탑승(서울) → 걷기 → 버스 17:05 탑승(서울 같은 격자) → 지하 → 지상 지하철 17:31 탑승(대전). */
    private val trip = result(
        leg(Mode.WALK, 10, seoulA) to LegAdvice.Walk,
        leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT),
        leg(Mode.WALK, 5, seoulB) to LegAdvice.Walk,
        leg(Mode.BUS, 10, seoulB) to LegAdvice.Sit(Side.RIGHT),
        leg(Mode.SUBWAY, 16, seoulB, GroundLevel.BELOW) to LegAdvice.Underground,
        leg(Mode.SUBWAY, 40, daejeon, GroundLevel.ABOVE) to LegAdvice.NoDifference,
    )

    @Test fun judgesEachRideAndCallsEachGridOnce() = runBlocking {
        val api = FakeApi { _, _ -> ApiResult.Success(slots) }
        val advisor = WeatherAdvisor(api) { departure }
        val weather = advisor.weather(trip)
        assertEquals(
            TripWeather(
                listOf(
                    LegWeather(1, WeatherNotice.CLOUDY), // 16:00 → 16시 흐림
                    LegWeather(3, WeatherNotice.RAIN_OR_SNOW), // 17:05 → 17시 비
                    LegWeather(5, WeatherNotice.NONE), // 17:31 → 18시 맑음
                ),
            ),
            weather,
        )
        val base = ForecastBase(LocalDate.of(2026, 12, 8), 14)
        assertEquals(setOf(KmaGrid(60, 127) to base, KmaGrid(67, 100) to base), api.calls.toSet())
        assertEquals(2, api.calls.size)
    }

    @Test fun sameGridAndBaseIsNotCalledAgainButANewBaseIs() = runBlocking {
        var now = departure
        val api = FakeApi { _, _ -> ApiResult.Success(slots) }
        val advisor = WeatherAdvisor(api) { now }
        advisor.weather(trip)
        advisor.weather(trip)
        assertEquals(2, api.calls.size)
        now = kst(8, 17, 9) // 아직 14시 발표분
        advisor.weather(trip)
        assertEquals(2, api.calls.size)
        now = kst(8, 17, 10) // 17시 발표분
        advisor.weather(trip)
        assertEquals(4, api.calls.size)
        assertEquals(setOf(17), api.calls.drop(2).map { it.second.hour }.toSet())
    }

    @Test fun concurrentRequestsForTheSameGridShareOneCall() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val api = FakeApi { _, _ -> gate.await(); ApiResult.Success(slots) }
        val advisor = WeatherAdvisor(api) { departure }
        val seoulOnly = result(leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT))
        val results = coroutineScope {
            val all = List(3) { async { advisor.weather(seoulOnly) } }
            repeat(5) { yield() }
            gate.complete(Unit)
            all.awaitAll()
        }
        assertEquals(1, api.calls.size)
        assertEquals(1, results.distinct().size)
    }

    @Test fun failuresMeanNoNoticeAndAreRetriedNextTime() = runBlocking {
        val failures = listOf<suspend () -> ApiResult<List<ForecastSlot>>>(
            { ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 429) },
            { ApiResult.Failure(ApiError.NETWORK) },
            { ApiResult.Failure(ApiError.MISSING_KEY) },
            { ApiResult.Failure(ApiError.UNKNOWN, 200) },
            { throw IllegalStateException("해석 실패") },
            { throw java.io.IOException("끊김") },
        )
        for (failure in failures) {
            val api = FakeApi { _, _ -> failure() }
            val advisor = WeatherAdvisor(api) { departure }
            val weather = advisor.weather(trip)
            assertEquals(listOf(1, 3, 5), weather.legs.map { it.legIndex })
            assertTrue(weather.notices.isEmpty())
            advisor.weather(trip)
            assertEquals(4, api.calls.size) // 실패는 기억하지 않는다
        }
    }

    @Test fun oneGridFailingKeepsTheOtherGridsNotices() = runBlocking {
        val api = FakeApi { grid, _ -> if (grid == KmaGrid(67, 100)) ApiResult.Failure(ApiError.NETWORK) else ApiResult.Success(slots) }
        val weather = WeatherAdvisor(api) { departure }.weather(trip)
        assertEquals(listOf(WeatherNotice.CLOUDY, WeatherNotice.RAIN_OR_SNOW, WeatherNotice.NONE), weather.legs.map { it.notice })
    }

    @Test fun boardingBeyondTheForecastRangeHasNoNotice() = runBlocking {
        val api = FakeApi { _, _ -> ApiResult.Success(slots) }
        val late = result(leg(Mode.BUS, 10, seoulA) to LegAdvice.Sit(Side.LEFT)).copy(departure = kst(9, 0, 0))
        assertEquals(TripWeather(listOf(LegWeather(0, WeatherNotice.NONE))), WeatherAdvisor(api) { departure }.weather(late))
    }

    @Test fun noRidesOrOutsideKoreaMeansNoCall() = runBlocking {
        val api = FakeApi { _, _ -> ApiResult.Success(slots) }
        val advisor = WeatherAdvisor(api) { departure }
        assertEquals(TripWeather.EMPTY, advisor.weather(result(leg(Mode.WALK, 10, seoulA) to LegAdvice.Walk)))
        assertEquals(TripWeather.EMPTY, advisor.weather(result(leg(Mode.BUS, 10, LatLng(35.68, 139.69)) to LegAdvice.Sit(Side.LEFT))))
        assertEquals(0, api.calls.size)
    }

    @Test fun cancellationPropagatesAndDoesNotPoisonTheCache() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var block = true
        val api = FakeApi { _, _ ->
            if (block) { started.complete(Unit); CompletableDeferred<Unit>().await() }
            ApiResult.Success(slots)
        }
        val advisor = WeatherAdvisor(api) { departure }
        val seoulOnly = result(leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT))
        val job = launch { advisor.weather(seoulOnly) }
        started.await()
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        block = false
        assertEquals(WeatherNotice.CLOUDY, advisor.weather(seoulOnly).notice(0))
        assertEquals(2, api.calls.size)
    }

    // ---- 처음 요청한 쪽이 취소될 때 함께 기다리던 쪽(#274) ----

    private val seoulRide = result(leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT))

    /** 첫 호출은 끝나지 않고(취소될 때까지 기다림), 그다음 호출부터 [slots]를 준다. */
    private fun firstCallHangs(started: CompletableDeferred<Unit>) = FakeApi { _, _ ->
        if (started.complete(Unit)) CompletableDeferred<Unit>().await()
        ApiResult.Success(slots)
    }

    @Test fun aWaiterStillGetsTheForecastWhenTheFirstCallerIsCancelled() = runBlocking<Unit> {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val api = firstCallHangs(started)
            val advisor = WeatherAdvisor(api) { departure }
            val first = launch { advisor.weather(seoulRide) }
            started.await()
            val waiter = async { advisor.weather(seoulRide) }
            repeat(5) { yield() } // 기다리던 쪽이 첫 요청에 붙는다
            assertEquals(1, api.calls.size)
            first.cancel()
            first.join()
            assertEquals(WeatherNotice.CLOUDY, waiter.await().notice(0))
            assertEquals(2, api.calls.size) // 취소 한 번에 다시 부르는 것은 한 번
            advisor.weather(seoulRide)
            assertEquals(2, api.calls.size) // 다시 받은 예보는 기억한다
        }
    }

    @Test fun manyWaitersShareOneRetryAfterTheFirstCallerIsCancelled() = runBlocking<Unit> {
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val api = firstCallHangs(started)
            val advisor = WeatherAdvisor(api) { departure }
            val first = launch { advisor.weather(seoulRide) }
            started.await()
            val waiters = List(4) { async { advisor.weather(seoulRide) } }
            repeat(5) { yield() }
            first.cancel()
            first.join()
            assertEquals(List(4) { WeatherNotice.CLOUDY }, waiters.awaitAll().map { it.notice(0) })
            assertEquals(2, api.calls.size) // 기다리던 쪽이 넷이어도 다시 부르는 것은 한 번(kma 묶음 IP당 60초 12회)
        }
    }

    @Test fun whenTheRetryingWaiterIsCancelledTooTheNextWaiterCallsAgain() = runBlocking<Unit> {
        withTimeout(5_000) {
            // 호출마다 따로 열어 주는 문. n번째 호출은 gates[n]이 열릴 때까지 기다리고, 부른 쪽 이름을 남긴다.
            val gates = List(3) { CompletableDeferred<Unit>() }
            val callers = List(3) { CompletableDeferred<String>() }
            lateinit var api: FakeApi
            api = FakeApi { _, _ ->
                val n = api.calls.size - 1
                callers[n].complete(currentCoroutineContext()[CoroutineName]!!.name)
                gates[n].await()
                ApiResult.Success(slots)
            }
            val advisor = WeatherAdvisor(api) { departure }
            val first = launch(CoroutineName("first")) { advisor.weather(seoulRide) }
            callers[0].await()
            val waiters = listOf("a", "b").associateWith { async(CoroutineName(it)) { advisor.weather(seoulRide) } }
            repeat(5) { yield() }
            first.cancel()
            val retrying = callers[1].await() // 기다리던 쪽 하나가 다시 부르고, 남은 쪽은 그 호출을 기다린다
            repeat(5) { yield() }
            assertEquals(2, api.calls.size)
            waiters.getValue(retrying).cancel()
            val last = callers[2].await() // 그쪽도 취소되면 남은 쪽이 다시 부른다
            assertTrue(last != retrying)
            gates[2].complete(Unit)
            assertEquals(WeatherNotice.CLOUDY, waiters.getValue(last).await().notice(0))
            assertTrue(waiters.getValue(retrying).isCancelled)
            assertEquals(3, api.calls.size) // 취소 두 번에 다시 부른 것 두 번
        }
    }

    @Test fun aRetryThatFailsAtOnceIsSharedAndNotRepeatedPerWaiter() = runBlocking<Unit> {
        // 다시 부른 호출이 바로 실패해도 기다리던 쪽마다 또 부르지 않는다. 모두 같은 실패(안내 없음)를 받는다.
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val api = FakeApi { _, _ ->
                if (started.complete(Unit)) CompletableDeferred<Unit>().await()
                ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 429)
            }
            val advisor = WeatherAdvisor(api) { departure }
            val first = launch { advisor.weather(seoulRide) }
            started.await()
            val waiters = List(4) { async { advisor.weather(seoulRide) } }
            repeat(5) { yield() }
            first.cancel()
            first.join()
            assertEquals(List(4) { WeatherNotice.NONE }, waiters.awaitAll().map { it.notice(0) })
            assertEquals(2, api.calls.size)
        }
    }

    @Test fun aCancellationThrownByTheCallItselfIsAFailureForWaiters() = runBlocking<Unit> {
        // 부른 쪽은 살아 있는데 호출이 취소 예외를 던지면(예: 호출 안의 시간 초과) 넘겨주지 않고 실패로 나눈다.
        withTimeout(5_000) {
            val started = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val api = FakeApi { _, _ -> started.complete(Unit); gate.await(); throw CancellationException("호출 안의 취소") }
            val advisor = WeatherAdvisor(api) { departure }
            val first = async { runCatching { advisor.weather(seoulRide) } }
            started.await()
            val waiters = List(3) { async { advisor.weather(seoulRide) } }
            repeat(5) { yield() }
            gate.complete(Unit)
            assertTrue(first.await().exceptionOrNull() is CancellationException) // 부른 쪽에는 그대로 올린다
            assertEquals(List(3) { WeatherNotice.NONE }, waiters.awaitAll().map { it.notice(0) })
            assertEquals(1, api.calls.size)
        }
    }

    @Test fun cancellingTheFirstCallerOnManyThreadsLeavesNoWaiterStuck() = runBlocking<Unit> {
        // 여러 스레드에서 기다리던 쪽이 여럿이고 첫 요청이 취소돼도 멈추지 않고 모두 같은 결과를 받는다.
        // 다시 부른 호출이 성공하면 호출은 모두 2번이다(늦게 온 쪽도 받은 예보나 다시 부르는 자리를 쓴다).
        // 바로 실패하면 실패 뒤에 도착한 쪽은 새 조회로 다시 부를 수 있어(실패는 기억하지 않는다) 여기서는 횟수를 보지 않는다.
        // 기다리던 쪽이 붙은 뒤 실패하는 경우의 횟수는 aRetryThatFailsAtOnceIsSharedAndNotRepeatedPerWaiter가 본다.
        for (retryFails in listOf(false, true)) {
            repeat(50) { round ->
                val started = CompletableDeferred<Unit>()
                val api = object : ForecastApi {
                    val calls = java.util.concurrent.atomic.AtomicInteger()
                    override suspend fun forecast(grid: KmaGrid, base: ForecastBase): ApiResult<List<ForecastSlot>> {
                        calls.incrementAndGet()
                        if (started.complete(Unit)) CompletableDeferred<Unit>().await()
                        return if (retryFails) ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 429) else ApiResult.Success(slots)
                    }
                }
                val advisor = WeatherAdvisor(api) { departure }
                val notices = withTimeout(5_000) {
                    withContext(Dispatchers.Default) {
                        val first = launch { advisor.weather(seoulRide) }
                        started.await()
                        val waiters = List(8) { async { advisor.weather(seoulRide) } }
                        first.cancel()
                        waiters.awaitAll().map { it.notice(0) }.distinct()
                    }
                }
                val expected = if (retryFails) WeatherNotice.NONE else WeatherNotice.CLOUDY
                assertEquals("retryFails=$retryFails round $round", listOf(expected), notices)
                if (!retryFails) assertEquals("round $round", 2, api.calls.get())
            }
        }
    }

    @Test fun aFailureIsSharedWithWaitersWithoutRetrying() = runBlocking<Unit> {
        withTimeout(5_000) {
            // 실패는 취소와 다르다. 기다리던 쪽은 같은 실패(안내 없음)를 받고 다시 부르지 않는다. 다음 조회에서만 다시 부른다.
            val gate = CompletableDeferred<Unit>()
            val api = FakeApi { _, _ -> gate.await(); ApiResult.Failure(ApiError.QUOTA_EXCEEDED, 429) }
            val advisor = WeatherAdvisor(api) { departure }
            val all = List(3) { async { advisor.weather(seoulRide) } }
            repeat(5) { yield() }
            gate.complete(Unit)
            assertEquals(List(3) { WeatherNotice.NONE }, all.awaitAll().map { it.notice(0) })
            assertEquals(1, api.calls.size)
            advisor.weather(seoulRide)
            assertEquals(2, api.calls.size)
        }
    }

    @Test fun cancellingAMultiGridLookupOnManyThreadsLeavesNothingStuck() = runBlocking {
        // 격자 여러 개를 여러 스레드에서 부르다 취소해도, 다음 조회가 멈추지 않고 격자마다 다시 부른다.
        repeat(30) { round ->
            val started = AtomicCounter()
            var block = true
            val api = object : ForecastApi {
                val calls = java.util.concurrent.ConcurrentLinkedQueue<KmaGrid>()
                override suspend fun forecast(grid: KmaGrid, base: ForecastBase): ApiResult<List<ForecastSlot>> {
                    calls += grid
                    if (block) { started.increment(); CompletableDeferred<Unit>().await() }
                    return ApiResult.Success(slots)
                }
            }
            val advisor = WeatherAdvisor(api) { departure }
            val job = launch(kotlinx.coroutines.Dispatchers.Default) { advisor.weather(trip) }
            kotlinx.coroutines.withTimeout(5_000) { while (started.value < 2) yield() }
            job.cancel()
            job.join()
            block = false
            val weather = kotlinx.coroutines.withTimeout(5_000) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { advisor.weather(trip) }
            }
            assertEquals("round $round", listOf(WeatherNotice.CLOUDY, WeatherNotice.RAIN_OR_SNOW, WeatherNotice.NONE), weather.legs.map { it.notice })
            assertEquals("round $round", 4, api.calls.size)
        }
    }

    private class AtomicCounter {
        private val n = java.util.concurrent.atomic.AtomicInteger()
        val value: Int get() = n.get()
        fun increment() { n.incrementAndGet() }
    }

    @Test fun cancellationIsNotSwallowed() {
        val api = FakeApi { _, _ -> throw CancellationException("취소") }
        var thrown = false
        runBlocking {
            try {
                WeatherAdvisor(api) { departure }.weather(trip)
            } catch (_: CancellationException) {
                thrown = true
            }
        }
        assertTrue(thrown)
    }

    // ---- 가짜 게이트웨이 서버 ----

    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() = server.close()

    @Test fun gatewayRoundTripCallsEachGridOnce() = runBlocking {
        // 고정 응답(15~18시)에 맞춘 시각: 서울 16:00 흐림, 서울 17:05 비
        val advisor = WeatherAdvisor.create(server.url("/").toString()) { departure }
        server.enqueueJson(fixture("kma/vilage_fcst.json"))
        val seoulTrip = result(
            leg(Mode.WALK, 10, seoulA) to LegAdvice.Walk,
            leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT),
            leg(Mode.WALK, 5, seoulB) to LegAdvice.Walk,
            leg(Mode.BUS, 10, seoulB) to LegAdvice.Sit(Side.RIGHT),
        )
        assertEquals(listOf(WeatherNotice.CLOUDY, WeatherNotice.RAIN_OR_SNOW), advisor.weather(seoulTrip).legs.map { it.notice })
        assertEquals(listOf(WeatherNotice.CLOUDY, WeatherNotice.RAIN_OR_SNOW), advisor.weather(seoulTrip).legs.map { it.notice })
        assertEquals(1, server.requestCount)
        val url = server.takeRequest().url
        assertEquals("/kma/vilage-fcst", url.encodedPath)
        assertEquals("60", url.queryParameter("nx"))
        assertEquals("127", url.queryParameter("ny"))
        assertEquals("20261208", url.queryParameter("base_date"))
        assertEquals("1400", url.queryParameter("base_time"))
    }

    @Test fun gatewayFailuresMeanNoNotice() = runBlocking {
        val seoulTrip = result(leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT))
        val bodies = listOf(
            429 to """{"error":"rate_limited"}""",
            403 to """{"error":"forbidden"}""",
            502 to """{"error":"upstream_unavailable"}""",
            503 to """{"error":"not_configured"}""",
            200 to """{"response":{"header":{"resultCode":"03","resultMsg":"NO_DATA"}}}""",
            200 to "<OpenAPI_ServiceResponse/>",
        )
        for ((code, body) in bodies) {
            server.enqueueJson(body, code)
            val weather = WeatherAdvisor.create(server.url("/").toString()) { departure }.weather(seoulTrip)
            assertEquals("$code $body", TripWeather(listOf(LegWeather(0, WeatherNotice.NONE))), weather)
        }
        val offline = WeatherAdvisor.create(closedServerUrl()) { departure }.weather(seoulTrip)
        assertEquals(TripWeather(listOf(LegWeather(0, WeatherNotice.NONE))), offline)
    }

    @Test fun missingApiUrlSendsNothing() = runBlocking {
        val seoulTrip = result(leg(Mode.BUS, 60, seoulA) to LegAdvice.Sit(Side.LEFT))
        for (blank in listOf("", "not a url")) {
            assertEquals(TripWeather(listOf(LegWeather(0, WeatherNotice.NONE))), WeatherAdvisor.create(blank) { departure }.weather(seoulTrip))
        }
        assertEquals(0, server.requestCount)
    }
}
