package com.sunseat.app.domain

import java.time.Duration
import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class SubwayGroundDataTest {
    private val data = SubwayGroundData.bundled

    @Test fun knownPlatformsAreLineSpecific() {
        assertEquals(GroundLevel.ABOVE, data.level(SubwayRegion.CAPITAL, "2호선", "성수"))
        assertEquals(GroundLevel.BELOW, data.level(SubwayRegion.CAPITAL, "2호선", "시청"))
        assertEquals(GroundLevel.ABOVE, data.level(SubwayRegion.CAPITAL, "1호선", "도봉산"))
        assertEquals(GroundLevel.BELOW, data.level(SubwayRegion.CAPITAL, "7호선", "건대입구"))
        assertEquals(GroundLevel.ABOVE, data.level(SubwayRegion.CAPITAL, "2호선", "건대입구"))
        assertEquals(GroundLevel.BELOW, data.level(SubwayRegion.CAPITAL, "인천1호선", "부평"))
        assertEquals(GroundLevel.ABOVE, data.level(SubwayRegion.GWANGJU, "광주1호선", "녹동"))
    }

    @Test fun sameLineNameIsLookedUpOnlyInItsRegion() {
        assertEquals(GroundLevel.BELOW, data.level(SubwayRegion.CAPITAL, "1호선", "시청"))
        assertEquals(GroundLevel.ABOVE, data.level(SubwayRegion.GWANGJU, "1호선", "평동"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.GWANGJU, "1호선", "시청"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.GWANGJU, "2호선", "성수"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.BUSAN_ULSAN, "1호선", "시청"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.DAEGU, "1호선", "시청"))
        assertEquals(GroundLevel.UNKNOWN, data.level(null, "1호선", "시청"))
        assertEquals(GroundLevel.UNKNOWN, data.level(null, "광주1호선", "평동"))
    }

    /** 좌표는 공개된 역의 소수점 둘째 자리 값이다. */
    @Test fun regionComesFromEveryPathPoint() {
        val seoul = LatLng(37.57, 126.98)
        val daejeon = LatLng(36.36, 127.38)
        assertEquals(SubwayRegion.CAPITAL, SubwayRegion.of(listOf(seoul, LatLng(36.77, 126.95), LatLng(37.88, 127.72))))
        assertEquals(SubwayRegion.GWANGJU, SubwayRegion.of(listOf(LatLng(35.12, 126.77), LatLng(35.11, 126.93))))
        assertEquals(SubwayRegion.DAEGU, SubwayRegion.of(listOf(LatLng(36.13, 128.33), LatLng(35.82, 128.73))))
        assertEquals(SubwayRegion.BUSAN_ULSAN, SubwayRegion.of(listOf(LatLng(35.16, 129.06), LatLng(35.54, 129.35))))
        assertNull(SubwayRegion.of(listOf(daejeon)))
        assertNull(SubwayRegion.of(listOf(seoul, daejeon)))
        assertNull(SubwayRegion.of(emptyList()))
    }

    /** 겹치면 먼저 적힌 지역이 골라진다(#327). 범위는 끝값을 포함하므로 경계가 맞닿아도 겹친 것이다. */
    @Test fun regionBoundsDoNotOverlap() {
        fun overlaps(a: ClosedFloatingPointRange<Double>, b: ClosedFloatingPointRange<Double>) =
            a.start <= b.endInclusive && b.start <= a.endInclusive
        val regions = SubwayRegion.entries
        val overlapping = regions.flatMapIndexed { i, a ->
            regions.drop(i + 1)
                .filter { b -> overlaps(a.latitudes, b.latitudes) && overlaps(a.longitudes, b.longitudes) }
                .map { b -> "$a-$b" }
        }
        assertEquals(emptyList<String>(), overlapping)
    }

    @Test fun normalizationDoesNotCrossLines() {
        assertEquals("서울", SubwayGroundData.normalizeStation(" 서울역 (부역명) "))
        assertEquals(data.level(SubwayRegion.CAPITAL, "1호선", "서울"), data.level(SubwayRegion.CAPITAL, "수도권 1호선", "서울역"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.CAPITAL, "9호선", "건대입구"))
        assertEquals(GroundLevel.UNKNOWN, data.level(SubwayRegion.CAPITAL, "2호선", "없는역"))
    }

    @Test fun sectionRequiresEveryKnownStopToBeAboveGround() {
        assertEquals(GroundLevel.ABOVE, data.section(SubwayRegion.CAPITAL, "2호선", listOf("성수", "건대입구", "구의")))
        assertEquals(GroundLevel.BELOW, data.section(SubwayRegion.CAPITAL, "2호선", listOf("성수", "시청", "구의")))
        assertEquals(GroundLevel.UNKNOWN, data.section(SubwayRegion.CAPITAL, "2호선", listOf("성수", "없는역")))
        assertEquals(GroundLevel.UNKNOWN, data.section(SubwayRegion.CAPITAL, "2호선", listOf("성수")))
    }

    @Test fun carTimelineHasNoExcludedGaps() {
        val leg = Leg(Mode.CAR, listOf(LatLng(37.5, 127.0), LatLng(37.6, 127.0)), Duration.ofMinutes(10), "A", "B")
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 30.0) })
            .advise(Route(listOf(leg)), Instant.EPOCH, SunGoal.AVOID)
        assertTrue(result.walkSpans.isEmpty())
        assertTrue(result.rightSpans.isNotEmpty())
    }

    @Test fun undergroundAndUnknownAreExcludedWithoutLosingTravelTime() {
        val leg = Leg(Mode.SUBWAY, listOf(LatLng(37.5, 127.0), LatLng(37.6, 127.0)), Duration.ofMinutes(10), "A", "B")
        val route = Route(listOf(leg.copy(groundLevel = GroundLevel.BELOW), leg, leg.copy(mode = Mode.BUS)))
        val advisor = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 30.0) })
        val result = advisor.advise(route, Instant.EPOCH, SunGoal.AVOID)
        assertEquals(LegAdvice.Underground, result.legs[0].advice)
        assertEquals(LegAdvice.UnknownGround, result.legs[1].advice)
        assertEquals(Duration.ZERO, result.legs[0].rightSun)
        assertEquals(Duration.ofMinutes(30), Duration.between(result.departure, result.arrival))
        assertEquals(Duration.ofMinutes(10), result.sunIfFollowed + result.shadeIfFollowed)
        assertEquals(2, result.walkSpans.size)
        assertEquals(2f / 3f, result.walkSpans.last().end, 0.001f)
        assertTrue(result.rightSpans.all { it.start >= 2f / 3f })
    }
}
