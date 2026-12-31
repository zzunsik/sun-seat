package com.sunseat.app.ui.simulation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.domain.*
import com.sunseat.app.ui.assertNoTextUnderOverlays
import com.sunseat.app.ui.components.OverlayKey
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapMarkBoxesKey
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.map.MapVisibleAreaKey
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #352: 작은 화면·큰 글자의 햇빛 따라가기에서 지도 표식이 정보 카드에 깔리지 않고 카드의 시각·이동률이 잘리지 않는다.
 * 따라가기 켬·끔 × 재생·멈춤마다 화면을 새로 열어 보고, 끌어서 따라가기를 끄고 다시 켜는 전환은 실제 터치로 따로 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [36], qualifiers = "w320dp-h640dp-xxhdpi")
class SimulationInfoCardTest {
    @get:Rule val compose = createComposeRule()
    private val start = Instant.parse("2026-11-16T00:00:00Z")
    private val a = LatLng(37.50, 127.0)
    private val b = LatLng(37.55, 127.0)
    private val c = LatLng(37.55, 127.001)
    private val d = LatLng(37.60, 127.001)
    private val route = Route(listOf(
        Leg(Mode.BUS, listOf(a, b), Duration.ofMinutes(10), "숲 입구", "시청"),
        Leg(Mode.WALK, listOf(b, c), Duration.ofMinutes(3), "시청", "환승역"),
        Leg(Mode.SUBWAY, listOf(c, d), Duration.ofMinutes(10), "환승역", "공원", GroundLevel.ABOVE),
    ))
    private val request = TripRequest(NamedPlace("숲 입구", a), NamedPlace("공원", d), TravelMode.TRANSIT, null, SunGoal.AVOID)

    private var following by mutableStateOf(true)
    private var playing by mutableStateOf(false)
    private var minute by mutableStateOf(6L)
    private var fontScale by mutableStateOf(1f)
    private var dark by mutableStateOf(false)
    /** 바꾸면 화면을 새로 연다. */
    private var opened by mutableStateOf(0)

    private fun render(scale: Float, bars: Boolean = false) {
        fontScale = scale
        val source = SunPositionSource { _, _, _ -> SunPosition(90.0, 15.0) }
        val advisor = TripAdvisor(ExposureAnalyzer(source))
        val timeline = TripTimeline(route, advisor.advise(route, start, SunGoal.AVOID, totalDuration = route.duration.plusMinutes(2)), source, advisor)
        compose.setContent { CompositionLocalProvider(LocalMapRenderer provides MapRenderer.PREVIEW, LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            key(opened) { SunSeatTheme(darkTheme = dark) {
                Box(if (bars) Modifier.windowInsetsPadding(WindowInsets(top = 24.dp, bottom = 24.dp)) else Modifier) {
                    SimulationScreen(request, route, timeline.result, SimulationUiState(minute * 60_000, playing = playing, following = following),
                        timeline.at(start.plusSeconds(minute * 60)), timeline.boundaries, SimulationActions(unfollow = { following = false }, follow = { following = true }), zone = ZoneId.of("Asia/Seoul"))
                }
            } }
        } }
    }

    private fun SemanticsNode.unclipped(): Rect = layoutInfo.coordinates.let { c ->
        val at = c.localToRoot(Offset.Zero)
        Rect(at.x, at.y, at.x + c.size.width, at.y + c.size.height)
    }
    private fun Rect.holds(o: Rect) = o.left >= left - 0.5f && o.top >= top - 0.5f && o.right <= right + 0.5f && o.bottom <= bottom + 0.5f
    private fun SemanticsNode.all(): List<SemanticsNode> = listOf(this) + children.flatMap { it.all() }

    private fun problems(state: String): List<String> {
        val out = mutableListOf<String>()
        val map = compose.onNode(SemanticsMatcher.keyIsDefined(MapVisibleAreaKey), useUnmergedTree = true).fetchSemanticsNode()
        val frame = map.unclipped()
        val vehicle = map.config[MapMarkBoxesKey].filter { it.first == "VEHICLE" }.map { (_, m) -> Rect(frame.left + m.left, frame.top + m.top, frame.left + m.right, frame.top + m.bottom) }
        val card = compose.onNodeWithTag("simulation_info_card", useUnmergedTree = true).fetchSemanticsNode()
        if (vehicle.size != 1) out += "$state: vehicle marks $vehicle"
        vehicle.forEach { if (!frame.holds(it)) out += "$state: vehicle $it outside the map $frame" }
        try { compose.assertNoTextUnderOverlays(listOf("simulation_details")) } catch (e: AssertionError) { out += "$state: ${e.message}" }
        val texts = card.all().filter { it.config.getOrNull(SemanticsProperties.Text) != null }
        listOf("09:%02d".format(minute), "이동 ").forEach { part -> if (texts.none { part in it.config[SemanticsProperties.Text].joinToString() }) out += "$state: no '$part' in the card" }
        // 지도 밖(차량 패널 스크롤 본문)에 둔 카드는 시각·이동률이 스크롤 없이 보이고, 나머지 줄은 내려서 볼 수 있으면 된다(경계 표시는 위 공통 검사가 본다).
        val floating = card.config.getOrNull(OverlayKey) != null
        texts.filter { floating || it.config[SemanticsProperties.Text].joinToString().let { t -> "09:%02d".format(minute) in t || "이동 " in t } }.forEach { node ->
            val text = node.config[SemanticsProperties.Text].joinToString()
            val real = node.unclipped()
            val seen = node.boundsInRoot
            if (!seen.holds(real)) out += "$state: '$text' $real is cut to $seen"
            val layout = mutableListOf<TextLayoutResult>().also { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(it) }.first()
            // 출발 → 도착 줄만 말줄임을 허용한다(노선 이름·시각·이동률은 온전히 보인다, DESIGN 4.4).
            if ("→" !in text) {
                if (layout.hasVisualOverflow) out += "$state: '$text' overflows its box"
                if ("이동 " in text && "%" in text && layout.lineCount > 1) out += "$state: '$text' takes ${layout.lineCount} lines"
            }
        }
        return out
    }

