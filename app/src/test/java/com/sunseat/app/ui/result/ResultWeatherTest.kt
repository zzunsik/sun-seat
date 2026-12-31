package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.R
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.LegWeather
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 자리 결과의 날씨 안내(#263, WTH-06~08): 흐림·비·일부 구간·섞임·안내 없음 화면, 출처 표시, 낭독, 늦게 붙어도 위가 밀리지 않음.
 * 판정 값(TripWeather)은 직접 만든다. 받는 흐름은 ResultViewModelTest와 WeatherFlowTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h1900dp-xxhdpi")
class ResultWeatherTest {
    @get:Rule val compose = createComposeRule()

    private val result: TripResult = ResultFixtures.advisor(90.0, 30.0)
        .advise(ResultFixtures.transitRoute, ResultFixtures.departure, SunGoal.AVOID)

    /** transitRoute의 자리 추천 구간은 0(지하철)과 2(버스)다. */
    private fun weather(first: WeatherNotice, second: WeatherNotice) = TripWeather(listOf(LegWeather(0, first), LegWeather(2, second)))

    private val context get() = RuntimeEnvironment.getApplication()

    private fun render(weather: TripWeather?, dark: Boolean = false, fontScale: Float = 1f, result: TripResult = this.result) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme(darkTheme = dark) {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result, weather), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) {
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    /** 위(결론 카드)를 찍고, 구간별 안내가 있으면 끝까지 내려 구간별 추천 묶음도 찍는다(`_legs`). */
    private fun weatherShot(name: String, weather: TripWeather, dark: Boolean, fontScale: Float = 1f) {
        compose.enableAccessibilityChecks()
        render(weather, dark, fontScale)
        val theme = if (dark) "dark" else "light"
        shot("result_weather_${name}_$theme")
        if (compose.onAllNodesWithTag("result_legs_weather_source").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(com.sunseat.app.ui.result.ResultBodyPaddingKey))
                .performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.ScrollBy) { it(0f, 100_000f) }
            compose.waitForIdle()
            shot("result_weather_${name}_legs_$theme")
        }
    }

    private val cloudy get() = weather(WeatherNotice.CLOUDY, WeatherNotice.CLOUDY)
    private val rain get() = weather(WeatherNotice.RAIN_OR_SNOW, WeatherNotice.RAIN_OR_SNOW)
    private val partial get() = weather(WeatherNotice.CLOUDY, WeatherNotice.NONE)

    @Test fun cloudyLight() = weatherShot("cloudy", cloudy, false)
    @Test fun cloudyDark() = weatherShot("cloudy", cloudy, true)
    @Test fun rainLight() = weatherShot("rain", rain, false)
    @Test fun rainDark() = weatherShot("rain", rain, true)
    @Test fun partialLight() = weatherShot("partial", partial, false)
    @Test fun partialDark() = weatherShot("partial", partial, true)
    @Test fun mixedLight() = weatherShot("mixed", weather(WeatherNotice.RAIN_OR_SNOW, WeatherNotice.CLOUDY), false)

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun cloudySmallLargeLight() = weatherShot("cloudy_small_large", cloudy, false, 1.5f)

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun cloudySmallLargeDark() = weatherShot("cloudy_small_large", cloudy, true, 1.5f)

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun partialSmallLargeLight() = weatherShot("partial_small_large", partial, false, 1.5f)

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun partialSmallLargeDark() = weatherShot("partial_small_large", partial, true, 1.5f)

    // 안내 없음(받지 못함 포함)은 날씨 안내 전 기준 이미지와 같다.
    @Test fun noneMatchesBaselineLight() {
        render(TripWeather.EMPTY)
        compose.onAllNodesWithTag("result_weather_notice").assertCountEquals(0)
        compose.onRoot().captureRoboImage("src/test/screenshots/result_transit_full_light.png")
    }

    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    @Test fun noneMatchesBaselineDark() {
        render(weather(WeatherNotice.NONE, WeatherNotice.NONE), dark = true)
        compose.onRoot().captureRoboImage("src/test/screenshots/result_transit_dark.png")
    }

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun noneMatchesBaselineSmallLarge() {
        render(TripWeather.EMPTY, fontScale = 1.5f)
        compose.onRoot().captureRoboImage("src/test/screenshots/result_tiles_small_large_light.png")
    }

    @Test fun summaryAndSourceAreReadTogether() {
        render(cloudy)
        val text = compose.onNodeWithTag("result_weather_notice", useUnmergedTree = false).fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(" ") { it.text }
        assertTrue(text, text.contains(context.getString(R.string.result_weather_cloudy)))
        assertTrue(text, text.contains(context.getString(R.string.result_weather_source)))
    }

    @Test fun legLinesOnlyForNoticedLegsAndSourceOnce() {
        render(partial)
        compose.onAllNodesWithTag("result_leg_weather_0").assertCountEquals(1)
        compose.onAllNodesWithTag("result_leg_weather_2").assertCountEquals(0)
        compose.onAllNodesWithTag("result_legs_weather_source").assertCountEquals(1)
    }

    @Test fun singleRecommendedLegDoesNotRepeatInLegs() {
        val single = ResultFixtures.advisor(90.0, 30.0).advise(Route(listOf(ResultFixtures.transitRoute.legs.first())), ResultFixtures.departure, SunGoal.AVOID)
        render(TripWeather(listOf(LegWeather(0, WeatherNotice.CLOUDY))), result = single)
        compose.onAllNodesWithTag("result_weather_notice").assertCountEquals(1)
        compose.onAllNodesWithTag("result_leg_weather_0").assertCountEquals(0)
        compose.onAllNodesWithTag("result_legs_weather_source").assertCountEquals(0)
    }

    @Test fun noSunResultShowsNothing() {
        val night = ResultFixtures.advisor(90.0, -15.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, SunGoal.AVOID)
        render(cloudy, result = night)
        compose.onAllNodesWithTag("result_weather_notice").assertCountEquals(0)
        compose.onAllNodesWithTag("result_leg_weather_0").assertCountEquals(0)
        compose.onAllNodesWithTag("result_legs_weather_source").assertCountEquals(0)
    }

    /** 예보가 늦게 와도 결론 문장과 숫자 타일 자리는 그대로다(WTH-10). */
    @Test fun lateNoticeDoesNotMoveHeadlineOrTiles() {
        var weather by mutableStateOf<TripWeather?>(null)
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result, weather), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        compose.waitForIdle()
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        val shade = bounds("result_shade_tile")
        val sun = bounds("result_sun_tile")
        compose.onAllNodesWithTag("result_weather_notice").assertCountEquals(0)
        weather = rain
        compose.waitForIdle()
        compose.onAllNodesWithTag("result_weather_notice").assertCountEquals(1)
        assertEquals(shade, bounds("result_shade_tile"))
        assertEquals(sun, bounds("result_sun_tile"))
        assertTrue(bounds("result_weather_notice").top >= sun.bottom)
    }

    @Test fun summaryWording() {
        assertEquals(R.string.result_weather_cloudy, weatherSummaryRes(result, cloudy))
        assertEquals(R.string.result_weather_rain, weatherSummaryRes(result, rain))
        assertEquals(R.string.result_weather_summary_cloudy_some, weatherSummaryRes(result, partial))
        assertEquals(R.string.result_weather_summary_rain_some, weatherSummaryRes(result, weather(WeatherNotice.NONE, WeatherNotice.RAIN_OR_SNOW)))
        assertEquals(R.string.result_weather_summary_mixed, weatherSummaryRes(result, weather(WeatherNotice.CLOUDY, WeatherNotice.RAIN_OR_SNOW)))
        assertNull(weatherSummaryRes(result, weather(WeatherNotice.NONE, WeatherNotice.NONE)))
        assertNull(weatherSummaryRes(result, TripWeather.EMPTY))
        // 한 구간만 판정이 있고(다른 구간은 예보를 못 봄) 그 구간만 흐림이면 "일부 구간"이다.
        assertEquals(R.string.result_weather_summary_cloudy_some, weatherSummaryRes(result, TripWeather(listOf(LegWeather(0, WeatherNotice.CLOUDY)))))
    }
}
