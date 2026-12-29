package com.sunseat.app.ui.candidates

import android.app.Application
import android.content.Context
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripResult
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.headlineRes
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * #332: 타는 구간이 모두 지하이거나 지상 여부를 모르는 후보는 낮에도 카드에 "해 없음"이 나와 자리 결과와 말이 달랐다.
 * 실제 `TripAdvisor` 결과를 넣은 카드가 자리 결과와 같은 말을 하는지, 새 글이 큰 글자에서 "자리 보기"와 겹치거나 잘리지 않는지 본다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h1900dp-xxhdpi")
class CandidateNoOutdoorTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상)과 Android 13 이하 대체 경로(단어 결합 문자, #284). */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        private const val NO_OUTDOOR = "자리 추천할 구간이 없어요"
        private const val NO_SUN = "해 없음"
        private const val DAY = 30.0
        private const val NIGHT = -20.0

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private fun leg(mode: Mode, ground: GroundLevel = GroundLevel.UNKNOWN) =
        Leg(mode, listOf(LatLng(37.50, 127.0), LatLng(37.55, 127.0)), Duration.ofMinutes(12), "견본역", "견본 도착역", ground)

    private val walk = leg(Mode.WALK)
    private val underground = leg(Mode.SUBWAY, GroundLevel.BELOW)
    private val unknown = leg(Mode.SUBWAY, GroundLevel.UNKNOWN)
    private val aboveSubway = leg(Mode.SUBWAY, GroundLevel.ABOVE)
    private val bus = leg(Mode.BUS)

    /** [legs]를 해 고도 [altitude]에서 계산한 결과로 카드를 그리고 그 결과를 돌려준다. */
    private fun show(altitude: Double, vararg legs: Leg, selected: Boolean = false, fontScale: Float = 1f): TripResult {
        val route = Route(legs.toList())
        val result = ResultFixtures.advisor(90.0, altitude).advise(route, ResultFixtures.departure, SunGoal.AVOID)
        val base = CandidatesFixtures.busOnly.toUi(0, null, false)
        val item = base.copy(chips = legs.map { base.chips.first() }, chosen = base.chosen.copy(route = route, cachedResult = result))
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                SunSeatTheme { CandidateCard(item, selected, CandidatesFixtures.transitRequest, {}, {}) }
            }
        }
        compose.waitForIdle()
        return result
    }

    private fun assertCount(text: String, count: Int) {
        compose.onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(count)
    }

    /** 카드에 [NO_OUTDOOR]만 나오고, 같은 결과의 자리 결과 결론 문장도 같다. */
    private fun assertSaysNoOutdoorLikeResult(result: TripResult) {
        assertCount(NO_SUN, 0)
        assertCount(NO_OUTDOOR, 1)
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals(NO_OUTDOOR, context.getString(headlineRes(context, CandidatesFixtures.transitRequest, result).first))
    }

    @Test fun dayWalkAndUndergroundSaysNoOutdoor() = assertSaysNoOutdoorLikeResult(show(DAY, walk, underground, walk))

    @Test fun dayUnknownGroundSaysNoOutdoor() = assertSaysNoOutdoorLikeResult(show(DAY, unknown))

    @Test fun nightUndergroundSaysNoOutdoor() = assertSaysNoOutdoorLikeResult(show(NIGHT, underground))

    @Test fun nightBusStaysNoSun() {
        show(NIGHT, bus)
        assertCount(NO_SUN, 1)
        assertCount(NO_OUTDOOR, 0)
    }

    @Test fun nightUndergroundWithAboveGroundRideStaysNoSun() {
        show(NIGHT, underground, walk, aboveSubway)
        assertCount(NO_SUN, 1)
        assertCount(NO_OUTDOOR, 0)
    }

    @Test fun dayWithAboveGroundRideKeepsShadeAndSunTimes() {
        show(DAY, underground, walk, bus)
        assertCount(NO_SUN, 0)
        assertCount(NO_OUTDOOR, 0)
        compose.onAllNodesWithText("그늘 ", substring = true, useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("햇빛 ", substring = true, useUnmergedTree = true).assertCountEquals(1)
    }

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun smallScreenLargeTextFits() = assertFits(1.5f, selected = false)

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun smallScreenLargeTextFitsWhenSelected() = assertFits(1.5f, selected = true)

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun smallScreenDoubleTextFits() = assertFits(2f, selected = false)

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun smallScreenDoubleTextFitsWhenSelected() = assertFits(2f, selected = true)

    /** 새 글이 낱말 사이에서만 줄을 바꾸고, 잘리지 않고, 카드 안에서 "자리 보기" 버튼과 겹치지 않는다. */
    private fun assertFits(fontScale: Float, selected: Boolean) {
        show(DAY, walk, underground, selected = selected, fontScale = fontScale)
        assertCount(NO_OUTDOOR, 1)
        val node = compose.onNodeWithText(NO_OUTDOOR, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
        val layout = layouts.single()
        val shown = layout.layoutInput.text.text
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue("breaks inside a word: '${shown.take(end)}' / …", shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true)
        }
        assertFalse("text is cut", layout.hasVisualOverflow)

        val text = node.boundsInRoot
        val button = compose.onNodeWithTag("candidate_action_0", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val card = compose.onNodeWithTag("candidate_0", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals("text is clipped by its parent", layout.size.height.toFloat(), text.height, 1f)
        assertEquals("text is clipped by its parent", layout.size.width.toFloat(), text.width, 1f)
        assertFalse("text $text overlaps button $button", text.overlaps(button))
        assertTrue("text $text and button $button stay inside card $card",
            listOf(text, button).all { it.left >= card.left && it.top >= card.top && it.right <= card.right && it.bottom <= card.bottom })
    }
}
