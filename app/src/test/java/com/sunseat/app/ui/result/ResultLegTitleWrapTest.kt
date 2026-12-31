package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.assertShownInFull
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.shownLines
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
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
 * #354: 320dp·큰 글자에서 "구간별 추천"의 구간 제목(정류장 이름)이 두 줄을 넘으면 말줄임되고 낱말 중간에서 꺾였다.
 * 제목이 끝까지 보이고 띄어쓰기 사이에서만 줄을 바꾸며, 오른쪽 구간 시간과 왼쪽 아이콘 자리를 지키는지 본다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h2600dp-xxhdpi")
class ResultLegTitleWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상)과 Android 13 이하 대체 경로(단어 결합 문자, #284). */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        /** 제목 아래 설명 글. 카드 안쪽 왼쪽 끝을 잴 때 쓴다. */
        private const val NOTE = "지하 구간 · 자리 추천에서 제외했어요"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private var scale by mutableFloatStateOf(1f)

    /** 지하 구간 하나짜리 결과. 설명 글이 하나뿐이라 제목 줄을 재기 쉽다. */
    private fun show(from: String, to: String, duration: Duration) {
        val leg = ResultFixtures.transitRoute.legs.first()
            .copy(startName = from, endName = to, duration = duration, groundLevel = GroundLevel.BELOW)
        val result = ResultFixtures.advisor(90.0, 30.0).advise(Route(listOf(leg)), ResultFixtures.departure, SunGoal.AVOID)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
    }

    private fun at(value: Float) {
        scale = value
        compose.waitForIdle()
    }

    private fun title(text: String) = compose.onNodeWithText(text, useUnmergedTree = true)

    /** 구간 시간은 한 줄로 제목 오른쪽 세로 가운데에 있고, 제목은 아이콘 자리만큼 들어간 곳에서 시작한다. */
    private fun assertRowKept(title: String, duration: String) {
        val time = compose.onNodeWithText(duration, useUnmergedTree = true)
        val timeLayout = time.wordLayout(duration)
        timeLayout.assertShownInFull("$duration ${scale}x")
        assertEquals("$duration ${scale}x on one line", 1, timeLayout.lineCount)
        val timeBounds = time.fetchSemanticsNode().boundsInRoot
        val titleBounds = title(title).fetchSemanticsNode().boundsInRoot
        val density = compose.density.density
        val cardLeft = title(NOTE).fetchSemanticsNode().boundsInRoot.left
        assertEquals("${scale}x: title starts after the icon", cardLeft + (Sizes.iconMedium + Spacing.s).value * density, titleBounds.left, 1f)
        assertTrue("${scale}x: $timeBounds is right of $titleBounds", timeBounds.left >= titleBounds.right + Spacing.s.value * density - 1f)
        assertTrue("${scale}x: $timeBounds is inside the screen", timeBounds.right <= 320 * density - (cardLeft - 1f))
        assertEquals("${scale}x: title and time share the vertical center", titleBounds.center.y, timeBounds.center.y, 1f)
    }

    private fun assertLongTitle(duration: Duration, shownDuration: String) {
        val from = "견본 버스 환승 센터 정문 앞"
        val to = "예시 광장 신분당선 연결 통로 북쪽 입구"
        val text = "$from → $to"
        show(from, to, duration)
        for (value in listOf(1.5f, 2f)) {
            at(value)
            val layout = title(text).wordLayout(text)
            layout.assertBreaksOnlyBetweenWords("${value}x")
            assertTrue("${value}x needs more than two lines: ${layout.shownLines()}", layout.lineCount > 2)
            assertRowKept(text, shownDuration)
        }
    }

    @Test fun longStopNamesAreShownInFull() = assertLongTitle(Duration.ofMinutes(24), "24분")

    /** 구간 시간이 길어 제목 폭이 더 좁아져도 같다. */
    @Test fun longStopNamesAreShownInFullBesideLongDuration() = assertLongTitle(Duration.ofMinutes(83), "1시간 23분")

    /** 띄어쓰기 없는 이름 하나가 한 줄보다 길면 그 이름 안에서만 끊고 끝까지 보인다. */
    @Test fun nameLongerThanLineBreaksOnlyInsideThatName() {
        val long = "견본광역시예시구문화체육센터정문앞버스정류장"
        val text = "서울역 → $long"
        show("서울역", long, Duration.ofMinutes(24))
        for (value in listOf(1.5f, 2f)) {
            at(value)
            val layout = title(text).wordLayout(text)
            layout.assertShownInFull("${value}x")
            val lines = layout.shownLines()
            assertTrue("${value}x: '서울역' stays whole: $lines", lines.first().startsWith("서울역"))
            assertEquals("${value}x: only the long name is split: $lines", long, lines.joinToString("").substringAfter("→").trim())
            assertTrue("${value}x: the long name does not fit one line: $lines", lines.none { long in it })
            assertRowKept(text, "24분")
        }
    }

    /** 글자 1배의 짧은 이름은 전처럼 한 줄이다. */
    @Test fun shortNamesStayOnOneLineAtDefaultText() {
        val text = "시청 → 강남"
        show("시청", "강남", Duration.ofMinutes(24))
        at(1f)
        val layout = title(text).wordLayout(text)
        layout.assertShownInFull("1x")
        assertEquals(1, layout.lineCount)
        assertRowKept(text, "24분")
    }
}
