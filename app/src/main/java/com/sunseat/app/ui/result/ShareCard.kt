package com.sunseat.app.ui.result

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.LineBreak
import com.sunseat.app.R
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.ui.components.Exposure
import com.sunseat.app.ui.components.ExposurePill
import com.sunseat.app.ui.components.SectionCard
import com.sunseat.app.ui.formatDuration
import com.sunseat.app.ui.icons.SunSeatIcons
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 공유 카드 날짜·시각: 공유 글(`shareText`)의 출발 시각과 같은 형식. */
private val ShareTimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("M/d HH:mm")

/**
 * 결론 문장·장소 이름은 어절(띄어쓰기) 사이에서만 줄을 바꾼다. 글자 단위로 끊으면 "왼 / 쪽에"처럼 낱말이 갈린다(#223 디자인 리뷰).
 * `LineBreak.WordBreak.Phrase`는 한국어에서 어절을 지키지 않아, 어절 안 글자 사이에 단어 결합 문자(U+2060)를 넣는다.
 * 한 어절이 줄보다 길면 텍스트 엔진이 어절 안에서라도 끊으므로 잘리지 않는다. 카드는 낭독 트리에 들어가지 않는다.
 */
internal fun keepWords(text: String): String =
    text.split(' ').joinToString(" ") { word -> word.codePoints().toArray().joinToString("\u2060") { String(Character.toChars(it)) } }

/** 수단·노선 요약에 이름을 적는 탑승 수. 넘치면 "외 N구간"으로 줄인다. */
private const val MAX_RIDES = 3

/**
 * 공유 이미지 카드(#223). 결과 맨 위의 결론 문장과 그늘·햇빛 숫자 타일을 받는 사람이 메신저에서 바로 읽게 한 장으로 그린다.
 * - 결과 화면 토큰을 그대로 쓴다(결론 카드 = [SectionCard], 숫자 타일 = [ExposureTiles]). 받는 쪽 테마와 무관하게 밝은 화면 하나로만 그린다.
 * - 지도·좌표·현재 위치는 넣지 않는다. 장소 이름은 공유 글과 같은 범위(출발·도착 이름)만 넣는다.
 * - 폭은 [Sizes.shareCard]로 고정하고 높이는 내용을 따른다. 긴 장소 이름·큰 글자는 말줄임 없이 줄바꿈해 카드가 길어진다.
 * - [weather]: 공유를 누른 순간의 날씨 판정(#264, WTH-07·08). 결과 화면과 같은 요약 한 줄과 "출처: 기상청"을 결론 카드 맨 아래에 둔다.
 *   null(받는 중)이거나 안내할 구간이 없으면 아무것도 더하지 않아 #223 카드와 같다. 공유 글([shareText])과 같은 값을 받는다.
 * docs/DESIGN.md 12.4 "공유 카드"
 */
@Composable
internal fun ShareCard(request: TripRequest, result: TripResult, zone: ZoneId, modifier: Modifier = Modifier, weather: TripWeather? = null) {
    SunSeatTheme(darkTheme = false) {
        val scheme = SunSeatTheme.scheme
        val context = LocalContext.current
        Surface(modifier.width(Sizes.shareCard).testTag("share_card"), color = scheme.surface, contentColor = scheme.onSurface) {
            Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.l)) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(
                        keepWords(stringResource(R.string.share_card_route, oneLine(request.origin.name), oneLine(request.destination.name))),
                        style = MaterialTheme.typography.titleMedium.copy(lineBreak = LineBreak.Heading),
                        color = scheme.onSurface,
                    )
                    Text(
                        stringResource(R.string.share_card_departure, result.departure.atZone(zone).format(ShareTimeFormat)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant,
                    )
                    rideSummary(context, request, result).takeIf { it.isNotBlank() }?.let {
                        Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                }
                SectionCard {
                    val hasAdvice = result.advice is TripAdvice.Sit || result.advice == TripAdvice.Mixed
                    if (hasAdvice) {
                        Text(
                            stringResource(if (result.goal == SunGoal.AVOID) R.string.result_label_avoid else R.string.result_label_seek),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    val (res, arg) = headlineRes(context, request, result)
                    Text(
                        keepWords(if (arg != null) stringResource(res, arg) else stringResource(res)),
                        style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading),
                        color = scheme.onSurface,
                    )
                    if (result.advice == TripAdvice.NoSun) {
                        Text(stringResource(if (result.onlyExcludedRides()) R.string.result_no_outdoor_detail else R.string.result_no_sun_detail), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    }
                    if (result.advice == TripAdvice.Mixed) {
                        Text(mixedSummary(result), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                    }
                    if (hasAdvice) {
                        Text(stringResource(R.string.result_if_followed), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                        ExposureTiles(
                            shade = formatDuration(result.shadeIfFollowed, zeroOk = true),
                            sun = formatDuration(result.sunIfFollowed, zeroOk = true),
                        )
                    }
                    if (result.advice != TripAdvice.NoSun && !result.aheadSun.isZero) {
                        ExposurePill(Exposure.Sun, stringResource(R.string.result_ahead_sun, formatDuration(result.aheadSun)))
                    }
                    // #264: 결과 화면 결론 카드와 같은 자리(숫자 타일·앞유리 알약 아래)에 같은 줄을 그대로 쓴다. 안내가 없으면 그리지 않는다.
                    if (weather != null) WeatherSummaryLine(result, weather, balanced = true)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    Icon(SunSeatIcons.Sun, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(Sizes.iconSmall))
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun oneLine(value: String) = value.replace(Regex("\\s+"), " ").trim()

/**
 * 공유 카드의 수단·노선 한 줄. 자가용·택시는 수단 이름만, 대중교통은 걷기를 빼고 탄 차례대로 "지하철 2호선 → 버스 472".
 * 계산용으로 나눈 역 구간(같은 탑승, #92)은 하나로 묶는다. 이름은 [MAX_RIDES]개까지 적고 나머지는 "외 N구간".
 */
internal fun rideSummary(context: Context, request: TripRequest, result: TripResult): String {
    when (request.mode) {
        TravelMode.CAR -> return context.getString(R.string.common_car)
        TravelMode.TAXI -> return context.getString(R.string.common_taxi)
        TravelMode.TRANSIT -> Unit
    }
    data class Ride(val mode: Mode, val line: String, val step: Int?)
    val rides = mutableListOf<Ride>()
    result.legs.map { it.leg }.filter { it.mode != Mode.WALK }.forEach { leg ->
        val ride = Ride(leg.mode, oneLine(leg.lineName.orEmpty()), leg.transitStepIndex)
        val last = rides.lastOrNull()
        val sameBoarding = last != null && last.mode == ride.mode && last.line == ride.line &&
            (ride.step == null || last.step == ride.step)
        if (!sameBoarding) rides += ride
    }
    val labels = rides.map { ride ->
        val mode = context.getString(when (ride.mode) {
            Mode.BUS -> R.string.common_bus
            Mode.SUBWAY -> R.string.common_subway
            Mode.CAR, Mode.WALK -> R.string.common_car
        })
        listOf(mode, ride.line).filter { it.isNotBlank() }.joinToString(" ")
    }
    val shown = labels.take(MAX_RIDES).joinToString(" → ")
    return if (labels.size > MAX_RIDES) "$shown " + context.getString(R.string.share_more, labels.size - MAX_RIDES) else shown
}
