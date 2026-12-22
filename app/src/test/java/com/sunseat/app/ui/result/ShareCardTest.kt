package com.sunseat.app.ui.result

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.domain.Leg
import com.sunseat.app.ui.components.keepWords
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.ui.result.ResultFixtures.advisor
import com.sunseat.app.ui.result.ResultFixtures.departure
import com.sunseat.app.ui.result.ResultFixtures.zone
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 공유 이미지 카드(#223): 내용, 긴 장소 이름·큰 글자에서 잘리지 않음, 받는 쪽 테마와 무관한 밝은 화면, 화면 밖 캡처. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h1900dp-xxhdpi")
class ShareCardTest {
    @get:Rule val compose = createComposeRule()

    private val longRequest = ResultFixtures.transitRequest.copy(
        origin = NamedPlace("가상구 예시동 아주 긴 이름의 국립 예시 종합 문화 예술 회관 남쪽 정문", ResultFixtures.transitRequest.origin.location),
        destination = NamedPlace("예시시 가상로 123번길 예시 대학교 병원 장례식장 별관 주차장 입구", ResultFixtures.transitRequest.destination.location),
    )

    private fun result(route: Route, azimuth: Double = 90.0, altitude: Double = 30.0, goal: SunGoal = SunGoal.AVOID): TripResult =
        advisor(azimuth, altitude).advise(route, departure, goal)

    private fun render(request: TripRequest, result: TripResult, fontScale: Float = 1f, darkOuter: Boolean = false) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                SunSeatTheme(darkTheme = darkOuter) { Box { ShareCard(request, result, zone) } }
            }
        }
        compose.waitForIdle()
    }

    private fun shot(name: String) = compose.onNodeWithTag("share_card").captureRoboImage("src/test/screenshots/$name.png")

    /** 카드 안 모든 글이 말줄임·넘침 없이 다 그려졌고 카드 안에 든다. */
    private fun assertNothingClipped() {
        val card = compose.onNodeWithTag("share_card").fetchSemanticsNode().boundsInRoot
        val texts = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        val nodes = texts.fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.indices.forEach { i ->
            val node = texts[i]
            val bounds = node.fetchSemanticsNode().boundsInRoot
            val label = node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString()
            assertTrue("inside card: $label", bounds.left >= card.left && bounds.right <= card.right && bounds.bottom <= card.bottom)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            layouts.forEach { layout ->
                assertFalse("no hidden lines: $label", layout.multiParagraph.didExceedMaxLines)
                (0 until layout.lineCount).forEach { line ->
                    assertFalse("no ellipsis: $label", layout.isLineEllipsized(line))
                    assertTrue("line within width: $label", layout.getLineLeft(line) >= 0f && layout.getLineRight(line) <= layout.size.width)
                }
            }
        }
    }

    @Test fun transitCardCarriesConclusionTilesRouteTimeAndAppName() {
        render(ResultFixtures.transitRequest, result(ResultFixtures.transitRoute))
        compose.onNodeWithText(keepWords("서울역 → 광화문")).assertExists()
        compose.onNodeWithText("11/16 09:00 출발").assertExists()
        compose.onNodeWithText("지하철 → 버스").assertExists()
        compose.onNodeWithText("햇빛 피하는 자리").assertExists()
        compose.onNodeWithText(keepWords("진행 방향 왼쪽에 앉으세요")).assertExists()
        compose.onNodeWithTag("result_shade_tile", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("31분", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("24분", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("햇빛 좌석").assertExists()
        // 결과 화면의 조작(피하기/받기, 햇빛 따라가기)은 카드에 넣지 않는다.
        assertEquals(0, compose.onAllNodesWithText("햇빛 따라가기").fetchSemanticsNodes().size)
        assertNothingClipped()
        shot("share_card_transit")
    }

    @Test fun carCardNamesSeatsAndMode() {
        render(ResultFixtures.carRequest, result(ResultFixtures.carRoute))
        compose.onNodeWithText("자가용").assertExists()
        compose.onNodeWithText(keepWords("뒷좌석 왼쪽에 앉으세요")).assertExists()
        assertNothingClipped()
        shot("share_card_car")
    }

    @Test fun noSunCardSaysSoWithoutTiles() {
        render(ResultFixtures.transitRequest, result(ResultFixtures.transitRoute, altitude = -15.0))
        compose.onNodeWithTag("result_shade_tile", useUnmergedTree = true).assertDoesNotExist()
        assertNothingClipped()
        shot("share_card_no_sun")
    }

    /** 긴 장소 이름 + 큰 글자: 말줄임 없이 줄바꿈하고 타일은 세로로 쌓여 카드가 길어진다. */
    @Test fun longNamesAtLargeTextAreNotClipped() {
        render(longRequest, result(ResultFixtures.transitRoute), fontScale = 1.5f)
        assertNothingClipped()
        val shade = compose.onNodeWithTag("result_shade_tile", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val sun = compose.onNodeWithTag("result_sun_tile", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("tiles do not overlap", shade.bottom <= sun.top || shade.right <= sun.left)
        shot("share_card_long_large")
    }

    @Test fun longNamesAtHugeTextAreNotClipped() {
        render(longRequest, result(ResultFixtures.mixedRoute), fontScale = 2f)
        assertNothingClipped()
        shot("share_card_long_huge")
    }

    /** 띄어쓰기 없는 긴 이름(한 어절이 카드 폭보다 김)도 2배 글자에서 넘치거나 잘리지 않는다. */
    @Test fun unspacedLongNameAtHugeTextIsNotClipped() {
        val request = ResultFixtures.transitRequest.copy(
            origin = NamedPlace("가상특별시예시구가상로123번길예시종합문화회관", ResultFixtures.transitRequest.origin.location),
        )
        render(request, result(ResultFixtures.transitRoute), fontScale = 2f)
        assertNothingClipped()
        shot("share_card_unspaced_huge")
    }

    /** 노선 이름이 있는 대중교통 경로: 수단 + 노선 이름을 탄 차례대로 적는다. */
    @Test fun transitCardWithLineNames() {
        val legs = ResultFixtures.transitRoute.legs
        val named = Route(listOf(legs[0].copy(lineName = "2호선", transitStepIndex = 0), legs[1], legs[2].copy(lineName = "472", transitStepIndex = 2)))
        render(ResultFixtures.transitRequest, result(named))
        compose.onNodeWithText("지하철 2호선 → 버스 472").assertExists()
        assertNothingClipped()
        shot("share_card_transit_lines")
    }

    /** 자가용 앞유리 햇빛 알약도 결과 화면처럼 결론 카드에 남는다. */
    @Test fun carGlareCardKeepsAheadSunPill() {
        val r = result(ResultFixtures.carRoute, azimuth = 10.0, altitude = 10.0)
        assertFalse(r.aheadSun.isZero)
        render(ResultFixtures.carRequest, r)
        compose.onNodeWithText("앞유리", substring = true).assertExists()
        assertNothingClipped()
        shot("share_card_car_glare")
    }

    /** 결론 문장과 긴 장소 이름은 어절 사이에서만 줄을 바꾼다(낱말 중간에서 꺾이지 않음). */
    @Test fun longTextBreaksOnlyBetweenWords() {
        render(longRequest, result(ResultFixtures.mixedRoute), fontScale = 2f)
        listOf("구간마다 앉을 쪽이 달라요", longRequest.origin.name + " → " + longRequest.destination.name).map(::keepWords).forEach { text ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue("wraps: $text", layout.lineCount > 1)
            (0 until layout.lineCount - 1).forEach { line ->
                val end = layout.getLineEnd(line)
                assertTrue("line $line of \"$text\" ends between words", text[end - 1] == ' ' || text.getOrNull(end) == ' ')
            }
        }
    }

    @Test fun rideSummaryMergesSameBoardingAndLimitsNames() {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val base = ResultFixtures.transitRoute.legs
        fun ride(mode: Mode, line: String, step: Int) = base.first().copy(mode = mode, lineName = line, transitStepIndex = step)
        val legs: List<Leg> = listOf(
            ride(Mode.SUBWAY, "2호선", 0), ride(Mode.SUBWAY, "2호선", 0), // 계산용 역 구간: 하나로 묶음
            base[1], ride(Mode.BUS, "402 / 405", 2), ride(Mode.SUBWAY, "4호선", 3), ride(Mode.BUS, "7016", 4),
        )
        val r = result(Route(legs))
        assertEquals("지하철 2호선 → 버스 402 / 405 → 지하철 4호선 외 1구간", rideSummary(context, ResultFixtures.transitRequest, r))
        assertEquals("택시", rideSummary(context, ResultFixtures.transitRequest.copy(mode = com.sunseat.app.domain.TravelMode.TAXI), r))
    }

    /** 화면 밖 캡처: 카드 크기의 그림을 뜨고, 화면 낭독 트리에는 카드 글이 들어가지 않으며, 어두운 화면에서도 카드는 밝다. */
    @Test fun offscreenCaptureProducesCardImageWithoutTouchingSemantics() {
        var captured: ImageBitmap? = null
        var calls = 0
        compose.setContent {
            SunSeatTheme(darkTheme = true) {
                Box(androidx.compose.ui.Modifier.fillMaxSize()) {
                    OffscreenCapture(onCaptured = { captured = it; calls++ }) {
                        ShareCard(ResultFixtures.transitRequest, result(ResultFixtures.transitRoute), zone)
                    }
                }
            }
        }
        // Robolectric은 창을 스스로 그리지 않으므로 한 번 그려 기기의 화면 그리기를 대신한다.
        compose.onRoot().captureToImage()
        compose.waitUntil(5_000) { calls > 0 }
        assertNotNull(captured)
        val image = captured!!
        val density = compose.density.density
        assertEquals((360 * density).toInt(), image.width)
        assertTrue(image.height > image.width / 2)
        assertEquals(1, calls)
        // TalkBack이 읽는 병합 트리에 카드 글이 없다(clearAndSetSemantics).
        assertEquals(0, compose.onAllNodesWithText(keepWords("진행 방향 왼쪽에 앉으세요")).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("햇빛 좌석").fetchSemanticsNodes().size)
        val corner = image.toPixelMap()[2, 2]
        assertTrue("captured light surface: $corner", corner.red > 0.95f)
    }
}
