package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #226: 결과 결론 카드의 햇빛 따라가기 진입 행. docs/DESIGN.md 4.3, 12.4 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class ResultSimulationEntryTest {
    @get:Rule val compose = createComposeRule()

    private val title = "햇빛 따라가기"
    private val detail = "출발부터 도착까지 해 움직임 보기"

    private fun render(dark: Boolean = false, night: Boolean = false, fontScale: Float = 1f, actions: ResultActions = ResultActions()) {
        val result = ResultFixtures.advisor(90.0, if (night) -15.0 else 30.0)
            .advise(ResultFixtures.transitRoute, ResultFixtures.departure, SunGoal.AVOID)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme(darkTheme = dark) {
                    ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), actions,
                        animateIn = false, zone = ResultFixtures.zone)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun entry() = compose.onNodeWithTag("result_simulation_entry")

    private fun assertWholeRowIsOneButton() {
        val node = entry().fetchSemanticsNode()
        // 제목과 보조 문구를 한 번에 읽는 누름 대상 하나
        val texts = node.config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(title, detail), texts)
        assertEquals(Role.Button, node.config.getOrNull(SemanticsProperties.Role))
        assertTrue(node.config.contains(SemanticsActions.OnClick))
        assertEquals(1, compose.onAllNodesWithText(title).fetchSemanticsNodes().count { it.config.contains(SemanticsActions.OnClick) })
        compose.onAllNodesWithText(detail).fetchSemanticsNodes().forEach { assertEquals(node.id, it.id) }
        // 터치 영역 48dp 이상
        with(compose.density) { assertTrue(node.size.height >= 48f * density) }
    }

    @Test fun entryRowIsOneFullWidthButtonReadingTitleAndDetail() {
        compose.enableAccessibilityChecks()
        render()
        entry().performScrollTo()
        assertWholeRowIsOneButton()
        // 카드 안 폭 전체: 화면 여백 16 + 카드 안 여백 16을 뺀 폭
        val bounds = entry().fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        with(compose.density) { assertEquals(root.width - 64f * density, bounds.width, 1f) }
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test fun touchingAnywhereOnTheRowOpensSimulationOnce() {
        var simulations = 0
        render(actions = ResultActions(onSimulation = { simulations++ }))
        entry().performScrollTo()
        // 보조 문구 쪽(오른쪽 아래)을 눌러도 행 전체가 한 대상이다.
        entry().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.8f, height * 0.75f)) }
        assertEquals(1, simulations)
    }

    @Test fun noSunResultKeepsTheEntryRow() {
        var simulations = 0
        compose.enableAccessibilityChecks()
        render(night = true, actions = ResultActions(onSimulation = { simulations++ }))
        compose.onNodeWithText("이동 중에는 해가 없어요").assertExists()
        entry().performScrollTo()
        assertWholeRowIsOneButton()
        entry().performTouchInput { click() }
        assertEquals(1, simulations)
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    private fun smallLarge(dark: Boolean) {
        compose.enableAccessibilityChecks()
        render(dark = dark, fontScale = 1.5f)
        entry().performScrollTo()
        assertWholeRowIsOneButton()
        // 큰 글자에서 글자를 줄이거나 자르지 않는다(줄바꿈만 허용): 글 전체가 줄에 들어 있고 행 안에 그려진다.
        val row = entry().fetchSemanticsNode().boundsInRoot
        listOf(title, detail).forEach { text ->
            val node = compose.onNode(hasText(text) and !hasClickAction(), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse("$text 말줄임", layout.isLineEllipsized(layout.lineCount - 1))
            assertEquals(text.length, layout.getLineEnd(layout.lineCount - 1))
            val b = node.boundsInRoot
            assertTrue("$text 행 밖", b.left >= row.left && b.right <= row.right && b.top >= row.top && b.bottom <= row.bottom)
        }
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onRoot().captureRoboImage("src/test/screenshots/result_simulation_entry_small_large_${if (dark) "dark" else "light"}.png")
    }

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun smallLargeLight() = smallLarge(false)

    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun smallLargeDark() = smallLarge(true)
}
