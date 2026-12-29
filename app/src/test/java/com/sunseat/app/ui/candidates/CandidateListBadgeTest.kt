package com.sunseat.app.ui.candidates

import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.sunseat.app.domain.*
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** #316: 그늘 시간이 서로 다른 확인된 후보 둘을 실제 목록 화면에 띄워도 그늘 비교 배지는 없고 나머지 카드 내용은 그대로다. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
@OptIn(ExperimentalMaterial3Api::class)
class CandidateListBadgeTest {
    @get:Rule val compose = createComposeRule(effectContext = object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 0f })

    private val items = CandidatesFixtures.options.toUi(LocalDateTime.of(2026, 11, 15, 9, 0)).map { item ->
        val route = item.chosen.route.copy(legs = item.chosen.route.legs.map { it.copy(groundLevel = GroundLevel.ABOVE) })
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, 15.0) })
            .advise(route, Instant.parse("2026-11-15T00:00:00Z"), SunGoal.AVOID, totalDuration = item.totalDuration)
        item.copy(chosen = item.chosen.copy(route = route, cachedResult = result))
    }

    private fun showList(fontScale: Float = 1f) {
        assertEquals("Both candidates are confirmed and differ in shade", listOf(Duration.ZERO, Duration.ofMinutes(47)),
            items.map { it.chosen.cachedResult!!.shadeIfFollowed })
        lateinit var sheet: BottomSheetScaffoldState
        lateinit var scope: CoroutineScope
        compose.setContent {
            sheet = rememberBottomSheetScaffoldState()
            scope = rememberCoroutineScope()
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW,
                LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                SunSeatTheme {
                    CandidatesScreen(CandidatesFixtures.transitRequest, CandidatesState.Options(items), CandidatesActions(), animateLoader = false, scaffoldState = sheet)
                }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { scope.launch { sheet.bottomSheetState.expand() } }
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
        assertEquals(SheetValue.Expanded, sheet.bottomSheetState.currentValue)
    }

    private fun scrollTo(id: Int) {
        compose.onNodeWithTag("candidate_list").performScrollToNode(hasTestTag("candidate_$id"))
        compose.waitForIdle()
    }

    @Test fun confirmedCandidatesWithDifferentShadeHaveNoShadeBadge() {
        showList()
        items.forEach { item ->
            scrollTo(item.id)
            compose.onNodeWithTag("candidate_${item.id}").assertIsDisplayed()
            compose.onAllNodesWithText("그늘 가장 많음", useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test fun cardsKeepSunBandAndSpokenTextWithoutShadeBadge() {
        showList()
        val spoken = items.map { item ->
            scrollTo(item.id)
            compose.onNodeWithTag("candidate_sun_band_${item.id}", useUnmergedTree = true).assertExists()
            compose.onNodeWithTag("candidate_${item.id}").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        }
        assertEquals(listOf(
            listOf("38분", "가장 빠름", "09:00 → 09:38", "1,550원", "환승 1회 · 환승 도보 3분", "서울역 1호선 → 시청 2호선 → 강남", "그늘 0분", "햇빛 30분"),
            listOf("52분", "09:00 → 09:52", "1,500원", "환승 0회", "서울역버스환승센터 140 → 강남역.강남역사거리", "그늘 47분", "햇빛 0분"),
        ), spoken)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun fastestBadgeFitsBesideTotalTimeOnSmallLargeText() {
        showList(fontScale = 1.5f)
        scrollTo(0)
        val badge = compose.onNodeWithText("가장 빠름", useUnmergedTree = true).assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        badge.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1, layouts.single().lineCount)
        assertFalse(layouts.single().isLineEllipsized(0))
        val card = compose.onNodeWithTag("candidate_0").getUnclippedBoundsInRoot()
        val time = compose.onNodeWithTag("candidate_time_0", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val bounds = badge.getUnclippedBoundsInRoot()
        assertTrue("Badge stays inside the card", bounds.left >= card.left && bounds.right <= card.right && bounds.top >= card.top && bounds.bottom <= card.bottom)
        assertTrue("Badge does not overlap the total time", bounds.left >= time.right || bounds.top >= time.bottom)
        compose.onAllNodesWithText("가장 빠름", useUnmergedTree = true).assertCountEquals(1)
    }
}
