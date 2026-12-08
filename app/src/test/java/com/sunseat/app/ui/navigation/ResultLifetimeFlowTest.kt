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
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.domain.BenchPreference
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KMA_ZONE
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import java.time.Instant
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.update
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 결과 화면의 ViewModel 수명(#273): 출발 시각을 바꾸면 앞 시각의 결과 ViewModel이 정리되어
 * 설정 변경(지하철 자리 선호)에 다시 계산하는 결과는 지금 보는 하나뿐이다.
 *
 * 결과 ViewModel은 살아 있는 동안 설정 흐름을 구독하고 자리 선호가 바뀌면 한 번 다시 계산한다.
 * 그래서 설정 흐름의 구독 수 증가분이 "살아 있는 결과 ViewModel 수 = 자리 선호를 바꿨을 때 다시 계산하는 횟수"다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class ResultLifetimeFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var graph: FlowTestGraph? = null
    private val savedZone = java.util.TimeZone.getDefault()

    @Before fun koreanTime() = java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Seoul"))

    @After fun close() {
        graph?.close()
        java.util.TimeZone.setDefault(savedZone)
    }

    private fun text(id: Int): String = compose.activity.getString(id)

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

    private fun SemanticsNodeInteraction.tap() = performSemanticsAction(SemanticsActions.OnClick).also { compose.waitForIdle() }

    private fun clickText(value: String) = compose.onNode(hasClickAction() and hasText(value)).tap()

    private fun search(placeholder: String, query: String, choose: String) {
        clickText(placeholder)
        compose.onNode(hasSetTextAction()).performTextInput(query)
        compose.onNode(hasSetTextAction()).performImeAction()
        waitForText(choose)
        clickText(choose)
    }

    private fun openResult() {
        search(text(R.string.input_origin_placeholder), "예시", "예시역 1호선")
        search(text(R.string.input_destination_placeholder), "견본", "견본 카페")
        waitForText("40분")
        compose.onNode(hasClickAction() and hasText("40분")).tap()
        clickText(text(R.string.candidates_view_seat))
        waitForText(text(R.string.result_legs))
    }

    /** 결과 화면에서 출발 시각을 오후 3시 [minute]분으로 바꾼다. */
    private fun changeDeparture(minute: Int) {
        compose.onNodeWithContentDescription(text(R.string.input_time_title)).tap()
        listOf("schedule_period" to 1, "schedule_hour" to 2, "schedule_minute" to minute).forEach { (tag, index) ->
            compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.ScrollToIndex) { it(index) }
            compose.waitForIdle()
        }
        clickText(text(R.string.input_time_apply))
        val shown = "15:%02d".format(minute)
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(shown, substring = true)).fetchSemanticsNodes().isNotEmpty() }
        waitForText(text(R.string.result_legs))
        compose.waitForIdle()
    }

    @Test fun changingDepartureLeavesOnlyTheCurrentResultViewModel() {
        val graph = launch()
        openResult()
        compose.waitForIdle()
        val settings = graph.settings.settings
        val withOneResult = settings.subscriptionCount.value
        listOf(37, 38, 39).forEach(::changeDeparture)
        // 시각을 세 번 바꿔도 설정을 구독하는 결과 ViewModel은 지금 시각의 하나뿐이다.
        // 정리된 구독이 끝나기를 잠깐 기다린 뒤 센다(고치기 전에는 앞 시각 셋이 남아 3 많다).
        compose.waitUntil(10_000) { settings.subscriptionCount.value <= withOneResult }
        assertEquals(withOneResult, settings.subscriptionCount.value)

        // 자리 선호를 바꿔도 구독(= 다시 계산할 결과 ViewModel)은 그 하나뿐이고, 화면은 마지막 시각 그대로다.
        settings.update { it.copy(benchPreference = BenchPreference.MIN_TOTAL) }
        compose.waitForIdle()
        waitForText(text(R.string.result_legs))
        assertTrue(compose.onAllNodes(hasText("15:39", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertEquals(withOneResult, settings.subscriptionCount.value)
    }

    /** 예보를 기다리는 중에 출발 시각을 바꾸면 앞 시각의 날씨 요청은 취소되고, 새 시각 기준 안내가 나온다. */
    @Test fun changingDepartureCancelsThePreviousWeatherRequest() {
        val graph = launch()
        val gate = CompletableDeferred<Unit>()
        val started = AtomicInteger()
        val cancelled = AtomicInteger()
        graph.forecast.answer = { _, _ ->
            started.incrementAndGet()
            try {
                gate.await()
            } catch (e: CancellationException) {
                cancelled.incrementAndGet()
                throw e
            }
            ApiResult.Success(slots(14..16))
        }
        openResult()
        compose.waitUntil(10_000) { started.get() > 0 }
        val first = started.get()
        changeDeparture(37)
        // 고치기 전에는 앞 ViewModel이 남아 요청을 계속 기다린다(취소 0).
        compose.waitUntil(10_000) { cancelled.get() >= first }
        gate.complete(Unit)
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("result_weather_notice").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText(text(R.string.result_weather_cloudy)).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodes(hasText("15:37", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }

    /** 11-17 09시부터 사흘 치 매시 예보. [cloudyHours](한국 시각)는 흐림, 나머지는 맑음. */
    private fun slots(cloudyHours: IntRange): List<ForecastSlot> {
        val start = LocalDate.of(2026, 11, 17).atTime(9, 0).atZone(KMA_ZONE)
        return (0 until 72).map { h ->
            val at = start.plusHours(h.toLong())
            ForecastSlot(at.toInstant(), sky = if (at.hour in cloudyHours) 4 else 1, pty = 0)
        }
    }

    /**
     * 바뀌지 않아야 하는 동작: 시각을 바꾼 뒤 결과 화면을 떠나면 결과 ViewModel도 정리되고, 다시 들어오면 새로 하나만 생긴다.
     * 고치기 전에도 통과한다(화면을 떠나면 항목 store 전체가 정리됐다). 회귀 확인은 위 두 테스트가 한다.
     */
    @Test fun leavingAndReenteringTheResultKeepsOneResultViewModel() {
        val graph = launch()
        openResult()
        compose.waitForIdle()
        val settings = graph.settings.settings
        val withOneResult = settings.subscriptionCount.value
        changeDeparture(37)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.waitUntil(10_000) { settings.subscriptionCount.value == withOneResult - 1 }
        // 후보 화면은 펼친 후보마다 "자리 보기"를 둔다. 어느 후보든 결과 ViewModel 수는 같다.
        compose.onAllNodes(hasClickAction() and hasText(text(R.string.candidates_view_seat)))[0].tap()
        waitForText(text(R.string.result_legs))
        compose.waitForIdle()
        assertEquals(withOneResult, settings.subscriptionCount.value)
        assertTrue(compose.onAllNodes(hasText("15:37", substring = true)).fetchSemanticsNodes().isNotEmpty())
    }
}
