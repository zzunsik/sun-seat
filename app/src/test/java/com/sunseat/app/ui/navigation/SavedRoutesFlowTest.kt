package com.sunseat.app.ui.navigation

import android.Manifest
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.SunSeatContent
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRouteDraft
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.location.LocationProvider
import com.sunseat.app.location.LocationResult
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.routes.savedRouteChipTag
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * 자주 가는 경로 흐름(#222): 결과에서 저장 → 첫 화면 칩을 누르면 바로 후보 조회, 현재 위치 출발, 관리(이름 바꾸기·삭제·되돌리기).
 * 카카오 응답은 직접 만든 값만 쓴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class SavedRoutesFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var graph: FlowTestGraph? = null
    @After fun close() { graph?.close() }

    private fun text(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    private fun launch(location: LocationProvider = LocationProvider { LocationResult.Unavailable }): FlowTestGraph {
        val created = FlowTestGraph(ApplicationProvider.getApplicationContext(), temporary.newFolder(), FakeKakaoServer(), locationProvider = location)
        graph = created
        compose.setContent { CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) { SunSeatContent(created, compose.activity.window) } }
        compose.waitForIdle()
        return created
    }

    /** 저장소·서버 값을 기다릴 때도 메인 루퍼를 돌려 화면 쪽 코루틴이 진행되게 한다. */
    private fun waitFor(condition: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); condition() }
    private fun waitForText(value: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }
    /** 저장소 값은 화면보다 먼저 바뀐다(#371). 저장소만 기다린 뒤에는 누르거나 확인할 화면 요소도 기다린다. */
    private fun waitForNode(matcher: SemanticsMatcher) = compose.waitUntil(matcher.description, 10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick).also { compose.waitForIdle() }
    private fun clickText(value: String) = compose.onNode(hasClickAction() and hasText(value)).tap()
    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; compose.waitForIdle() }

    private fun search(placeholder: String, query: String, choose: String) {
        clickText(placeholder)
        compose.onNode(hasSetTextAction()).performTextInput(query)
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText(choose)
        clickText(choose)
    }

    private fun openResult() {
        waitForText("30분")
        compose.onNode(hasClickAction() and hasText("30분")).tap()
        clickText(text(R.string.candidates_view_seat))
        waitForText(text(R.string.result_legs))
    }

    @Test fun saveFromResultThenTapChipOnInputQueriesCandidatesImmediately() {
        val graph = launch()
        search(text(R.string.input_origin_placeholder), "예시", ORIGIN)
        search(text(R.string.input_destination_placeholder), "견본", DESTINATION)
        openResult()
        assertEquals(1, graph.server.transitRequests)

        // 결과의 결론 카드에서 저장: 기본 이름 "출발 → 도착"으로 바로 저장하고 알린다.
        compose.onNodeWithTag("result_save_route").performScrollTo().assertTextContains(text(R.string.saved_routes_save)).performTouchInput { click() }
        waitFor { graph.savedRoutes.routes.value.size == 1 }
        val defaultName = text(R.string.saved_routes_default_name, ORIGIN, DESTINATION)
        waitForText(text(R.string.saved_routes_saved_detail, defaultName))
        clickText(text(R.string.common_ok))
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("result_save_route") and hasText(text(R.string.saved_routes_saved))).fetchSemanticsNodes().isNotEmpty() }
        val saved = graph.savedRoutes.routes.value.single()
        assertEquals(defaultName, saved.name)
        assertEquals(ORIGIN, saved.origin?.name)
        assertEquals(TravelMode.TRANSIT, saved.mode)
        assertEquals(SunGoal.AVOID, saved.goal)

        // 이미 저장한 경로는 다시 만들지 않고 이름을 알린다.
        compose.onNodeWithTag("result_save_route").tap()
        waitForText(text(R.string.saved_routes_already_detail, defaultName))
        clickText(text(R.string.common_ok))
        assertEquals(1, graph.savedRoutes.routes.value.size)

        // 첫 화면으로 돌아가 다른 수단으로 바꿔 둔 뒤 칩을 누르면 저장한 조건(대중교통)으로 바로 조회한다.
        back(); back()
        waitForText(text(R.string.saved_routes_title))
        compose.onNodeWithText(text(R.string.saved_routes_title)).assertExists()
        clickText(text(R.string.common_car))
        waitFor { graph.server.carRequests == 1 }
        back()
        compose.onNodeWithTag(savedRouteChipTag(saved.id)).performScrollTo().performTouchInput { click() }
        waitFor { graph.server.transitRequests == 2 }
        waitForText("30분")
        compose.onNodeWithText(text(R.string.candidates_sort_recommended), substring = true).assertExists()
    }

    @Test fun currentLocationRouteFetchesLocationAgainBeforeQuerying() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        var calls = 0
        val graph = launch(LocationProvider { calls++; LocationResult.Success(37.50, 127.00, 20f, false) })
        waitForText(text(R.string.location_use_current))
        search(text(R.string.input_destination_placeholder), "견본", DESTINATION)
        openResult()
        val located = calls
        compose.onNodeWithTag("result_save_route").tap()
        waitFor { graph.savedRoutes.routes.value.size == 1 }
        waitForText(text(R.string.common_ok))
        clickText(text(R.string.common_ok))
        val saved = graph.savedRoutes.routes.value.single()
        assertNull(saved.origin)
        assertEquals(text(R.string.saved_routes_default_name, text(R.string.location_use_current), DESTINATION), saved.name)

        back(); back()
        val requests = graph.server.transitRequests
        waitForNode(hasTestTag(savedRouteChipTag(saved.id)))
        compose.onNodeWithTag(savedRouteChipTag(saved.id)).performScrollTo().performTouchInput { click() }
        waitFor { graph.server.transitRequests == requests + 1 }
        assertTrue("위치를 새로 받아야 한다", calls > located)
        waitForText("30분")
    }

    @Test fun manageRenamesDeletesAndUndoes() {
        val graph = launch()
        runBlocking {
            graph.savedRoutes.save(SavedRouteDraft("퇴근", SavedPlace("견본 회사", 37.51, 127.01), SavedPlace("견본 집", 37.56, 126.97), TravelMode.TAXI, SunGoal.AVOID))
            graph.savedRoutes.save(SavedRouteDraft("출근", SavedPlace("견본 집", 37.56, 126.97), SavedPlace("견본 회사", 37.51, 127.01), TravelMode.TRANSIT, SunGoal.AVOID))
        }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(com.sunseat.app.ui.routes.SAVED_ROUTES_SECTION_TAG).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription(text(R.string.saved_routes_manage_description)).tap()
        waitForText(text(R.string.saved_routes_manage_title))
        waitForText(text(R.string.saved_routes_count, 2))
        compose.onNodeWithText(text(R.string.saved_routes_count, 2)).assertExists()

        val first = graph.savedRoutes.routes.value.first { it.name == "출근" }
        compose.onNodeWithContentDescription(text(R.string.saved_routes_rename_description, "출근")).tap()
        compose.onNode(hasSetTextAction() and hasText("출근")).performTextReplacement("아침 출근")
        compose.onNodeWithTag("saved_route_rename_confirm").tap()
        waitFor { graph.savedRoutes.routes.value.any { it.name == "아침 출근" } }
        assertEquals(first.id, graph.savedRoutes.routes.value.first { it.name == "아침 출근" }.id)

        waitForNode(hasContentDescription(text(R.string.saved_routes_delete, "아침 출근")))
        compose.onNodeWithContentDescription(text(R.string.saved_routes_delete, "아침 출근")).tap()
        // 삭제 알림이 떠 있는 동안 되돌린다(짧은 알림이라 기다리지 않는다).
        waitForText(text(R.string.saved_routes_deleted))
        waitForText(text(R.string.saved_routes_count, 1))
        compose.onNodeWithTag("saved_route_row_${first.id}").assertDoesNotExist()
        compose.onNodeWithText(text(R.string.saved_routes_count, 1)).assertExists()
        compose.onNodeWithText(text(R.string.saved_routes_undo)).performClick()
        waitFor { graph.savedRoutes.routes.value.size == 2 }
        assertEquals(listOf("아침 출근", "퇴근"), graph.savedRoutes.routes.value.map { it.name })

        // 첫 화면 칩은 바뀐 이름을 읽는다.
        back()
        waitForNode(hasTestTag(savedRouteChipTag(first.id)) and hasContentDescription("아침 출근", substring = true))
        compose.onNodeWithTag(savedRouteChipTag(first.id)).assert(hasContentDescription("아침 출근", substring = true))
        assertEquals(0, compose.onAllNodesWithTag("saved_route_row_${first.id}").fetchSemanticsNodes().size)
    }

    private companion object {
        const val ORIGIN = "예시역 1호선"
        const val DESTINATION = "견본 카페"
    }
}
