package com.sunseat.app.ui.update

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #260: 새 버전 대화상자에 행동이 넷(설치 파일 바로 받기 · 내려받기 페이지 열기 · 이 버전 건너뛰기 · 닫기)이 되었다.
 * 좁은 화면·큰 글자에서 버튼 글자와 본문이 어절 중간에서 꺾이거나 잘리지 않는다(DESIGN 4.4).
 * 320dp·1.5배(검증 기준)에서는 버튼 글자가 한 줄이고, 2배에서는 자르지 않고 어절 사이에서만 줄을 바꾼다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h844dp-xxhdpi")
class UpdateDialogWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상, `Phrase`)과 Android 13 이하 대체 경로(단어 결합 문자, #284). 기준 이미지는 기본 경로에서만 찍는다. */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private val buttons = listOf("설치 파일 바로 받기", "내려받기 페이지 열기", "이 버전 건너뛰기", "닫기")
    private val bodies = listOf("받은 설치 파일은", "건너뛰면 다음 버전이")

    @After fun resetFontScale() = RuntimeEnvironment.setFontScale(1f)

    private fun render(fontScale: Float) {
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        RuntimeEnvironment.setFontScale(fontScale)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme { UpdateDialog("0.2.0", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
            }
        }
        compose.waitForIdle()
    }

    private fun layoutOf(fragment: String): TextLayoutResult {
        val node = compose.onAllNodes(hasText(fragment, substring = true), useUnmergedTree = true).fetchSemanticsNodes().single()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
        return layouts.single()
    }

    /** 줄이 띄어쓰기에서만 바뀌고 잘리거나 말줄임되지 않는다. */
    private fun assertBreaksBetweenWords(layout: TextLayoutResult) {
        val shown = layout.layoutInput.text.text
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue(
                "'$shown' breaks inside a word at line $line: '${shown.take(end)}' / …",
                shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true,
            )
        }
        for (line in 0 until layout.lineCount) assertFalse("'$shown' is ellipsized", layout.isLineEllipsized(line))
        // 글자가 실제로 차지하는 폭(줄의 왼쪽·오른쪽 끝)이 글 상자 안에 든다. 상자 밖은 잘려 보이지 않는다.
        // `hasVisualOverflow`는 대화상자 버튼 줄의 고유 폭 측정 때문에 단락 폭이 상자보다 넓게 잡혀 여기서는 쓰지 않는다.
        for (line in 0 until layout.lineCount) {
            assertTrue("'$shown' line $line is clipped: ${layout.getLineLeft(line)}..${layout.getLineRight(line)} in ${layout.size.width}",
                layout.getLineLeft(line) >= -0.5f && layout.getLineRight(line) <= layout.size.width + 0.5f)
        }
        assertFalse("'$shown' is clipped at the bottom", layout.didOverflowHeight)
    }

    @Test fun buttonsStayOnOneLineAtSmallScreenLargeText() {
        render(1.5f)
        buttons.forEach { label ->
            val layout = layoutOf(label)
            assertEquals("button '$label' wraps into ${layout.lineCount} lines", 1, layout.lineCount)
            assertBreaksBetweenWords(layout)
        }
        bodies.forEach { assertBreaksBetweenWords(layoutOf(it)) }
    }

    @Test fun buttonsWrapBetweenWordsInsteadOfClippingAtDoubleText() {
        render(2f)
        (buttons + bodies).forEach { assertBreaksBetweenWords(layoutOf(it)) }
    }
}
