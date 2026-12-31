package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.domain.SunGoal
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
 * #233·#241: 320dp·1.5배에서 결과 결론 제목이 "진행 방향 왼 / 쪽에 앉으세요"처럼, 해 방향 카드 제목이
 * "해는 주로 진행 방향 오른쪽 / 에 있어요"처럼 어절 안에서 꺾였다. 결과 화면의 제목(결론 문장·카드 제목)은
 * 띄어쓰기 사이에서만 줄을 바꾸고(DESIGN 4.4), 낭독되는 글은 화면 글과 같다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h844dp-xxhdpi")
class ResultHeadingWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상, `Phrase`)과 Android 13 이하 대체 경로(단어 결합 문자, #284). 기준 이미지는 기본 경로에서만 찍는다. */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private fun render(azimuth: Double, fontScale: Float, car: Boolean = false, goal: SunGoal = SunGoal.AVOID, dark: Boolean = false) {
        val route = if (car) ResultFixtures.carRoute else ResultFixtures.transitRoute
        val request = if (car) ResultFixtures.carRequest else ResultFixtures.transitRequest
        val result = ResultFixtures.advisor(azimuth, 30.0).advise(route, ResultFixtures.departure, goal)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme(darkTheme = dark) {
                    ResultScreen(request, ResultUiState(goal, ResultFixtures.departure, result), ResultActions(),
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        compose.waitForIdle()
    }

    /** 결과 화면의 모든 제목이 띄어쓰기 사이에서만 줄을 바꾸고, 낭독 글에 보이지 않는 글자가 섞이지 않는다. 확인한 제목 글을 돌려준다. */
    private fun assertHeadingsBreakBetweenWords(): List<String> {
        val headings = compose.onAllNodes(isHeading(), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("headings", headings.isNotEmpty())
        return headings.mapNotNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts) ?: return@mapNotNull null
            val layout = layouts.single()
            val shown = layout.layoutInput.text.text
            val spoken = node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString("") { it.text }
            val plain = shown.replace("⁠", "")
            assertEquals("spoken text equals shown text: $plain", plain, spoken)
            for (line in 0 until layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                assertTrue(
                    "'$plain' breaks inside a word at line $line: '${plain.take(shown.take(end).replace("⁠", "").length)}' / …",
                    shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true,
                )
            }
            plain
        }
    }

    // 해가 동쪽(오른쪽): 결론 "진행 방향 왼쪽에 앉으세요", 해 방향 카드 "해는 주로 진행 방향 오른쪽에 있어요".
    @Test fun transitLeftLarge() {
        render(90.0, 1.5f)
        val headings = assertHeadingsBreakBetweenWords()
        assertTrue(headings.toString(), headings.any { it.contains("왼쪽에 앉으세요") })
        assertTrue(headings.toString(), headings.any { it.contains("해는 주로 진행 방향 오른쪽에 있어요") })
        captureSunSide("light")
    }

    /** 해 방향 카드 제목(#233 댓글)은 기존 기준 이미지 밖(아래쪽)이라 제목을 위 캡슐 아래로 끌어올려 따로 찍는다. */
    private fun captureSunSide(theme: String) {
        val title = compose.onNodeWithText("해는 주로 진행 방향 오른쪽에 있어요", useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val capsule = compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode().boundsInRoot
        compose.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(com.sunseat.app.ui.result.ResultBodyPaddingKey)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, title - capsule.bottom - capsule.height / 2) }
        compose.waitForIdle()
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_sun_side_small_large_$theme.png")
    }

    @Test fun transitLeftLargeDark() {
        render(90.0, 1.5f, dark = true)
        assertHeadingsBreakBetweenWords()
        captureSunSide("dark")
    }

    @Test fun transitRightLarge() {
        render(270.0, 1.5f)
        val headings = assertHeadingsBreakBetweenWords()
        assertTrue(headings.toString(), headings.any { it.contains("오른쪽에 앉으세요") })
        assertTrue(headings.toString(), headings.any { it.contains("해는 주로 진행 방향 왼쪽에 있어요") })
    }

    @Test fun transitSeekHuge() {
        render(90.0, 2f, goal = SunGoal.SEEK)
        assertHeadingsBreakBetweenWords()
    }

    @Test fun carLarge() {
        render(90.0, 1.5f, car = true)
        assertHeadingsBreakBetweenWords()
    }

    // 한 어절이 줄보다 길어도 제목이 잘리지 않고 다음 줄로 이어진다(어절 안에서라도 끊는다).
    @Test fun headingsNeverEllipsize() {
        render(90.0, 2f)
        compose.onAllNodes(isHeading(), useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts) ?: return@forEach
            val layout = layouts.single()
            for (line in 0 until layout.lineCount) assertFalse(layout.isLineEllipsized(line))
        }
    }
}
