package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.withoutWordJoiners
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.ui.components.LocalDiagramTextLayout
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #243: 320dp·1.5배 결과 화면(서울역 → 광화문, 대중교통 09:00)에서 해 방향 도식의 노출 알약 "햇빛"이 "햇 / 빛"으로 세로로 갈리고,
 * "앉은 쪽 기준 햇빛" 카드 설명 글이 "받는 시 / 간이에요", "테두리 / 는"처럼 어절 안에서 꺾였다.
 * 도식 라벨(좌우 이름·알약·추천)은 한 줄로 두고, 카드 설명 글은 띄어쓰기·줄바꿈 사이에서만 줄을 바꾼다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h844dp-xxhdpi")
class ResultSunDiagramWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상, `Phrase`)과 Android 13 이하 대체 경로(단어 결합 문자, #284). 기준 이미지는 기본 경로에서만 찍는다. */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    /** 도식 글자의 마지막 줄바꿈 결과(글자별). */
    private val diagramLayouts = linkedMapOf<String, TextLayoutResult>()

    private fun render(azimuth: Double, fontScale: Float, car: Boolean = false, goal: SunGoal = SunGoal.AVOID, dark: Boolean = false) {
        val route = if (car) ResultFixtures.carRoute else ResultFixtures.transitRoute
        val request = if (car) ResultFixtures.carRequest else ResultFixtures.transitRequest
        val result = ResultFixtures.advisor(azimuth, 30.0).advise(route, ResultFixtures.departure, goal)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalMapRenderer provides MapRenderer.PREVIEW,
                LocalDiagramTextLayout provides { diagramLayouts[it.layoutInput.text.text] = it },
            ) {
                SunSeatTheme(darkTheme = dark) {
                    ResultScreen(request, ResultUiState(goal, ResultFixtures.departure, result), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        compose.waitForIdle()
    }

    /** 도식의 모든 라벨이 한 줄이다(단어 중간에서 꺾이지 않는다). 확인한 라벨을 돌려준다. */
    private fun assertDiagramLabelsOneLine(): Set<String> {
        assertTrue("diagram labels", diagramLayouts.isNotEmpty())
        diagramLayouts.forEach { (text, layout) ->
            assertEquals("diagram label '$text' wraps into ${layout.lineCount} lines", 1, layout.lineCount)
            assertFalse("diagram label '$text' is ellipsized", layout.isLineEllipsized(0))
            assertFalse("diagram label '$text' overflows", layout.hasVisualOverflow)
        }
        return diagramLayouts.keys
    }

    /**
     * "앉은 쪽 기준 햇빛"·해 방향 카드의 설명 글이 띄어쓰기·줄바꿈 사이에서만 줄을 바꾼다.
     * [required]의 글은 화면에 반드시 있어야 하고(조용히 건너뛰지 않는다), 나머지 설명 글은 있으면 함께 본다. 확인한 글을 돌려준다.
     */
    private fun assertCardBodiesBreakBetweenWords(required: List<String> = listOf("햇빛을 받는 시간이에요")): List<String> {
        val bodies = (required + listOf("대기·접근 시간", "옆 창으로 드는 햇빛")).distinct()
        return bodies.flatMap { fragment ->
            val nodes = compose.onAllNodes(hasText(fragment, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            if (fragment in required) assertTrue("card body '$fragment' is shown", nodes.isNotEmpty())
            nodes.map { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
                val layout = layouts.single()
                val shown = layout.layoutInput.text.text
                for (line in 0 until layout.lineCount - 1) {
                    val end = layout.getLineEnd(line)
                    assertTrue(
                        "'$shown' breaks inside a word at line $line: '${shown.take(end)}' / …",
                        shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true,
                    )
                }
                for (line in 0 until layout.lineCount) assertFalse("'$shown' is ellipsized", layout.isLineEllipsized(line))
                shown.withoutWordJoiners()
            }
        }
    }

    /** 해 방향 카드는 기존 기준 이미지 밖(아래쪽)이라 카드 제목을 위 캡슐 아래로 끌어올려 따로 찍는다(#252). */
    private fun captureSunCard(title: String, name: String) {
        val top = compose.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val capsule = compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode().boundsInRoot
        compose.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(com.sunseat.app.ui.result.ResultBodyPaddingKey)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, top - capsule.bottom - capsule.height / 2) }
        compose.waitForIdle()
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/$name.png")
    }

    // 해가 동쪽(오른쪽): 좌우 좌석 모두 "햇빛" 알약, 왼쪽 추천.
    @Test fun transitRightSunLarge() {
        render(90.0, 1.5f)
        val labels = assertDiagramLabelsOneLine()
        assertTrue(labels.toString(), "햇빛" in labels)
        assertTrue(labels.toString(), "추천" in labels)
        val bodies = assertCardBodiesBreakBetweenWords()
        assertTrue(bodies.toString(), bodies.any { it.contains("테두리는 추천한 쪽이에요") })
    }

    @Test fun transitLeftSunLarge() {
        render(270.0, 1.5f)
        assertDiagramLabelsOneLine()
        assertTrue(assertCardBodiesBreakBetweenWords().isNotEmpty())
    }

    @Test fun transitSeekLarge() {
        render(90.0, 1.5f, goal = SunGoal.SEEK)
        assertDiagramLabelsOneLine()
        assertTrue(assertCardBodiesBreakBetweenWords().isNotEmpty())
    }

    // #252: 해가 앞쪽(경로가 북쪽, 해 방위 0°)이면 옆 라벨이 "비슷해요"다. 320dp·1.5배에서 옆 칸(약 68dp)보다 넓어 "비슷해 / 요"로 꺾였다.
    @Test fun transitAheadSunLarge() {
        render(0.0, 1.5f)
        val labels = assertDiagramLabelsOneLine()
        assertTrue(labels.toString(), "비슷해요" in labels)
        captureSunCard("해가 주로 앞쪽에 있어요", "result_sun_ahead_small_large_light")
    }

    @Test fun transitAheadSunLargeDark() {
        render(0.0, 1.5f, dark = true)
        assertTrue(assertDiagramLabelsOneLine().toString(), "비슷해요" in diagramLayouts)
        captureSunCard("해가 주로 앞쪽에 있어요", "result_sun_ahead_small_large_dark")
    }

    // #252: 320dp·2배에서는 해가 옆에 있어도 좌석 이름 "오른쪽"(titleMedium)이 옆 칸보다 넓어 두 줄로 꺾였다.
    @Test fun transitRightSunHuge() {
        render(90.0, 2f)
        val labels = assertDiagramLabelsOneLine()
        assertTrue(labels.toString(), "오른쪽" in labels)
        assertTrue(labels.toString(), "추천" in labels)
        captureSunCard("해는 주로 진행 방향 오른쪽에 있어요", "result_sun_side_small_huge_light")
    }

    @Test fun transitRightSunHugeDark() {
        render(90.0, 2f, dark = true)
        assertTrue(assertDiagramLabelsOneLine().toString(), "오른쪽" in diagramLayouts)
        captureSunCard("해는 주로 진행 방향 오른쪽에 있어요", "result_sun_side_small_huge_dark")
    }

    @Test fun transitAheadSunHuge() {
        render(0.0, 2f)
        val labels = assertDiagramLabelsOneLine()
        assertTrue(labels.toString(), "비슷해요" in labels)
    }

    @Test fun carLarge() {
        render(90.0, 1.5f, car = true)
        val labels = assertDiagramLabelsOneLine()
        assertTrue(labels.toString(), "그늘" in labels)
        assertTrue(assertCardBodiesBreakBetweenWords().isNotEmpty())
    }
}
