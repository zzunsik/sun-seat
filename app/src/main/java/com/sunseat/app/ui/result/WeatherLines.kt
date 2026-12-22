package com.sunseat.app.ui.result

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import com.sunseat.app.R
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.bodyByWords
import com.sunseat.app.ui.theme.headingByWords

/*
 * 자리 결과의 날씨 안내(#263, 요구사항 WTH-06~08). 문구 규칙은 docs/DESIGN.md 10장 "날씨 안내", 배치는 12.4.
 * 안내는 추천을 바꾸지 않는 덧붙임이다. 결론 문장·숫자 타일은 예보와 상관없이 같다(WTH-01·06).
 * 공유 카드·공유 글(#264)도 같은 문구를 쓰도록 문구 고르기는 Context·Compose 없이 리소스 id만 돌려준다.
 */

/**
 * 자리 추천이 나오는 탑승 구간 수. 도보·지하·지상 미확인·해 없음 구간은 빠진다. "일부 구간" 판단의 분모다.
 * 경로 좌표가 없거나 예보 격자 밖이라 예보를 못 본 구간도 세고, 그 구간은 안내 없음으로 본다(DESIGN 10.1).
 */
internal fun TripResult.weatherLegCount(): Int = legs.count { it.advice is LegAdvice.Sit || it.advice == LegAdvice.NoDifference }

/** 구간 하나의 안내 문구. 안내가 없으면 null. */
@StringRes
internal fun WeatherNotice.lineRes(): Int? = when (this) {
    WeatherNotice.RAIN_OR_SNOW -> R.string.result_weather_rain
    WeatherNotice.CLOUDY -> R.string.result_weather_cloudy
    WeatherNotice.NONE -> null
}

@DrawableRes
private fun WeatherNotice.iconRes(): Int = if (this == WeatherNotice.RAIN_OR_SNOW) R.drawable.ic_ms_rainy else R.drawable.ic_ms_cloud

/**
 * 결론 카드의 요약 한 줄(WTH-06). 안내할 구간이 없거나 해 없음 결과면 null(아무것도 띄우지 않는다).
 * - 자리 추천 구간이 모두 같은 안내: 그 안내 문구 그대로("흐림 예보예요. …").
 * - 일부 구간만 같은 종류의 안내: "일부 구간에 흐림 예보가 있어요. 그 구간은 …".
 * - 비·눈과 흐림이 섞임(일부든 전부든): "구간에 따라 비나 눈, 흐림 예보가 있어요. …".
 */
@StringRes
internal fun weatherSummaryRes(result: TripResult, weather: TripWeather): Int? {
    if (result.advice == TripAdvice.NoSun) return null
    val kinds = weather.notices.map { it.notice }.distinct()
    if (kinds.isEmpty()) return null
    if (kinds.size > 1) return R.string.result_weather_summary_mixed
    val kind = kinds.single()
    val everyLeg = weather.notices.size >= result.weatherLegCount()
    return when {
        everyLeg -> kind.lineRes()
        kind == WeatherNotice.RAIN_OR_SNOW -> R.string.result_weather_summary_rain_some
        else -> R.string.result_weather_summary_cloudy_some
    }
}

/** 요약 줄의 아이콘을 고를 안내 종류: 비·눈이 하나라도 있으면 비·눈. */
private fun TripWeather.leadingKind(): WeatherNotice =
    if (notices.any { it.notice == WeatherNotice.RAIN_OR_SNOW }) WeatherNotice.RAIN_OR_SNOW else WeatherNotice.CLOUDY

/** 구간별 추천에 구간마다 안내를 띄우는지. 자리 추천 구간이 하나뿐이면 결론 카드 요약과 같으니 되풀이하지 않는다. */
internal fun showLegWeather(result: TripResult, weather: TripWeather?): Boolean =
    weather != null && result.advice != TripAdvice.NoSun && result.weatherLegCount() > 1 && weather.notices.isNotEmpty()

/**
 * 결론 카드의 날씨 안내 줄: 아이콘 + 요약 문구 + "출처: 기상청"(WTH-08). 색이 아니라 글로 뜻을 전하고,
 * 낭독은 문구와 출처를 한 덩어리로 읽는다(아이콘은 꾸밈이라 읽지 않는다).
 * [balanced]: 공유 카드(#264)는 폭이 고정이라 기본 글자에서도 두 줄이 되므로 균형 줄바꿈으로 마지막 어절만 남는 꼬리 줄을 피한다.
 * 결과 화면은 문단 줄바꿈 그대로다.
 */
@Composable
internal fun WeatherSummaryLine(result: TripResult, weather: TripWeather, modifier: Modifier = Modifier, balanced: Boolean = false) {
    val res = weatherSummaryRes(result, weather) ?: return
    val scheme = SunSeatTheme.scheme
    Row(
        modifier.fillMaxWidth().testTag("result_weather_notice").semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Icon(painterResource(weather.leadingKind().iconRes()), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(Sizes.iconMedium))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            val style = MaterialTheme.typography.bodyMedium
            WordText(stringResource(res), style = if (balanced) style.headingByWords() else style.bodyByWords(), color = scheme.onSurface)
            WeatherSource()
        }
    }
}

/** 구간별 추천의 구간 안내 한 줄(구간 설명 글과 같은 약한 색). 출처는 구간별 추천 묶음 끝에 구분선 아래 한 번 둔다([WeatherSource]). */
@Composable
internal fun LegWeatherLine(notice: WeatherNotice, legIndex: Int) {
    val res = notice.lineRes() ?: return
    val scheme = SunSeatTheme.scheme
    Row(
        Modifier.fillMaxWidth().testTag("result_leg_weather_$legIndex").semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(painterResource(notice.iconRes()), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(Sizes.iconSmall))
        WordText(stringResource(res), style = MaterialTheme.typography.bodySmall.bodyByWords(), color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

/** "출처: 기상청"(WTH-08). */
@Composable
internal fun WeatherSource(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.result_weather_source),
        style = MaterialTheme.typography.labelSmall,
        color = SunSeatTheme.scheme.onSurfaceVariant,
        modifier = modifier,
    )
}
