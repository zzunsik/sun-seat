package com.sunseat.app.domain.weather

import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.TripResult
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 단기예보의 날짜·시각은 모두 한국 시각이다. 기기 시간대에 기대지 않는다. */
val KMA_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd")
private val TIME_FORMAT = DateTimeFormatter.ofPattern("HHmm")

/**
 * 단기예보 발표분(`base_date`·`base_time`). 하루 8번(02·05·08·11·14·17·20·23시, 한국 시각) 발표하고
 * 발표 [AVAILABLE_AFTER] 뒤부터 받을 수 있다.
 */
data class ForecastBase(val date: LocalDate, val hour: Int) {
    init {
        require(hour in BASE_HOURS) { "발표 시각이 아님: $hour" }
    }

    /** 게이트웨이에 보내는 `base_date`(8자리). */
    val baseDate: String get() = date.format(DATE_FORMAT)

    /** 게이트웨이에 보내는 `base_time`(4자리). */
    val baseTime: String get() = LocalTime.of(hour, 0).format(TIME_FORMAT)

    companion object {
        val BASE_HOURS: List<Int> = listOf(2, 5, 8, 11, 14, 17, 20, 23)
        val AVAILABLE_AFTER: Duration = Duration.ofMinutes(10)

        /** [now]에 받을 수 있는 가장 최근 발표분. 00:00~02:09는 전날 23시 발표분이다. */
        fun latestAt(now: Instant): ForecastBase {
            val local = now.minus(AVAILABLE_AFTER).atZone(KMA_ZONE).toLocalDateTime()
            val hour = BASE_HOURS.lastOrNull { it <= local.hour }
                ?: return ForecastBase(local.toLocalDate().minusDays(1), BASE_HOURS.last())
            return ForecastBase(local.toLocalDate(), hour)
        }
    }
}

/** 예보 시각 하나의 하늘 상태(`SKY`)와 강수 형태(`PTY`). 둘 다 있는 시각만 만든다. */
data class ForecastSlot(val time: Instant, val sky: Int, val pty: Int)

/** 구간 하나의 날씨 안내(요구사항 WTH-03). */
enum class WeatherNotice {
    /** 강수 형태가 "없음"(`PTY` 0)이 아니다. */
    RAIN_OR_SNOW,

    /** 강수가 없고 하늘 상태가 흐림(`SKY` 4)이다. */
    CLOUDY,

    /** 맑음·구름많음, 예보 범위 밖, 예보를 받지 못함. 아무것도 띄우지 않는다. */
    NONE,
}

object WeatherRules {
    /** 강수 형태 "없음". 그 밖(1 비, 2 비/눈, 3 눈, 4 소나기)은 모두 비·눈 안내다. */
    const val PTY_NONE = 0

    /** 하늘 상태 "흐림". 1 맑음·3 구름많음은 안내하지 않는다. */
    const val SKY_OVERCAST = 4

    /** 첫 예보 시각보다 이만큼까지 이른 승차 시각은 첫 예보 시각 값을 쓴다(발표 직후 첫 예보는 다음 정시다). */
    val BEFORE_FIRST_TOLERANCE: Duration = Duration.ofHours(1)

    /** 예보의 날짜·시각 문자열(`fcstDate` 8자리, `fcstTime` 4자리)을 시각으로 바꾼다. 형식이 다르면 null. */
    fun forecastTime(fcstDate: String, fcstTime: String): Instant? = try {
        LocalDateTime.of(LocalDate.parse(fcstDate, DATE_FORMAT), LocalTime.parse(fcstTime, TIME_FORMAT))
            .atZone(KMA_ZONE).toInstant()
    } catch (_: java.time.format.DateTimeParseException) {
        null
    }

