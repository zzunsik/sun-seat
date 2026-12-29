package com.sunseat.app.ui.candidates

import com.sunseat.app.data.route.TransitRouteType
import com.sunseat.app.domain.*
import java.time.Duration
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CandidateOrderingTest {
    private val base = CandidatesFixtures.options.toUi(null)
    private fun withSun(item: CandidateUi, minutes: Long): CandidateUi {
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 30.0) })
            .advise(item.chosen.route.copy(legs = item.chosen.route.legs.map { it.copy(groundLevel = GroundLevel.ABOVE) }), Instant.EPOCH, SunGoal.AVOID).copy(sunIfFollowed = Duration.ofMinutes(minutes))
        return item.copy(chosen = item.chosen.copy(cachedResult = result))
    }
    private val items get() = listOf(withSun(base[0], 10), withSun(base[1], 20), base[1].copy(id = 2, type = TransitRouteType.BUS_AND_SUBWAY, totalDuration = Duration.ofMinutes(60), transfers = 2, walkMinutes = 2))
    private fun ids(sort: CandidateSort, goal: SunGoal = SunGoal.AVOID) = orderCandidates(items, sort, emptySet(), goal).map { it.id }

    @Test fun eachSortAndPendingSunOrdering() {
        assertEquals(listOf(0, 1, 2), ids(CandidateSort.RECOMMENDED))
        assertEquals(listOf(0, 1, 2), ids(CandidateSort.TIME))
        assertEquals(listOf(1, 0, 2), ids(CandidateSort.TRANSFERS))
        assertEquals(listOf(1, 2, 0), ids(CandidateSort.WALK))
        assertEquals(listOf(0, 1, 2), ids(CandidateSort.SUN))
        assertEquals(listOf(1, 0, 2), ids(CandidateSort.SUN, SunGoal.SEEK))
    }
    @Test fun unknownOrExcludedResultsCannotWinSunRanking() {
        val valid = withSun(base[1], 20)
        val unknown = withSun(base[0], 0).let { it.copy(chosen = it.chosen.copy(cachedResult = it.chosen.cachedResult!!.copy(legs = it.chosen.cachedResult!!.legs.map { leg -> leg.copy(advice = LegAdvice.UnknownGround) }))) }
        assertEquals(valid.id, orderCandidates(listOf(unknown, valid), CandidateSort.SUN, emptySet(), SunGoal.AVOID).first().id)
        val excluded = unknown.copy(chosen = unknown.chosen.copy(cachedResult = unknown.chosen.cachedResult!!.copy(sunIfFollowed = Duration.ZERO, shadeIfFollowed = Duration.ZERO)))
        assertEquals(valid.id, orderCandidates(listOf(excluded, valid), CandidateSort.SUN, emptySet(), SunGoal.SEEK).first().id)
    }
    /** 전 구간 지하라 그늘·햇빛이 모두 0분인 후보는 비교할 값이 없어, 먼저 받았어도 두 햇빛 정렬에서 모두 뒤에 온다(#334). */
    @Test fun zeroSunAndShadeCandidateIsLastInBothSunSorts() {
        val route = base[0].chosen.route.let { route -> route.copy(legs = route.legs.map { it.copy(groundLevel = GroundLevel.BELOW) }) }
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 30.0) }).advise(route, Instant.EPOCH, SunGoal.AVOID)
        assertEquals(Duration.ZERO, result.sunIfFollowed + result.shadeIfFollowed)
        assertTrue("지상 여부 미확인 조건으로 뒤에 가면 안 된다", result.legs.none { it.advice == LegAdvice.UnknownGround })
        val zero = base[0].copy(chosen = base[0].chosen.copy(route = route, cachedResult = result))
        // 햇빛이 똑같이 0분인 후보가 있어야 "햇빛 많은 순"에서도 모두 0분 조건만으로 순서가 갈린다.
        val shadeOnly = withSun(base[1], 0).let { it.copy(chosen = it.chosen.copy(cachedResult = it.chosen.cachedResult!!.copy(shadeIfFollowed = Duration.ofMinutes(20)))) }
        val sunny = withSun(base[1], 20).copy(id = 2)
        val received = listOf(zero, shadeOnly, sunny)
        assertEquals(listOf(1, 2, 0), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.AVOID).map { it.id })
        assertEquals(listOf(2, 1, 0), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.SEEK).map { it.id })
    }
    /** 지상 구간만 타는 후보의 햇빛·그늘 시간과 총시간을 정한다. 총시간은 햇빛 순서와 다르게 넣어 우연히 맞는 정렬을 가려낸다. */
    private fun withTimes(id: Int, sun: Long, shade: Long, total: Long): CandidateUi = withSun(base[1], sun).let {
        it.copy(id = id, totalDuration = Duration.ofMinutes(total),
            chosen = it.chosen.copy(cachedResult = it.chosen.cachedResult!!.copy(shadeIfFollowed = Duration.ofMinutes(shade))))
    }
    /** 그늘이 0분이어도 햇빛이 있으면 비교할 값이 있는 후보다. 뒤로 밀리지 않고 햇빛 시간대로 가운데에 선다(#337). */
    @Test fun sunOnlyCandidateIsComparedInBothSunSorts() {
        val less = withTimes(id = 0, sun = 10, shade = 10, total = 60)
        val sunOnly = withTimes(id = 1, sun = 20, shade = 0, total = 40)
        val more = withTimes(id = 2, sun = 30, shade = 5, total = 50)
        val received = listOf(more, less, sunOnly)
        assertEquals(listOf(0, 1, 2), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.AVOID).map { it.id })
        assertEquals(listOf(2, 1, 0), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.SEEK).map { it.id })
    }
    /** 두 햇빛 정렬은 햇빛 시간으로 세운다. 그늘 시간·햇빛과 그늘의 합·총시간·받은 순서로는 이 순서가 나오지 않는다(#337). */
    @Test fun sunSortsUseSunTimeWhenShadeOrderDiffers() {
        val least = withTimes(id = 0, sun = 10, shade = 5, total = 50)
        val middle = withTimes(id = 1, sun = 20, shade = 40, total = 40)
        val most = withTimes(id = 2, sun = 30, shade = 15, total = 60)
        val received = listOf(middle, most, least)
        assertEquals(listOf(0, 1, 2), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.AVOID).map { it.id })
        assertEquals(listOf(2, 1, 0), orderCandidates(received, CandidateSort.SUN, emptySet(), SunGoal.SEEK).map { it.id })
    }
    @Test fun filtersUseOrAndCanReturnEmpty() {
        assertEquals(listOf(1, 2), orderCandidates(items, CandidateSort.RECOMMENDED, setOf(TransitRouteType.BUS, TransitRouteType.BUS_AND_SUBWAY), SunGoal.AVOID).map { it.id })
        assertTrue(orderCandidates(items, CandidateSort.TIME, setOf(TransitRouteType.OTHER), SunGoal.AVOID).isEmpty())
    }
    /** #82: 분류 미확인(OTHER)은 전체에만 들고, 받은 후보가 없는 범주는 0건이다. */
    @Test fun categoryCountsKeepOtherInAllOnlyAndReportZero() {
        val other = base[0].copy(id = 3, type = TransitRouteType.OTHER)
        val all = items + other
        assertEquals(mapOf(RouteCategory.ALL to 4, RouteCategory.BUS to 1, RouteCategory.SUBWAY to 1, RouteCategory.MIXED to 1), categoryCounts(all))
        assertEquals(listOf(0, 1, 2, 3), CandidatesState.Options(all).visible.map { it.id })
        assertEquals(listOf(1), CandidatesState.Options(all, category = RouteCategory.BUS).visible.map { it.id })
        assertTrue(RouteCategory.entries.filter { it != RouteCategory.ALL }.none { it.matches(other) })
        val busless = listOf(base[0])
        assertEquals(0, categoryCounts(busless)[RouteCategory.BUS])
        assertTrue(CandidatesState.Options(busless, category = RouteCategory.BUS).visible.isEmpty())
        assertEquals(mapOf(RouteCategory.ALL to 0, RouteCategory.BUS to 0, RouteCategory.SUBWAY to 0, RouteCategory.MIXED to 0), categoryCounts(emptyList()))
    }
}
