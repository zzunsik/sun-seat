package com.sunseat.app.ui.input

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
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
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesFixtures
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime

/**
 * #242: 320dp·1.5배에서 축약 여정 바의 "출발 → 도착" 줄이 "국립중앙박물관 어린 / 이박물관 → 서울…"처럼 어절 안에서 꺾였다.
 * 축약 여정 글([JourneySummary])은 후보 완전 확장·미리보기의 상단 바와 결과의 상단 캡슐이 함께 쓴다. 세 곳 모두
 * 띄어쓰기 사이에서만 줄을 바꾸고(DESIGN 4.4), 2줄까지 줄바꿈 후 말줄임(DESIGN 5.1)은 그대로다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h640dp-xxhdpi")
class JourneySummaryWrapTest {
    @get:Rule val compose = createComposeRule()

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

    private fun result(fontScale: Float = 1.5f, dark: Boolean = false, from: String = fromName, to: String = toName) {
        val request = ResultFixtures.transitRequest.named(from, to)
        val advice = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.transitRoute, ResultFixtures.departure, request.goal)
        content(fontScale, dark) {
            ResultScreen(request, ResultUiState(request.goal, ResultFixtures.departure, advice), ResultActions(), animateIn = false, zone = ResultFixtures.zone)
        }
        compose.waitForIdle()
    }

    /** 후보 목록. [preview]면 첫 후보를 눌러 미리보기를 열고, 아니면 시트를 완전히 펼쳐 축약 여정 바를 띄운다. */
    @OptIn(ExperimentalMaterial3Api::class)
    private fun candidates(preview: Boolean, fontScale: Float = 1.5f) {
        val request = CandidatesFixtures.transitRequest.named()
        val items = CandidatesFixtures.options.toUi(now)
        lateinit var sheet: androidx.compose.material3.BottomSheetScaffoldState
        lateinit var scope: CoroutineScope
        var state by mutableStateOf(CandidatesState.Options(items))
        content(fontScale) {
            sheet = rememberBottomSheetScaffoldState()
            scope = rememberCoroutineScope()
            CandidatesScreen(request, state, CandidatesActions(onHighlight = { state = state.copy(selectedId = it.id) }), now = now, scaffoldState = sheet)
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
        val first = summaryWidth == 0.dp
        summaryNames = from to to
        summaryWidth = width
        if (first) content(fontScale) { JourneySummary(summaryNames.first, summaryNames.second, "대중교통 · 지금 출발", Modifier.width(summaryWidth)) }
        compose.waitForIdle()
        val layout = titleLayout(from, to)
        assertEquals("requested width is applied", with(compose.density) { width.roundToPx() }, layout.size.width)
        return layout
    }

    /** "출발 → 도착" 줄의 배치. 전체 이름으로 찾으므로 낭독 글(semantics)에 이름이 잘리거나 보이지 않는 글자가 섞이지 않았음도 함께 본다. */
    private fun titleLayout(from: String = fromName, to: String = toName): TextLayoutResult {
        val node = compose.onNodeWithText("$from → $to", useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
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

    // 재현(#242): 결과 상단 캡슐, 320dp·1.5배.
    @Test fun resultCapsuleSmallLargeBreaksBetweenWords() {
        result()
        val layout = titleLayout()
        assertBreaksBetweenWords(layout)
        assertEquals("first line keeps the whole first word", "국립중앙박물관", layout.lines().first().trim())
        assertTrue("the rest is ellipsized on the second line", layout.ellipsized())
        compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_long_small_large_light.png")
    }

    @Test fun resultCapsuleSmallLargeDark() {
        result(dark = true)
        assertBreaksBetweenWords(titleLayout())
        compose.onRoot().captureRoboImage("src/test/screenshots/result_journey_long_small_large_dark.png")
    }

    // 같은 부품을 쓰는 후보 완전 확장의 축약 여정 바와 미리보기 상단 바.
    @Test fun candidatesExpandedBarSmallLargeBreaksBetweenWords() {
        candidates(preview = false)
        assertBreaksBetweenWords(titleLayout())
    }

    @Test fun previewBarSmallLargeBreaksBetweenWords() {
        candidates(preview = true)
        assertBreaksBetweenWords(titleLayout())
    }

    @Test fun resultCapsuleSmallBreaksBetweenWords() {
        result(fontScale = 1f)
        val layout = titleLayout()
        assertBreaksBetweenWords(layout)
        assertFirstLineFull(layout)
    }

    // 2배에서는 이슈의 첫 어절("국립중앙박물관")이 첫 줄을 꼭 채워 고치기 전에도 띄어쓰기에서 끊긴다. 첫 어절이 짧은 이름으로 본다.
    @Test fun resultCapsuleSmallHugeBreaksBetweenWords() {
        result(fontScale = 2f, from = "서울 어린이대공원 정문", to = "강남역 신분당선")
        val layout = titleLayout("서울 어린이대공원 정문", "강남역 신분당선")
        assertBreaksBetweenWords(layout)
        assertFirstLineFull(layout)
    }

    // 2줄 말줄임(DESIGN 5.1)은 그대로다: 2줄에 다 못 담으면 둘째 줄 끝에서 말줄임하고, 둘째 줄은 폭을 채운다.
    @Test fun longNamesStillEllipsizeOnSecondLine() {
        val from = "가상구 예시동 견본 문화체육센터 정문 앞 버스 정류장"
        val to = "견본시 예시로 아주 긴 이름의 공공도서관 별관"
        for (width in listOf(200.dp, 240.dp, 280.dp, 320.dp)) {
            val layout = summary(from, to, width)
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

    // 한 어절이 줄보다 길면 어절 안에서라도 끊어 다음 줄로 잇는다(첫 줄에서 잘리지 않는다).
    @Test fun wordLongerThanLineContinuesOnNextLine() {
        val from = "견본광역시예시구문화체육센터정문앞버스정류장"
        val layout = summary(from, "강남역", 160.dp, fontScale = 1.5f)
        assertEquals(2, layout.lineCount)
        assertFalse(layout.isLineEllipsized(0))
        assertTrue("first line is filled: ${layout.lines()}", layout.lines().first().length >= 4)
    }

    // 짧은 어절 뒤에 줄보다 긴 어절이 오면 띄어쓰기에서 줄을 바꾸고, 긴 어절은 둘째 줄에서 말줄임한다.
    @Test fun shortWordThenWordLongerThanLine() {
        val layout = summary("서울 견본광역시예시구문화체육센터정문앞버스정류장", "강남역", 160.dp, fontScale = 1.5f)
        assertBreaksBetweenWords(layout)
        assertEquals("서울", layout.lines().first().trim())
        assertTrue(layout.ellipsized())
    }

    // 영문·숫자 이름도 띄어쓰기에서만 줄을 바꾼다(글 언어를 ko-KR로 줘도 같다).
    @Test fun latinNamesBreakBetweenWords() {
        val layout = summary("Seoul Station Bus Transfer Center 2", "Gangnam Station Exit 11", 200.dp)
        assertBreaksBetweenWords(layout)
        assertTrue(layout.ellipsized())
        assertFirstLineFull(layout)
    }
}
