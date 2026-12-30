package com.sunseat.app.ui.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.R
import com.sunseat.app.SunSeatContent
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.result.ResultBodyPaddingKey
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 액티비티가 실제로 다시 만들어질 때(회전·글자 크기 변경) 자리 결과의 보던 위치(#347).
 * 앱과 같이 나타나는 움직임을 켠 채 입력부터 결과까지 간다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class ResultRecreationFlowTest {
    @get:Rule val temporary = TemporaryFolder()
    @get:Rule val compose = createEmptyComposeRule()

    private lateinit var graph: FlowTestGraph
    private lateinit var scenario: ActivityScenario<ComponentActivity>
    private val savedZone = java.util.TimeZone.getDefault()
    private val body = SemanticsMatcher.keyIsDefined(ResultBodyPaddingKey)

    @Before fun launch() {
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Seoul"))
        graph = FlowTestGraph(ApplicationProvider.getApplicationContext(), temporary.newFolder(), FakeKakaoServer(), now = Instant.parse("2026-11-17T01:00:00Z"))
        scenario = ActivityScenario.launch(ComponentActivity::class.java)
        show()
    }

    @After fun close() {
        scenario.close()
        graph.close()
        java.util.TimeZone.setDefault(savedZone)
    }

    /** [viewModels]가 null이면 액티비티의 ViewModel을 쓴다(회전에는 남는다). */
    private fun show(viewModels: ViewModelStore? = null) {
        scenario.onActivity { activity ->
            val owner = viewModels?.let { store -> object : ViewModelStoreOwner { override val viewModelStore = store } } ?: activity
            activity.setContent {
                CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalViewModelStoreOwner provides owner) {
                    SunSeatContent(graph, activity.window)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun text(id: Int): String = ApplicationProvider.getApplicationContext<Application>().getString(id)

    private fun waitForText(value: String) =
        compose.waitUntil(10_000) { compose.onAllNodesWithText(value).fetchSemanticsNodes().isNotEmpty() }

    private fun clickText(value: String) {
        compose.onNode(hasClickAction() and hasText(value)).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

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
        clickText("40분")
        clickText(text(R.string.candidates_view_seat))
        waitForText(text(R.string.result_legs))
        compose.waitForIdle()
    }

    private fun scroll() = compose.onNode(body).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrollDown() {
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 500f) }
        compose.waitForIdle()
        assertEquals("scrolled before the change", 500f, scroll(), 1f)
    }

    @Test fun recreatedActivityKeepsTheResultScrollPosition() {
        openResult()
        assertEquals("a new result starts at the top", 0f, scroll(), 0f)
        repeat(2) {
            if (it == 0) scrollDown()
            scenario.recreate()
            show()
            waitForText(text(R.string.result_legs))
            assertEquals("scroll position after recreation ${it + 1}", 500f, scroll(), 1f)
        }
    }

    // 앱 프로세스가 다시 만들어지면 입력 화면에서 시작한다. 같은 여정을 다시 열면 새 결과이므로 맨 위부터 보인다.
    @Test fun sameJourneyOpenedAfterTheProcessRestartsStartsAtTheTop() {
        openResult()
        scrollDown()
        scenario.recreate()
        show(ViewModelStore())
        compose.onAllNodes(body).assertCountEquals(0)
        openResult()
        assertEquals("a new result starts at the top", 0f, scroll(), 0f)
    }

    // 햇빛 따라가기를 보고 돌아와도 보던 위치가 남는다.
    @Test fun returningFromTheSimulationKeepsTheScrollPosition() {
        openResult()
        scrollDown()
        compose.onNodeWithTag("result_simulation_entry").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        compose.onAllNodes(body).assertCountEquals(0)
        scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitForText(text(R.string.result_legs))
        assertEquals("scroll position after coming back", 500f, scroll(), 1f)
    }
}
