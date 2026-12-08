package com.sunseat.app.ui.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.SunSeatContent
import com.sunseat.app.data.network.ApiError
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KMA_ZONE
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 자리 결과의 날씨 안내 흐름(#263, WTH-06·08·10): 예보가 늦거나 실패해도 추천은 그대로 먼저 보이고,
 * 출발 시각을 바꾸면 안내도 새 시각 기준으로 바뀐다. 예보는 가짜 API의 직접 만든 값이다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class WeatherFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var graph: FlowTestGraph? = null

    // 시각 휠은 기기 시간대로 고른다. 경로 좌표(한국)의 낮 시각이 되도록 CI(UTC)에서도 한국 시간대로 돌린다.
    private val savedZone = java.util.TimeZone.getDefault()

    @Before fun koreanTime() = java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Seoul"))

    @After fun close() {
        graph?.close()
        java.util.TimeZone.setDefault(savedZone)
    }

    private fun text(id: Int, vararg args: Any): String = compose.activity.getString(id, *args)

    /** 2026-11-17 10:00(한국 시각). 해가 떠 있다. */
    private fun launch(): FlowTestGraph {
        val created = FlowTestGraph(ApplicationProvider.getApplicationContext(), temporary.newFolder(), FakeKakaoServer(), now = Instant.parse("2026-11-17T01:00:00Z"))
        graph = created
        compose.setContent {
            CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatContent(created, compose.activity.window)
            }
        }
        compose.waitForIdle()
        return created
    }

    private fun waitForText(value: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForTag(tag: String, present: Boolean = true) =
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() == present }

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick).also { compose.waitForIdle() }

    private fun clickText(value: String) = compose.onNode(hasClickAction() and hasText(value)).tap()

    private fun search(placeholder: String, query: String, choose: String) {
        clickText(placeholder)
        compose.onNode(hasSetTextAction()).performTextInput(query)
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText(choose)
        clickText(choose)
    }

    /** 예시역 1호선 → 견본 카페, 버스가 있는 40분 경로의 자리 결과까지. */
    private fun openResult() {
        search(text(R.string.input_origin_placeholder), "예시", "예시역 1호선")
        search(text(R.string.input_destination_placeholder), "견본", "견본 카페")
        waitForText("40분")
        compose.onNode(hasClickAction() and hasText("40분")).tap()
        clickText(text(R.string.candidates_view_seat))
        waitForText(text(R.string.result_legs))
    }

    /** 11-17 09시부터 사흘 치 매시 예보. [cloudyHours](한국 시각)는 흐림, 나머지는 맑음. */
    private fun slots(cloudyHours: IntRange): List<ForecastSlot> {
        val start = LocalDate.of(2026, 11, 17).atTime(9, 0).atZone(KMA_ZONE)
        return (0 until 72).map { h ->
            val at = start.plusHours(h.toLong())
            ForecastSlot(at.toInstant(), sky = if (at.hour in cloudyHours) 4 else 1, pty = 0)
        }
    }

    /** 결론 카드의 첫 제목(결론 문장)과 그 자리. 날씨 안내가 붙어도 같아야 한다(WTH-01·06). 이 경로의 결론은 "어느 쪽에 앉아도 비슷해요"다. */
    private fun conclusion(): Pair<String, androidx.compose.ui.geometry.Rect> {
        val node = compose.onAllNodes(androidx.compose.ui.test.isHeading()).fetchSemanticsNodes().first()
        return node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text } to node.boundsInRoot
    }

    @Test fun lateForecastDoesNotHoldBackTheRecommendation() {
        val graph = launch()
        val gate = CompletableDeferred<Unit>()
        graph.forecast.answer = { _, _ -> gate.await(); ApiResult.Success(slots(9..12)) }
        openResult()
        // 예보를 기다리는 동안에도 추천(결론·구간별)이 보이고 안내는 없다.
        compose.onAllNodesWithText(text(R.string.result_no_difference)).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onAllNodesWithTag("result_weather_notice").fetchSemanticsNodes().let { assertTrue(it.isEmpty()) }
        val before = conclusion()
        gate.complete(Unit)
        waitForTag("result_weather_notice")
        compose.onAllNodesWithText(text(R.string.result_weather_source)).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        assertEquals(before, conclusion())
    }

    @Test fun failedForecastShowsTheRecommendationWithoutNotice() {
        val graph = launch()
        graph.forecast.answer = { _, _ -> ApiResult.Failure(ApiError.NETWORK) }
        openResult()
        compose.waitUntil(10_000) { graph.forecast.calls > 0 }
        compose.waitForIdle()
        compose.onAllNodesWithText(text(R.string.result_no_difference)).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        assertTrue(compose.onAllNodesWithTag("result_weather_notice").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText(text(R.string.result_weather_source)).fetchSemanticsNodes().isEmpty())
    }

    /** 10:00(맑음)에는 안내가 없고, 출발 시각을 15:37(흐림)로 바꾸면 새 시각 기준으로 안내가 붙는다. */
    @Test fun changingDepartureTimePicksTheNoticeForTheNewTime() {
        val graph = launch()
        graph.forecast.answer = { _, _ -> ApiResult.Success(slots(14..16)) }
        openResult()
        compose.waitUntil(10_000) { graph.forecast.calls > 0 }
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("result_weather_notice").fetchSemanticsNodes().isEmpty())
        val calls = graph.forecast.calls
        compose.onNodeWithContentDescription(text(R.string.input_time_title)).tap()
        listOf("schedule_period" to 1, "schedule_hour" to 2, "schedule_minute" to 37).forEach { (tag, index) ->
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.ScrollToIndex) { it(index) }
            compose.waitForIdle()
        }
        clickText(text(R.string.input_time_apply))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("15:37", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForTag("result_weather_notice")
        compose.onAllNodesWithText(text(R.string.result_weather_cloudy)).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        // 같은 격자·발표분은 기억해 둔 예보를 써서 다시 부르지 않는다.
        assertEquals(calls, graph.forecast.calls)
    }

    /** 반대로 흐린 시각에서 맑은 시각으로 바꾸면 앞 시각의 안내가 남지 않는다. */
    @Test fun changingToAClearTimeRemovesTheNotice() {
        val graph = launch()
        graph.forecast.answer = { _, _ -> ApiResult.Success(slots(9..12)) }
        openResult()
        waitForTag("result_weather_notice")
        compose.onNodeWithContentDescription(text(R.string.input_time_title)).tap()
        listOf("schedule_period" to 1, "schedule_hour" to 2, "schedule_minute" to 37).forEach { (tag, index) ->
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.ScrollToIndex) { it(index) }
            compose.waitForIdle()
        }
        clickText(text(R.string.input_time_apply))
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("15:37", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForText(text(R.string.result_legs))
        compose.waitForIdle()
        assertTrue(compose.onAllNodesWithTag("result_weather_notice").fetchSemanticsNodes().isEmpty())
    }
}
