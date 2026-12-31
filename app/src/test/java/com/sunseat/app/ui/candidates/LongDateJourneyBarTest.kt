package com.sunseat.app.ui.candidates

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.ui.assertShownInFull
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.ui.wordLayout
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #362: 출발일이 "12월 30일"처럼 길면 320dp·1.5배에서 축약 여정 바의 조건 줄이 뒤로 버튼 옆에서 두 줄이 되어 목록이 밀렸다.
 * 가로 전체를 쓰면 한 줄일 때 버튼 아래로 내린다(DESIGN 5.1). 그 배치의 글·누름·읽는 순서와, 내리지 않는 경우를 본다.
 * 다음 후보의 총시간이 보이는지는 `CandidateTextWrapTest`가 본다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h640dp-xxhdpi")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTestApi::class)
class LongDateJourneyBarTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    /** Robolectric은 늘 터치 모드라 버튼이 포커스를 받지 않는다. 키보드 모드로 알려 준다. */
    private object KeyboardMode : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
    }

    private val departure = LocalDateTime.of(2026, 12, 30, 10, 33)
    private val longDate = "대중교통 · 12월 30일 10:33 출발"
    private var now by mutableStateOf(LocalDateTime.of(2026, 12, 28, 9, 0))
    private var scale by mutableFloatStateOf(1.5f)
    private var width by mutableIntStateOf(320)
    private var keyboard = false
    private var backs = 0
    private lateinit var sheet: BottomSheetScaffoldState
    private lateinit var view: View

    private fun settle() { compose.mainClock.advanceTimeBy(5000); compose.waitForIdle() }

    /** 후보 10개의 목록을 띄우고 손잡이를 끌어 완전히 펼친다. */
    private fun showExpanded() {
        val base = CandidatesFixtures.options.toUi(LocalDateTime.of(2026, 11, 15, 9, 0)).first()
        var state by mutableStateOf(CandidatesState.Options((0..9).map { base.copy(id = it) }))
        compose.setContent {
            view = LocalView.current
            sheet = rememberBottomSheetScaffoldState()
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW,
                LocalInputModeManager provides if (keyboard) KeyboardMode else LocalInputModeManager.current) {
                SunSeatTheme {
                    Box(Modifier.width(width.dp)) {
                        CandidatesScreen(CandidatesFixtures.transitRequest.copy(departure = departure), state,
                            CandidatesActions(onBack = { backs++ }, onHighlight = { state = state.copy(selectedId = it.id) }),
                            animateLoader = false, now = now, scaffoldState = sheet)
                    }
                }
            }
        }
        settle()
        dragHandle(-3000f)
        assertEquals(SheetValue.Expanded, sheet.bottomSheetState.currentValue)
    }

    private fun dragHandle(dy: Float) {
        compose.onNodeWithTag("candidates_sheet_handle", useUnmergedTree = true).performTouchInput {
            down(center)
            repeat(30) { moveBy(Offset(0f, dy / 30), delayMillis = 25) }
            up()
        }
        settle()
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()
    private fun condition(text: String = longDate) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("candidates_journey_bar")), useUnmergedTree = true)
    private fun back(label: String = "뒤로") = compose.onNodeWithContentDescription(label)

    /** 조건 줄이 뒤로 버튼 아래로 내려가 있다. */
    private fun belowBack(text: String = longDate) = condition(text).getUnclippedBoundsInRoot().left < back().getUnclippedBoundsInRoot().right

    private fun assertBarIntact(what: String, text: String) {
        val layout = condition(text).wordLayout(text)
        layout.assertBreaksOnlyBetweenWords(what)
        layout.assertShownInFull(what)
        val header = bounds("candidates_header")
        val line = condition(text).getUnclippedBoundsInRoot()
        val title = compose.onNode(hasText("서울역 → 강남역") and hasAnyAncestor(hasTestTag("candidates_journey_bar")), useUnmergedTree = true).getUnclippedBoundsInRoot()
        // 버튼은 그림보다 넓은 터치 영역(48dp)으로 본다.
        val button = back().fetchSemanticsNode().touchBoundsInRoot.let { with(compose.density) { DpRect(it.left.toDp(), it.top.toDp(), it.right.toDp(), it.bottom.toDp()) } }
        assertTrue("$what: condition $line inside the bar $header", line.bottom <= header.bottom + 0.5.dp && line.right <= header.right)
        assertTrue("$what: title $title above the condition $line", title.bottom <= line.top + 0.5.dp)
        assertTrue("$what: title $title beside the back button $button", title.left >= button.right - 0.5.dp)
        assertTrue("$what: condition $line clear of the back button $button", line.left >= button.right - 0.5.dp || line.top >= button.bottom - 0.5.dp)
        val bar = bounds("candidates_journey_bar")
        assertTrue("$what: touch areas $bar $button", bar.bottom - bar.top >= 47.9.dp && button.bottom - button.top >= 47.9.dp && button.right - button.left >= 47.9.dp)
        assertEquals("$what: the sheet starts right below the bar", header.bottom.value, bounds("candidates_sheet_handle").top.value, 1f)
    }

    @Test fun longDateTakesTheFullWidthInOneLine() {
        showExpanded()
        assertTrue("condition below the back button", belowBack())
        assertEquals("one line", 1, condition().wordLayout(longDate).lineCount)
        assertBarIntact("320dp 1.5x", longDate)
        compose.assertNoTextUnderOverlays()
    }

    /** 320dp·1.5배에서 오늘·내일은 버튼 옆에 있다. 더 큰 글자는 [shortDatesAlsoMoveBelowWhenTheTextGrows]가 본다. */
    @Test fun shortDatesStayBesideTheBackButton() {
        showExpanded()
        for ((day, label) in listOf(30 to "오늘", 29 to "내일")) {
            now = LocalDateTime.of(2026, 12, day, 9, 0)
            settle()
            val text = "대중교통 · $label 10:33 출발"
            assertFalse("$label beside the back button", belowBack(text))
            assertBarIntact(label, text)
        }
    }

    /** 내릴지는 날짜의 종류가 아니라 실제 글 폭으로 정한다. 글자가 더 커져 버튼 옆에서 두 줄이 되면 오늘·내일도 내려가 한 줄이 된다. */
    @Test fun shortDatesAlsoMoveBelowWhenTheTextGrows() {
        showExpanded()
        for ((day, label) in listOf(30 to "오늘", 29 to "내일")) for (s in listOf(1.7f, 2f)) {
            now = LocalDateTime.of(2026, 12, day, 9, 0)
            scale = s
            settle()
            val text = "대중교통 · $label 10:33 출발"
            assertTrue("$label ${s}x below the back button", belowBack(text))
            assertEquals("$label ${s}x one line", 1, condition(text).wordLayout(text).lineCount)
            assertBarIntact("$label ${s}x", text)
        }
    }

    /** 글자 1.0배에서는 날짜가 길어도 배치와 바 높이(56dp)가 그대로다. */
    @Test @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    fun defaultTextKeepsTheBar() {
        scale = 1f
        width = 390
        showExpanded()
        assertFalse("beside the back button", belowBack())
        assertEquals(56f, bounds("candidates_header").let { it.bottom - it.top }.value, 0.5f)
        assertBarIntact("390dp 1x", longDate)
    }

    /** 폭과 글자 크기를 바꿔도 글이 겹치거나 잘리지 않고, 내리는 것은 한 줄이 될 때뿐이다. */
    @Test @Config(qualifiers = "w420dp-h640dp-xxhdpi")
    fun barStaysIntactAtEveryWidthAndTextSize() {
        showExpanded()
        var lowered = 0
        var wrapped = 0
        for (s in listOf(1f, 1.3f, 1.5f, 1.6f, 2f)) for (w in 300..420 step 20) {
            scale = s; width = w
            settle()
            val what = "${w}dp ${s}x"
            assertBarIntact(what, longDate)
            val lines = condition().wordLayout(longDate).lineCount
            if (belowBack()) { lowered++; assertEquals("$what: lowered only to fit one line", 1, lines) }
            if (lines > 1) wrapped++
        }
        assertTrue("some widths lower the condition: $lowered", lowered > 0)
        assertTrue("some widths still wrap beside the button: $wrapped", wrapped > 0)
    }

    /** 글자 2.0배에서도 겹치거나 잘리는 글이 없고 목록을 끝까지 내릴 수 있다. */
    @Test fun hugeTextScrollsToTheEnd() {
        scale = 2f
        showExpanded()
        assertBarIntact("320dp 2x", longDate)
        compose.assertNoTextUnderOverlays()
        repeat(40) { compose.onNodeWithTag("candidate_list").performTouchInput { swipeUp() } }
        settle()
        compose.onNodeWithTag("candidate_action_9", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("last candidate ends on the screen", bounds("candidate_9").bottom <= compose.onRoot().getUnclippedBoundsInRoot().bottom)
        compose.assertNoTextUnderOverlays()
    }

    /** 내려간 조건 줄(버튼 바로 아래)을 눌러도 시트가 내려가고, 뒤로 버튼은 뒤로만 간다. */
    @Test fun loweredConditionAndBackButtonKeepTheirTaps() {
        showExpanded()
        back().performTouchInput { click() }
        settle()
        assertEquals("back", 1, backs)
        assertEquals("back does not lower the sheet", SheetValue.Expanded, sheet.bottomSheetState.currentValue)
        condition().performTouchInput { click(Offset(1f, height / 2f)) }
        settle()
        assertEquals("the bar lowers the sheet", SheetValue.PartiallyExpanded, sheet.bottomSheetState.currentValue)
        assertEquals("the bar does not go back", 1, backs)
    }

    /** [at](바탕 기준 dp)를 실제로 눌렀을 때 받은 곳. 여정 바가 받아 시트가 내려가면 다시 펼쳐 둔다. */
    private fun tapReceiver(at: DpOffset): String {
        val before = backs
        compose.onRoot().performTouchInput { click(Offset(at.x.toPx(), at.y.toPx())) }
        settle()
        val lowered = sheet.bottomSheetState.currentValue != SheetValue.Expanded
        if (lowered) dragHandle(-3000f)
        assertEquals("expanded again after $at", SheetValue.Expanded, sheet.bottomSheetState.currentValue)
        return listOfNotNull("뒤로".takeIf { backs == before + 1 }, "여정 바".takeIf { lowered }).joinToString("+").ifEmpty { "없음" }
    }

    private fun assertReceiver(what: String, expected: String, points: List<DpOffset>) =
        assertEquals("$what: taps not received by $expected", emptyMap<DpOffset, String>(), points.associateWith { tapReceiver(it) }.filterValues { it != expected })

    /**
     * 뒤로 버튼 자리 48×48dp를 격자(가장자리 2dp 안쪽의 네 변·네 모서리 포함)로 누르면 모두 뒤로 가고, 그 바깥의 바는 여정 바가 받는다.
     * 이름뿐인 영역(touchBoundsInRoot)은 겹친 바가 누름을 가져가도 48dp로 나오므로 실제로 눌러 본다.
     */
    private fun assertTapAreas(what: String, lowered: Boolean) {
        val center = back().getUnclippedBoundsInRoot().let { DpOffset((it.left + it.right) / 2, (it.top + it.bottom) / 2) }
        val steps = listOf(-22.dp, -11.dp, 0.dp, 11.dp, 22.dp)
        assertReceiver("$what back button", "뒤로", steps.flatMap { y -> steps.map { x -> DpOffset(center.x + x, center.y + y) } })

        val bar = bounds("candidates_journey_bar")
        val right = center.x + 24.dp
        val below = center.y + 24.dp
        assertTrue("$what: the journey keeps 48dp beside the button: $bar", bar.right - right >= 47.9.dp && bar.bottom - bar.top >= 47.9.dp)
        val rows = listOf(bar.top + 2.dp, center.y, bar.bottom - 2.dp)
        val columns = listOf(right + 2.dp, right + 46.dp, bar.right - 2.dp)
        assertReceiver("$what journey bar", "여정 바", rows.flatMap { y -> columns.map { x -> DpOffset(x, y) } })
        // 버튼 아래: 내린 배치는 여정 바이고, 버튼 옆 배치는 바의 여백이라 아무것도 받지 않는다.
        assertReceiver("$what below the button", if (lowered) "여정 바" else "없음", listOf(-22.dp, 0.dp, 22.dp).map { DpOffset(center.x + it, below + 2.dp) })
    }

    /** 내린 배치에서 여정 바가 뒤로 버튼 밑에 깔려도 버튼의 48dp 전체가 뒤로 간다. */
    @Test fun wholeBackButtonAreaGoesBackWhenLowered() {
        showExpanded()
        assertTrue("condition below the back button", belowBack())
        assertTapAreas("lowered", lowered = true)
    }

    /** 버튼 옆 배치의 누르는 자리도 같다. */
    @Test fun wholeBackButtonAreaGoesBackBesideTheButton() {
        now = LocalDateTime.of(2026, 12, 30, 9, 0)
        showExpanded()
        assertFalse("condition beside the back button", belowBack("대중교통 · 오늘 10:33 출발"))
        assertTapAreas("beside", lowered = false)
    }

    /** 끌어 펼친 뒤 카드를 누르면 미리보기가 같은 바로 열리고, 닫으면 펼친 목록으로 돌아온다. */
    @Test fun previewOpensAndClosesWithTheSameBar() {
        showExpanded()
        val bar = bounds("candidates_header")
        compose.onNodeWithTag("candidate_0").performTouchInput { click() }
        settle()
        compose.onNodeWithTag("candidates_preview_sheet").assertExists()
        assertEquals("same bar height in the preview", bar.bottom.value, bounds("candidates_header").bottom.value, 0.5f)
        assertTrue("map below the bar", bounds("candidate_map").top >= bar.bottom - 0.5.dp)
        compose.assertNoTextUnderOverlays()
        back("경로 목록으로 돌아가기").performTouchInput { click() }
        settle()
        assertEquals(SheetValue.Expanded, sheet.bottomSheetState.currentValue)
        assertBarIntact("after the preview", longDate)
        dragHandle(3000f)
        assertEquals(SheetValue.PartiallyExpanded, sheet.bottomSheetState.currentValue)
    }

    /** 화면 읽기는 뒤로 → 여정(이름과 조건을 한 번에) 순서로 읽고, 여정이 목록 뒤로 밀리지 않는다. */
    @Test fun screenReaderReadsBackThenJourney() {
        val manager = ApplicationProvider.getApplicationContext<Application>().getSystemService(AccessibilityManager::class.java)
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        shadowOf(manager).setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
        showExpanded()
        val backId = back().fetchSemanticsNode().id
        val bar = compose.onNodeWithTag("candidates_journey_bar").fetchSemanticsNode()
        val key = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"
        val next = compose.runOnIdle {
            val provider = view.accessibilityNodeProvider
            val info = provider.createAccessibilityNodeInfo(backId)!!
            provider.addExtraDataToAccessibilityNodeInfo(backId, info, key, Bundle())
            info.extras.getInt(key, -1)
        }
        assertEquals("the journey follows the back button", bar.id, next)
        compose.onNodeWithTag("candidates_journey_bar").assertIsDisplayed()
        compose.onNode(hasTestTag("candidates_journey_bar") and hasText("서울역 → 강남역") and hasText(longDate)).assertExists()
    }

    /** 지금 포커스가 있는 곳의 이름. */
    private fun focusedPlace(): String {
        val node = compose.onAllNodes(isFocused()).fetchSemanticsNodes().let { it.singleOrNull() ?: return "포커스 ${it.size}개" }
        val handle = compose.onNodeWithTag("candidates_sheet_handle", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return when {
            node.id == back().fetchSemanticsNode().id -> "뒤로"
            node.id == compose.onNodeWithTag("candidates_journey_bar").fetchSemanticsNode().id -> "여정 바"
            node.boundsInRoot.contains(handle.center) -> "손잡이"
            else -> node.config.toString()
        }
    }

    private fun tab(back: Boolean = false): String {
        compose.onRoot().performKeyInput { if (back) withKeyDown(Key.ShiftLeft) { pressKey(Key.Tab) } else pressKey(Key.Tab) }
        settle()
        return focusedPlace()
    }

    /** 키보드 모드로 목록을 펼치고 뒤로 버튼에 포커스를 둔다. */
    private fun showExpandedWithKeyboard() {
        keyboard = true
        showExpanded()
        // 테스트의 키 입력은 포커스가 화면 안에 있어야 전달된다. 뒤로 버튼에서 시작한다.
        compose.runOnIdle { view.requestFocus() }
        back().requestFocus()
        settle()
        assertEquals("starts at the back button", "뒤로", focusedPlace())
    }

    private fun assertTabOrder() {
        assertEquals("Tab", listOf("여정 바", "손잡이"), List(2) { tab() })
        assertEquals("Shift+Tab", listOf("여정 바", "뒤로"), List(2) { tab(back = true) })
    }

    /** 내린 배치에서도 키보드는 보이는 순서대로 뒤로 → 여정 바 → 손잡이로 가고, 거꾸로도 같다. */
    @Test fun keyboardMovesFromBackToJourneyToHandle() {
        showExpandedWithKeyboard()
        assertTrue("condition below the back button", belowBack())
        assertTabOrder()
    }

    /** 버튼 옆 배치의 키보드 순서도 같다. */
    @Test fun keyboardOrderIsTheSameBesideTheBackButton() {
        scale = 1f
        showExpandedWithKeyboard()
        assertFalse("condition beside the back button", belowBack())
        assertTabOrder()
    }
}
