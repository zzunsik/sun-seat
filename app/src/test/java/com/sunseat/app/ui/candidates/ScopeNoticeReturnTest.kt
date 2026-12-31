package com.sunseat.app.ui.candidates

import android.app.Application
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.BottomSheetScaffoldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #344: 320dp·1.5배에서 출발 시각을 고르면 "구간·햇빛 안내" 버튼이 정렬 줄로 올라간다.
 * 버튼이 목록으로 돌아올 때 목록이 맨 위였으면 버튼이 보이고, 내려 두었으면 보던 카드가 그대로 있는지 스크롤되는 길이의 목록으로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w640dp-h640dp-xxhdpi")
@OptIn(ExperimentalMaterial3Api::class)
class ScopeNoticeReturnTest {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })

    /** 화면의 "지금". 실제 날짜에 따라 출발 시각 글이 달라지지 않게 고정한다. 출발일과 같은 날이라 "오늘"로 나온다(#360). */
    private val now = LocalDateTime.of(2026, 12, 30, 9, 0)
    private var scale by mutableFloatStateOf(1.5f)
    private var frame by mutableStateOf(320 to 640)
    private var request by mutableStateOf(CandidatesFixtures.transitRequest.copy(departure = LocalDateTime.of(2026, 12, 30, 10, 33)))
    private var state by mutableStateOf(CandidatesState.Options(emptyList()))
    private lateinit var sheet: BottomSheetScaffoldState
    private lateinit var scope: CoroutineScope

    private fun settle() { compose.mainClock.advanceTimeBy(5000); compose.waitForIdle() }

    /** 창 안에 [frame] 크기의 화면을 두고 같은 크기의 구성을 준다. 회전은 크기를 바꾸고 저장 상태로 다시 만들어 흉내 낸다. */
    @Composable
    private fun Content() {
        sheet = rememberBottomSheetScaffoldState()
        scope = rememberCoroutineScope()
        val (width, height) = frame
        val configuration = Configuration(LocalConfiguration.current).apply {
            screenWidthDp = width; screenHeightDp = height
            orientation = if (width > height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        }
        CompositionLocalProvider(LocalConfiguration provides configuration, LocalMapRenderer provides MapRenderer.PREVIEW,
            LocalDensity provides Density(LocalDensity.current.density, scale)) {
            Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(DpSize(width.dp, height.dp))) {
                SunSeatTheme {
                    CandidatesScreen(request, state, CandidatesActions(
                        onHighlight = { state = state.copy(selectedId = it.id) },
                        onSort = { state = state.copy(sort = it) },
                        onCategory = { state = state.copy(category = it) },
                    ), animateLoader = false, now = now, scaffoldState = sheet)
                }
            }
        }
    }

    /** 후보 10개의 목록. 버튼이 정렬 줄에 있는 상태에서 시작한다. */
    private fun render(expanded: Boolean = true): StateRestorationTester {
        val base = CandidatesFixtures.options.toUi(LocalDateTime.of(2026, 11, 15, 9, 0)).first()
        state = CandidatesState.Options((0..9).map { base.copy(id = it) })
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Content() }
        settle()
        if (expanded) {
            compose.runOnIdle { scope.launch { sheet.bottomSheetState.expand() } }
            settle()
            assertEquals(SheetValue.Expanded, sheet.bottomSheetState.currentValue)
        }
        assertScopeBesideSort()
        return restoration
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot()

    private fun scroll() = compose.onNodeWithTag("candidate_list").fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun assertScopeBesideSort() = assertEquals("scope button shares the sort row", bounds("candidates_sort").top.value, bounds("walk_scope_notice").top.value, 0.5f)

    /** 버튼이 목록 맨 위에 통째로 보인다. */
    private fun assertScopeAtListTop() {
        compose.onNodeWithTag("walk_scope_notice").assertIsDisplayed()
        assertEquals("scope button is at the list top", bounds("candidate_list").top.value, bounds("walk_scope_notice").top.value, 0.5f)
        assertEquals("list is at the top", 0f, scroll(), 0f)
    }

    private fun chooseSort(label: String) {
        compose.onNodeWithTag("candidates_sort").performTouchInput { click() }
        settle()
        compose.onNodeWithText(label).performTouchInput { click() }
        settle()
    }

    private fun clearDeparture() { request = request.copy(departure = null); settle() }

    private fun changeScale(value: Float) { scale = value; settle() }

    private fun rotate(restoration: StateRestorationTester) {
        frame = frame.second to frame.first
        restoration.emulateSavedInstanceStateRestore()
        settle()
    }

    /** 목록을 내려 [id] 카드를 맨 위에 둔다. */
    private fun scrollToCard(id: Int) {
        compose.onNodeWithTag("candidate_list").performScrollToKey(id)
        settle()
        assertCardAtListTop(id)
    }

    private fun assertCardAtListTop(id: Int) = assertEquals("card $id is at the list top", bounds("candidate_list").top.value, bounds("candidate_$id").top.value, 0.5f)

    // --- 맨 위였던 목록 ---

    @Test fun listTopReportsNoScrollWhileTheButtonIsInTheSortRow() {
        render()
        assertEquals("nothing above the list top", 0f, scroll(), 0f)
    }

    @Test fun buttonIsVisibleAfterChangingTheSort() {
        render()
        chooseSort("햇빛 적은 순")
        assertScopeAtListTop()
    }

    @Test fun buttonIsVisibleAfterClearingTheDeparture() {
        render()
        clearDeparture()
        assertScopeAtListTop()
    }

    @Test fun buttonIsVisibleAfterShrinkingTheText() {
        render()
        changeScale(1f)
        assertScopeAtListTop()
    }

    @Test fun buttonIsVisibleAfterRotating() {
        val restoration = render()
        rotate(restoration)
        assertScopeAtListTop()
        rotate(restoration)
        assertScopeBesideSort()
        assertEquals("list is at the top", 0f, scroll(), 0f)
    }

    // --- 내려 둔 목록 ---

    /** 정렬을 바꾸면 내려 둔 목록도 맨 위로 간다(#83). */
    @Test fun changingTheSortScrollsToTheTopFromBelow() {
        render()
        scrollToCard(5)
        chooseSort("햇빛 적은 순")
        assertScopeAtListTop()
    }

    @Test fun scrolledListKeepsItsCardAfterClearingTheDeparture() {
        render()
        scrollToCard(5)
        clearDeparture()
        assertCardAtListTop(5)
    }

    @Test fun scrolledListKeepsItsCardAfterShrinkingTheText() {
        render()
        scrollToCard(5)
        changeScale(1f)
        assertCardAtListTop(5)
    }

    @Test fun scrolledListKeepsItsCardAfterRotating() {
        val restoration = render()
        scrollToCard(5)
        rotate(restoration)
        assertCardAtListTop(5)
        rotate(restoration)
        assertCardAtListTop(5)
    }

    // --- 후보 카드 순번 ---

    /** 미리보기를 닫을 때 화면 밖의 고른 카드는 목록 맨 위로 온다. 카드 순번(optionListLeadingItems)이 하나라도 어긋나면 다른 카드가 온다. */
    @Test fun closingThePreviewShowsTheSelectedCard() {
        render(expanded = false)
        val hidden = (1..8).first { id ->
            compose.onAllNodes(hasTestTag("candidate_$id")).fetchSemanticsNodes().isNotEmpty() && bounds("candidate_$id").top + 48.dp > frame.second.dp
        }
        compose.onNodeWithTag("candidate_$hidden").performSemanticsAction(SemanticsActions.OnClick)
        settle()
        compose.onNodeWithTag("candidates_preview_sheet").assertExists()
        compose.onAllNodesWithContentDescription("경로 목록으로 돌아가기")[0].performTouchInput { click() }
        settle()
        assertScopeBesideSort()
        assertCardAtListTop(hidden)
        assertTrue("card $hidden is on screen", bounds("candidate_$hidden").top + 48.dp <= frame.second.dp)
    }

    // --- 필터 결과 0건 ---

    /** 보일 경로가 없으면 막대·햇빛 시간도 없으므로 정렬 줄에도 안내 버튼을 두지 않는다. */
    @Test fun emptyFilterHidesTheButton() {
        render()
        state = state.copy(category = RouteCategory.MIXED)
        settle()
        assertTrue("precondition: the filter is empty", state.visible.isEmpty())
        compose.onNodeWithTag("candidates_sort").assertExists()
        compose.onNodeWithTag("walk_scope_notice").assertDoesNotExist()
        state = state.copy(category = RouteCategory.ALL)
        settle()
        assertScopeBesideSort()
    }
}
