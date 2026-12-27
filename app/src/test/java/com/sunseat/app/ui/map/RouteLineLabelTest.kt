package com.sunseat.app.ui.map

import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import com.sunseat.app.ui.candidates.barLabelLine
import com.sunseat.app.ui.candidates.barPartName
import com.sunseat.app.ui.theme.DarkScheme
import com.sunseat.app.ui.theme.LightScheme
import com.sunseat.app.ui.theme.MapRouteColors
import com.sunseat.app.ui.theme.TransitLineColors
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * #286: 색만으로 구분되던 경로 구간에 노선 이름을 붙이는 글(막대 라벨·범례 줄)과, 숨긴 지도 이름표의 정보가 남는 곳.
 * 화면 문구는 strings.xml 값과 같은 꼴("버스", "지하철", "%1$s 외 %2$d")을 직접 넘긴다.
 */
class RouteLineLabelTest {
    private val more = { first: String, rest: Int -> "$first 외 $rest" }
    private val nbsp = "\u00A0"
    private fun plain(text: String) = text.replace(nbsp, " ")

    @Test fun busBarLabelShowsRouteNumberAndFallsBackToModeOnlyWithoutName() {
        assertEquals("402", barPartName(Mode.BUS, "402", "버스", more))
        assertEquals("간선 470", barPartName(Mode.BUS, "간선 470", "버스", more))
        assertEquals("버스", barPartName(Mode.BUS, null, "버스", more))
        assertEquals("버스", barPartName(Mode.BUS, "  ", "버스", more))
    }

    @Test fun multipleLinesShortenLikeTheMapLabelAndKeepTheSuffixTogether() {
        val name = barPartName(Mode.BUS, "402 / 405 / 470", "버스", more)
        assertEquals("402 외 2", plain(name))
        // "외 2"는 이음 공백으로 붙어 "402 외 / 2"처럼 갈라지지 않는다.
        assertEquals("402${nbsp}외${nbsp}2", name)
        assertEquals("2호선 외 1", plain(barPartName(Mode.SUBWAY, "2호선 / 신분당선", "지하철", more)))
    }

    @Test fun subwayWalkCarAndTaxiKeepTheirExistingWords() {
        assertEquals("2호선", barPartName(Mode.SUBWAY, "2호선", "지하철", more))
        assertEquals("지하철", barPartName(Mode.SUBWAY, "", "지하철", more))
        assertEquals("도보", barPartName(Mode.WALK, null, "도보", more))
        assertEquals("택시", barPartName(Mode.CAR, "무시", "택시", more))
    }

    @Test fun barLabelLineBreaksOnlyBetweenParts() {
        val line = barLabelLine(listOf("402${nbsp}외${nbsp}1" to "12분", "도보" to "1분 미만", "2호선" to "20분"))
        assertEquals("402 외 1 12분 · 도보 1분 미만 · 2호선 20분", plain(line))
        // 줄을 바꿀 수 있는 보통 띄어쓰기는 구분점 뒤에만 있다.
        assertEquals(listOf("402 외 1 12분 ·", "도보 1분 미만 ·", "2호선 20분"), line.split(' ').map(::plain))
        assertEquals(2, line.count { it == ' ' })
        // 노선 이름 안의 띄어쓰기는 그대로 둬 긴 이름은 어절 사이에서 꺾는다.
        assertEquals("견본 광역 노선${nbsp}3분", barLabelLine(listOf("견본 광역 노선" to "3분")))
    }

    @Test fun legendNamesKeepEveryLineAndTheModeWordForBuses() {
        assertEquals("버스 402 / 405", legendLineName(Mode.BUS, "402 / 405", "버스"))
        assertEquals("버스", legendLineName(Mode.BUS, null, "버스"))
        assertEquals("2호선", legendLineName(Mode.SUBWAY, "2호선", "지하철"))
        assertEquals("지하철", legendLineName(Mode.SUBWAY, " ", "지하철"))
    }