    /**
     * [slots] 가운데 [boarding]과 가장 가까운 시각의 값(WTH-05). 같은 거리면 이른 시각을 쓴다.
     * 승차 시각이 예보 범위를 벗어나면 null이다. 범위는 첫 예보 시각 [BEFORE_FIRST_TOLERANCE] 전부터
     * 마지막 예보 시각 이후 첫 자정(마지막 예보가 00:00이면 그 시각)까지이고, 그 자정도 넣는다(WTH-05 "3~4일 뒤 자정").
     * 마지막 날은 3시간 간격(…, 18, 21시, 다음 날 00시)일 수 있어 간격 사이 승차 시각도 가까운 값을 쓴다.
     */
    fun nearest(slots: List<ForecastSlot>, boarding: Instant): ForecastSlot? {
        if (slots.isEmpty()) return null
        val sorted = slots.sortedBy { it.time }
        val first = sorted.first().time
        val last = sorted.last().time.atZone(KMA_ZONE)
        val end = if (last.toLocalTime() == LocalTime.MIDNIGHT) last.toInstant()
        else last.toLocalDate().plusDays(1).atStartOfDay(KMA_ZONE).toInstant()
        if (boarding < first - BEFORE_FIRST_TOLERANCE || boarding > end) return null
        return sorted.minBy { Duration.between(it.time, boarding).abs() }
    }

    /** 안내 판정(WTH-03). 예보 값이 없으면 안내 없음. */
    fun notice(slot: ForecastSlot?): WeatherNotice = when {
        slot == null -> WeatherNotice.NONE
        slot.pty != PTY_NONE -> WeatherNotice.RAIN_OR_SNOW
        slot.sky == SKY_OVERCAST -> WeatherNotice.CLOUDY
        else -> WeatherNotice.NONE
    }

    /**
     * 예보를 볼 구간(WTH-04): 자리 추천이 나오는 탑승 구간마다 승차 지점과 승차 시각.
     * 추천 결과가 이미 판정한 구간 결론([LegAdvice])을 그대로 쓴다. 도보·지하·지상 여부 미확인 구간과
     * 해가 없는 구간([LegAdvice.NoSun], 해가 진 뒤 등)은 뺀다. 승차 시각은 고른 출발 시각에 앞 구간 소요시간을 더한
     * 값으로, 추천 계산(`ExposureAnalyzer`)과 같은 기준이다. 경로 좌표가 없는 구간은 지점을 알 수 없어 뺀다.
     */
    fun targets(result: TripResult): List<WeatherTarget> {
        var start = result.departure
        return result.legs.mapNotNull { leg ->
            val boarding = start
            start += leg.leg.duration
            val rides = leg.advice is LegAdvice.Sit || leg.advice == LegAdvice.NoDifference
            val point = leg.leg.path.firstOrNull()
            if (rides && point != null) WeatherTarget(leg.index, point, boarding) else null
        }
    }
}

/** 예보를 볼 구간 하나. [legIndex]는 `LegResult.index`다. */
data class WeatherTarget(val legIndex: Int, val point: LatLng, val boardingTime: Instant) {
    val grid: KmaGrid by lazy { KmaGrid.of(point) }
}

/** 구간 하나의 판정. [legIndex]는 `LegResult.index`다. */
data class LegWeather(val legIndex: Int, val notice: WeatherNotice)

/**
 * 경로 하나의 날씨 판정. 예보를 본 구간마다 한 줄씩, 경로 순서대로 둔다. 볼 구간이 아니면 들어 있지 않다.
 * 결론 카드 요약 한 줄과 구간별 한 줄(WTH-06)의 문구는 화면에서 정한다.
 */
data class TripWeather(val legs: List<LegWeather>) {
    /** 안내할 구간(비·눈 또는 흐림)만. 비었으면 아무것도 띄우지 않는다. */
    val notices: List<LegWeather> get() = legs.filter { it.notice != WeatherNotice.NONE }

    fun notice(legIndex: Int): WeatherNotice = legs.firstOrNull { it.legIndex == legIndex }?.notice ?: WeatherNotice.NONE

    companion object {
        val EMPTY = TripWeather(emptyList())
    }
}
