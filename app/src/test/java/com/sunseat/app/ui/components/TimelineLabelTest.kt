package com.sunseat.app.ui.components

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.SunPosition
import com.sunseat.app.domain.SunPositionSource
import com.sunseat.app.domain.TripTimeline
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertShownInFull
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.result.ResultActions
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.ResultScreen
import com.sunseat.app.ui.result.ResultUiState
import com.sunseat.app.ui.shownLines
import com.sunseat.app.ui.simulation.SimulationActions
import com.sunseat.app.ui.simulation.SimulationScreen
import com.sunseat.app.ui.simulation.SimulationUiState
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.wordLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ErrorCollector
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #346: 320dp·2배에서 시간 막대 이름 "오른쪽"이 "오른 / 쪽"으로 꺾였다.
 * 자리 결과의 "앉은 쪽 기준 햇빛"과 햇빛 따라가기의 노출 막대에서 이름이 한 줄인지 본다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h2600dp-xxhdpi")
class TimelineLabelTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()
    @get:Rule val joiner = WordJoinerRule(wordJoiner)
    @get:Rule val errors = ErrorCollector()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private var scale by mutableFloatStateOf(1f)

    private fun content(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme { content() }
            }
        }
    }

    private var selectedRight by mutableFloatStateOf(1f)

    private fun showTimeline() = content {
        SideTimeline(listOf(SunSpan(0f, 0.3f)), listOf(SunSpan(0.5f, 1f)), listOf(Tick(0f, "09:00"), Tick(1f, "09:58")), selectedRight = selectedRight, animateIn = false)
    }

    private fun showSimulation() {
        val source = SunPositionSource { _, _, _ -> SunPosition(90.0, 15.0) }
        val route = ResultFixtures.transitRoute
        val advisor = ResultFixtures.advisor(90.0, 15.0)
        val timeline = TripTimeline(route, advisor.advise(route, ResultFixtures.departure, SunGoal.AVOID), source, advisor)
        content {
            SimulationScreen(ResultFixtures.transitRequest, route, timeline.result, SimulationUiState(6 * 60_000L), timeline.at(ResultFixtures.departure.plusSeconds(360)),
                timeline.boundaries, SimulationActions(), zone = ResultFixtures.zone)
        }
    }

    private fun assertLabelsOnOneLine() = listOf(1f, 1.5f, 2f).forEach { size ->
        scale = size
        compose.waitForIdle()
        for (label in listOf("왼쪽", "오른쪽")) errors.checkSucceeds {
            val layout = compose.onNodeWithText(label, useUnmergedTree = true).wordLayout(label)
            assertEquals("$label ${size}x on one line: ${layout.shownLines()}", 1, layout.lineCount)
            layout.assertShownInFull("$label ${size}x")
        }
    }

    @Test fun resultLabels() { showTimeline(); assertLabelsOnOneLine() }

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun resultLabelsSmall() { showTimeline(); assertLabelsOnOneLine() }

    @Test fun simulationLabels() { showSimulation(); assertLabelsOnOneLine() }

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun simulationLabelsSmall() { showSimulation(); assertLabelsOnOneLine() }

    // --- 막대·시각 눈금·슬라이더의 시작 위치 ---

    private fun bounds(node: SemanticsNodeInteraction) = node.getUnclippedBoundsInRoot()

    private fun bars(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).let { bars -> bars.assertCountEquals(2); listOf(bounds(bars[0]), bounds(bars[1])) }

    private fun atEachSize(check: (Float) -> Unit) = listOf(1f, 1.5f, 2f).forEach {
        scale = it
        compose.waitForIdle()
        check(it)
    }

    /** 1배에서는 이름 칸이 전과 같은 56dp다. 큰 글자에서는 이름과 막대가 겹치지 않고 `Spacing.xs` 이상 떨어진다. */
    private fun assertBarStart(size: Float, tag: String, labelStart: Dp, extra: Dp): Dp {
        val (left, right) = bars(tag)
        assertEquals("${size}x both bars start together", left.left.value, right.left.value, 0.5f)
        if (size == 1f) assertEquals("label column at 1x", 56f, (left.left - labelStart - extra).value, 0.5f)
        val name = compose.onNodeWithText("오른쪽", useUnmergedTree = true)
        val end = bounds(name).left.value + with(compose.density) { name.wordLayout("오른쪽").getLineRight(0).toDp().value }
        assertTrue("${size}x: gap between the name end $end and the bar ${right.left}", right.left.value - end >= Spacing.xs.value - 0.5f)
        return left.left
    }

    private fun assertResultStarts() {
        showTimeline()
        atEachSize { size ->
            selectedRight = 1f
            compose.waitForIdle()
            val start = assertBarStart(size, "timeline_bar", bounds(compose.onNodeWithText("왼쪽", useUnmergedTree = true)).left, 0.dp)
            assertEquals("${size}x first tick", start.value, bounds(compose.onNodeWithText("09:00", useUnmergedTree = true)).left.value, 0.5f)
            assertEquals("${size}x tick row", start.value, bounds(compose.onNodeWithTag("timeline_ticks", useUnmergedTree = true)).left.value, 0.5f)
            // 고른 쪽이 바뀌어 굵은 이름이 바뀌어도 막대는 그대로다.
            selectedRight = 0f
            compose.waitForIdle()
            assertEquals("${size}x bar stays when the side changes", start.value, bars("timeline_bar").first().left.value, 0.01f)
        }
    }

    @Test fun resultBarsAndTicksStartTogether() = assertResultStarts()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun resultBarsAndTicksStartTogetherSmall() = assertResultStarts()

    private fun assertSimulationStarts() {
        showSimulation()
        val offsets = mutableListOf<Float>()
        atEachSize { size ->
            val inset = Sizes.sliderThumbWidth / 2
            val start = assertBarStart(size, "simulation_exposure_bar", bounds(compose.onNodeWithText("왼쪽", useUnmergedTree = true)).left, inset)
            assertEquals("${size}x start time", start.value, bounds(compose.onNodeWithText("09:00", useUnmergedTree = true)).left.value, 0.5f)
            // Material 슬라이더는 접근성 영역을 옆으로 일정하게 넓혀 알리므로, 막대와의 차이가 1배와 같은지 본다.
            offsets += (start - bounds(compose.onNodeWithContentDescription("재생 시각")).left).value
        }
        offsets.forEach { assertEquals("slider keeps its offset from the bar: $offsets", offsets.first(), it, 0.5f) }
    }

    @Test fun simulationBarsSliderAndTimesStartTogether() = assertSimulationStarts()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun simulationBarsSliderAndTimesStartTogetherSmall() = assertSimulationStarts()
}