    @Test fun legendColorsAreTheDrawnMapLineColors() {
        // 점은 바로 옆 지도 선과 같은 색이다: 지도는 어두운 화면에서도 밝은 지도 값(MapRouteColors)으로 그린다.
        assertEquals(MapRouteColors.transit, legendLineColor(Mode.BUS, "402"))
        assertNotEquals(DarkScheme.primary, legendLineColor(Mode.BUS, "402"))
        assertEquals(TransitLineColors.of("2호선"), legendLineColor(Mode.SUBWAY, "2호선"))
        // 한 노선으로 정해지지 않으면 색을 추측하지 않는다(지도 선과 같다).
        assertEquals(MapRouteColors.transit, legendLineColor(Mode.SUBWAY, "2호선 / 3호선"))
        assertEquals(MapRouteColors.transit, legendLineColor(Mode.SUBWAY, "견본선"))
        listOf(Mode.BUS to "402 / 405", Mode.SUBWAY to "3호선", Mode.SUBWAY to null).forEach { (mode, line) ->
            assertEquals(RouteLinePolicy.lineColor(mode, line), legendLineColor(mode, line))
        }
    }

    @Test fun lowContrastDotsGetTheOutlineRing() {
        val card = LightScheme.surfaceContainer
        // 밝은 카드 면 대비 3:1 미만(3호선·9호선·경의중앙)은 테두리, 2호선·청록은 없다.
        listOf("3호선", "9호선", "경의중앙").forEach { assertTrue(it, legendDotNeedsOutline(TransitLineColors.of(it)!!, card)) }
        assertFalse(legendDotNeedsOutline(TransitLineColors.of("2호선")!!, LightScheme.surface))
        assertFalse(legendDotNeedsOutline(LightScheme.primary, card))
        // 어두운 면에서는 1호선이 3:1 미만이다(DESIGN 2.5).
        assertTrue(legendDotNeedsOutline(TransitLineColors.of("1호선")!!, DarkScheme.surfaceContainer))
        // 지도 색 청록 점: 밝은 면에서는 테두리가 없고, 어두운 결과 카드 면에서는 3:1 미만이라 테두리를 두른다.
        assertFalse(legendDotNeedsOutline(MapRouteColors.transit, LightScheme.surfaceContainer))
        assertTrue(legendDotNeedsOutline(MapRouteColors.transit, DarkScheme.surfaceContainer))
    }

    @Test fun hiddenStopLabelsPointAtTheLegendOnlyWhereItIsShown() {
        val a = LatLng(37.5547, 126.9707)
        val b = LatLng(a.latitude + 0.00003, a.longitude)
        val route = Route(listOf(
            Leg(Mode.BUS, listOf(a, b), Duration.ofMinutes(2), "정류장", "환승", transitStepIndex = 0, lineName = "402 / 405"),
            Leg(Mode.BUS, listOf(b, LatLng(37.60, a.longitude)), Duration.ofMinutes(20), "환승", "종점", transitStepIndex = 1, lineName = "7016"),
        ))
        val base = MapState(routes = listOf(route), origin = NamedPlace("출발", a), destination = NamedPlace("도착", LatLng(37.60, a.longitude)))
        val sizes = MarkSizes(marker = 32f, tail = 6f, gap = 4f, originWidth = 60f, destinationWidth = 60f, stopRadius = 7f, labelHeight = 20f,
            vehicle = 32f, currentLocation = 21f, sunRay = 40f, labelWidth = { 80f })
        val project = { p: LatLng -> ((p.longitude - a.longitude) * 1e5).toFloat() to ((a.latitude - p.latitude) * 1e5).toFloat() }
        fun labels(state: MapState) = state.marks(sizes, project).filter { it.kind == MarkKind.STOP_LABEL }
        assertEquals(2, labels(base).size)
        assertTrue(labels(base).all { it.fallback == Fallback.TALKBACK_SUMMARY })
        val legend = base.copy(lineLegend = true)
        assertTrue(labels(legend).all { it.fallback == Fallback.LINE_LEGEND })
        // 두 이름표가 거의 한 점에서 같은 쪽(북쪽으로 가는 선의 오른쪽)에 붙어 하나는 숨는다. 숨긴 이름표의 정보는 범례에 남는다.
        val hidden = markerLayout(legend.marks(sizes, project)).zip(legend.marks(sizes, project)).filter { (p, _) -> p.hidden }.map { it.second }
        assertTrue("one of the crowded labels hides", hidden.isNotEmpty())
        assertTrue(hidden.all { it.fallback == Fallback.LINE_LEGEND })
        // 재생 중에는 정보 카드가 지금·다음 노선을 남긴다(#152, 그대로).
        val playing = legend.copy(cursor = MapCursor(a, 0.0, 90.0, 30.0), routeProgress = 0f)
        assertTrue(labels(playing).all { it.fallback == Fallback.INFO_CARD })
    }
}
