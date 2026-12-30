package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sunseat.app.ui.components.OverlayKey
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #283 검증 F1: 결과 본문의 위·아래 여백은 캡슐의 실제 자리에서 구한다(#172와 같은 값).
 * 위 = 위 캡슐 아래끝 + Spacing.l, 아래 = 화면 높이 − 아래 캡슐 위끝 + Spacing.l.
 * 시스템 바 인셋이 [ResultScreen]까지 실제로 오는 조건에서 본다(부모가 인셋을 소비하면 안의 safeDrawing이 0이라 회귀가 숨는다).
 * 두 행동이 본문 끝에 있어 아래 캡슐이 없으면(#347) 아래 = 내비게이션 바 + Spacing.l.
 * 위·아래 캡슐이 반대쪽 시스템 바 인셋까지 자기 높이에 넣으면 여백이 그만큼 커진다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36])
class ResultBodyInsetsTest {
    @get:Rule val compose = createComposeRule()

    private fun SemanticsNode.allDescendants(): List<SemanticsNode> = children.flatMap { listOf(it) + it.allDescendants() }

    private fun render(fontScale: Float, from: String = "서울역", to: String = "강남역", statusBar: Int, navigationBar: Int) {
        val request = ResultFixtures.transitRequest.let { it.copy(origin = it.origin.copy(name = from), destination = it.destination.copy(name = to)) }
        val advice = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, request.goal)
        lateinit var view: android.view.View
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme { ResultScreen(request, ResultUiState(request.goal, ResultFixtures.departure, advice), ResultActions(), animateIn = false, zone = ResultFixtures.zone) }
            }
        }
        compose.runOnIdle {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, statusBar, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationBar))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build()
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
    }

    private fun assertBodyPaddingFollowsCapsules(statusBar: Int, navigationBar: Int, actionsInBody: Boolean = false) {
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val nodes = listOf(root) + root.allDescendants()
        fun overlay(name: String) = nodes.single { it.config.getOrNull(OverlayKey) == name }.boundsInRoot
        val top = overlay("result_journey_capsule")
        if (actionsInBody) {
            assertTrue("no bottom capsule", nodes.none { it.config.getOrNull(OverlayKey) == "result_actions_capsule" })
            assertTrue("status bar inset reaches the screen: $top", top.top >= statusBar)
            val (topPadding, bottomPadding) = nodes.single { it.config.getOrNull(ResultBodyPaddingKey) != null }.config[ResultBodyPaddingKey]
            with(compose.density) {
                assertEquals("top padding = top capsule bottom + Spacing.l", top.bottom + Spacing.l.toPx(), topPadding.toPx(), 1f)
                assertEquals("bottom padding = navigation bar + Spacing.l", navigationBar + Spacing.l.toPx(), bottomPadding.toPx(), 1f)
            }
            return
        }
        val bottom = overlay("result_actions_capsule")
        // 인셋이 정말 들어왔다: 위 캡슐은 상태 표시줄 아래, 아래 캡슐은 내비게이션 바 위에 있다.
        assertTrue("status bar inset reaches the screen: $top", top.top >= statusBar)
        assertTrue("navigation bar inset reaches the screen: $bottom", root.boundsInRoot.bottom - bottom.bottom >= navigationBar)
        val (topPadding, bottomPadding) = nodes.single { it.config.getOrNull(ResultBodyPaddingKey) != null }.config[ResultBodyPaddingKey]
        with(compose.density) {
            assertEquals("top padding = top capsule bottom + Spacing.l", top.bottom + Spacing.l.toPx(), topPadding.toPx(), 1f)
            assertEquals("bottom padding = screen bottom - bottom capsule top + Spacing.l", root.boundsInRoot.bottom - bottom.top + Spacing.l.toPx(), bottomPadding.toPx(), 1f)
        }
    }

    @Test fun portraitPaddingIgnoresOppositeBars() {
        render(1f, statusBar = 120, navigationBar = 72)
        assertBodyPaddingFollowsCapsules(120, 72)
    }

    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapePaddingIgnoresOppositeBars() {
        render(1f, statusBar = 72, navigationBar = 72)
        assertBodyPaddingFollowsCapsules(72, 72)
    }

    // 본문 이름 줄이 있을 때도 첫 본문(이름 줄)은 위 캡슐 아래끝 + Spacing.l에서 시작한다.
    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun namesLineStartsBelowTheTopCapsule() {
        render(1.5f, from = "국립중앙박물관 어린이박물관", to = "서울특별시청 서소문청사 정문", statusBar = 120, navigationBar = 72)
        assertBodyPaddingFollowsCapsules(120, 72, actionsInBody = true)
        val root = compose.onRoot(useUnmergedTree = true).fetchSemanticsNode()
        val nodes = listOf(root) + root.allDescendants()
        val capsule = nodes.single { it.config.getOrNull(OverlayKey) == "result_journey_capsule" }.boundsInRoot
        val names = nodes.single { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) == RESULT_JOURNEY_NAMES_TAG }.boundsInRoot
        assertEquals("names line top", capsule.bottom + with(compose.density) { Spacing.l.toPx() }, names.top, 1f)
    }
}