    /** [minutes]: 버스(0·6·9분), 걷는 중(12분, 다음 노선 안내로 카드 글이 길어진다). */
    private fun checkAllStates(vararg minutes: Long = longArrayOf(6)) {
        val problems = minutes.flatMap { at -> listOf(true to false, true to true, false to false, false to true).flatMap { (follow, play) ->
            minute = at; following = follow; playing = play; opened++
            compose.waitForIdle()
            problems("minute=$at following=$follow playing=$play")
        } }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** 카드가 지도 위(오버레이)에 있는지. 카드는 언제나 하나다. */
    private fun cardOverMap(): Boolean {
        compose.waitForIdle()
        return compose.onNodeWithTag("simulation_info_card", useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(OverlayKey) != null
    }
    private fun shot(name: String) { compose.waitForIdle(); compose.onRoot().captureRoboImage("src/test/screenshots/$name.png") }

    @Test fun small640At150Percent() { render(1.5f); checkAllStates(0, 6, 9, 12) }
    @Test fun small640At200Percent() { render(2f); checkAllStates(0, 6, 9, 12) }
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun small844At150Percent() { render(1.5f); checkAllStates() }
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun small844At200Percent() { render(2f); checkAllStates(0, 6, 9, 12) }
    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    @Test fun regular() { render(1f); checkAllStates() }
    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    @Test fun regularAt200Percent() { render(2f); checkAllStates() }
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeWithSystemBarsAt100Percent() { render(1f, bars = true); checkAllStates() }
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeWithSystemBarsAt150Percent() { render(1.5f, bars = true); checkAllStates() }
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeWithSystemBarsAt200Percent() { render(2f, bars = true); checkAllStates() }

    /** 지도 밖에 둔 카드의 아래쪽 줄도 차량 패널을 내리면 모두 볼 수 있다. */
    @Test fun everyCardLineIsReachableOutsideTheMap() {
        render(2f)
        assertFalse(cardOverMap())
        listOf("고도 15°", "버스 탑승 중", "→").forEach { part ->
            val line = compose.onNode(hasText(part, substring = true) and hasAnyAncestor(hasTestTag("simulation_info_card")), useUnmergedTree = true).performScrollTo().fetchSemanticsNode()
            assertTrue("'$part' ${line.unclipped()} must be fully visible, seen ${line.boundsInRoot}", line.boundsInRoot.holds(line.unclipped()))
        }
    }

    /** 끌어서 따라가기를 끄고(지도 칸이 낮아진다) 버튼으로 다시 켜도 카드가 두 배치를 오가지 않고, 다시 켜면 차량이 보인다. 글자 크기를 줄이면 지도 위로 돌아온다. */
    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    @Test fun cardStaysPutWhenFollowingIsTurnedOffByDragAndBackOn() {
        render(2f)
        assertTrue("precondition: the card fits over the map while following", cardOverMap())
        compose.onNodeWithTag("simulation_map").performTouchInput { val from = Offset(centerX, height - 40f); down(from); repeat(4) { moveBy(Offset(30f, 0f)) }; up() }
        compose.waitForIdle()
        assertFalse("precondition: the drag stops following", following)
        assertFalse("the lower map has no room for the card", cardOverMap())
        compose.onNodeWithTag("simulation_follow_row").assertExists()
        compose.onNodeWithText("따라가기").performTouchInput { click() }
        compose.waitForIdle()
        assertTrue("precondition: following again", following)
        assertFalse("the card must not jump back over the map", cardOverMap())
        assertTrue(problems("following again").joinToString("\n"), problems("following again").isEmpty())
        minute = 12; assertFalse(cardOverMap())
        minute = 6; playing = true; assertFalse(cardOverMap())
        fontScale = 1f
        assertTrue("a smaller font size places the card again", cardOverMap())
    }

    /** 처음 그린 프레임부터 정한 자리에 있다(지도 위에 잠깐 보였다가 옮겨지지 않는다). */
    @Test fun firstFrameAlreadyHasTheCardOutsideTheMap() {
        compose.mainClock.autoAdvance = false
        render(2f)
        val placed = compose.onAllNodesWithTag("simulation_info_card", useUnmergedTree = true).fetchSemanticsNodes().filter { it.layoutInfo.isPlaced }
        assertEquals(1, placed.size)
        assertNull("the first frame must not show the card over the map", placed.single().config.getOrNull(OverlayKey))
    }

    @Test fun small640At150PercentDark() { dark = true; render(1.5f); shot("simulation_info_card_small_150_dark") }
    @Test fun small640At200PercentLight() { render(2f); shot("simulation_info_card_small_200_light") }
    @Config(qualifiers = "w320dp-h844dp-xxhdpi")
    @Test fun small844At200PercentPausedLight() { following = false; render(2f); shot("simulation_info_card_tall_200_paused_light") }
    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeAt200PercentDark() { dark = true; render(2f, bars = true); shot("simulation_info_card_landscape_200_dark") }
}
