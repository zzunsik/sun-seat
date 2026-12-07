package com.sunseat.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sunseat.app.ui.components.overlay
import com.sunseat.app.ui.map.MapMarkBoxesKey
import com.sunseat.app.ui.map.ScreenBox
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #238: `assertNoTextUnderOverlays`의 지도 표식 검사는 스크롤 영역에서 잘린 지도의 실제 위치를 기준으로 계산하고,
 * 화면에 보이지 않는 표식은 검사하지 않는다. 실제로 보이는 표식이 오버레이에 깔리면 여전히 실패한다.
 *
 * 화면(390×844dp) 위쪽 0~60dp에 오버레이가 있고, 스크롤 본문 안에 높이 300dp의 지도 노드가 있다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class OverlayAssertionsTest {
    @get:Rule val compose = createComposeRule()

    /** [before] 높이 빈칸 뒤에 지도를 두고 [scroll]dp만큼 내린 상태. 표식 상자는 지도 기준 dp. */
    private fun render(before: Dp, scroll: Dp, markTop: Dp, markBottom: Dp) {
        compose.setContent {
            val px = with(LocalDensity.current) { { d: Dp -> d.toPx() } }
            val state = rememberScrollState(px(scroll).toInt())
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().verticalScroll(state)) {
                    Spacer(Modifier.height(before))
                    Box(Modifier.fillMaxWidth().height(300.dp).semantics {
                        this[MapMarkBoxesKey] = listOf("SUN" to ScreenBox(px(20.dp), px(markTop), px(60.dp), px(markBottom)))
                    })
                    Spacer(Modifier.height(1000.dp))
                }
                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(60.dp).overlay("top_capsule"))
            }
        }
        compose.waitForIdle()
    }

    private fun assertFailsWithMapMark() {
        val error = try { compose.assertNoTextUnderOverlays(); null } catch (e: AssertionError) { e }
        if (error == null) fail("visible map mark under the overlay must fail")
        assertTrue(error!!.message.orEmpty(), error.message.orEmpty().contains("map mark SUN"))
    }

    /** 지도가 화면 아래로 완전히 밀렸다: 표식은 화면에 없으므로 통과해야 한다. */
    @Test fun mapPushedBelowScreenIsNotChecked() {
        render(before = 1200.dp, scroll = 0.dp, markTop = 10.dp, markBottom = 40.dp)
        compose.assertNoTextUnderOverlays()
    }

    /** 지도 위쪽이 화면 위로 스크롤되어 잘렸다: 표식(지도 기준 10~40dp)은 실제로 화면 위 -90~-60dp라 보이지 않는다. */
    @Test fun mapScrolledPartlyAboveScreenUsesRealOrigin() {
        render(before = 200.dp, scroll = 300.dp, markTop = 10.dp, markBottom = 40.dp)
        compose.assertNoTextUnderOverlays()
    }

    /** 지도 아래쪽이 화면 밖으로 밀렸어도 보이는 부분은 그대로 검사한다(지도 위쪽 30~60dp는 실제 화면 0~30dp). */
    @Test fun visibleMarkOfPartlyScrolledMapUnderOverlayStillFails() {
        render(before = 200.dp, scroll = 230.dp, markTop = 30.dp, markBottom = 60.dp)
        assertFailsWithMapMark()
    }

    /** 잘리지 않은 지도의 표식이 오버레이 아래에 있으면 실패한다. */
    @Test fun visibleMarkUnderOverlayFails() {
        render(before = 0.dp, scroll = 0.dp, markTop = 10.dp, markBottom = 40.dp)
        assertFailsWithMapMark()
    }
}
