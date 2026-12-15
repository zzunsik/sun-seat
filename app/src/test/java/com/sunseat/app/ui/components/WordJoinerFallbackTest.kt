package com.sunseat.app.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.domain.ExposureAnalyzer
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.NamedPlace
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.SunPosition
import com.sunseat.app.domain.SunPositionSource
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripAdvisor
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripTimeline
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.input.Endpoint
import com.sunseat.app.ui.input.InputActions
import com.sunseat.app.ui.input.InputScreen
import com.sunseat.app.ui.input.InputUiState
import com.sunseat.app.ui.input.JourneySummary
import com.sunseat.app.ui.input.JourneyTitleKey
import com.sunseat.app.ui.input.measureJourneyTitle
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.result.ResultActions
import com.sunseat.app.ui.result.ResultFixtures
import com.sunseat.app.ui.result.ResultScreen
import com.sunseat.app.ui.result.ResultUiState
import com.sunseat.app.ui.routes.SavedRoutesActions
import com.sunseat.app.ui.routes.SavedRoutesScreen
import com.sunseat.app.ui.routes.SavedRoutesUiState
import com.sunseat.app.ui.simulation.SimulationActions
import com.sunseat.app.ui.simulation.SimulationScreen
import com.sunseat.app.ui.simulation.SimulationUiState
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.bodyByWords
import com.sunseat.app.ui.theme.ellipsizedByWords
import com.sunseat.app.ui.theme.headingByWords
import com.sunseat.app.ui.theme.normalByWords
import com.sunseat.app.ui.update.UpdateDialog
import com.sunseat.app.ui.update.WhatsNewItems
import com.sunseat.app.ui.withoutWordJoiners
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 어절 줄바꿈의 Android 13 이하 대체 경로(#284, docs/DESIGN.md 4.4). Robolectric(sdk 36)에서 대체 경로를 강제로 켜서 본다.
 * 대체 경로는 어절 단위(`Phrase`)를 빼므로(13 이하에서는 무시되는 값) 어절을 지키는 것은 단어 결합 문자뿐이다.
 * - 화면 글은 띄어쓰기 사이에서만 줄을 바꾸고, 낭독 글(semantics)은 원문이며 `onNodeWithText(원문)`으로 찾힌다.
 * - 결합 문자가 없으면 같은 스타일이 어절 안에서 꺾인다(이 검사가 헛돌지 않는다).
 * - 축약 여정 바의 나눔·2줄 말줄임은 두 경로에서 같다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h844dp-xxhdpi")
class WordJoinerFallbackTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val joiner = WordJoinerRule(true)

    @After fun reset() { WordJoiner.forced = null }

    private val joinerText = WORD_JOINER.toString()

    // --- 글 변환 ---

    @Test fun keepWordsJoinsLettersInsideWordsOnly() {
        assertEquals("진${joinerText}행 방${joinerText}향", keepWords("진행 방향"))
        // 줄바꿈 문자는 어절 경계다. 앞뒤에 결합 문자를 넣지 않는다.
        assertEquals("가${joinerText}나\n→ 다${joinerText}라", keepWords("가나\n→ 다라"))
        // 이음 공백(모형 2번)은 어절 안 글자로 이어 둔다.
        assertEquals("모${joinerText}형${joinerText} ${joinerText}2${joinerText}번", keepWords("모형 2번"))
        // 보충 평면 글자(서로게이트 쌍)를 가르지 않는다.
        assertEquals("😀${joinerText}가", keepWords("😀가"))
        assertEquals("a  b", keepWords("a  b"))
        assertEquals("", keepWords(""))
        assertEquals("진행 방향", keepWords("진행 방향").withoutWordJoiners())
    }

    /** 공유 카드(#223)가 쓰던 변환과 한 줄 글에서 같다(공유 카드 동작을 바꾸지 않는다). */
    @Test fun keepWordsIsTheShareCardTransformOnOneLineText() {
        fun shareCardBefore(text: String) =
            text.split(' ').joinToString(" ") { word -> word.codePoints().toArray().joinToString("⁠") { String(Character.toChars(it)) } }
        listOf("서울역 → 광화문", "진행 방향 왼쪽에 앉으세요", "구간마다 앉을 쪽이 달라요", "Seoul Station Exit 11", "  앞뒤 공백 ", "😀 이모지")
            .forEach { assertEquals(it, shareCardBefore(it), keepWords(it)) }
    }

    // --- 켜는 조건 ---

    @Test fun fallbackIsForAndroid13AndBelowOrTheDebugSwitchOnly() {
        val noProperty: (String) -> String? = { null }
        val on: (String) -> String? = { if (it == WORD_JOINER_PROPERTY) "1\n" else null }
        assertTrue(wordJoinerNeeded(26, debug = false, property = noProperty))
        assertTrue(wordJoinerNeeded(33, debug = false, property = noProperty))
        assertFalse(wordJoinerNeeded(34, debug = false, property = noProperty))
        assertFalse(wordJoinerNeeded(36, debug = true, property = noProperty))
        assertFalse(wordJoinerNeeded(36, debug = true, property = { "0" }))
        assertTrue("debug switch", wordJoinerNeeded(36, debug = true, property = on))
        // release는 속성을 읽지도 않는다.
        assertFalse(wordJoinerNeeded(36, debug = false, property = { fail("release must not read $it"); null }))
        assertEquals("debug.sunseat.wordjoiner", WORD_JOINER_PROPERTY)
    }

    @Test fun forcedValueOverridesTheDevice() {
        WordJoiner.forced = false
        assertFalse(WordJoiner.enabled)
        WordJoiner.forced = true
        assertTrue(WordJoiner.enabled)
    }

    /** 기본 경로는 모으기(#292) 때와 같은 값이고, 대체 경로는 어절 단위만 빼고 나머지(줄 채우기·엄격도·ko-KR)는 같다. */
    @Test fun wordStylesKeepTheDefaultValuesAndDropOnlyPhraseOnTheFallback() {
        val base = TextStyle()
        val expected = mapOf(
            base.headingByWords() to LineBreak.Heading,
            base.ellipsizedByWords() to LineBreak.Simple,
            base.bodyByWords() to LineBreak.Paragraph,
            base.normalByWords() to LineBreak.Paragraph.copy(strictness = LineBreak.Strictness.Normal),
        )
        expected.forEach { (style, lineBreak) ->
            val default = style.textStyle(joiner = false)
            assertEquals(lineBreak.copy(wordBreak = LineBreak.WordBreak.Phrase), default.lineBreak)
            assertEquals(LocaleList("ko-KR"), default.localeList)
            val fallback = style.textStyle(joiner = true)
            assertEquals(lineBreak.copy(wordBreak = LineBreak.WordBreak.Default), fallback.lineBreak)
            assertEquals(LocaleList("ko-KR"), fallback.localeList)
        }
    }

    // --- 화면 글: 줄바꿈과 낭독 ---

    private val sentences = listOf(
        "진행 방향 오른쪽에 앉으세요",
        "해는 주로 진행 방향 오른쪽에 있어요",
        "출발지 이름이 길면 두 줄로 나눠요",
        "구간마다 앉을 쪽이 달라요 좌석 배치는 버스마다 달라요",
    )

    @Composable
    private fun Scaled(fontScale: Float, content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { SunSeatTheme { content() } }
    }

    private fun layoutOf(node: SemanticsNode): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
    }

    /** 줄이 바뀌는 자리 가운데 어절 안(앞뒤 모두 띄어쓰기가 아님)인 줄 번호. */
    private fun TextLayoutResult.breaksInsideWords(): List<Int> {
        val shown = layoutInput.text.text
        return (0 until lineCount - 1).filterNot { line ->
            val end = getLineEnd(line)
            shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true
        }
    }

    private fun renderSentences(fontScale: Float) {
        compose.setContent {
            Scaled(fontScale) {
                Column {
                    sentences.forEachIndexed { i, text ->
                        WordText(text, modifier = Modifier.testTag("heading_$i"), style = MaterialTheme.typography.headlineMedium.headingByWords())
                        WordText(text, modifier = Modifier.testTag("body_$i"), style = MaterialTheme.typography.bodyMedium.bodyByWords())
                        WordText(text, modifier = Modifier.testTag("normal_$i"), style = MaterialTheme.typography.titleSmall.normalByWords())
                        WordText(text, modifier = Modifier.testTag("summary_$i"), style = MaterialTheme.typography.titleMedium.ellipsizedByWords(),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun assertSentencesBreakBetweenWordsAndSpeakTheOriginal() {
        var wrapped = 0
        sentences.forEachIndexed { i, text ->
            for (kind in listOf("heading", "body", "normal", "summary")) {
                val node = compose.onNodeWithTag("${kind}_$i", useUnmergedTree = true).fetchSemanticsNode()
                val layout = layoutOf(node)
                val shown = layout.layoutInput.text.text
                assertTrue("fallback draws word joiners: $shown", WORD_JOINER in shown)
                assertEquals("drawn text is the original plus joiners", text, shown.withoutWordJoiners())
                assertEquals("$kind: breaks only between words: $text", emptyList<Int>(), layout.breaksInsideWords())
                val spoken = node.config[SemanticsProperties.Text].joinToString("") { it.text }
                assertEquals("spoken text is the original", text, spoken)
                if (layout.lineCount > 1) wrapped++
            }
            compose.onAllNodesWithText(text, useUnmergedTree = true).assertCountEquals(4)
        }
        assertTrue("some texts wrap (otherwise the line breaks were not checked): $wrapped", wrapped >= sentences.size)
    }

    @Test fun fallbackBreaksOnlyBetweenWordsAtLargeText() {
        renderSentences(1.5f)
        assertSentencesBreakBetweenWordsAndSpeakTheOriginal()
    }

    @Test fun fallbackBreaksOnlyBetweenWordsAtHugeText() {
        renderSentences(2f)
        assertSentencesBreakBetweenWordsAndSpeakTheOriginal()
    }

    /** 같은 대체 스타일(어절 단위 없음)로 결합 문자 없이 그리면 어절 안에서 꺾인다: 위 검사는 결합 문자가 어절을 지킨 것을 본다. */
    @Test fun withoutJoinersTheFallbackStyleBreaksInsideWords() {
        compose.setContent {
            Scaled(1.5f) {
                Column {
                    sentences.forEachIndexed { i, text ->
                        Text(text, Modifier.testTag("plain_$i"), style = MaterialTheme.typography.headlineMedium.headingByWords().textStyle(joiner = true))
                    }
                }
            }
        }
        compose.waitForIdle()
        val inside = sentences.indices.filter { layoutOf(compose.onNodeWithTag("plain_$it", useUnmergedTree = true).fetchSemanticsNode()).breaksInsideWords().isNotEmpty() }
        assertTrue("plain text breaks inside a word somewhere", inside.isNotEmpty())
    }

    // --- 축약 여정 바: 두 경로가 같은 나눔·말줄임 ---

    private val names = listOf(
        "국립중앙박물관 어린이박물관" to "서울특별시청 서소문청사 정문",
        "서울역" to "서울특별시청 서소문청사 정문",
        "가상구 예시동" to "견본 문화체육센터 정문 앞 버스 정류장 견본시 예시로 아주 긴 이름의 공공도서관 별관",
        "강남" to "견본광역시예시구문화체육센터정문앞버스정류장견본광역시",
        "서울" to "가상 견본광역시예시구문화체육센터정문앞버스정류장",
        "서울 견본광역시예시구문화체육센터정문앞버스정류장" to "강남역",
        "서울역 버스환승센터" to "강남역 신분당선",
        "Seoul Station" to "Gangnam Station Exit 11 Bus Transfer Center 2",
        "서울역" to "광화문",
    )

    private fun TextLayoutResult.visible(): String {
        val last = lineCount - 1
        return (layoutInput.text.text.substring(0, getLineEnd(last, visibleEnd = true)) + if (isLineEllipsized(last)) "…" else "").withoutWordJoiners()
    }

    private fun TextLayoutResult.visibleLines(): List<String> = (0 until lineCount).map { line ->
        layoutInput.text.text.substring(getLineStart(line), getLineEnd(line, visibleEnd = true)).withoutWordJoiners() +
            if (isLineEllipsized(line)) "…" else ""
    }

    @Test fun summaryBarSplitsAndEllipsizesTheSameOnBothPaths() {
        val measurers = mutableMapOf<Float, TextMeasurer>()
        lateinit var style: com.sunseat.app.ui.theme.WordStyle
        compose.setContent {
            for (scale in listOf(1f, 1.5f, 2f)) Scaled(scale) {
                measurers[scale] = rememberTextMeasurer()
                style = MaterialTheme.typography.titleMedium.ellipsizedByWords()
            }
        }
        compose.waitForIdle()
        var compared = 0
        var ellipsized = 0
        var split = 0
        for ((scale, measurer) in measurers) for ((from, to) in names) for (widthDp in 120..360 step 20) {
            val width = with(compose.density) { widthDp.dp.roundToPx() }
            WordJoiner.forced = false
            val default = measureJourneyTitle(measurer, style, from, to, width)
            WordJoiner.forced = true
            val fallback = measureJourneyTitle(measurer, style, from, to, width)
            val case = "$scale× ${widthDp}dp $from → $to"
            assertEquals("split: $case", default.split, fallback.split)
            assertEquals("truncated: $case", default.truncated, fallback.truncated)
            assertEquals("lines: $case", default.lines.map { it.visibleLines() }, fallback.lines.map { it.visibleLines() })
            assertEquals("visible: $case", default.lines.map { it.visible() }, fallback.lines.map { it.visible() })
            assertEquals("height: $case", default.lines.map { it.size.height }, fallback.lines.map { it.size.height })
            if (fallback.lines.any { it.isLineEllipsized(it.lineCount - 1) }) ellipsized++
            if (fallback.split) split++
            compared++
        }
        assertTrue("cases compared: $compared", compared > 100)
        assertTrue("ellipsized cases: $ellipsized", ellipsized > 10)
        assertTrue("split cases: $split", split > 10)
    }

    /** 축약 여정 바(이어 쓴 2줄 말줄임과 나눈 배치 모두): 그린 글은 결합 문자가 들어가고, 낭독 글은 "출발 → 도착" 원문이다. */
    @Test fun summaryBarSpeaksTheOriginalSentenceOnTheFallback() {
        compose.setContent {
            Scaled(1.5f) {
                Column {
                    JourneySummary("서울역", "견본 문화체육센터 정문 앞 버스 정류장 견본시 예시로 아주 긴 이름의 공공도서관 별관", "대중교통 · 지금 출발")
                    JourneySummary("국립중앙박물관 어린이박물관", "서울특별시청 서소문청사 정문", "대중교통 · 지금 출발", Modifier.width(240.dp))
                }
            }
        }
        compose.waitForIdle()
        val joined = compose.onNodeWithText("서울역 → 견본 문화체육센터 정문 앞 버스 정류장 견본시 예시로 아주 긴 이름의 공공도서관 별관", useUnmergedTree = true).fetchSemanticsNode()
        val joinedTitle = joined.config[JourneyTitleKey]
        assertFalse(joinedTitle.split)
        val layout = layoutOf(joined)
        assertTrue(WORD_JOINER in layout.layoutInput.text.text)
        assertEquals(2, layout.lineCount)
        assertTrue("2-line ellipsis", layout.isLineEllipsized(1))
        assertEquals(emptyList<Int>(), layout.breaksInsideWords())
        val split = compose.onNodeWithText("국립중앙박물관 어린이박물관 → 서울특별시청 서소문청사 정문", useUnmergedTree = true).fetchSemanticsNode()
        val splitTitle = split.config[JourneyTitleKey]
        assertTrue(splitTitle.split)
        assertTrue(splitTitle.lines.all { WORD_JOINER in it.layoutInput.text.text })
        for (node in listOf(joined, split)) {
            val spoken = node.config[SemanticsProperties.Text].joinToString("") { it.text }
            assertFalse("spoken text has no word joiner: $spoken", WORD_JOINER in spoken)
        }
    }

    // --- 어절 규칙을 쓰는 화면들: 낭독 글에 결합 문자가 없다 ---

    /**
     * 화면의 글 노드 가운데 결합 문자를 넣어 그린 것이 [minimum]개 이상이고, 그 낭독 글은 결합 문자를 뺀 화면 글(원문)과 같으며
     * 원문으로 찾힌다. 병합 트리를 포함해 어떤 낭독 글에도 결합 문자가 없다.
     */
    private fun assertDrawnWithJoinersButSpokenAsOriginal(minimum: Int): List<String> {
        val hasLayout = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
        val originals = compose.onAllNodes(hasLayout, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val shown = layouts.singleOrNull()?.layoutInput?.text?.text ?: return@mapNotNull null
            if (WORD_JOINER !in shown) return@mapNotNull null
            val spoken = node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
            assertEquals("spoken text equals the drawn text without joiners", shown.withoutWordJoiners(), spoken)
            spoken
        }
        assertTrue("texts drawn with joiners: $originals", originals.size >= minimum)
        originals.distinct().forEach { assertTrue("found by the original: $it", compose.onAllNodesWithText(it, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()) }
        for (merged in listOf(false, true)) {
            compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = !merged).fetchSemanticsNodes().forEach { node ->
                val spoken = node.config[SemanticsProperties.Text].joinToString("") { it.text }
                assertFalse("spoken text has no word joiner: $spoken", WORD_JOINER in spoken)
            }
        }
        return originals
    }

    private fun render(fontScale: Float = 1.5f, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) { Scaled(fontScale) { content() } }
        }
        compose.waitForIdle()
    }

    @Test fun resultScreen() {
        val request = ResultFixtures.transitRequest
        val result = ResultFixtures.advisor(90.0, 30.0).advise(ResultFixtures.mixedRoute, ResultFixtures.departure, SunGoal.AVOID)
        render { ResultScreen(request, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(), animateIn = false, zone = ResultFixtures.zone) }
        val texts = assertDrawnWithJoinersButSpokenAsOriginal(minimum = 5)
        assertTrue(texts.toString(), texts.any { it.contains("앉으세요") || it.contains("달라요") })
    }

    @Test fun inputDepartureChipAndSavedRoutes() {
        val seoul = SavedPlace("서울역", 37.55, 126.97)
        val routes = listOf(SavedRoute("c", "주말 견본 공원 나들이 가는 길", seoul, SavedPlace("견본 공원", 37.52, 127.0), TravelMode.CAR, SunGoal.SEEK, 1))
        render {
            InputScreen(InputUiState(origin = Endpoint(NamedPlace("현재 위치", LatLng(37.55, 126.97)), isCurrentLocation = true),
                mode = TravelMode.TRANSIT, savedRoutes = routes), InputActions())
        }
        // 출발 시각 칩. 저장한 경로 칩은 칩 전체가 낭독 글을 따로 가진다(clearAndSetSemantics).
        assertDrawnWithJoinersButSpokenAsOriginal(minimum = 1)
    }

    @Test fun savedRoutesScreen() {
        val seoul = SavedPlace("서울역", 37.55, 126.97)
        val gangnam = SavedPlace("강남역", 37.50, 127.03)
        val routes = listOf(
            SavedRoute("a", "출근", seoul, gangnam, TravelMode.TRANSIT, SunGoal.AVOID, 3),
            SavedRoute("c", "주말 견본 공원 나들이 가는 길", gangnam, SavedPlace("견본 공원", 37.52, 127.0), TravelMode.CAR, SunGoal.SEEK, 1),
        )
        render { SavedRoutesScreen(SavedRoutesUiState(routes), SavedRoutesActions()) }
        val texts = assertDrawnWithJoinersButSpokenAsOriginal(minimum = 4)
        assertTrue(texts.toString(), "주말 견본 공원 나들이 가는 길" in texts)
    }

    @Test fun updateDialogAndWhatsNew() {
        render {
            UpdateDialog("0.2.0", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {})
            WhatsNewItems(listOf("결과 화면 제목이 어절 사이에서 줄을 바꿔요", "축약 여정 바가 긴 이름을 두 줄로 보여 줘요"))
        }
        val texts = assertDrawnWithJoinersButSpokenAsOriginal(minimum = 6)
        assertTrue(texts.toString(), "결과 화면 제목이 어절 사이에서 줄을 바꿔요" in texts)
        assertTrue(texts.toString(), "설치 파일 바로 받기" in texts)
    }

    @Test fun simulationCabinPanel() {
        val start = Instant.parse("2026-11-16T00:00:00Z")
        val a = LatLng(37.50, 127.0)
        val b = LatLng(37.55, 127.0)
        val route = Route(listOf(Leg(Mode.BUS, listOf(a, b), Duration.ofMinutes(10), "숲 입구", "시청", GroundLevel.ABOVE)))
        val request = TripRequest(NamedPlace("숲 입구", a), NamedPlace("시청", b), TravelMode.TRANSIT, null, SunGoal.AVOID)
        val source = SunPositionSource { _, _, _ -> SunPosition(90.0, 15.0) }
        val advisor = TripAdvisor(ExposureAnalyzer(source))
        val timeline = TripTimeline(route, advisor.advise(route, start, SunGoal.AVOID, totalDuration = route.duration.plusMinutes(2)), source, advisor)
        render(fontScale = 1f) {
            SimulationScreen(request, route, timeline.result, SimulationUiState(6 * 60_000, following = true),
                timeline.at(start.plusSeconds(6 * 60)), timeline.boundaries, SimulationActions(), zone = ZoneId.of("Asia/Seoul"))
        }
        assertDrawnWithJoinersButSpokenAsOriginal(minimum = 3)
    }

    /** 기본 경로(Android 14 이상)는 원문을 그대로 그린다. */
    @Test fun defaultPathDrawsTheOriginal() {
        WordJoiner.forced = false
        assertFalse(WordJoiner.enabled)
        renderSentences(1.5f)
        sentences.indices.forEach { i ->
            val layout = layoutOf(compose.onNodeWithTag("heading_$i", useUnmergedTree = true).fetchSemanticsNode())
            assertEquals(sentences[i], layout.layoutInput.text.text)
        }
    }
}
