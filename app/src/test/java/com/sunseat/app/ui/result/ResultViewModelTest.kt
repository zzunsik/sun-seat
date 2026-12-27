package com.sunseat.app.ui.result

import com.sunseat.app.domain.Side
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.ui.result.ResultFixtures.advisor
import com.sunseat.app.ui.result.ResultFixtures.chosen
import com.sunseat.app.ui.result.ResultFixtures.departure
import com.sunseat.app.ui.result.ResultFixtures.transitRequest
import com.sunseat.app.ui.result.ResultFixtures.transitRoute
import com.sunseat.app.ui.result.ResultFixtures.zone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDateTime

@OptIn(ExperimentalCoroutinesApi::class)
class ResultViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(request: com.sunseat.app.domain.TripRequest = transitRequest) =
        ResultViewModel(request, chosen(transitRoute), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher)

    @Test
    fun preferenceChangesRecomputeTheExistingResult() = runTest(dispatcher) {
        val settings = kotlinx.coroutines.flow.MutableStateFlow(com.sunseat.app.data.settings.Settings.DEFAULT)
        val route = com.sunseat.app.domain.Route(listOf(transitRoute.legs.first()))
        val vm = ResultViewModel(transitRequest, chosen(route), advisor(90.0, 20.0), now = { departure }, zone = zone, compute = dispatcher, settings = settings)
        advanceUntilIdle()
        assertEquals(Side.LEFT, (vm.state.value.result!!.advice as TripAdvice.Sit).side)
        settings.value = settings.value.copy(benchPreference = com.sunseat.app.domain.BenchPreference.AVOID_FRONT)
        advanceUntilIdle()
        assertEquals(Side.RIGHT, (vm.state.value.result!!.advice as TripAdvice.Sit).side)
    }

    @Test
    fun computesWithNowAndPreselectsRecommendedSide() = runTest(dispatcher) {
        val vm = vm()
        assertNull(vm.state.value.result)
        advanceUntilIdle()
        val r = vm.state.value.result!!
        assertEquals(departure, r.departure)
        assertEquals(Side.LEFT, (r.advice as TripAdvice.Sit).side)
        assertEquals(departure, vm.state.value.departure)
    }

    @Test
    fun goalChangeRecomputesImmediately() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        vm.setGoal(SunGoal.SEEK)
        advanceUntilIdle()
        val r = vm.state.value.result!!
        assertEquals(SunGoal.SEEK, r.goal)
        assertEquals(Side.RIGHT, (r.advice as TripAdvice.Sit).side)
    }

    @Test
    fun usesRequestedDepartureTime() = runTest(dispatcher) {
        val at = LocalDateTime.of(2026, 11, 16, 15, 30)
        val vm = vm(transitRequest.copy(departure = at))
        advanceUntilIdle()
        assertEquals(at.atZone(zone).toInstant(), vm.state.value.result!!.departure)
    }

    @Test
    fun departureKeepsTotalArrivalAndModeledArrival() = runTest(dispatcher) {
        val at = LocalDateTime.of(2026, 11, 17, 9, 0)
        val duration = java.time.Duration.ofMinutes(90)
        val vm = ResultViewModel(transitRequest.copy(departure = at),
            com.sunseat.app.ui.candidates.ChosenRoute(transitRoute, duration), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher)
        advanceUntilIdle()
        assertEquals(at.atZone(zone).toInstant(), vm.state.value.result!!.departure)
        assertEquals(at.atZone(zone).toInstant() + duration, vm.state.value.result!!.arrival)
        assertEquals(vm.state.value.result!!.departure + transitRoute.duration, vm.state.value.result!!.modeledArrival)
    }

    @Test
    fun usesCandidateCacheWithoutRecalculation() = runTest(dispatcher) {
        val cached = advisor(90.0, 30.0).advise(transitRoute, departure, SunGoal.AVOID)
        var calls = 0
        val counting = com.sunseat.app.domain.TripAdvisor(com.sunseat.app.domain.ExposureAnalyzer { _, _, _ -> calls++; com.sunseat.app.domain.SunPosition(90.0, 30.0) })
        val vm = ResultViewModel(transitRequest, chosen(transitRoute).copy(cachedResult = cached), counting, now = { departure.plusSeconds(30) }, zone = zone, compute = dispatcher)
        org.junit.Assert.assertSame(cached, vm.state.value.result)
        advanceUntilIdle()
        assertEquals(0, calls)
        assertEquals(departure, vm.state.value.departure)
    }

    @Test
    fun sameGoalDoesNotRecompute() = runTest(dispatcher) {
        val vm = vm()
        advanceUntilIdle()
        val before = vm.state.value.result
        vm.setGoal(SunGoal.AVOID)
        advanceUntilIdle()
        assertEquals(before, vm.state.value.result)
    }

    private fun cloudy(result: com.sunseat.app.domain.TripResult) = com.sunseat.app.domain.weather.TripWeather(
        com.sunseat.app.domain.weather.WeatherRules.targets(result).map { com.sunseat.app.domain.weather.LegWeather(it.legIndex, com.sunseat.app.domain.weather.WeatherNotice.CLOUDY) },
    )

    /** #263 WTH-10: 추천은 예보를 기다리지 않고, 예보가 오면 따로 붙는다. 받는 중(null)과 안내 없음(EMPTY)은 다르다. */
    @Test
    fun resultShowsBeforeWeatherAndWeatherFollows() = runTest(dispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val vm = ResultViewModel(transitRequest, chosen(transitRoute), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher,
            weather = { gate.await(); cloudy(it) })
        advanceUntilIdle()
        org.junit.Assert.assertNotNull(vm.state.value.result)
        assertNull(vm.state.value.weather)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(cloudy(vm.state.value.result!!), vm.state.value.weather)
    }

    @Test
    fun weatherFailureLeavesResultAndNoNotice() = runTest(dispatcher) {
        val vm = ResultViewModel(transitRequest, chosen(transitRoute), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher,
            weather = { com.sunseat.app.domain.weather.TripWeather.EMPTY })
        advanceUntilIdle()
        org.junit.Assert.assertTrue(vm.state.value.result!!.advice is TripAdvice.Sit)
        assertEquals(com.sunseat.app.domain.weather.TripWeather.EMPTY, vm.state.value.weather)
    }

    /** 피하기/받기를 바꿔도 예보를 볼 구간은 같으므로 다시 부르지 않고 받은 안내를 그대로 둔다(깜빡임 없음). */
    @Test
    fun goalChangeKeepsWeatherWithoutAnotherCall() = runTest(dispatcher) {
        var calls = 0
        val vm = ResultViewModel(transitRequest, chosen(transitRoute), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher,
            weather = { calls++; cloudy(it) })
        advanceUntilIdle()
        val before = vm.state.value.weather
        vm.setGoal(SunGoal.SEEK)
        advanceUntilIdle()
        assertEquals(SunGoal.SEEK, vm.state.value.result!!.goal)
        assertEquals(1, calls)
        assertEquals(before, vm.state.value.weather)
    }

    /** 후보 목록에서 계산해 둔 결과를 쓰면 계산은 건너뛰어도 날씨는 받는다. */
    @Test
    fun cachedResultStillFetchesWeather() = runTest(dispatcher) {
        val cached = advisor(90.0, 30.0).advise(transitRoute, departure, SunGoal.AVOID)
        var calls = 0
        val vm = ResultViewModel(transitRequest, chosen(transitRoute).copy(cachedResult = cached), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher,
            weather = { calls++; cloudy(it) })
        advanceUntilIdle()
        assertEquals(1, calls)
        assertEquals(cloudy(cached), vm.state.value.weather)
    }

    /**
     * 결과가 바뀌어 예보를 볼 구간이 달라지면 앞선 요청은 취소되고, 취소를 무시하고 늦게 돌아온 앞 판정도 새 결과에 붙지 않는다.
     * 후보 목록이 계산해 둔 결과(한 구간)로 시작한 뒤 피하기/받기를 바꿔 두 구간 결과로 다시 계산한다.
     */
    @Test
    fun lateWeatherForAnEarlierResultIsDropped() = runTest(dispatcher) {
        val oneLeg = com.sunseat.app.domain.Route(listOf(transitRoute.legs.first()))
        val cached = advisor(90.0, 30.0).advise(oneLeg, departure, SunGoal.AVOID)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var firstCancelled = false
        var calls = 0
        val vm = ResultViewModel(transitRequest, chosen(transitRoute).copy(cachedResult = cached), advisor(90.0, 30.0), now = { departure }, zone = zone, compute = dispatcher,
            weather = { result ->
                if (calls++ == 0) {
                    try { gate.await() } catch (e: kotlinx.coroutines.CancellationException) { firstCancelled = true }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { gate.await() }
                }
                cloudy(result)
            })
        advanceUntilIdle()
        assertNull(vm.state.value.weather)
        vm.setGoal(SunGoal.SEEK)
        advanceUntilIdle()
        val twoLegs = vm.state.value.result!!
        assertEquals(3, twoLegs.legs.size)
        org.junit.Assert.assertTrue(firstCancelled)
        assertEquals(cloudy(twoLegs), vm.state.value.weather)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(cloudy(twoLegs), vm.state.value.weather)
        assertEquals(2, calls)
    }
}
