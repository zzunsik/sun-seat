package com.sunseat.app.ui.input

import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.place.Place
import com.sunseat.app.data.place.PlaceSearchApi
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.location.LocationProvider
import com.sunseat.app.location.LocationResult
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 첫 화면에서 저장한 경로를 누를 때(#222): 입력을 채우고, 출발 시각은 지금, 현재 위치 출발은 위치를 새로 받는다. */
@OptIn(ExperimentalCoroutinesApi::class)
class SavedRouteInputTest {
    private val dispatcher = StandardTestDispatcher()
    private val noSearch = object : PlaceSearchApi {
        override suspend fun search(query: String, near: LatLng?, size: Int): ApiResult<List<Place>> = ApiResult.Success(emptyList())
    }
    private val origin = SavedPlace("견본 출발지", 37.51, 127.01)
    private val destination = SavedPlace("견본 도착지", 37.56, 126.97)
    private fun route(from: SavedPlace?, mode: TravelMode = TravelMode.CAR, goal: SunGoal = SunGoal.SEEK) =
        SavedRoute("r1", "출근", from, destination, mode, goal, 0)
    private fun vm(location: LocationProvider = LocationProvider { LocationResult.Unavailable }, routes: List<SavedRoute> = emptyList()) =
        InputViewModel(noSearch, location, currentLocationName = "현재 위치", savedRoutes = MutableStateFlow(routes))

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun savedRoutesAppearInInputState() = runTest(dispatcher) {
        val vm = vm(routes = listOf(route(origin)))
        advanceUntilIdle()
        assertEquals(listOf("출근"), vm.state.value.savedRoutes.map { it.name })
    }

    @Test fun fixedOriginFillsEveryConditionAndDepartsNow() = runTest(dispatcher) {
        val vm = vm()
        vm.setDeparture(LocalDateTime.of(2026, 11, 20, 9, 0))
        vm.setGoal(SunGoal.AVOID)
        val request = vm.chooseSavedRoute(route(origin))
        assertEquals(TripRequest(origin.asNamedPlace(), destination.asNamedPlace(), TravelMode.CAR, null, SunGoal.SEEK), request)
        val state = vm.state.value
        assertNull(state.departure)
        assertEquals(TravelMode.CAR, state.mode)
        assertEquals(SunGoal.SEEK, state.goal)
        // 이미 넘긴 요청이라 첫 화면의 자동 조회가 한 번 더 보내지 않는다.
        assertNull(vm.automaticRequest())
    }

    @Test fun sameRouteTwiceQueriesAgain() = runTest(dispatcher) {
        val vm = vm()
        val first = vm.chooseSavedRoute(route(origin))
        assertEquals(first, vm.chooseSavedRoute(route(origin)))
    }

    @Test fun savedRouteClosesOpenSearch() = runTest(dispatcher) {
        val vm = vm()
        vm.openSearch(EndpointField.DESTINATION)
        vm.chooseSavedRoute(route(origin))
        assertNull(vm.state.value.search)
    }

    @Test fun currentLocationOriginWaitsForFreshLocationThenSubmitsAutomatically() = runTest(dispatcher) {
        var calls = 0
        val vm = vm(LocationProvider { calls++; LocationResult.Success(37.50, 127.00, 20f, false) })
        // 앞서 현재 위치를 받아 같은 조건으로 조회한 상태
        vm.fetchCurrentLocation()
        advanceUntilIdle()
        vm.acceptRequest(TripRequest(NamedPlace("현재 위치", LatLng(37.50, 127.00)), destination.asNamedPlace(), TravelMode.TRANSIT, null, SunGoal.SEEK))

        assertNull(vm.chooseSavedRoute(route(null, TravelMode.TRANSIT)))
        assertNull(vm.state.value.origin)
        assertNull(vm.automaticRequest())
        vm.prepareLocation(LocationPurpose.ORIGIN)
        vm.fetchCurrentLocation()
        assertTrue(vm.state.value.locating)
        advanceUntilIdle()
        assertEquals(2, calls)
        val origin = vm.state.value.origin!!
        assertTrue(origin.isCurrentLocation)
        assertFalse(vm.state.value.locating)
        // 좌표가 직전 조회와 같아도 저장한 경로를 눌렀으니 다시 조회한다.
        val request = vm.automaticRequest()!!
        assertEquals(LatLng(37.50, 127.00), request.origin.location)
        assertEquals(destination.location, request.destination.location)
        assertNull(request.departure)
    }
}
