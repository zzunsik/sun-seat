package com.sunseat.app.ui.result

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.wordLayout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #325: 큰 글자에서 자리 결과의 "햇빛 따라가기" 행 설명이 "보 / 기", "자리 추천할 구간이 없어요" 설명이 "자 / 리"처럼 낱말 중간에서 꺾였다.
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
}
