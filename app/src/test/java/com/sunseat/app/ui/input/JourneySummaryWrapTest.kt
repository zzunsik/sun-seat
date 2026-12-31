package com.sunseat.app.ui.input

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.Paragraph
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.withoutWordJoiners
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesFixtures
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.result.RESULT_JOURNEY_NAMES_TAG
import com.sunseat.app.ui.result.ResultActions
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.ResultScreen
import com.sunseat.app.ui.result.ResultUiState
import com.sunseat.app.ui.theme.SunSeatTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * #242: 320dp·1.5배에서 축약 여정 바의 "출발 → 도착" 줄이 "국립중앙박물관 어린 / 이박물관 → 서울…"처럼 어절 안에서 꺾였다.
 * 축약 여정 글([JourneySummary])은 후보 완전 확장·미리보기의 상단 바와 결과의 상단 캡슐이 함께 쓴다. 세 곳 모두
 * 띄어쓰기 사이에서만 줄을 바꾸고(DESIGN 4.4), 2줄까지 줄바꿈 후 말줄임(DESIGN 5.1)은 그대로다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h640dp-xxhdpi")
class JourneySummaryWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상, `Phrase`)과 Android 13 이하 대체 경로(단어 결합 문자, #284). 기준 이미지는 기본 경로에서만 찍는다. */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    // 이슈의 공개 장소 이름.
    private val fromName = "국립중앙박물관 어린이박물관"
    private val toName = "서울특별시청 서소문청사 정문"
    private val now = LocalDateTime.of(2026, 11, 15, 9, 0)

    private fun TripRequest.named(from: String = fromName, to: String = toName) =
        copy(origin = this.origin.copy(name = from), destination = this.destination.copy(name = to))

    private fun content(fontScale: Float, dark: Boolean = false, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme(darkTheme = dark) { content() }
            }
        }
    }

    /** 결과 화면. [bars]면 시스템 바 자리(위·아래 24dp)를 비운다(OverlayInvariantTest와 같은 방식). */
    private fun result(fontScale: Float = 1.5f, dark: Boolean = false, from: String = fromName, to: String = toName, bars: Boolean = false) {
        val request = ResultFixtures.transitRequest.named(from, to)
        val advice = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, request.goal)
        content(fontScale, dark) {
            if (bars) Box(Modifier.windowInsetsPadding(WindowInsets(top = 24.dp, bottom = 24.dp))) {
                ResultScreen(request, ResultUiState(request.goal, ResultFixtures.departure, advice), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
            } else ResultScreen(request, ResultUiState(request.goal, ResultFixtures.departure, advice), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
        }
        compose.waitForIdle()
    }

    /** 후보 목록. [preview]면 첫 후보를 눌러 미리보기를 열고, 아니면 시트를 완전히 펼쳐 축약 여정 바를 띄운다. */
    @OptIn(ExperimentalMaterial3Api::class)
    private fun candidates(preview: Boolean, fontScale: Float = 1.5f, departure: LocalDateTime? = CandidatesFixtures.transitRequest.departure, bars: Boolean = false) {
        val request = CandidatesFixtures.transitRequest.named().copy(departure = departure)
        val items = CandidatesFixtures.options.toUi(now)
        lateinit var sheet: androidx.compose.material3.BottomSheetScaffoldState
        lateinit var scope: CoroutineScope
        var state by mutableStateOf(CandidatesState.Options(items))
        content(fontScale) {
            sheet = rememberBottomSheetScaffoldState()
            scope = rememberCoroutineScope()
            Box(if (bars) Modifier.windowInsetsPadding(WindowInsets(top = 24.dp, bottom = 24.dp)) else Modifier) {
                CandidatesScreen(request, state, CandidatesActions(onHighlight = { state = state.copy(selectedId = it.id) }), now = now, scaffoldState = sheet)
            }
        }
        compose.mainClock.advanceTimeBy(5000)
        if (preview) {
            compose.onNodeWithTag("candidate_${items.first().id}").performSemanticsAction(SemanticsActions.OnClick)
        } else {
            compose.runOnIdle { scope.launch { sheet.bottomSheetState.expand() } }
        }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
        if (preview) compose.onNodeWithTag("candidates_preview_sheet").assertExists()
        compose.onNodeWithTag("candidates_journey_bar").assertExists()
    }

    private var summaryWidth by mutableStateOf(0.dp)
    private var summaryNames by mutableStateOf("" to "")

    /**
     * 축약 여정 글만 [width] 폭에 두고 "출발 → 도착" 줄의 배치를 돌려준다(줄바꿈·말줄임 규칙 확인용).
     * 다시 부르면 같은 화면에서 이름과 폭만 바꾼다. 글자 배율은 첫 호출 값으로 고정된다.
     */
    private fun summary(from: String, to: String, width: Dp, fontScale: Float = 1f): TextLayoutResult {
        showSummary(from, to, width, fontScale)
        val layout = titleLayout(from, to)
        assertEquals("requested width is applied", with(compose.density) { width.roundToPx() }, layout.size.width)
        return layout
    }

    /** [summary]처럼 축약 여정 글만 [width] 폭에 두되, 이어 쓴 배치를 기대하지 않는다(나눔 확인용). 판단에 쓴 폭이 [width]인지 본다. */
    private fun showSummary(from: String, to: String, width: Dp, fontScale: Float = 1f): JourneyTitleLayout {
        val first = summaryWidth == 0.dp
        summaryNames = from to to
        summaryWidth = width
        if (first) content(fontScale) { JourneySummary(summaryNames.first, summaryNames.second, "대중교통 · 지금 출발", Modifier.width(summaryWidth)) }
        compose.waitForIdle()
        val title = title(from, to)
        for (line in title.lines) assertEquals("requested width is applied", with(compose.density) { width.roundToPx() }, line.layoutInput.constraints.maxWidth)
        return title
    }

    /**
     * "출발 → 도착" 줄의 실제 배치(#283: 이어 쓴 한 글 또는 나눈 두 줄). 전체 이름으로 찾으므로 낭독 글(semantics)이
     * 나눔과 관계없이 "출발 → 도착" 한 문장이고, 이름이 잘리거나 보이지 않는 글자가 섞이지 않았음도 함께 본다.
     */
    private fun title(from: String = fromName, to: String = toName): JourneyTitleLayout =
        compose.onNodeWithText("$from → $to", useUnmergedTree = true).fetchSemanticsNode().config[JourneyTitleKey]

    /** 이어 쓴 "출발 → 도착" 줄의 배치. 나눈 배치면 실패한다. 그린 글의 배치(GetTextLayoutResult)와 판단에 쓴 배치가 같은지도 본다. */
    private fun titleLayout(from: String = fromName, to: String = toName): TextLayoutResult {
        val title = title(from, to)
        assertFalse("joined title expected", title.split)
        val node = compose.onNodeWithText("$from → $to", useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertEquals("drawn lines match the measured lines", title.lines.single().lines(), layouts.single().lines())
        return layouts.single()
    }

    /** 나눈 배치(#283): 출발지 줄과 "→ 도착지" 줄. 각각 한 줄이다. */
    private fun splitLines(from: String = fromName, to: String = toName): Pair<TextLayoutResult, TextLayoutResult> {
        val title = title(from, to)
        assertTrue("split title expected", title.split)
        val (first, second) = title.lines
        assertEquals(1, first.lineCount)
        assertEquals(1, second.lineCount)
        assertTrue("origin line", from.startsWith(first.visible().removeSuffix("…").trimEnd()))
        assertTrue("destination line starts with the arrow: ${second.visible()}", second.visible().startsWith("→ "))
        return first to second
    }

    /** 말줄임을 반영한 보이는 글(말줄임한 자리는 "…"). 대체 경로의 단어 결합 문자는 빼고 원문 글자로 견준다. */
    private fun TextLayoutResult.visible(): String {
        val last = lineCount - 1
        val end = getLineEnd(last, visibleEnd = true)
        return (shown().substring(0, end) + if (isLineEllipsized(last)) "…" else "").withoutWordJoiners()
    }

    private fun TextLayoutResult.shown() = layoutInput.text.text
    private fun TextLayoutResult.lines() = (0 until lineCount).map { shown().substring(getLineStart(it), getLineEnd(it)) }
    private fun TextLayoutResult.ellipsized() = isLineEllipsized(lineCount - 1)

    /** 2줄이고(한 줄이면 줄바꿈을 검사하지 못한다), 줄이 바뀌는 자리는 띄어쓰기다. */
    private fun assertBreaksBetweenWords(layout: TextLayoutResult) {
        val shown = layout.shown()
        assertEquals("2 lines: ${layout.lines()}", 2, layout.lineCount)
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue("breaks inside a word at line $line: ${layout.lines()}", shown[end - 1].isWhitespace() || shown[end].isWhitespace())
        }
    }

    /**
     * 말줄임과 함께 쓸 때 첫 줄을 비워 두지 않는다: 첫 줄에 들어가는 어절은 모두 첫 줄에 있다.
     * 줄 길이를 고르게 맞추는 줄바꿈은 잘리기 전의 모든 줄을 기준으로 맞춰, 2줄에서 자르면 첫 줄이 짧아지고 보이는 이름이 줄어든다.
     */
    private fun assertFirstLineFull(layout: TextLayoutResult) {
        val input = layout.layoutInput
        fun width(text: String) = Paragraph(text, input.style, Constraints(), input.density, input.fontFamilyResolver, defaultLocaleList = LocaleList("ko-KR")).maxIntrinsicWidth
        val words = layout.shown().split(' ')
        var fit = 1
        while (fit < words.size && width(words.take(fit + 1).joinToString(" ")) <= layout.size.width) fit++
        val firstLine = layout.lines().first().trim().split(' ').size
        assertEquals("first line holds every word that fits: ${layout.lines()}", fit, firstLine)
    }

    private fun assertNamesLine(shown: Boolean, from: String = fromName, to: String = toName) {
        if (!shown) {
            compose.onNodeWithTag(RESULT_JOURNEY_NAMES_TAG).assertDoesNotExist()
            return
        }
        compose.onNodeWithTag(RESULT_JOURNEY_NAMES_TAG).assertExists()
        // 말줄임 없이 전체 이름이 보인다.
        for (name in listOf(from, to)) {
            val node = compose.onNode(hasText(name) and hasAnyAncestor(hasTestTag(RESULT_JOURNEY_NAMES_TAG)), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            // 말줄임 여부는 줄 말줄임과 보이는 끝으로 본다(짧은 글은 hasVisualOverflow가 단락 폭 기준이라 참으로 나온다).
            assertEquals("$name is shown in full without ellipsis", name, layouts.single().visible())
            assertTrue("$name is hidden from TalkBack (the capsule reads it)", node.config.contains(SemanticsProperties.HideFromAccessibility))
        }
    }

    // #242 재현 → #283: 결과 상단 캡슐, 320dp·1.5배, 긴 출발 → 긴 도착. 출발지가 "→"와 한 줄에 들지 않아 두 줄로 나눈다.
    @Test fun resultCapsuleSmallLargeBreaksBetweenWords() {
        result()
        val (first, second) = splitLines()
        assertEquals("국립중앙박물관 어…", first.visible())
        assertEquals("→ 서울특별시청 …", second.visible())
        assertTrue(title().truncated)
        assertNamesLine(shown = true)
        // 본문 이름 줄은 위 캡슐 아래에서 시작한다(측정한 캡슐 높이로 여백을 둔다).
        compose.assertNoTextUnderOverlays(floatingOverScroll = setOf("result_actions_capsule"))
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_long_small_large_light.png")
    }

    @Test fun resultCapsuleSmallLargeDark() {
        result(dark = true)
        splitLines()
        assertNamesLine(shown = true)
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_long_small_large_dark.png")
    }

    // 같은 부품을 쓰는 후보 완전 확장의 축약 여정 바와 미리보기 상단 바.
    @Test fun candidatesExpandedBarSmallLargeBreaksBetweenWords() {
        candidates(preview = false)
        val (first, second) = splitLines()
        assertTrue(first.visible().startsWith("국립중앙박물관"))
        assertTrue(second.visible().startsWith("→ 서울특별시청"))
    }

    @Test fun previewBarSmallLargeBreaksBetweenWords() {
        candidates(preview = true)
        val (first, second) = splitLines()
        assertTrue(first.visible().startsWith("국립중앙박물관"))
        assertTrue(second.visible().startsWith("→ 서울특별시청"))
    }

    // 짧은 출발 → 긴 도착(#283): 출발지가 "→"와 한 줄에 들어가므로 지금처럼 이어 2줄까지 줄바꿈하고, 도착지가 잘리므로 본문 줄을 보인다.
    @Test fun resultCapsuleShortOriginLongDestinationJoins() {
        result(from = "서울역")
        val layout = titleLayout("서울역", toName)
        assertBreaksBetweenWords(layout)
        assertTrue(layout.ellipsized())
        assertTrue(title("서울역", toName).truncated)
        assertNamesLine(shown = true, from = "서울역")
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_short_long_small_large_light.png")
    }

    @Test fun resultCapsuleSmallBreaksBetweenWords() {
        result(fontScale = 1f, from = "서울역")
        val layout = titleLayout("서울역", toName)
        assertBreaksBetweenWords(layout)
        assertFirstLineFull(layout)
    }

    // 2배에서도 출발지가 "→"와 한 줄에 들어가면 이어 쓰고 어절 사이에서 줄을 바꾼다.
    @Test fun resultCapsuleSmallHugeBreaksBetweenWords() {
        result(fontScale = 2f, from = "서울", to = "어린이대공원 정문 강남역 신분당선")
        val layout = titleLayout("서울", "어린이대공원 정문 강남역 신분당선")
        assertBreaksBetweenWords(layout)
        assertFirstLineFull(layout)
    }

    // 2줄 말줄임(DESIGN 5.1)은 이어 쓸 때 그대로다: 2줄에 다 못 담으면 둘째 줄 끝에서 말줄임하고, 둘째 줄은 폭을 채운다.
    @Test fun longNamesStillEllipsizeOnSecondLine() {
        val from = "가상구 예시동"
        val to = "견본 문화체육센터 정문 앞 버스 정류장 견본시 예시로 아주 긴 이름의 공공도서관 별관"
        for (width in listOf(200.dp, 240.dp, 280.dp, 320.dp)) {
            summary(from, to, width)
            val layout = titleLayout(from, to)
            assertBreaksBetweenWords(layout)
            assertFalse("$width: first line is not ellipsized", layout.isLineEllipsized(0))
            assertTrue("$width: second line is ellipsized", layout.ellipsized())
            assertFirstLineFull(layout)
            // 둘째 줄은 말줄임 전까지 폭을 채운다(어절이 남았는데 줄을 비워 두고 말줄임하지 않는다).
            val em = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
            assertTrue("$width: second line fills the width ${layout.getLineRight(1)} of ${layout.size.width}", layout.getLineRight(1) >= layout.size.width - 2 * em)
        }
    }

    // 2줄에 들어가는 이름은 말줄임하지 않는다.
    @Test fun namesThatFitTwoLinesAreNotEllipsized() {
        val layout = summary("서울역 버스환승센터", "강남역 신분당선", 200.dp)
        assertBreaksBetweenWords(layout)
        assertFalse(layout.ellipsized())
        assertFirstLineFull(layout)
    }

    // 한 줄에 들어가는 이름은 한 줄 그대로다.
    @Test fun shortNamesStayOnOneLine() {
        result(fontScale = 1f, from = "서울역", to = "광화문")
        val layout = titleLayout("서울역", "광화문")
        assertEquals(1, layout.lineCount)
        assertFalse(layout.ellipsized())
    }

    // 이어 쓸 때 줄보다 긴 어절(#242): 짧은 출발 뒤 띄어쓰기 없는 긴 도착지는 다음 줄로 이어 그 줄을 채운 뒤 말줄임한다
    // (어절이 통째로 사라지거나 첫 줄이 말줄임되지 않는다).
    @Test fun wordLongerThanLineContinuesOnNextLine() {
        val to = "견본광역시예시구문화체육센터정문앞버스정류장견본광역시"
        for (width in listOf(160.dp, 240.dp)) {
            val layout = summary("강남", to, width, fontScale = 1.5f)
            assertEquals("$width: ${layout.lines()}", 2, layout.lineCount)
            assertFalse("$width: first line is not ellipsized", layout.isLineEllipsized(0))
            assertTrue("$width: the long word is ellipsized on the second line", layout.ellipsized())
            val second = layout.visible().substringAfter("→ ").removeSuffix("…")
            assertTrue("$width: second line holds the start of the long word: $second", second.length >= 4 && to.startsWith(second))
            val em = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
            assertTrue("$width: second line fills the width ${layout.getLineRight(1)} of ${layout.size.width}", layout.getLineRight(1) >= layout.size.width - 2 * em)
        }
    }

    // 짧은 어절 뒤에 줄보다 긴 어절이 와도(이어 쓸 때) 띄어쓰기에서 줄을 바꾸고, 긴 어절은 둘째 줄에서 말줄임한다.
    @Test fun shortWordThenWordLongerThanLine() {
        val layout = summary("서울", "가상 견본광역시예시구문화체육센터정문앞버스정류장", 160.dp, fontScale = 1.5f)
        assertBreaksBetweenWords(layout)
        assertFalse(layout.isLineEllipsized(0))
        assertTrue(layout.ellipsized())
    }

    // 띄어쓰기 없는 긴 출발지(#283): 나눠서 출발지 줄에서 말줄임하고 둘째 줄에 도착지가 보인다.
    @Test fun noSpaceLongOriginEllipsizesOnOriginLine() {
        val from = "견본광역시예시구문화체육센터정문앞버스정류장"
        showSummary(from, "강남역", 160.dp, fontScale = 1.5f)
        val (first, second) = splitLines(from, "강남역")
        assertTrue("origin line is ellipsized: ${first.visible()}", first.isLineEllipsized(0))
        assertTrue("first line is filled: ${first.visible()}", first.visible().length >= 4)
        assertEquals("→ 강남역", second.visible())
    }

    // 짧은 어절 뒤에 줄보다 긴 어절이 오는 출발지도 나눠서 출발지 줄에서 말줄임하고 도착지를 둘째 줄에 둔다.
    @Test fun shortWordThenLongWordOriginEllipsizesOnOriginLine() {
        val from = "서울 견본광역시예시구문화체육센터정문앞버스정류장"
        showSummary(from, "강남역", 160.dp, fontScale = 1.5f)
        val (first, second) = splitLines(from, "강남역")
        assertTrue(first.visible().startsWith("서울 "))
        assertTrue(first.isLineEllipsized(0))
        assertEquals("→ 강남역", second.visible())
    }

    // 영문·숫자 이름도 이어 쓸 때 띄어쓰기에서만 줄을 바꾼다(글 언어를 ko-KR로 줘도 같다).
    @Test fun latinNamesBreakBetweenWords() {
        val layout = summary("Seoul Station", "Gangnam Station Exit 11 Bus Transfer Center 2", 200.dp)
        assertBreaksBetweenWords(layout)
        assertTrue(layout.ellipsized())
        assertFirstLineFull(layout)
    }

    // 영문 긴 출발지는 나눈다.
    @Test fun latinLongOriginSplits() {
        showSummary("Seoul Station Bus Transfer Center 2", "Gangnam Station Exit 11", 200.dp)
        val (first, second) = splitLines("Seoul Station Bus Transfer Center 2", "Gangnam Station Exit 11")
        assertTrue(first.isLineEllipsized(0))
        assertTrue(second.visible().startsWith("→ Gangnam"))
    }

    // 나눔 경계(#283): "출발 →"가 폭에 들어가면 이어 쓰고, 넘으면 나눈다(경계 양쪽 1dp).
    @Test fun splitBoundaryIsTheOriginWithArrowWidth() {
        val from = "국립중앙박물관 어린이박물관"
        val layout = summary(from, toName, 320.dp)
        val input = layout.layoutInput
        val need = Paragraph("$from →", input.style, Constraints(), input.density, input.fontFamilyResolver).maxIntrinsicWidth
        val needDp = with(compose.density) { kotlin.math.ceil(need).toInt().toDp() }
        val heights = mutableListOf<Float>()
        val baselines = mutableListOf<Pair<Float, Float>>()
        for ((width, split) in listOf(needDp + 1.dp to false, needDp - 1.dp to true)) {
            summaryNames = from to toName
            summaryWidth = width
            compose.waitForIdle()
            val title = title(from, toName)
            assertEquals("$width (needs $needDp)", split, title.split)
            val top = compose.onNodeWithText("$from → $toName", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.let { heights += it.height; it.top }
            // 그린 두 이름 줄의 기준선(화면 좌표). 이어 쓰면 그린 글 배치, 나누면 그린 자리(첫 줄 0, 둘째 줄 secondTop).
            baselines += if (!split) titleLayout(from, toName).let { top + it.getLineBaseline(0) to top + it.getLineBaseline(1) }
                else title.lines.let { (a, b) -> top + a.getLineBaseline(0) to top + title.secondTop + b.getLineBaseline(0) }
        }
        // 나눠도 이름 2줄 높이와 두 줄의 기준선은 이어 쓴 2줄과 같다(바 높이·줄 간격이 바뀌지 않는다).
        assertEquals("split title keeps the joined two-line height", heights[0], heights[1], 0.5f)
        assertEquals("first line baseline", baselines[0].first, baselines[1].first, 0.5f)
        assertEquals("second line baseline", baselines[0].second, baselines[1].second, 0.5f)
    }

    // 이어 쓸 때와 나눌 때 모두 낭독 글은 "출발 → 도착" 한 문장이다(화살표 줄이 따로 읽히지 않는다).
    @Test fun spokenTitleIsOneSentenceEitherWay() {
        result()
        val node = compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode()
        val texts = node.children.flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.map { it.text }
        assertTrue("one sentence: $texts", "$fromName → $toName" in texts)
        assertFalse("no separate arrow line: $texts", texts.any { it.startsWith("→") })
    }

    // 넓은 화면·보통 글자에서는 캡슐에 전부 보이고 본문 줄이 없다.
    @Config(qualifiers = "w390dp-h800dp-xxhdpi")
    @Test fun wideNormalShowsAllNamesWithoutBodyLine() {
        result(fontScale = 1f)
        val title = title()
        assertFalse(title.truncated)
        assertNamesLine(shown = false)
    }

    // 짧은 이름은 본문 줄이 없다.
    @Test fun shortNamesHaveNoBodyLine() {
        result(fontScale = 1f, from = "서울역", to = "강남역")
        assertFalse(title("서울역", "강남역").truncated)
        assertNamesLine(shown = false)
    }

    // 본문 줄은 첫 프레임부터 있다: 나중에 나타나 결론 카드를 밀지 않는다.
    @Test fun bodyLineIsThereFromTheFirstFrame() {
        compose.mainClock.autoAdvance = false
        val request = ResultFixtures.transitRequest.named()
        val advice = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, request.goal)
        content(1.5f) {
            ResultScreen(request, ResultUiState(request.goal, ResultFixtures.departure, advice), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
        }
        compose.mainClock.advanceTimeByFrame()
        val names = compose.onNodeWithTag(RESULT_JOURNEY_NAMES_TAG).fetchSemanticsNode().boundsInRoot
        val heading = compose.onAllNodes(isHeading(), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(names, compose.onNodeWithTag(RESULT_JOURNEY_NAMES_TAG).fetchSemanticsNode().boundsInRoot)
        assertEquals(heading, compose.onAllNodes(isHeading(), useUnmergedTree = true).onFirst().fetchSemanticsNode().boundsInRoot)
        assertTrue("names line sits above the conclusion", names.bottom <= heading.top)
    }

    // 가로 화면(시스템 바 인셋 포함): 이슈의 이름은 넓은 캡슐에 전부 보이므로 본문 줄이 없다.
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeLongNamesFitWithoutBodyLine() {
        result(bars = true)
        assertFalse(title().split)
        assertFalse(title().truncated)
        assertNamesLine(shown = false)
        compose.assertNoTextUnderOverlays(floatingOverScroll = setOf("result_actions_capsule"))
    }

    // 가로 화면에서도 잘리면 나누고 본문 줄을 보인다. 띄어쓰기 없는 긴 출발지와 영문 도착지(본문 줄은 말줄임 없이 줄바꿈한다).
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeNoSpaceOriginLatinDestination() {
        val from = "견본광역시예시구문화체육센터정문앞버스정류장견본광역시예시구공공도서관별관"
        val to = "Gangnam Station Exit 11 Bus Transfer Center Sample Avenue North Gate"
        result(from = from, to = to, bars = true)
        val (first, second) = splitLines(from, to)
        assertTrue(first.isLineEllipsized(0))
        assertTrue(second.visible().startsWith("→ Gangnam"))
        assertTrue(title(from, to).truncated)
        assertNamesLine(shown = true, from = from, to = to)
        compose.assertNoTextUnderOverlays(floatingOverScroll = setOf("result_actions_capsule"))
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_nospace_latin_landscape_large.png")
    }

    // --- 조건 줄("대중교통 · 09:00 출발 · 09:40 도착", #318) ---

    /** [barTag] 안 조건 줄의 실제 배치. 원문([text])으로 찾으므로 낭독 글이 원문 그대로임도 함께 본다. */
    private fun conditionLayout(barTag: String, text: String): TextLayoutResult {
        val node = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(barTag)), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("spoken text is the original", listOf(text), node.config[SemanticsProperties.Text].map { it.text })
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
    }

    /** 결과 상단 캡슐의 조건 줄 원문. 캡슐의 낭독 글에서 제목이 아닌 글이다. */
    private fun resultCondition(from: String = fromName, to: String = toName): String {
        val bar = compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode()
        return bar.children.flatMap { it.config.getOrElse(SemanticsProperties.Text) { emptyList() } }.map { it.text }.single { it != "$from → $to" }
    }

    /** 줄이 바뀌는 자리는 모두 띄어쓰기이고, 글이 끝까지 보인다(잘림·말줄임 없음). */
    private fun assertConditionWholeWords(what: String, layout: TextLayoutResult) {
        val shown = layout.shown()
        for (line in 0 until layout.lineCount - 1) {
            val end = layout.getLineEnd(line)
            assertTrue("$what: breaks inside a word at line $line: ${layout.lines()}", shown[end - 1].isWhitespace() || shown[end].isWhitespace())
        }
        assertFalse("$what: not ellipsized", layout.ellipsized())
        assertEquals("$what: shown to the end", shown.trimEnd().length, layout.getLineEnd(layout.lineCount - 1, visibleEnd = true))
        assertFalse("$what: not cut in height", layout.didOverflowHeight)
        for (line in 0 until layout.lineCount) assertTrue("$what: line $line stays inside the width", layout.getLineRight(line) <= layout.size.width + 0.5f)
    }

    private fun assertResultCondition(what: String, lines: Int) {
        val text = resultCondition()
        assertTrue("schedule with arrival: $text", Regex("대중교통 · \\d\\d:\\d\\d 출발 · \\d\\d:\\d\\d 도착").matches(text))
        val layout = conditionLayout("result_journey_bar", text)
        assertConditionWholeWords(what, layout)
        assertEquals("$what: ${layout.lines()}", lines, layout.lineCount)
    }

    // 이슈의 재현 폭: 411dp·1.5배에서 "도 / 착"으로 꺾였다.
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun resultConditionLineBreaksBetweenWordsAt411Large() {
        result()
        assertResultCondition("411dp 1.5x", lines = 2)
        compose.assertNoTextUnderOverlays(floatingOverScroll = setOf("result_actions_capsule"))
        if (!wordJoiner) compose.onRoot().captureRoboImage("src/test/screenshots/result_condition_line_large_text_light.png")
    }

    @Test fun resultConditionLineBreaksBetweenWordsAt320Large() {
        result()
        assertResultCondition("320dp 1.5x", lines = 2)
        compose.assertNoTextUnderOverlays(floatingOverScroll = setOf("result_actions_capsule"))
    }

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test fun resultConditionLineStaysOnOneLineAtNormalText() {
        result(fontScale = 1f)
        assertResultCondition("411dp 1x", lines = 1)
    }

    // 여러 폭·글자 크기에서 조건 줄은 어절 사이에서만 바뀌고 끝까지 보인다. 후보 화면의 긴 날짜 조건도 같다.
    @Test fun conditionLineBreaksOnlyBetweenWordsAtEveryWidth() {
        val conditions = listOf("대중교통 · 22:30 출발 · 22:52 도착", "대중교통 · 11월 16일 23:30 출발", "자가용 · 지금 출발")
        var scale by mutableStateOf(1f)
        var width by mutableStateOf(160.dp)
        var condition by mutableStateOf(conditions.first())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                SunSeatTheme { JourneySummary("서울역", "강남역", condition, Modifier.width(width).testTag("summary")) }
            }
        }
        var wrapped = 0
        for (s in listOf(1f, 1.5f, 2f)) for (w in 120..320 step 10) for (c in conditions) {
            scale = s; width = w.dp; condition = c
            compose.waitForIdle()
            val layout = conditionLayout("summary", c)
            assertConditionWholeWords("${w}dp ${s}x", layout)
            if (layout.lineCount > 1) wrapped++
        }
        assertTrue("some conditions wrap: $wrapped", wrapped > 50)
    }

    private val longDeparture = LocalDateTime.of(2026, 11, 26, 23, 30)
    private val longCondition = "대중교통 · 11월 26일 23:30 출발"

    /** 320dp에서 긴 날짜가 가로 전체를 써도 두 줄이 되는 글자 크기. 1.5배는 뒤로 버튼 아래 한 줄이라(#362, `LongDateJourneyBarTest`) 바가 높아지지 않는다. */
    private val wrappingScale = 1.7f

    private fun box(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** 조건 줄이 축약 여정 바 안에 다 들어 있다(바 높이가 줄 수만큼 늘어난다). */
    private fun assertConditionInsideHeader() {
        val header = box("candidates_header")
        val text = compose.onNode(hasText(longCondition) and hasAnyAncestor(hasTestTag("candidates_journey_bar")), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("condition $text inside header $header", text.top >= header.top - 0.5f && text.bottom <= header.bottom + 0.5f)
    }

    // 조건 줄이 두 줄이 되어 바가 높아져도 완전히 펼친 목록 시트는 바 아래에서 시작한다.
    // 시트의 위끝은 손잡이의 위끝이다. candidates_sheet는 손잡이 아래 내용이라 그것만 보면 손잡이가 바를 덮어도 모른다.
    @Test fun expandedSheetStaysBelowTheTallerJourneyBar() {
        candidates(preview = false, fontScale = wrappingScale, departure = longDeparture)
        val layout = conditionLayout("candidates_journey_bar", longCondition)
        assertConditionWholeWords("expanded 320dp ${wrappingScale}x", layout)
        assertEquals(layout.lines().toString(), 2, layout.lineCount)
        assertConditionInsideHeader()
        val header = box("candidates_header")
        val handle = box("candidates_sheet_handle")
        assertTrue("sheet handle $handle below header $header", handle.top >= header.bottom - 0.5f)
        assertTrue("sheet ${box("candidates_sheet")} below header ${box("candidates_header")}", box("candidates_sheet").top >= box("candidates_header").bottom - 1f)
        compose.assertNoTextUnderOverlays()
    }

    // 미리보기: 바 → 지도 띠 → 시트 순서로 겹치지 않고, 지도 띠가 남는다.
    @Test fun previewMapStripStaysBetweenTheTallerBarAndTheSheet() {
        candidates(preview = true, fontScale = wrappingScale, departure = longDeparture)
        val layout = conditionLayout("candidates_journey_bar", longCondition)
        assertConditionWholeWords("preview 320dp ${wrappingScale}x", layout)
        assertEquals(layout.lines().toString(), 2, layout.lineCount)
        assertConditionInsideHeader()
        val header = box("candidates_header")
        val map = box("candidate_map")
        val sheet = box("candidates_preview_sheet")
        assertTrue("map $map below header $header", map.top >= header.bottom - 1f)
        assertTrue("map strip left between $header and $sheet", sheet.top - header.bottom >= with(compose.density) { 96.dp.toPx() })
        compose.assertNoTextUnderOverlays()
    }

    // 가로(시스템 바 인셋 포함)·1.5배: 왼쪽 바와 지도, 오른쪽 패널이 겹치지 않는다.
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapePreviewBarMapAndPanelDoNotOverlap() {
        candidates(preview = true, departure = longDeparture, bars = true)
        assertConditionWholeWords("landscape 1.5x", conditionLayout("candidates_journey_bar", longCondition))
        assertConditionInsideHeader()
        val header = box("candidates_header")
        val map = box("candidate_map")
        val panel = box("candidates_preview_sheet")
        assertTrue("map $map below header $header", map.top >= header.bottom - 1f && map.height > 0f)
        assertTrue("panel $panel beside header $header and map $map", panel.left >= header.right - 1f && panel.left >= map.right - 1f)
        compose.assertNoTextUnderOverlays()
    }

    // 가로 결과 캡슐(시스템 바 인셋 포함)의 조건 줄은 한 줄에 다 들어간다.
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeResultConditionLineFits() {
        result(bars = true)
        assertResultCondition("landscape 1.5x", lines = 1)
    }
}
