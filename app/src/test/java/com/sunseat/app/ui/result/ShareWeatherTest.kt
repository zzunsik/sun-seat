package com.sunseat.app.ui.result

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.R
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.LegWeather
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import com.sunseat.app.ui.result.ResultFixtures.advisor
import com.sunseat.app.ui.result.ResultFixtures.departure
import com.sunseat.app.ui.result.ResultFixtures.zone
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 공유 카드·공유 글의 날씨 안내(#264, WTH-07·08): 결과 화면과 같은 요약 한 줄과 "출처: 기상청".
 * 받는 중(null)·안내 없음·해 없음이면 카드와 글이 #223 그대로인지, 카드와 글이 같은 값(공유 시점 스냅숏)을 쓰는지 본다.
 * 판정 값(TripWeather)은 직접 만든다. 받는 흐름은 ResultViewModelTest·WeatherFlowTest가 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h1900dp-xxhdpi")
class ShareWeatherTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val transit: TripResult = advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, departure, SunGoal.AVOID)

    /** transitRoute의 자리 추천 구간은 0(지하철)과 2(버스)다. */
    private fun transitWeather(first: WeatherNotice, second: WeatherNotice) = TripWeather(listOf(LegWeather(0, first), LegWeather(2, second)))

    private val rain get() = transitWeather(WeatherNotice.RAIN_OR_SNOW, WeatherNotice.RAIN_OR_SNOW)
    private val mixed get() = transitWeather(WeatherNotice.RAIN_OR_SNOW, WeatherNotice.CLOUDY)

    /** 결과의 자리 추천 구간 모두에 같은 안내. */
    private fun everyLeg(result: TripResult, notice: WeatherNotice) =
        TripWeather(result.legs.filter { it.advice is LegAdvice.Sit || it.advice == LegAdvice.NoDifference }.map { LegWeather(it.index, notice) })

    private val longRequest = ResultFixtures.transitRequest.copy(
        origin = NamedPlace("가상구 예시동 아주 긴 이름의 국립 예시 종합 문화 예술 회관 남쪽 정문", ResultFixtures.transitRequest.origin.location),
        destination = NamedPlace("예시시 가상로 123번길 예시 대학교 병원 장례식장 별관 주차장 입구", ResultFixtures.transitRequest.destination.location),
    )

    /** 카드를 그린다. 돌려준 상태를 바꾸면 같은 화면에서 날씨만 바꿔 다시 그린다(setContent는 테스트마다 한 번). */
    private fun render(request: TripRequest, result: TripResult, weather: TripWeather?, fontScale: Float = 1f): MutableState<TripWeather?> {
        val state = mutableStateOf(weather)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                SunSeatTheme(darkTheme = false) { Box { ShareCard(request, result, zone, weather = state.value) } }
            }
        }
        compose.waitForIdle()
        return state
    }

    private fun shot(name: String) = compose.onNodeWithTag("share_card").captureRoboImage("src/test/screenshots/$name.png")

    private fun string(res: Int) = context.getString(res)

    /** 카드 안 모든 글이 말줄임·넘침 없이 다 그려졌고 카드 안에 든다(ShareCardTest와 같은 검사). */
    private fun assertNothingClipped() {
        val card = compose.onNodeWithTag("share_card").fetchSemanticsNode().boundsInRoot
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        val nodes = texts.fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.indices.forEach { i ->
            val node = texts[i]
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val label = node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
            assertTrue("inside card: $label", bounds.left >= card.left && bounds.right <= card.right && bounds.bottom <= card.bottom)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            layouts.forEach { layout ->
                assertFalse("no hidden lines: $label", layout.multiParagraph.didExceedMaxLines)
                (0 until layout.lineCount).forEach { line ->
                    assertFalse("no ellipsis: $label", layout.isLineEllipsized(line))
                    assertTrue("line within width: $label", layout.getLineLeft(line) >= 0f && layout.getLineRight(line) <= layout.size.width)
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    // ---- 카드 ----

    /** 안내 있음: 결론 카드 맨 아래(숫자 타일 아래)에 결과 화면과 같은 요약 한 줄 + 출처. */
    @Test fun rainCardAddsSummaryAndSourceUnderTiles() {
        render(ResultFixtures.transitRequest, transit, rain)
        compose.onNodeWithText(string(R.string.result_weather_rain), useUnmergedTree = true).assertExists()
        compose.onNodeWithText(string(R.string.result_weather_source), useUnmergedTree = true).assertExists()
        // 구간별 안내는 카드에 넣지 않는다.
        compose.onAllNodesWithTag("result_leg_weather_0", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("result_legs_weather_source", useUnmergedTree = true).assertCountEquals(0)
        assertTrue(bounds("result_weather_notice").top >= bounds("result_sun_tile").bottom)
        assertTrue(bounds("result_weather_notice").top >= bounds("result_shade_tile").bottom)
        assertNothingClipped()
        shot("share_card_weather_rain")
    }

    /** 자가용 앞유리 햇빛 알약이 있으면 결과 화면처럼 그 아래에 둔다. */
    @Test fun cloudyCarCardPutsSummaryBelowAheadSunPill() {
        val car = advisor(10.0, 10.0).advise(ResultFixtures.carRoute, departure, SunGoal.AVOID)
        assertFalse(car.aheadSun.isZero)
        render(ResultFixtures.carRequest, car, everyLeg(car, WeatherNotice.CLOUDY))
        val pill = compose.onNodeWithText("앞유리", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText(string(R.string.result_weather_cloudy), useUnmergedTree = true).assertExists()
        assertTrue(bounds("result_weather_notice").top >= pill.bottom)
        assertNothingClipped()
        shot("share_card_weather_car_cloudy")
    }

    /** 큰 글자(2배) + 긴 장소 이름 + 가장 긴 요약(섞임): 잘리거나 넘치지 않고 카드가 길어진다. */
    @Test fun mixedSummaryAtHugeTextIsNotClipped() {
        render(longRequest, transit, mixed, fontScale = 2f)
        compose.onNodeWithText(string(R.string.result_weather_summary_mixed), useUnmergedTree = true).assertExists()
        compose.onNodeWithText(string(R.string.result_weather_source), useUnmergedTree = true).assertExists()
        assertNothingClipped()
        shot("share_card_weather_mixed_huge")
    }

    @Test fun partialSummaryAtLargeTextIsNotClipped() {
        render(ResultFixtures.transitRequest, transit, transitWeather(WeatherNotice.CLOUDY, WeatherNotice.NONE), fontScale = 1.5f)
        compose.onNodeWithText(string(R.string.result_weather_summary_cloudy_some), useUnmergedTree = true).assertExists()
        assertNothingClipped()
        shot("share_card_weather_partial_large")
    }

    /**
     * 안내 없음: 받는 중(null)·안내 없음(EMPTY)·안내할 구간 없음(NONE만)은 #223 카드와 픽셀까지 같다.
     * 기준 이미지도 #223의 `share_card_transit.png`와 같은 파일로 비교한다.
     */
    @Test fun noNoticeCardIsUnchanged() {
        val state = render(ResultFixtures.transitRequest, transit, null)
        fun pixels(weather: TripWeather?): List<Int> {
            state.value = weather
            compose.waitForIdle()
            compose.onAllNodesWithTag("result_weather_notice", useUnmergedTree = true).assertCountEquals(0)
            compose.onAllNodesWithText(string(R.string.result_weather_source), useUnmergedTree = true).assertCountEquals(0)
            val map = compose.onNodeWithTag("share_card").captureToImage().toPixelMap()
            return List(map.width * map.height) { map[it % map.width, it / map.width].hashCode() } + map.width + map.height
        }
        val before = pixels(null)
        assertEquals(before, pixels(TripWeather.EMPTY))
        assertEquals(before, pixels(transitWeather(WeatherNotice.NONE, WeatherNotice.NONE)))
        shot("share_card_transit")
    }

    /** 해 없음 결과에는 예보가 있어도 안내를 넣지 않는다(결과 화면과 같은 규칙). */
    @Test fun noSunCardIgnoresWeather() {
        val night = advisor(90.0, -15.0).advise(ResultFixtures.transitRoute, departure, SunGoal.AVOID)
        render(ResultFixtures.transitRequest, night, rain)
        compose.onAllNodesWithTag("result_weather_notice", useUnmergedTree = true).assertCountEquals(0)
        shot("share_card_no_sun")
    }

    // ---- 글 ----

    /** 안내 있음: 서명 바로 앞에 요약 한 줄, 그다음 줄에 출처. 나머지 줄은 안내 없을 때와 같다. */
    @Test fun rainTextPutsSummaryAndSourceOnOwnLinesBeforeSignature() {
        val plain = shareText(context, ResultFixtures.transitRequest, transit, zone).lines()
        val lines = shareText(context, ResultFixtures.transitRequest, transit, zone, rain).lines()
        assertEquals(plain.size + 2, lines.size)
        assertEquals(string(R.string.result_weather_rain), lines[lines.size - 3])
        assertEquals(string(R.string.result_weather_source), lines[lines.size - 2])
        assertEquals(plain.last(), lines.last())
        assertEquals(plain.dropLast(1), lines.dropLast(3))
    }

    @Test fun textUsesSameSummaryAsResultScreen() {
        listOf(
            rain to R.string.result_weather_rain,
            mixed to R.string.result_weather_summary_mixed,
            transitWeather(WeatherNotice.NONE, WeatherNotice.RAIN_OR_SNOW) to R.string.result_weather_summary_rain_some,
        ).forEach { (weather, res) ->
            assertEquals(res, weatherSummaryRes(transit, weather))
            assertTrue(shareText(context, ResultFixtures.transitRequest, transit, zone, weather).lines().contains(string(res)))
        }
    }

    /** 안내 없음: 받는 중(null)·EMPTY·NONE만·해 없음이면 글자 하나 다르지 않다. */
    @Test fun noNoticeTextIsUnchanged() {
        val plain = shareText(context, ResultFixtures.transitRequest, transit, zone)
        listOf(null, TripWeather.EMPTY, transitWeather(WeatherNotice.NONE, WeatherNotice.NONE)).forEach { weather ->
            assertEquals(plain, shareText(context, ResultFixtures.transitRequest, transit, zone, weather))
        }
        val night = advisor(90.0, -15.0).advise(ResultFixtures.transitRoute, departure, SunGoal.AVOID)
        assertEquals(shareText(context, ResultFixtures.transitRequest, night, zone), shareText(context, ResultFixtures.transitRequest, night, zone, rain))
        assertFalse(plain.contains(string(R.string.result_weather_source)))
    }

    // ---- 공유 시점 스냅숏 ----

    /** 받는 중에 누르면 날씨 없이 잡히고, 카드와 글 모두 안내가 없다. 받은 뒤 누르면 둘 다 같은 안내를 담는다. */
    @Test fun snapshotKeepsCardAndTextInStep() {
        assertNull(ShareSnapshot.of(ResultUiState(SunGoal.AVOID, departure, result = null, weather = rain)))
        val loading = ShareSnapshot.of(ResultUiState(SunGoal.AVOID, departure, transit, weather = null))!!
        val received = ShareSnapshot.of(ResultUiState(SunGoal.AVOID, departure, transit, weather = rain))!!
        assertNull(loading.weather)
        assertEquals(rain, received.weather)

        val state = render(ResultFixtures.transitRequest, transit, null)
        fun cardHasNotice(snapshot: ShareSnapshot): Boolean {
            state.value = snapshot.weather
            compose.waitForIdle()
            return compose.onAllNodesWithTag("result_weather_notice", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
        fun textHasNotice(snapshot: ShareSnapshot) =
            shareText(context, ResultFixtures.transitRequest, snapshot.result, zone, snapshot.weather).contains(string(R.string.result_weather_source))
        assertFalse(cardHasNotice(loading))
        assertFalse(textHasNotice(loading))
        assertTrue(cardHasNotice(received))
        assertTrue(textHasNotice(received))
    }
}
