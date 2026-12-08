package com.sunseat.app.ui.map

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sunseat.app.ui.theme.SunSeatTheme

/**
 * #255 전환 테스트 틀: 화면을 연 채로 글자 크기를 바꾸고 기기를 돌린다(같은 지도가 남아 표식 크기·뷰 크기만 바뀌는 테스트 지도 경로).
 * 창([WINDOW])은 두 방향을 모두 담을 만큼 크게 두고, 화면은 그 왼쪽 위에 [Step] 크기로 놓는다.
 * 카카오 지도는 재구성 때 새로 만들어지고 첫 배율이 틀릴 수 있다. 그 경로는 [OtherMapsRefitTest]가 정책 입력 순서로 재현한다.
 */
internal class RefitTransitionHarness(private val compose: ComposeContentTestRule, initial: Step = FONT_STEPS.first()) {
    /** 화면 크기(dp)와 글자 크기. 가로·세로는 [LocalConfiguration]에도 넣어 화면이 가로 배치를 고르게 한다. */
    data class Step(val width: Int, val height: Int, val fontScale: Float) {
        override fun toString() = "${width}x$height font $fontScale"
    }

    /** 지금 단계. 처음은 [initial](기본: 세로 1.0)이다(#276 첫 진입 테스트는 낮은 띠 화면에서 시작한다). */
    private var step by mutableStateOf(initial)

    /**
     * [recreate]가 참이면 단계마다 화면을 새로 만든다(실제 앱의 재구성: 지도·정책도 새로). 거짓이면 같은 화면·지도가 남는다.
     */
    fun setContent(recreate: Boolean = false, content: @Composable () -> Unit) {
        compose.setContent {
            val base = LocalDensity.current
            val config = Configuration(LocalConfiguration.current).apply {
                screenWidthDp = step.width; screenHeightDp = step.height; fontScale = step.fontScale
                orientation = if (step.width > step.height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(base.density, step.fontScale), LocalConfiguration provides config) {
                SunSeatTheme { Box(Modifier.fillMaxSize().wrapContentSize(Alignment.TopStart).size(step.width.dp, step.height.dp)) { if (recreate) key(step) { content() } else content() } }
            }
        }
    }

    /** [steps]를 차례로 적용하고 매번 [check]를 부른다. 첫 단계는 [setContent]가 그린 화면(세로 1.0)이다. */
    fun run(steps: List<Step>, settle: () -> Unit, check: (Step) -> Unit) {
        for (next in steps) {
            step = next
            settle()
            check(next)
        }
    }

    /** [tag] 아래(없으면 화면 전체)의 테스트 지도 노드. */
    fun map(tag: String? = null): SemanticsNode =
        compose.onNode(SemanticsMatcher.keyIsDefined(MapFootprintBoxesKey).let { if (tag == null) it else it and hasAnyAncestor(hasTestTag(tag)) }, useUnmergedTree = true).fetchSemanticsNode()

    companion object {
        /** 테스트 창 크기(@Config qualifiers). 세로·가로 화면을 모두 담는다. */
        const val WINDOW = "w844dp-h844dp-xxhdpi"
        /**
         * 글자 크기 1.0 → 1.5 → 2.0(세로). 회전은 [ROTATION_STEPS]로 따로 돈다: 맞춤 요청 하나 뒤 다시 맞춤은 최대 3번이고(#247 MAX_REFITS),
         * 실제 앱은 글자 크기·회전마다 화면을 다시 구성해 지도를 새로 만든다(AndroidManifest에 configChanges 없음).
         */
        val FONT_STEPS = listOf(Step(390, 844, 1f), Step(390, 844, 1.5f), Step(390, 844, 2f))
        /** 세로 → 가로로 돌림 → 세로로 되돌림(글자 1.0). */
        val ROTATION_STEPS = listOf(Step(390, 844, 1f), Step(844, 390, 1f), Step(390, 844, 1f))

        fun ScreenBox.contains(box: ScreenBox, slack: Float = 0.5f) =
            box.left >= left - slack && box.right <= right + slack && box.top >= top - slack && box.bottom <= bottom + slack
    }
}
