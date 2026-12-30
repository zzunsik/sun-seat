package com.sunseat.app.ui.candidates

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.sunseat.app.ui.theme.SunSeatTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #333: "가장 빠름" 글자는 배지 세로 가운데에 있고, 고른 행에서도 배지 면이 행 배경과 구분된다. 그려진 픽셀로 확인한다. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class FastestBadgeTest {
    @get:Rule val compose = createComposeRule()

    private var badgeOnPlainRow = Color.Unspecified
    private var badgeOnSelectedRow = Color.Unspecified
    private var selectedRow = Color.Unspecified
    private var textColor = Color.Unspecified

    private fun show(selected: Boolean, dark: Boolean = false, fontScale: Float = 1f) {
        val item = CandidatesFixtures.options.toUi(null).first { it.fastest }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme(darkTheme = dark) {
                    badgeOnPlainRow = SunSeatTheme.scheme.surfaceContainerHigh
                    badgeOnSelectedRow = SunSeatTheme.scheme.surface
                    selectedRow = SunSeatTheme.route.selectionContainer
                    textColor = SunSeatTheme.scheme.onSurface
                    CandidateCard(item, selected, CandidatesFixtures.transitRequest, {}, {})
                }
            }
        }
        compose.waitForIdle()
    }

    private fun badgeText() = compose.onNodeWithText("가장 빠름", useUnmergedTree = true)
    private fun dp(value: Float) = (value * compose.density.density).roundToInt()

    /** 글자 왼쪽 여백(배지 안)의 한 점과, 배지 바깥 행 배경의 한 점. */
    private fun badgeAndRowColors(): Pair<Color, Color> {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val text = badgeText().fetchSemanticsNode().boundsInRoot
        val y = text.center.y.roundToInt()
        return pixels[text.left.roundToInt() - dp(2f), y] to pixels[text.left.roundToInt() - dp(8f), y]
    }

    /** [x]열에서 [y]를 품고 이어지는 [color] 구간. */
    private fun PixelMap.run(x: Int, y: Int, color: Color): IntRange {
        assertEquals("Badge surface at the probe point", color, this[x, y])
        var top = y
        var bottom = y
        while (top > 0 && this[x, top - 1] == color) top--
        while (bottom < height - 1 && this[x, bottom + 1] == color) bottom++
        return top..bottom
    }

    private fun contrast(a: Color, b: Color): Float {
        val (light, dark) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test fun textIsVerticallyCenteredAtDefaultFontScale() {
        show(selected = false)
        val node = badgeText().fetchSemanticsNode().boundsInRoot
        val layouts = mutableListOf<TextLayoutResult>()
        badgeText().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        val lineTop = node.top + layout.getLineTop(0)
        val lineBottom = node.top + layout.getLineBottom(0)
        // 낱말 사이 빈칸의 열은 글자 획도 둥근 모서리도 지나지 않아 배지의 실제 위·아래 끝이 나온다
        val gap = node.left + layout.getBoundingBox("가장".length).center.x
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        val badge = pixels.run(gap.roundToInt(), ((lineTop + lineBottom) / 2).roundToInt(), badgeOnPlainRow)
        val above = lineTop - badge.first
        val below = badge.last + 1 - lineBottom
        assertTrue("Space above ($above px) equals space below ($below px)", abs(above - below) <= 1f)
    }

    @Test fun selectedRowShowsBadgeSurfaceInLightTheme() = assertSelectedBadge(dark = false)

    @Test fun selectedRowShowsBadgeSurfaceInDarkTheme() = assertSelectedBadge(dark = true)

    private fun assertSelectedBadge(dark: Boolean) {
        show(selected = true, dark = dark)
        val (badge, row) = badgeAndRowColors()
        assertEquals("Row background", selectedRow, row)
        assertEquals("Badge surface on the selected row", badgeOnSelectedRow, badge)
        assertNotEquals("Badge surface differs from the selected row", row, badge)
        assertTrue("Text contrast ${contrast(textColor, badge)}", contrast(textColor, badge) >= 4.5f)
    }

    @Test fun plainRowKeepsBadgeSurfaceInLightTheme() = assertPlainBadge(dark = false)

    @Test fun plainRowKeepsBadgeSurfaceInDarkTheme() = assertPlainBadge(dark = true)

    private fun assertPlainBadge(dark: Boolean) {
        show(selected = false, dark = dark)
        assertEquals(badgeOnPlainRow, badgeAndRowColors().first)
    }

    @Test @Config(qualifiers = "w320dp-h1200dp-xxhdpi")
    fun badgeFitsSmallScreenAtLargeText() = assertFits(fontScale = 1.5f)

    @Test @Config(qualifiers = "w320dp-h1200dp-xxhdpi")
    fun badgeFitsSmallScreenAtDoubleText() = assertFits(fontScale = 2f)

    private fun assertFits(fontScale: Float) {
        show(selected = true, fontScale = fontScale)
        val layouts = mutableListOf<TextLayoutResult>()
        badgeText().assertIsDisplayed().performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertFalse(layout.isLineEllipsized(0))
        assertTrue("Full text width", layout.getLineLeft(0) >= 0f && layout.getLineRight(0) <= layout.size.width)
        assertTrue("Full text height", layout.multiParagraph.height <= layout.size.height)
        val text = badgeText().fetchSemanticsNode().boundsInRoot
        val badge = text.copy(left = text.left - dp(4f), right = text.right + dp(4f))
        val card = compose.onNodeWithTag("candidate_0").fetchSemanticsNode().boundsInRoot
        val time = compose.onNodeWithTag("candidate_time_0", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("Badge $badge stays inside the card $card",
            badge.left >= card.left && badge.right <= card.right && badge.top >= card.top && badge.bottom <= card.bottom)
        assertFalse("Badge $badge does not overlap the total time $time", badge.overlaps(time))
        val spoken = compose.onNodeWithTag("candidate_0").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals("Spoken order", listOf("38분", "가장 빠름"), spoken.take(2))
        assertEquals("Spoken once", 1, spoken.count { it == "가장 빠름" })
    }
}
