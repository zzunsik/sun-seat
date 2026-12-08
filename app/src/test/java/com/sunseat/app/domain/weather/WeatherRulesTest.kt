package com.sunseat.app.domain.weather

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
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

/** 날씨 안내 규칙(요구사항 WTH-03~05, WTH-09): 발표분, 예보 시각 고르기, 안내 판정, 볼 구간 고르기. */
class WeatherRulesTest {
    private fun kst(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Instant =
        LocalDateTime.of(y, mo, d, h, mi).atZone(ZoneId.of("Asia/Seoul")).toInstant()

    // ---- 발표분 ----

    @Test fun baseIsAvailableTenMinutesAfterIssue() {
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 2), ForecastBase.latestAt(kst(2026, 12, 8, 5, 9)))
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 5), ForecastBase.latestAt(kst(2026, 12, 8, 5, 10)))
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 5), ForecastBase.latestAt(kst(2026, 12, 8, 7, 59)))
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 20), ForecastBase.latestAt(kst(2026, 12, 8, 23, 9)))
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 23), ForecastBase.latestAt(kst(2026, 12, 8, 23, 10)))
        // 1초 차이도 경계를 지킨다.
        assertEquals(14, ForecastBase.latestAt(kst(2026, 12, 8, 17, 10).minusSeconds(1)).hour)
    }

    @Test fun afterMidnightUsesPreviousDay23() {
        val previous = ForecastBase(LocalDate.of(2026, 12, 7), 23)
        assertEquals(previous, ForecastBase.latestAt(kst(2026, 12, 8, 0, 0)))
        assertEquals(previous, ForecastBase.latestAt(kst(2026, 12, 8, 2, 9)))
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 2), ForecastBase.latestAt(kst(2026, 12, 8, 2, 10)))
        // 해·달이 바뀌는 자정
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 31), 23), ForecastBase.latestAt(kst(2027, 1, 1, 1, 0)))
        assertEquals(ForecastBase(LocalDate.of(2027, 2, 28), 23), ForecastBase.latestAt(kst(2027, 3, 1, 0, 30)))
    }

    @Test fun baseUsesKoreanTimeWhateverTheInstantZone() {
        // UTC 2026-12-07 15:30 = 한국 12-08 00:30 → 12-07 23시 발표분
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 7), 23), ForecastBase.latestAt(Instant.parse("2026-12-07T15:30:00Z")))
        // UTC 2026-12-08 05:10 = 한국 14:10 → 14시 발표분
        assertEquals(ForecastBase(LocalDate.of(2026, 12, 8), 14), ForecastBase.latestAt(Instant.parse("2026-12-08T05:10:00Z")))
    }

    @Test fun baseFormatsForTheGateway() {
        val base = ForecastBase(LocalDate.of(2026, 1, 5), 2)
        assertEquals("20260105", base.baseDate)
        assertEquals("0200", base.baseTime)
        assertEquals("2300", ForecastBase(LocalDate.of(2026, 1, 5), 23).baseTime)
        assertThrows(IllegalArgumentException::class.java) { ForecastBase(LocalDate.of(2026, 1, 5), 3) }
    }

    @Test fun everyIssueHourIsPickedRightAfterItIsAvailable() {
        for (hour in ForecastBase.BASE_HOURS) {
            assertEquals(hour, ForecastBase.latestAt(kst(2026, 12, 8, hour, 10)).hour)
        }
    }

    // ---- 예보 시각 고르기 ----

    private fun slot(time: Instant, sky: Int = 1, pty: Int = 0) = ForecastSlot(time, sky, pty)

    /** 14시 발표분 모양: 15시부터 매시, 마지막 날(12-11)은 3시간 간격이고 다음 날 00시로 끝난다. */
    private val slots: List<ForecastSlot> = buildList {
        var t = kst(2026, 12, 8, 15)
        while (t < kst(2026, 12, 11, 0)) {
            add(slot(t, sky = 1))
            t = t.plusSeconds(3600)
        }
        for (h in listOf(0, 3, 6, 9, 12, 15, 18, 21)) add(slot(kst(2026, 12, 11, h), sky = 3))
        add(slot(kst(2026, 12, 12, 0), sky = 4))
    }

    @Test fun picksTheClosestHour() {
        assertEquals(kst(2026, 12, 8, 16), WeatherRules.nearest(slots, kst(2026, 12, 8, 16, 20))!!.time)
        assertEquals(kst(2026, 12, 8, 17), WeatherRules.nearest(slots, kst(2026, 12, 8, 16, 31))!!.time)
        // 같은 거리면 이른 시각
        assertEquals(kst(2026, 12, 8, 16), WeatherRules.nearest(slots, kst(2026, 12, 8, 16, 30))!!.time)
        // 순서가 섞여 와도 같다
        assertEquals(kst(2026, 12, 8, 16), WeatherRules.nearest(slots.shuffled(java.util.Random(7)), kst(2026, 12, 8, 16, 20))!!.time)
    }

    @Test fun lastDayThreeHourlyPicksTheClosestOfThreeHours() {
        assertEquals(kst(2026, 12, 11, 9), WeatherRules.nearest(slots, kst(2026, 12, 11, 10, 29))!!.time)
        assertEquals(kst(2026, 12, 11, 12), WeatherRules.nearest(slots, kst(2026, 12, 11, 10, 31))!!.time)
        assertEquals(kst(2026, 12, 11, 9), WeatherRules.nearest(slots, kst(2026, 12, 11, 10, 30))!!.time)
        assertEquals(kst(2026, 12, 11, 21), WeatherRules.nearest(slots, kst(2026, 12, 11, 22, 30))!!.time)
        assertEquals(kst(2026, 12, 12, 0), WeatherRules.nearest(slots, kst(2026, 12, 11, 22, 31))!!.time)
        // 마지막 예보인 자정까지가 범위다.
        assertEquals(kst(2026, 12, 12, 0), WeatherRules.nearest(slots, kst(2026, 12, 12, 0, 0))!!.time)
    }

    @Test fun lastDayEndingBeforeMidnightStillCoversThatDay() {
        // 마지막 예보가 21시여도 그날 자정까지는 마지막 값을 쓴다.
        val shortSlots = slots.dropLast(1)
        assertEquals(kst(2026, 12, 11, 21), WeatherRules.nearest(shortSlots, kst(2026, 12, 11, 23, 59))!!.time)
        assertEquals(kst(2026, 12, 11, 21), WeatherRules.nearest(shortSlots, kst(2026, 12, 12, 0, 0))!!.time)
        assertNull(WeatherRules.nearest(shortSlots, kst(2026, 12, 12, 0, 1)))
    }

    @Test fun outsideTheRangeHasNoSlot() {
        // 마지막 자정을 넘으면 범위 밖(그 자정 값이 30분 거리여도)
        assertNull(WeatherRules.nearest(slots, kst(2026, 12, 12, 0, 1)))
        assertNull(WeatherRules.nearest(slots, kst(2026, 12, 12, 0, 30)))
        assertNull(WeatherRules.nearest(slots, kst(2026, 12, 12, 12, 0)))
        assertNull(WeatherRules.nearest(slots, kst(2026, 12, 20, 9)))
        // 첫 예보 1시간 전까지는 첫 값, 그보다 이르면 범위 밖
        assertEquals(kst(2026, 12, 8, 15), WeatherRules.nearest(slots, kst(2026, 12, 8, 14, 0))!!.time)
        assertNull(WeatherRules.nearest(slots, kst(2026, 12, 8, 13, 59)))
        assertNull(WeatherRules.nearest(emptyList(), kst(2026, 12, 8, 16)))
    }

    @Test fun hourlyLastDayAlsoEndsAtMidnight() {
        val hourly = (0..23).map { slot(kst(2026, 12, 9, it)) }
        assertEquals(kst(2026, 12, 9, 23), WeatherRules.nearest(hourly, kst(2026, 12, 9, 23, 50))!!.time)
        assertNull(WeatherRules.nearest(hourly, kst(2026, 12, 10, 0, 1)))
    }

    @Test fun forecastTimeIsKoreanTime() {
        assertEquals(Instant.parse("2026-12-08T06:00:00Z"), WeatherRules.forecastTime("20261208", "1500"))
        assertEquals(Instant.parse("2026-12-10T15:00:00Z"), WeatherRules.forecastTime("20261211", "0000"))
        assertNull(WeatherRules.forecastTime("2026128", "1500"))
        assertNull(WeatherRules.forecastTime("20261208", "15:00"))
        assertNull(WeatherRules.forecastTime("20261308", "1500"))
    }

    // ---- 안내 판정 ----

    @Test fun precipitationWinsOverSky() {
        for (pty in 1..4) {
            for (sky in listOf(1, 3, 4)) assertEquals("pty=$pty sky=$sky", WeatherNotice.RAIN_OR_SNOW, WeatherRules.notice(slot(Instant.EPOCH, sky, pty)))
        }
        // 가이드에 없는 강수 코드도 "없음"이 아니면 비·눈이다.
        assertEquals(WeatherNotice.RAIN_OR_SNOW, WeatherRules.notice(slot(Instant.EPOCH, 1, 7)))
    }

    @Test fun overcastWithoutPrecipitationIsCloudy() {
        assertEquals(WeatherNotice.CLOUDY, WeatherRules.notice(slot(Instant.EPOCH, sky = 4, pty = 0)))
    }

    @Test fun clearAndPartlyCloudyHaveNoNotice() {
        assertEquals(WeatherNotice.NONE, WeatherRules.notice(slot(Instant.EPOCH, sky = 1, pty = 0)))
        assertEquals(WeatherNotice.NONE, WeatherRules.notice(slot(Instant.EPOCH, sky = 3, pty = 0)))
        assertEquals(WeatherNotice.NONE, WeatherRules.notice(null))
    }

    // ---- 볼 구간 고르기 ----

    private val departure = kst(2026, 12, 8, 9)

    private fun leg(mode: Mode, minutes: Long, start: LatLng?, ground: GroundLevel = GroundLevel.UNKNOWN) =
        Leg(mode, listOfNotNull(start, start?.let { LatLng(it.latitude + 0.01, it.longitude) }), Duration.ofMinutes(minutes), "출발", "도착", groundLevel = ground)

    private fun result(vararg legs: Pair<Leg, LegAdvice>) = TripResult(
        departure = departure, arrival = departure + Duration.ofHours(2), goal = SunGoal.AVOID, advice = TripAdvice.Mixed,
        legs = legs.mapIndexed { i, (leg, advice) -> LegResult(i, leg, advice, Duration.ZERO, Duration.ZERO) },
        shadeIfFollowed = Duration.ZERO, sunIfFollowed = Duration.ZERO, aheadSun = Duration.ZERO,
        leftSeatSun = Duration.ZERO, rightSeatSun = Duration.ZERO, sunPlacement = null,
        leftSpans = emptyList(), rightSpans = emptyList(), walkSpans = emptyList(), glare = emptyList(),
    )

    @Test fun targetsAreRidesWithSeatAdviceAtBoardingPointAndTime() {
        val a = LatLng(37.55, 126.97)
        val b = LatLng(37.50, 127.03)
        val c = LatLng(37.48, 127.05)
        val d = LatLng(37.46, 127.10)
        val r = result(
            leg(Mode.WALK, 5, LatLng(37.56, 126.97)) to LegAdvice.Walk,
            leg(Mode.BUS, 20, a) to LegAdvice.Sit(Side.LEFT),
            leg(Mode.SUBWAY, 10, LatLng(37.52, 127.0), GroundLevel.BELOW) to LegAdvice.Underground,
            leg(Mode.SUBWAY, 7, b, GroundLevel.ABOVE) to LegAdvice.NoDifference,
            leg(Mode.SUBWAY, 3, LatLng(37.49, 127.04)) to LegAdvice.UnknownGround,
            leg(Mode.BUS, 15, c) to LegAdvice.NoSun,
            leg(Mode.BUS, 15, d) to LegAdvice.Sit(Side.RIGHT, similarSides = true),
        )
        assertEquals(
            listOf(
                WeatherTarget(1, a, departure + Duration.ofMinutes(5)),
                WeatherTarget(3, b, departure + Duration.ofMinutes(35)),
                WeatherTarget(6, d, departure + Duration.ofMinutes(60)),
            ),
            WeatherRules.targets(r),
        )
    }

    @Test fun legWithoutPathIsSkipped() {
        val r = result(leg(Mode.CAR, 30, null) to LegAdvice.Sit(Side.LEFT))
        assertEquals(emptyList<WeatherTarget>(), WeatherRules.targets(r))
    }

    @Test fun noRidesNoTargets() {
        val r = result(leg(Mode.WALK, 10, LatLng(37.5, 127.0)) to LegAdvice.Walk, leg(Mode.BUS, 10, LatLng(37.5, 127.0)) to LegAdvice.NoSun)
        assertEquals(emptyList<WeatherTarget>(), WeatherRules.targets(r))
    }

    @Test fun tripWeatherListsOnlyNoticesAndLooksUpByLeg() {
        val w = TripWeather(listOf(LegWeather(1, WeatherNotice.NONE), LegWeather(3, WeatherNotice.CLOUDY), LegWeather(5, WeatherNotice.RAIN_OR_SNOW)))
        assertEquals(listOf(3, 5), w.notices.map { it.legIndex })
        assertEquals(WeatherNotice.CLOUDY, w.notice(3))
        assertEquals(WeatherNotice.NONE, w.notice(2))
        assertEquals(emptyList<LegWeather>(), TripWeather.EMPTY.notices)
    }
}
