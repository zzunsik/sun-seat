package com.sunseat.app.ui.candidates

import android.app.Application
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.sunseat.app.domain.ExposureAnalyzer
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.SunPosition
import com.sunseat.app.domain.TripAdvisor
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.assertShownInFull
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.shownLines
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.wordLayout
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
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

/**
 * #325: 큰 글자에서 후보 목록의 햇빛 기준 안내("30 / 일"), 그늘·햇빛 알약("그늘 23 / 분"), 탑승 요약(역 이름)이 낱말 중간에서 꺾였다.
 * 세 글이 띄어쓰기 사이에서만 줄을 바꾸고 잘리지 않으며, 목록 높이 목표(DESIGN 9.1의 4번)가 그대로인지 본다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h2600dp-xxhdpi")
@OptIn(ExperimentalMaterial3Api::class)
class CandidateTextWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })

    /** 두 경로에서 돈다: 기본(Android 14 이상)과 Android 13 이하 대체 경로(단어 결합 문자, #284). */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    private var scale by mutableFloatStateOf(1.5f)

    private fun content(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme { content() }
            }
        }
        compose.waitForIdle()
    }

    private fun atLargeText(check: (Float) -> Unit) = listOf(1.5f, 2f).forEach {
        scale = it
        compose.waitForIdle()
        check(it)
    }

    /** 완전히 펼친 후보 목록. */
    private fun showList(request: TripRequest, items: List<CandidateUi>) {
        lateinit var sheet: BottomSheetScaffoldState
        lateinit var scope: CoroutineScope
        content {
            sheet = rememberBottomSheetScaffoldState()
            scope = rememberCoroutineScope()
            CandidatesScreen(request, CandidatesState.Options(items), CandidatesActions(), animateLoader = false, scaffoldState = sheet)
        }
        compose.runOnIdle { scope.launch { sheet.bottomSheetState.expand() } }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
        assertEquals(SheetValue.Expanded, sheet.bottomSheetState.currentValue)
    }

    // --- 햇빛 기준 안내 ---

    private fun assertTimeBasisWholeWords() {
        // 날짜 자릿수가 달라져도 "12 / 월", "30 / 일"처럼 갈라지지 않는다.
        showList(CandidatesFixtures.transitRequest.copy(departure = LocalDateTime.of(2026, 12, 30, 10, 33)), items())
        val text = "경로는 지금 기준 · 햇빛은 12월 30일 10:33 기준"
        atLargeText {
            val layout = compose.onNodeWithText(text, useUnmergedTree = true).wordLayout(text)
            layout.assertBreaksOnlyBetweenWords("${it}x")
        }
    }

    @Test fun timeBasis() = assertTimeBasisWholeWords()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun timeBasisSmall() = assertTimeBasisWholeWords()

    // --- 그늘·햇빛 알약 ---

    private fun items(options: List<com.sunseat.app.data.route.TransitRouteOption> = CandidatesFixtures.options) =
        options.toUi(LocalDateTime.of(2026, 11, 15, 9, 0)).map { item ->
            val route = item.chosen.route.copy(legs = item.chosen.route.legs.map { it.copy(groundLevel = GroundLevel.ABOVE) })
            val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 15.0) })
                .advise(route, Instant.parse("2026-11-15T00:00:00Z"), SunGoal.AVOID, totalDuration = item.totalDuration)
            item.copy(chosen = item.chosen.copy(route = route, cachedResult = result))
        }

    private fun assertPillsWholeWords() {
        val base = items().first()
        val result = base.chosen.cachedResult!!.copy(shadeIfFollowed = Duration.ofMinutes(23), sunIfFollowed = Duration.ofMinutes(83))
        val item = base.copy(chosen = base.chosen.copy(cachedResult = result))
        content { CandidateCard(item, false, CandidatesFixtures.transitRequest, {}, {}) }
        atLargeText {
            for (text in listOf("그늘 23분", "햇빛 1시간 23분")) {
                val node = compose.onNodeWithText(text, useUnmergedTree = true)
                node.wordLayout(text).assertBreaksOnlyBetweenWords("$text ${it}x")
                val button = compose.onNodeWithTag("candidate_action_${item.id}", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                assertFalse("$text ${it}x overlaps the button", node.fetchSemanticsNode().boundsInRoot.overlaps(button))
            }
        }
    }

    @Test fun exposurePills() = assertPillsWholeWords()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun exposurePillsSmall() = assertPillsWholeWords()

    // --- 탑승 요약 ---

    private fun Leg.named(from: String, to: String) = copy(startName = from, endName = to)

    /** 버스 한 번 타는 후보의 카드. */
    private fun showBus(from: String, to: String) {
        val item = CandidatesFixtures.busOnly.let { bus -> bus.copy(route = Route(bus.route.legs.map { it.named(from, to) })) }.toUi(0, null, false)
        content { CandidateCard(item, false, CandidatesFixtures.transitRequest, {}, {}) }
    }

    private fun boarding(text: String) = compose.onNodeWithTag("candidate_boarding_0", useUnmergedTree = true).wordLayout(text)

    private fun assertBoardingWholeWords(from: String = "서울역버스환승센터 정문", to: String = "강남역 신분당선 예시광장") {
        showBus(from, to)
        val text = "$from 140 → $to"
        atLargeText {
            val layout = boarding(text)
            assertTrue("${it}x wraps", layout.lineCount > 1)
            layout.assertBreaksOnlyBetweenWords("${it}x")
        }
    }

    @Test fun boarding() = assertBoardingWholeWords()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun boardingSmall() = assertBoardingWholeWords()

    /** 가운데 점이 든 정류장 이름도 한 줄에 들어가면 점에서 갈라지지 않는다. */
    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun boardingNameWithDotStaysWhole() = assertBoardingWholeWords("서울역버스환승센터", "강남역.강남역사거리")

    /** 띄어쓰기 없는 이름 하나가 한 줄보다 길면 그 이름 안에서만 끊고 끝까지 보인다. */
    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun nameLongerThanLineBreaksOnlyInsideThatName() {
        val long = "견본광역시예시구문화체육센터정문앞버스정류장"
        showBus("서울역", long)
        val text = "서울역 140 → $long"
        atLargeText {
            val layout = boarding(text)
            layout.assertShownInFull("${it}x")
            val lines = layout.shownLines()
            assertEquals("${it}x: every other word stays whole: $lines", listOf("서울역", "140", "→"), lines.joinToString("\n").split(' ', '\n').take(3))
            assertEquals("${it}x: only the long name is split: $lines", long, lines.joinToString("\n").substringAfter("→").replace("\n", "").trim())
            assertTrue("${it}x: the long name does not fit one line: $lines", lines.none { line -> long in line })
        }
    }

    // --- 목록 높이 목표(DESIGN 9.1의 4번) ---

    /** 320dp·1.5배에서 첫 후보 전체와 다음 후보의 총시간이 화면 안에 있다. */
    @Test @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun oneCandidateAndNextTotalTimeStayVisible() = assertOneCandidateAndNextTotalTime(departure = null)

    /** 출발 시각을 고르면 햇빛 기준 안내가 목록 맨 위에 더 붙는다(#342). */
    @Test @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun oneCandidateAndNextTotalTimeStayVisibleWithDeparture() =
        assertOneCandidateAndNextTotalTime(departure = LocalDateTime.of(2026, 12, 30, 10, 33))

    private fun assertOneCandidateAndNextTotalTime(departure: LocalDateTime?) {
        showList(CandidatesFixtures.transitRequest.copy(departure = departure), items())
        val screen = compose.onRoot().getUnclippedBoundsInRoot()
        val list = compose.onNodeWithTag("candidate_list").getUnclippedBoundsInRoot()
        val first = compose.onNodeWithTag("candidate_0").getUnclippedBoundsInRoot()
        val next = compose.onNodeWithTag("candidate_time_1", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue("first candidate $first below the list top $list", first.top >= list.top)
        assertTrue("first candidate $first above the next total time $next", first.bottom <= next.top)
        assertTrue("next total time $next inside the screen $screen", next.bottom <= screen.bottom)
        if (departure != null) {
            val notice = compose.onNodeWithText("경로는 지금 기준 · 햇빛은 12월 30일 10:33 기준", useUnmergedTree = true).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("notice $notice between the list top $list and the first candidate $first", notice.top >= list.top && notice.bottom <= first.top)
        }
    }
}
