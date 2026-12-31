package com.sunseat.app.ui.map

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.data.route.TransitLegDetail
import com.sunseat.app.data.route.TransitRouteOption
import com.sunseat.app.data.route.TransitRouteType
import com.sunseat.app.data.route.TransitVehicle
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.components.OverlayKey
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.RouteBarLabelLinesKey
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.result.RESULT_LINE_LEGEND_TAG
import com.sunseat.app.ui.result.ResultActions
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.ResultScreen
import com.sunseat.app.ui.result.ResultUiState
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.withoutWordJoiners
import com.sunseat.app.ui.wordJoinerPaths
import java.time.Duration
import java.time.LocalDateTime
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
 * #286: 버스 두 번 + 지하철 한 번 경로에서 선택 미리보기와 자리 결과 화면이 각 색 구간의 노선을 글자로 보여 준다(DESIGN 11.1 안 A).
 * - 시간 막대 라벨: 버스도 노선 번호("402 외 1 3분"), 구간 사이에서만 줄바꿈.
 * - 범례 줄: 색 점 + 노선 이름. 지도 이름표가 숨어도 화면에 남는다(숨긴 이름표의 정보가 남는 곳 = 범례).
 * - TalkBack: 정보를 잃지 않고 같은 노선 번호를 두 번 읽지 않는다.
 * 기본 경로와 Android 13 이하 대체 경로(단어 결합 문자, #284) 둘 다 돈다. 기준 이미지는 기본 경로에서만 찍는다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
class RouteLineLegendTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths

        // 서울역 → 강남역(공개 POI). 정류장은 POI에서 조금 옮긴 지어낸 자리다. 첫 버스는 아주 짧아 두 노선 이름표가 거의 한 점에 몰린다.
        private val seoul = LatLng(37.5547, 126.9707)
        private val gangnam = LatLng(37.4979, 127.0276)
        private val stopA = LatLng(seoul.latitude - 0.0003, seoul.longitude)
        private val stopB = LatLng(stopA.latitude - 0.00005, stopA.longitude + 0.00005)
        private val stopC = LatLng(37.52, 127.0)
        private val stopD = LatLng(stopC.latitude, stopC.longitude + 0.0005)
        val route = Route(listOf(
            Leg(Mode.WALK, listOf(seoul, stopA), Duration.ofMinutes(2), "서울역", "견본 정류장"),
            Leg(Mode.BUS, listOf(stopA, stopB), Duration.ofMinutes(3), "견본 정류장", "견본 환승 정류장", transitStepIndex = 0, lineName = "402 / 405"),
            Leg(Mode.BUS, listOf(stopB, stopC), Duration.ofMinutes(15), "견본 환승 정류장", "견본 하차 정류장", transitStepIndex = 1, lineName = "7016"),
            Leg(Mode.WALK, listOf(stopC, stopD), Duration.ofMinutes(3), "견본 하차 정류장", "견본역"),
            Leg(Mode.SUBWAY, listOf(stopD, gangnam), Duration.ofMinutes(18), "견본역", "강남", transitStepIndex = 2, lineName = "3호선"),
        ))
        val request = TripRequest(NamedPlace("서울역", seoul), NamedPlace("강남역", gangnam), TravelMode.TRANSIT, null, SunGoal.AVOID)
        val option = TransitRouteOption(route, TransitRouteType.BUS_AND_SUBWAY, Duration.ofMinutes(41), 12000, 2, 1650, listOf(
            TransitLegDetail(emptyList(), emptyList(), ""),
            TransitLegDetail(listOf(TransitVehicle("402", "간선"), TransitVehicle("405", "간선")), emptyList(), ""),
            TransitLegDetail(listOf(TransitVehicle("7016", "지선")), emptyList(), ""),
            TransitLegDetail(emptyList(), emptyList(), ""),
            TransitLegDetail(listOf(TransitVehicle("3호선", "일반")), emptyList(), ""),
        ))
        const val NAMES = "버스 402 / 405 → 버스 7016 → 3호선"
    }

    private val names = listOf("버스 402 / 405", "버스 7016", "3호선")

    private fun fontDensity(fontScale: Float, mapKey: Boolean? = null, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW,
                LocalMapKeyAvailable provides mapKey) { content() }
        }
    }

    private fun openPreview(fontScale: Float = 1f, dark: Boolean = false) {
        val item = option.toUi(0, LocalDateTime.of(2026, 11, 15, 9, 0), false)
        var state by mutableStateOf(CandidatesState.Options(listOf(item)))
        fontDensity(fontScale) {
            val sheet = androidx.compose.material3.rememberBottomSheetScaffoldState()
            SunSeatTheme(darkTheme = dark) {
                CandidatesScreen(request, state, CandidatesActions(onHighlight = { state = state.copy(selectedId = it.id) }), now = LocalDateTime.of(2026, 11, 15, 9, 0), scaffoldState = sheet)
            }
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.onNodeWithTag("candidate_0").performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
        compose.onNodeWithTag("candidates_preview_sheet").assertExists()
    }

    private fun openResult(fontScale: Float = 1f, dark: Boolean = false, mapKey: Boolean? = null) {
        val result = ResultFixtures.advisor(90.0, 30.0).advise(route, ResultFixtures.departure, SunGoal.AVOID)
        fontDensity(fontScale, mapKey) {
            SunSeatTheme(darkTheme = dark) {
                ResultScreen(request, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(RESULT_LINE_LEGEND_TAG, useUnmergedTree = true).performScrollTo()
        compose.waitForIdle()
        // 본문은 아래 행동 바 밑으로 지나간다. 범례 줄을 행동 바 위로 올려 보이는 상태에서 본다(지도도 함께 보이게 가운데쯤).
        // 행동이 본문 끝에 있는 큰 글자(#347)에서는 행동 바가 없으므로 화면 아래끝을 기준으로 삼는다.
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        fun capsule() = compose.onAllNodes(SemanticsMatcher.expectValue(OverlayKey, "result_actions_capsule"), useUnmergedTree = true).fetchSemanticsNodes()
            .singleOrNull()?.boundsInRoot ?: screen.copy(top = screen.bottom)
        val legend = compose.onNodeWithTag(RESULT_LINE_LEGEND_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        compose.onNode(androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(com.sunseat.app.ui.result.ResultBodyPaddingKey)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, legend.bottom - (capsule().top - legend.height * 2)) }
        compose.waitForIdle()
        val shown = compose.onNodeWithTag(RESULT_LINE_LEGEND_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("legend $shown sits above the bottom action bar ${capsule()}", shown.bottom <= capsule().top)
    }

    private fun legend(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()

    private fun entries(): List<SemanticsNode> = names.indices.map { compose.onNodeWithTag(lineLegendEntryTag(it), useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode() }

    /** 범례 항목 글: 이름이 그려져 있고, 띄어쓰기 사이에서만 줄을 바꾸고, 항목이 범례 줄 폭 안에 있으며, 낭독에서 숨는다. */
    private fun assertEntriesReadable(legend: SemanticsNode) {
        assertEquals(names, legend.config[LineLegendNamesKey])
        val texts = entries().map { entry ->
            assertTrue("entry inside the legend row", entry.boundsInRoot.left >= legend.boundsInRoot.left - 0.5f && entry.boundsInRoot.right <= legend.boundsInRoot.right + 0.5f)
            val text = entry.children.single { it.config.getOrNull(SemanticsActions.GetTextLayoutResult) != null && it.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { t -> t.text } in names }
            assertTrue("entry text is hidden from TalkBack", text.config.contains(SemanticsProperties.HideFromAccessibility))
            val layouts = mutableListOf<TextLayoutResult>()
            text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            val shown = layouts.single().layoutInput.text.text
            for (line in 0 until layouts.single().lineCount - 1) {
                val end = layouts.single().getLineEnd(line)
                assertTrue("'${shown.withoutWordJoiners()}' breaks inside a word", shown[end - 1] == ' ' || shown.getOrNull(end) == ' ')
            }
            shown.withoutWordJoiners()
        }
        assertEquals(names, texts)
    }

    /** 막대 라벨: 버스 노선 번호가 보이고, 구간("402 외 1 3분")이 줄 사이에서 갈라지지 않는다. */
    private fun assertBarLabel() {
        val lines = compose.onNodeWithTag("route_bar_label_0", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().config[RouteBarLabelLinesKey]
            .map { it.withoutWordJoiners() }
        assertEquals("도보 2분 · 402 외 1 3분 · 7016 15분 · 도보 3분 · 3호선 18분", lines.joinToString("").replace('\u00A0', ' ').trim())
        lines.dropLast(1).forEach { assertTrue("bar label '$it' breaks only after a part separator", it.endsWith("· ")) }
    }

    /** 막대 낭독은 예전 그대로다: 탑승 설명에 노선 전체가 한 번, 시간 라벨에는 수단 이름("버스 3분"). 줄인 "402 외 1"은 읽지 않는다. */
    private fun assertBarSpeech() {
        val spoken = compose.onNodeWithTag("route_bar_0", useUnmergedTree = true).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        assertEquals("도보 2분 → 버스 402 / 405 → 버스 7016 → 도보 3분 → 지하철 3호선; 도보 2분 · 버스 3분 · 버스 15분 · 도보 3분 · 3호선 18분", spoken)
        assertEquals(1, Regex("402").findAll(spoken).count())
    }

    @Test fun previewShowsEveryLineUnderTheMapAndReadsItOnce() {
        openPreview()
        val legend = legend("preview_lines")
        assertEntriesReadable(legend)
        // 낭독: 범례 줄 전체를 한 번(기존 노선 조합 글과 같다).
        assertEquals(listOf(NAMES), legend.config[SemanticsProperties.Text].map { it.text })
        assertBarLabel()
        assertBarSpeech()
        val map = compose.onNode(SemanticsMatcher.keyIsDefined(MapHiddenMarksKey)).fetchSemanticsNode().config
        val hiddenLabels = map[MapHiddenMarksKey].filter { it.first == MarkKind.STOP_LABEL.name }
        // 헛돌지 않게: 몰린 이름표 중 하나 이상이 실제로 숨는 상태에서 본다.
        assertTrue("a crowded stop label hides on the preview map: ${map[MapHiddenMarksKey]}", hiddenLabels.isNotEmpty())
        hiddenLabels.forEach { assertEquals(Fallback.LINE_LEGEND, it.second) }
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/candidates_preview_line_legend_light.png")
    }

    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun previewSmallScreenLargeText() {
        openPreview(fontScale = 1.5f)
        assertEntriesReadable(legend("preview_lines"))
        assertBarLabel()
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/candidates_preview_line_legend_small_large_light.png")
    }

    @Test fun resultLegendStaysWhenMapLabelsHide() {
        openResult()
        val legend = legend(RESULT_LINE_LEGEND_TAG)
        assertEntriesReadable(legend)
        // 지도 이름표: 거의 한 점에 몰린 두 버스 이름표 중 하나는 숨는다. 숨긴 이름표의 정보는 화면의 범례 줄에 남는다.
        val map = compose.onNode(SemanticsMatcher.keyIsDefined(MapHiddenMarksKey)).fetchSemanticsNode().config
        val hiddenLabels = map[MapHiddenMarksKey].filter { it.first == MarkKind.STOP_LABEL.name }
        assertTrue("a crowded stop label hides on the result map: ${map[MapHiddenMarksKey]}", hiddenLabels.isNotEmpty())
        hiddenLabels.forEach { assertEquals(Fallback.LINE_LEGEND, it.second) }
        // 낭독: 범례 줄은 읽지 않는다. 바로 위 지도 경로 요약이 모든 노선을 이미 읽는다(같은 내용을 두 번 읽지 않는다).
        assertTrue(legend.config.contains(SemanticsProperties.HideFromAccessibility))
        assertFalse(legend.config.contains(SemanticsProperties.Text))
        val summary = compose.onNode(SemanticsMatcher("route summary") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("선택 경로:") } == true
        }).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        listOf("402 / 405", "7016", "3호선").forEach { assertTrue("$it in '$summary'", summary.contains(it)) }
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_line_legend_light.png")
    }

    @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    @Test fun resultSmallScreenLargeTextDark() {
        openResult(fontScale = 1.5f, dark = true)
        assertEntriesReadable(legend(RESULT_LINE_LEGEND_TAG))
        // 작은 화면·큰 글자: 세 이름표 중 첫 버스("402 외 1", 출발 쪽)만 남고 7016·3호선 이름표가 숨는다. 세 노선 모두 범례 줄에는 남는다.
        val map = compose.onNode(SemanticsMatcher.keyIsDefined(MapHiddenMarksKey)).fetchSemanticsNode().config
        val hiddenLabels = map[MapHiddenMarksKey].filter { it.first == MarkKind.STOP_LABEL.name }
        assertEquals("7016 and 3호선 labels hide: ${map[MapHiddenMarksKey]}", 2, hiddenLabels.size)
        hiddenLabels.forEach { assertEquals(Fallback.LINE_LEGEND, it.second) }
        val boxes = map[MapMarkBoxesKey]
        val shownLabel = boxes.filter { it.first == MarkKind.STOP_LABEL.name }.map { it.second }.single()
        fun distance(a: ScreenBox, b: ScreenBox) = Math.hypot(((a.left + a.right) - (b.left + b.right)) / 2.0, ((a.top + a.bottom) - (b.top + b.bottom)) / 2.0)
        val origin = boxes.single { it.first == MarkKind.ORIGIN.name }.second
        val destination = boxes.single { it.first == MarkKind.DESTINATION.name }.second
        // 남은 이름표는 출발 쪽 첫 버스 것이다(3호선 이름표는 도착 쪽). 즉 3호선 이름표는 숨었다.
        assertTrue("the shown label $shownLabel is the first bus at the origin end ($origin, $destination)", distance(shownLabel, origin) < distance(shownLabel, destination))
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_line_legend_small_large_dark.png")
    }

    @Test fun resultMapUnavailableReadsTheLegendOnce() {
        openResult(mapKey = false)
        val legend = legend(RESULT_LINE_LEGEND_TAG)
        assertEntriesReadable(legend)
        assertEquals(MapAvailability.MISSING_KEY, compose.onNode(SemanticsMatcher.keyIsDefined(MapAvailabilityKey)).fetchSemanticsNode().config[MapAvailabilityKey])
        // 지도 경로 요약이 없으므로 범례 줄이 노선을 한 번 읽는다.
        compose.onNode(SemanticsMatcher("route summary") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("선택 경로:") } == true
        }).assertDoesNotExist()
        assertFalse(legend.config.contains(SemanticsProperties.HideFromAccessibility))
        assertEquals(listOf(NAMES), legend.config[SemanticsProperties.Text].map { it.text })
        // 같은 노선을 두 번 읽지 않는다: 낭독되는 글 가운데 "402 / 405"는 범례 줄 한 곳에만 있다.
        val spoken = compose.onAllNodes(SemanticsMatcher("402 spoken") { node ->
            !node.config.contains(SemanticsProperties.HideFromAccessibility) &&
                (node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
                    .any { it.withoutWordJoiners().contains("402 / 405") }
        }, useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(listOf(legend.id), spoken.map { it.id })
    }

    @Test fun carResultHasNoLegend() {
        val car = ResultFixtures.carRoute
        val result = ResultFixtures.advisor(90.0, 30.0).advise(car, ResultFixtures.departure, SunGoal.AVOID)
        fontDensity(1f) {
            SunSeatTheme { ResultScreen(ResultFixtures.carRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(), animateIn = false, zone = ResultFixtures.zone) }
        }
        compose.waitForIdle()
        compose.onNodeWithTag(RESULT_LINE_LEGEND_TAG, useUnmergedTree = true).assertDoesNotExist()
    }
}
