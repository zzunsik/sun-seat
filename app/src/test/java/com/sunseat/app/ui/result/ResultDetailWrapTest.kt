package com.sunseat.app.ui.result

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.domain.CarSeat
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.LegResult
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.Side
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.formatDuration
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.wordLayout
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #325: 큰 글자에서 자리 결과의 "햇빛 따라가기" 행 설명이 "보 / 기", "자리 추천할 구간이 없어요" 설명이 "자 / 리"처럼 낱말 중간에서 꺾였다.
 * #342: 햇빛 시간 알약(결론 카드·구간별 추천)도 "22 / 분"으로 꺾였다.
 * 같은 자리에 나오는 해 없음 설명까지 띄어쓰기 사이에서만 줄을 바꾸고 잘리지 않는지 본다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h2600dp-xxhdpi")
class ResultDetailWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상)과 Android 13 이하 대체 경로(단어 결합 문자, #284). */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        private const val DAY = 30.0
        private const val NIGHT = -15.0

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private val underground = Route(ResultFixtures.transitRoute.legs.take(1).map { it.copy(groundLevel = GroundLevel.BELOW) })

    /** [route]의 결과 화면에서 [textRes] 글을 글자 1.5배·2.0배로 본다. 줄이 하나뿐이면 줄바꿈을 확인하지 못하므로 어느 한 배율에서는 두 줄 이상이어야 한다. */
    private fun assertWholeWords(textRes: Int, route: Route = ResultFixtures.transitRoute, altitude: Double = DAY) {
        val text = ApplicationProvider.getApplicationContext<Context>().getString(textRes)
        val result = ResultFixtures.advisor(90.0, altitude).advise(route, ResultFixtures.departure, SunGoal.AVOID)
        var scale by mutableFloatStateOf(1.5f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        val lines = listOf(1.5f, 2f).map {
            scale = it
            compose.waitForIdle()
            val layout = compose.onNodeWithText(text, useUnmergedTree = true).wordLayout(text)
            layout.assertBreaksOnlyBetweenWords("${it}x")
            layout.lineCount
        }
        assertTrue("wraps at a large text size: $lines", lines.any { it > 1 })
    }

    @Test fun simulationEntryDetail() = assertWholeWords(R.string.result_simulation_entry_detail)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun simulationEntryDetailSmall() = assertWholeWords(R.string.result_simulation_entry_detail)

    @Test fun noOutdoorDetail() = assertWholeWords(R.string.result_no_outdoor_detail, underground)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun noOutdoorDetailSmall() = assertWholeWords(R.string.result_no_outdoor_detail, underground)

    @Test fun noSunDetail() = assertWholeWords(R.string.result_no_sun_detail, altitude = NIGHT)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun noSunDetailSmall() = assertWholeWords(R.string.result_no_sun_detail, altitude = NIGHT)

    // --- 햇빛 시간 알약(#342) ---

    /** 해가 드는 결과에서 [change]로 햇빛 시간만 바꿔 가며 [textRes] 알약을 본다. 시간 길이에 따라 줄이 바뀌는 자리가 달라져 여러 길이를 쓴다. [wraps]가 false면 모든 크기에서 한 줄에 들어가는 폭이다. */
    private fun assertPillWholeWords(textRes: Int, wraps: Boolean = true, change: TripResult.(Duration) -> TripResult) {
        val base = ResultFixtures.advisor(90.0, DAY).advise(ResultFixtures.transitRoute, ResultFixtures.departure, SunGoal.AVOID)
        val context = ApplicationProvider.getApplicationContext<Context>()
        var sun by mutableStateOf(Duration.ofMinutes(22))
        var scale by mutableFloatStateOf(1.5f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, base.change(sun)), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        val lines = listOf(8L, 22L, 60L, 82L).flatMap { minutes ->
            sun = Duration.ofMinutes(minutes)
            val text = context.getString(textRes, formatDuration(context, sun))
            listOf(1.5f, 2f).map {
                scale = it
                compose.waitForIdle()
                val layout = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().wordLayout(text)
                layout.assertBreaksOnlyBetweenWords("'$text' ${it}x")
                layout.lineCount
            }
        }
        assertEquals("wraps at a large text size: $lines", wraps, lines.any { it > 1 })
    }

    private fun TripResult.changeRide(change: LegResult.() -> LegResult): TripResult {
        val ride = legs.first { it.advice is LegAdvice.Sit }
        return copy(aheadSun = Duration.ZERO, legs = legs.map { if (it === ride) it.change() else it })
    }

    private fun assertConclusionPill() = assertPillWholeWords(R.string.result_ahead_sun) { copy(aheadSun = it) }

    private fun assertLegAheadPill() = assertPillWholeWords(R.string.result_ahead_sun) { sun ->
        changeRide { copy(advice = LegAdvice.NoDifference, aheadSun = sun) }
    }

    private fun assertLegSunPill(wraps: Boolean) = assertPillWholeWords(R.string.result_leg_sun, wraps) { sun -> changeRide { copy(followedSun = sun) } }

    @Test fun conclusionAheadPill() = assertConclusionPill()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun conclusionAheadPillSmall() = assertConclusionPill()

    @Test fun legAheadPill() = assertLegAheadPill()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun legAheadPillSmall() = assertLegAheadPill()

    @Test fun legSunPill() = assertLegSunPill(wraps = false)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun legSunPillSmall() = assertLegSunPill(wraps = true)

    // --- 구간별 추천의 추천 문장(#344) ---

    /** 추천 구간의 자리를 바꿔 가며 추천 문장이 띄어쓰기 사이에서만 꺾이는지 본다. [wraps]가 false면 모든 크기에서 한 줄에 들어가는 폭이다. */
    private fun assertAdviceWholeWords(route: Route, request: TripRequest, mode: Mode, wraps: Boolean, sentences: Map<String, LegAdvice.Sit.() -> LegAdvice.Sit>) {
        val base = ResultFixtures.advisor(90.0, DAY).advise(route, ResultFixtures.departure, SunGoal.AVOID, travelMode = request.mode)
        val ride = base.legs.first { it.leg.mode == mode }
        var advice by mutableStateOf(ride.advice as LegAdvice.Sit)
        var scale by mutableFloatStateOf(1.5f)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme {
                    val result = base.copy(legs = base.legs.map { if (it === ride) it.copy(advice = advice) else it })
                    ResultScreen(request, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        val lines = sentences.flatMap { (text, change) ->
            advice = (ride.advice as LegAdvice.Sit).change()
            listOf(1.5f, 2f).map {
                scale = it
                compose.waitForIdle()
                val layout = compose.onNodeWithText(text, useUnmergedTree = true).performScrollTo().wordLayout(text)
                layout.assertBreaksOnlyBetweenWords("'$text' ${it}x")
                assertEquals("'$text' keeps its weight", FontWeight.SemiBold, layout.layoutInput.style.fontWeight)
                layout.lineCount
            }
        }
        assertEquals("wraps at a large text size: $lines", wraps, lines.any { it > 1 })
    }

    private fun assertCarAdvice(mode: TravelMode, wraps: Boolean) = assertAdviceWholeWords(
        ResultFixtures.carRoute, ResultFixtures.carRequest.copy(mode = mode), Mode.CAR, wraps, mapOf(
            "추천: 조수석·뒷좌석 오른쪽" to { copy(side = Side.RIGHT, carSeats = listOf(CarSeat.PASSENGER, CarSeat.REAR_RIGHT)) },
            "추천: 뒷좌석 왼쪽" to { copy(side = Side.LEFT, carSeats = listOf(CarSeat.REAR_LEFT)) },
        ),
    )

    private fun assertBusAdvice(wraps: Boolean) = assertAdviceWholeWords(ResultFixtures.transitRoute, ResultFixtures.transitRequest, Mode.BUS, wraps, mapOf(
        "추천: 진행 방향 왼쪽 창가" to { copy(side = Side.LEFT) },
        "추천: 진행 방향 오른쪽 창가" to { copy(side = Side.RIGHT) },
    ))

    private fun assertSubwayAdvice(wraps: Boolean) = assertAdviceWholeWords(ResultFixtures.transitRoute, ResultFixtures.transitRequest, Mode.SUBWAY, wraps, mapOf(
        "추천: 진행 방향 왼쪽 자리" to { copy(side = Side.LEFT) },
        "추천: 진행 방향 오른쪽 자리" to { copy(side = Side.RIGHT) },
    ))

    @Test fun carAdvice() = assertCarAdvice(TravelMode.CAR, wraps = false)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun carAdviceSmall() = assertCarAdvice(TravelMode.CAR, wraps = true)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun taxiAdviceSmall() = assertCarAdvice(TravelMode.TAXI, wraps = true)

    @Test fun busAdvice() = assertBusAdvice(wraps = false)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun busAdviceSmall() = assertBusAdvice(wraps = true)

    @Test fun subwayAdvice() = assertSubwayAdvice(wraps = false)

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun subwayAdviceSmall() = assertSubwayAdvice(wraps = true)
}
