package com.sunseat.app.ui.map

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #247 전환 테스트: 결과 화면 이동 경로 지도를 연 채로 글자 크기를 1.0 → 1.5 → 2.0 → 1.0으로 바꾼다.
 * 같은 지도가 그대로 남아 글자만 커지는 경우(정책 유지)와 화면이 다시 구성되어 지도를 새로 만드는 경우(key로 새로 만듦)를
 * 나란히 그려, 두 지도가 같은 카메라(같은 발자국 상자)에 있고 표식이 모두 지도 안에 드는지 본다.
 * 테스트 지도(PREVIEW)로 그린다. 카카오 지도의 첫 배율 오차와 이동 끝 재측정은 [ResultMapRefitTest]가 정책 입력 순서로 재현한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class ResultMapFontScaleTransitionTest {
    @get:Rule val compose = createComposeRule()

    private val state = MapState(routes = listOf(ResultFixtures.transitRoute), origin = ResultFixtures.transitRequest.origin, destination = ResultFixtures.transitRequest.destination, refitOnMeasure = true)

    private fun boxes(tag: String): Pair<List<ScreenBox>, ScreenBox> {
        val config = compose.onNode(SemanticsMatcher.keyIsDefined(MapFootprintBoxesKey) and hasAnyAncestor(hasTestTag(tag))).fetchSemanticsNode().config
        return config[MapFootprintBoxesKey] to config[MapVisibleAreaKey]
    }

    @Test fun resultMapRefitsAfterFontScaleChange() {
        var fontScale by mutableFloatStateOf(1f)
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(base.density, fontScale)) {
                SunSeatTheme {
                    Column {
                        // 같은 지도: 글자 크기만 바뀐다.
                        androidx.compose.foundation.layout.Box(Modifier.testTag("kept")) {
                            SunSeatMap(state, Modifier.fillMaxWidth().height(Sizes.mapHeight))
                        }
                        // 다시 구성된 지도: 글자 크기마다 새로 만든다(새 정책).
                        androidx.compose.foundation.layout.Box(Modifier.testTag("recreated")) {
                            key(fontScale) { SunSeatMap(state, Modifier.fillMaxWidth().height(Sizes.mapHeight)) }
                        }
                    }
                }
            }
        }
        for (scale in listOf(1f, 1.5f, 2f, 1f)) {
            fontScale = scale
            compose.waitForIdle()
            val (kept, area) = boxes("kept")
            val (recreated, _) = boxes("recreated")
            assertTrue("font $scale: footprints present", kept.isNotEmpty())
            assertTrue("font $scale: every footprint inside the map $area: $kept",
                kept.all { it.left >= area.left - 0.5f && it.right <= area.right + 0.5f && it.top >= area.top - 0.5f && it.bottom <= area.bottom + 0.5f })
            assertEquals("font $scale: the kept map fits like a freshly made one", recreated, kept)
        }
    }
}
