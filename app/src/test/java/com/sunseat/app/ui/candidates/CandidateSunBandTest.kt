package com.sunseat.app.ui.candidates

import com.sunseat.app.data.route.TransitRouteType
import com.sunseat.app.domain.*
import java.time.Duration
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class CandidateSunBandTest {
    private val start = Instant.parse("2026-11-16T00:00:00Z")
    private val path = listOf(LatLng(37.0, 127.0), LatLng(37.1, 127.0), LatLng(37.2, 127.0))
    private fun leg(minutes: Long, mode: Mode = Mode.BUS, ground: GroundLevel = GroundLevel.ABOVE) =
        Leg(mode, path, Duration.ofMinutes(minutes), "견본 출발", "견본 도착", ground)
    private fun item(id: Int = 0, route: Route = Route(listOf(leg(10))), night: Boolean = false): CandidateUi {
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, if (night) -10.0 else 50.0) })
            .advise(route, start, SunGoal.AVOID)
        val base = CandidatesFixtures.busOnly.toUi(id, null, false)
        return base.copy(totalDuration = route.duration, chosen = base.chosen.copy(route = route, cachedResult = result))
    }

    @Test fun sunriseBandAndSummaryShareExactSampleDurations() {
        val route = Route(listOf(leg(10)))
        val result = TripAdvisor(ExposureAnalyzer { _, _, time -> SunPosition(90.0, if (time < start.plusSeconds(300)) -5.0 else 15.0) })
            .advise(route, start, SunGoal.SEEK, totalDuration = Duration.ofMinutes(40))
        assertEquals(Duration.ofMinutes(5), result.sunIfFollowed)
        assertEquals(Duration.ofMinutes(5), result.shadeIfFollowed)
        val intervals = result.recommendedIntervals
        assertEquals(listOf(RecommendedExposure.NO_SUN, RecommendedExposure.SUN), intervals.map { it.exposure })
        assertEquals(result.sunIfFollowed, intervals.filter { it.exposure == RecommendedExposure.SUN }.fold(Duration.ZERO) { sum, it -> sum + it.duration })
        assertEquals(result.shadeIfFollowed, intervals.filter { it.exposure != RecommendedExposure.SUN }.fold(Duration.ZERO) { sum, it -> sum + it.duration })
        assertEquals(start.plusSeconds(600), intervals.last().end)
        assertEquals(start.plusSeconds(2400), result.arrival)
        val base = item(route = route)
        val cells = routeSunCells(base.copy(chosen = base.chosen.copy(cachedResult = result))).single()
        assertEquals(0f, cells.first().start)
        assertEquals(.5f, cells.first().end)
        assertEquals(.5f, cells.last().start)
        assertEquals(1f, cells.last().end)
    }

    @Test fun excludedLegsRemainBlankEvenAtNight() {
        val route = Route(listOf(leg(10), leg(3, Mode.WALK), leg(6, Mode.SUBWAY, GroundLevel.BELOW),
            leg(4, Mode.SUBWAY, GroundLevel.UNKNOWN), leg(8, Mode.SUBWAY)))
        val candidate = item(route = route, night = true)
        val result = candidate.chosen.cachedResult!!
        assertEquals(setOf(0, 4), result.recommendedIntervals.map { it.legIndex }.toSet())
        assertEquals(Duration.ofMinutes(18), result.shadeIfFollowed + result.sunIfFollowed)
        val cells = routeSunCells(candidate)
        assertTrue(cells[1].isEmpty())
        assertTrue(cells[2].isEmpty())
        assertTrue(cells[3].isEmpty())
        assertTrue(cells[0].all { it.exposure == RecommendedExposure.NO_SUN })
        assertTrue(cells[4].all { it.exposure == RecommendedExposure.NO_SUN })
        assertEquals(TripAdvice.NoSun, result.advice)
        assertNull(mostShadeCandidateId(listOf(candidate)))
    }

    @Test fun seatSwitchUsesTheNewSideAtTheBoundary() {
        val route = Route(listOf(leg(10)))
        val result = TripAdvisor(ExposureAnalyzer { _, _, time -> SunPosition(if (time < start.plusSeconds(300)) 90.0 else 270.0, 50.0) })
            .advise(route, start, SunGoal.AVOID)
        assertEquals(1, (result.legs.single().advice as LegAdvice.Sit).switches.size)
        assertTrue(result.recommendedIntervals.all { it.exposure == RecommendedExposure.SHADE })
        assertEquals(Duration.ZERO, result.sunIfFollowed)
        assertEquals(Duration.ofMinutes(10), result.shadeIfFollowed)
    }

    @Test fun zeroDurationHasNoInventedBandAndLoadingHasNoCells() {
        assertTrue(routeSunCells(item(route = Route(listOf(leg(0))))).single().isEmpty())
        val loading = item().let { it.copy(chosen = it.chosen.copy(cachedResult = null)) }
        assertTrue(routeSunCells(loading).single().isEmpty())
    }

    @Test fun missingOrRepeatedGeometryIsNotInventedAsNightOrComparedForBestShade() {
        listOf(emptyList(), listOf(path.first()), listOf(path.first(), path.first())).forEach { missing ->
            val candidate = item(2, Route(listOf(leg(10).copy(path = missing))))
            assertTrue(candidate.chosen.cachedResult!!.recommendedIntervals.isEmpty())
            assertTrue(routeSunCells(candidate).single().isEmpty())
            assertNull(mostShadeCandidateId(listOf(item(1), candidate)))
        }
        val partlyMissing = item(3, Route(listOf(leg(10), leg(10).copy(path = emptyList()))))
        assertTrue(routeSunCells(partlyMissing)[1].isEmpty())
        assertNull(mostShadeCandidateId(listOf(item(1), partlyMissing)))
    }

    @Test fun shadeBadgeIsUniqueWithinCurrentCategoryAndNeverPremature() {
        val short = item(0, Route(listOf(leg(10)))).copy(type = TransitRouteType.BUS)
        val long = item(1, Route(listOf(leg(20)))).copy(type = TransitRouteType.BUS_AND_SUBWAY)
        assertEquals(1, mostShadeCandidateId(listOf(short, long)))
        assertEquals(0, mostShadeCandidateId(orderCandidates(listOf(short, long), CandidateSort.TIME, setOf(TransitRouteType.BUS), SunGoal.AVOID)))
        assertNull(mostShadeCandidateId(listOf(short, short.copy(id = 2))))
        assertNull(mostShadeCandidateId(listOf(long, short.copy(chosen = short.chosen.copy(cachedResult = null)))))
        assertNull(mostShadeCandidateId(listOf(long, item(3, Route(listOf(leg(4, Mode.SUBWAY, GroundLevel.UNKNOWN)))))))
        assertNull(mostShadeCandidateId(listOf(item(night = true))))
    }
}
