package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripResult
import com.sunseat.app.ui.components.OverlayKey
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #347: "다시 찾기"·"공유하기"가 나란히 들어가면 떠 있는 아래 캡슐에, 들어가지 않으면 본문 맨 끝에 둔다(DESIGN 4.5·5장).
 * 어느 쪽이든 두 버튼은 한 번씩만 있다. 시스템 바 인셋은 [ResultScreen]까지 실제로 보낸다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w320dp-h844dp-xxhdpi")
class ResultActionsPlacementTest {
    @get:Rule val compose = createComposeRule()

    private companion object {
        const val STATUS_BAR = 72
        const val NAVIGATION_BAR = 144
        const val CAPSULE = "result_actions_capsule"
        const val RESTART = "result_restart_button"
        const val SHARE = "result_share_button"
        const val FRAME = "test_frame"
    }

    /** Robolectric은 늘 터치 모드라 버튼이 포커스를 받지 않는다. 키보드 모드로 알려 준다. */
    private object KeyboardMode : InputModeManager {
        override val inputMode = InputMode.Keyboard
        override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
    }

    private var fontScale by mutableFloatStateOf(1f)
    /** null이면 화면 전체. 회전·창 크기 변경은 이 크기를 바꿔 흉내 낸다(한정자를 바꾸면 테스트 내용이 사라진다). */
    private var frame by mutableStateOf<DpSize?>(null)
    private var shownResult by mutableStateOf<TripResult?>(null)
    private lateinit var focusManager: FocusManager
    private lateinit var composeView: android.view.View
    private var keyboard = false
    /** 옆 시스템 바·카메라 구멍(왼쪽, 오른쪽 px). */
    private var sideInsets = 0 to 0
    private lateinit var restoration: StateRestorationTester
    /** 화면이 없어진 뒤 다시 만들어지기 전에 바뀌는 것(회전한 크기, 글자 크기, 아직 없는 결과). */
    private var whileRecreating: () -> Unit = {}
    private var restarts = 0
    private var shares = 0

    private fun advise(route: Route = ResultFixtures.transitRoute, altitude: Double = 30.0): TripResult =
        ResultFixtures.advisor(90.0, altitude).advise(route, ResultFixtures.departure, SunGoal.AVOID)

    private fun render(scale: Float, result: TripResult? = advise(), size: DpSize? = null, settle: Boolean = true, animateIn: Boolean = false) {
        com.airbnb.lottie.LottieCompositionFactory.fromRawResSync(org.robolectric.RuntimeEnvironment.getApplication(), com.sunseat.app.R.raw.sun_loading)
        fontScale = scale
        frame = size
        shownResult = result
        lateinit var view: android.view.View
        restoration = StateRestorationTester(compose)
        restoration.setContent {
            DisposableEffect(Unit) { onDispose { whileRecreating() } }
            view = LocalView.current
            composeView = view
            focusManager = LocalFocusManager.current
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalMapRenderer provides MapRenderer.PREVIEW,
                LocalInputModeManager provides if (keyboard) KeyboardMode else LocalInputModeManager.current) {
                SunSeatTheme {
                    Box(Modifier.testTag(FRAME).let { m -> frame?.let { m.requiredSize(it) } ?: m }, contentAlignment = Alignment.TopStart) {
                        ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, shownResult),
                            ResultActions(onRestart = { restarts++ }, onShare = { shares++ }), animateIn = animateIn, zone = ResultFixtures.zone)
                    }
                }
            }
        }
        if (!settle) return
        compose.runOnIdle {
            ViewCompat.dispatchApplyWindowInsets(view, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(sideInsets.first, 0, sideInsets.second, NAVIGATION_BAR))
                .setVisible(WindowInsetsCompat.Type.statusBars(), true)
                .setVisible(WindowInsetsCompat.Type.navigationBars(), true)
                .build())
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(5000)
        compose.waitForIdle()
    }

    private fun capsules() = compose.onAllNodes(SemanticsMatcher.expectValue(OverlayKey, CAPSULE), useUnmergedTree = true)

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** 잘리지 않은 실제 상자. */
    private fun fullBounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().let { Rect(it.positionInRoot, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }

    /** 세로로 스크롤하는 결과 본문. */
    private val body = SemanticsMatcher.keyIsDefined(ResultBodyPaddingKey)

    private fun scroll() = compose.onNode(body).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]

    /** 본문 바깥 여백에서 실제 터치로 끝까지 내린다(지도·버튼이 끌기를 소비하지 않게). */
    private fun swipeToEnd() {
        repeat(40) {
            if (scroll().let { it.value() >= it.maxValue() }) return@repeat
            compose.onNodeWithTag(FRAME).performTouchInput { swipe(Offset(Spacing.s.toPx(), height * 0.7f), Offset(Spacing.s.toPx(), height * 0.3f)) }
            compose.waitForIdle()
        }
        settle()
        scroll().let { assertEquals("scrolled to the end", it.maxValue(), it.value(), 0.5f) }
    }

    /** 두 버튼은 화면에 한 번씩만 있다(낭독·글자 노드도 겹치지 않는다). */
    private fun assertOneOfEach() {
        for (tag in listOf(RESTART, SHARE)) compose.onAllNodesWithTag(tag, useUnmergedTree = true).assertCountEquals(1)
        for (label in listOf("다시 찾기", "공유하기")) compose.onAllNodesWithText(label, useUnmergedTree = true).assertCountEquals(1)
    }

    private fun inBody(tag: String) = compose.onAllNodes(hasTestTag(tag) and SemanticsMatcher("in the scrolling body") { node ->
        generateSequence(node.parent) { it.parent }.any { it.config.getOrNull(ResultBodyPaddingKey) != null }
    }).fetchSemanticsNodes().size == 1

    private fun assertInBody() {
        capsules().assertCountEquals(0)
        assertOneOfEach()
        assertTrue("both actions scroll with the body", inBody(RESTART) && inBody(SHARE))
    }

    private fun assertInCapsule() {
        capsules().assertCountEquals(1)
        assertOneOfEach()
        assertTrue("both actions float over the body", !inBody(RESTART) && !inBody(SHARE))
        val restart = bounds(RESTART)
        val share = bounds(SHARE)
        assertEquals("side by side", restart.top, share.top, 0.5f)
        assertTrue("$restart is left of $share", restart.right <= share.left)
        val capsule = capsules().fetchSemanticsNodes().single().boundsInRoot
        for (button in listOf(restart, share)) assertTrue("$button inside $capsule",
            button.left >= capsule.left && button.right <= capsule.right && button.top >= capsule.top && button.bottom <= capsule.bottom)
    }

    /** 끝까지 내리면 두 버튼이 시스템 바에 가리지 않고 온전히 보이고 실제 터치로 눌린다. */
    private fun assertReachableAtTheEnd() {
        swipeToEnd()
        val screen = bounds(FRAME)
        val top = compose.onNode(SemanticsMatcher.expectValue(OverlayKey, "result_journey_capsule"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.bottom
        for (tag in listOf(RESTART, SHARE)) {
            val full = fullBounds(tag)
            assertEquals("$tag is not clipped", full, bounds(tag))
            assertTrue("$tag $full sits between the journey capsule ($top) and the navigation bar", full.top >= top && full.bottom <= screen.bottom - NAVIGATION_BAR)
            assertTrue("$tag touch height", full.height >= with(compose.density) { Spacing.touch.toPx() })
        }
        assertTrue("restart stays before share", bounds(RESTART).bottom <= bounds(SHARE).top)
        val before = restarts to shares
        compose.onNodeWithTag(RESTART).performTouchInput { click() }
        compose.onNodeWithTag(SHARE).performTouchInput { click() }
        compose.runOnIdle { assertEquals(before.first + 1 to before.second + 1, restarts to shares) }
    }

    private fun stackedActionsEndTheBody(scale: Float) {
        compose.enableAccessibilityChecks()
        render(scale)
        // 아래 캡슐이 없으므로 처음 화면에서 본문이 내비게이션 바까지 이어진다.
        assertInBody()
        assertReachableAtTheEnd()
        compose.onRoot().tryPerformAccessibilityChecks()
        // 캡슐 높이만큼 남기던 여백도 없다: 마지막 버튼 아래는 내비게이션 바 + Spacing.l뿐이다.
        val gap = with(compose.density) { Spacing.l.toPx() }
        assertEquals("space below the last action", bounds(FRAME).bottom - NAVIGATION_BAR - gap, bounds(SHARE).bottom, 1f)
    }

    @Test fun smallLargeTextPutsActionsAtTheEndOfTheBody() = stackedActionsEndTheBody(1.5f)

    @Test fun smallHugeTextPutsActionsAtTheEndOfTheBody() = stackedActionsEndTheBody(2f)

    @Config(qualifiers = "w390dp-h844dp-xxhdpi")
    @Test fun normalTextKeepsTheFloatingCapsule() {
        render(1f)
        assertInCapsule()
        swipeToEnd()
        assertInCapsule()
    }

    @Config(qualifiers = "w832dp-h384dp-xxhdpi")
    @Test fun landscapeLargeTextKeepsTheFloatingCapsule() {
        render(2f)
        assertInCapsule()
    }

    // 여러 폭·글자 크기: 두 버튼은 늘 한 번씩만 있고, 캡슐에 있으면 나란히, 본문에 있으면 끝까지 내려 누를 수 있다.
    @Config(qualifiers = "w900dp-h844dp-xxhdpi")
    @Test fun everyWidthAndTextSizeHasOneReachablePair() {
        render(1f, size = DpSize(320.dp, 640.dp))
        val floating = mutableMapOf<Float, List<Boolean>>()
        for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            floating[scale] = listOf(240, 280, 320, 360, 411, 480, 600, 832).map { width ->
                fontScale = scale
                frame = DpSize(width.dp, 640.dp)
                settle()
                val floats = capsules().fetchSemanticsNodes().isNotEmpty()
                if (floats) assertInCapsule() else { assertInBody(); assertReachableAtTheEnd() }
                floats
            }
        }
        // 폭이 넓어지면 본문 → 캡슐로 한 번만 바뀐다.
        for ((scale, row) in floating) assertEquals("one switch as the width grows at ${scale}x: $row", row.sorted(), row)
        assertTrue("both placements are covered: $floating", floating.values.flatten().toSet().size == 2)
    }

    // 스크롤 도중 회전·글자 크기 변경: 버튼이 사라지거나 두 번 나오지 않고, 스크롤 위치가 처음으로 돌아가지 않는다.
    @Config(qualifiers = "w900dp-h900dp-xxhdpi")
    @Test fun rotationAndTextSizeChangeKeepOnePairAndTheScrollPosition() {
        val portrait = DpSize(320.dp, 800.dp)
        val landscape = DpSize(800.dp, 320.dp)
        render(1.5f, size = portrait)
        assertInBody()
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 900f) }
        settle()
        val start = scroll().value()
        assertTrue("scrolled before the change: $start", start > 0f)
        fun assertKept(what: String) = scroll().let { assertEquals("$what keeps the scroll position", minOf(start, it.maxValue()), it.value(), 1f) }

        frame = landscape
        settle()
        assertInCapsule()
        assertKept("rotating to landscape")
        frame = portrait
        settle()
        assertInBody()
        assertKept("rotating back")
        fontScale = 1f
        settle()
        assertInCapsule()
        assertKept("smaller text")
        fontScale = 2f
        settle()
        assertInBody()
        assertKept("larger text")
        assertReachableAtTheEnd()
    }

    // 배치는 첫 프레임에 정해진다: 캡슐이 떴다가 본문으로 옮겨 가지 않는다.
    @Test fun placementIsDecidedInTheFirstFrame() {
        compose.mainClock.autoAdvance = false
        render(1.5f, settle = false)
        compose.mainClock.advanceTimeByFrame()
        assertInBody()
        val first = fullBounds(SHARE)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertInBody()
        assertEquals(first, fullBounds(SHARE))
    }

    @Test fun loadingHasNoActionsUntilTheResultArrives() {
        render(1.5f, result = null)
        capsules().assertCountEquals(0)
        for (tag in listOf(RESTART, SHARE)) compose.onAllNodesWithTag(tag, useUnmergedTree = true).assertCountEquals(0)
        shownResult = advise()
        settle()
        assertInBody()
        assertReachableAtTheEnd()
    }

    @Test fun noSunResultKeepsBothActions() {
        render(1.5f, result = advise(altitude = -15.0))
        compose.onNodeWithText("이동 중에는 해가 없어요").assertExists()
        assertInBody()
        assertReachableAtTheEnd()
    }

    @Test fun excludedRideResultKeepsBothActions() {
        val underground = Route(ResultFixtures.transitRoute.legs.take(1).map { it.copy(groundLevel = GroundLevel.BELOW) })
        val result = advise(underground)
        assertTrue(result.onlyExcludedRides())
        render(2f, result = result)
        assertInBody()
        assertReachableAtTheEnd()
    }

    // 폭만 재는 버튼은 화면에 없으므로 키보드·스위치 포커스가 그리로 가지 않는다. 본문 끝의 두 버튼에는 차례로 닿는다.
    @Test fun keyboardFocusReachesOnlyTheVisibleActions() {
        keyboard = true
        render(1.5f)
        val focused = mutableListOf<String?>()
        repeat(30) {
            compose.runOnIdle { focusManager.moveFocus(FocusDirection.Next) }
            compose.waitForIdle()
            // 마지막 다음에는 포커스가 화면을 떠난다.
            val node = compose.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes().singleOrNull() ?: return@repeat
            assertTrue("the focused node has a place on screen: ${node.config}", node.layoutInfo.isPlaced)
            focused += node.config.getOrNull(SemanticsProperties.TestTag)
        }
        val restart = focused.indexOf(RESTART)
        assertTrue("restart gets focus: $focused", restart >= 0)
        assertEquals("share follows restart: $focused", SHARE, focused.getOrNull(restart + 1))
    }

    // TalkBack은 본문 글을 모두 읽은 뒤 다시 찾기 → 공유하기 순서로 간다.
    @Test fun screenReaderReachesTheActionsAfterTheBody() {
        render(1.5f)
        assertInBody()
        fun SemanticsNode.flatten(): List<SemanticsNode> = listOf(this) + children.flatMap { it.flatten() }
        val body = compose.onNode(body).fetchSemanticsNode().flatten().drop(1)
            .filter { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsProperties.ContentDescription) != null }
        assertEquals(listOf(RESTART, SHARE), body.takeLast(2).map { it.config.getOrNull(SemanticsProperties.TestTag) })
        val restartTop = fullBounds(RESTART).top
        for (node in body.dropLast(2)) assertTrue("${node.config.getOrNull(SemanticsProperties.Text)} is above the actions", node.positionInRoot.y + node.size.height <= restartTop)
    }

    /** 떠 있는 위 캡슐의 아래끝. */
    private fun journeyBottom() = compose.onNode(SemanticsMatcher.expectValue(OverlayKey, "result_journey_capsule"), useUnmergedTree = true)
        .fetchSemanticsNode().boundsInRoot.bottom

    /** 떠 있는 아래 캡슐의 위끝. 없으면 내비게이션 바의 위끝. */
    private fun visibleBottom() = capsules().fetchSemanticsNodes().singleOrNull()?.boundsInRoot?.top ?: (bounds(FRAME).bottom - NAVIGATION_BAR)

    /** 포커스를 [direction]으로 끝까지 옮기며, 본문에서 포커스를 받은 요소의 이름과 잘리지 않은 상자를 모은다. */
    private fun focusThroughBody(direction: FocusDirection): List<Pair<String, Rect>> = buildList {
        repeat(30) {
            compose.runOnIdle { focusManager.moveFocus(direction) }
            settle()
            val node = compose.onAllNodes(isFocused()).fetchSemanticsNodes().singleOrNull() ?: return@repeat
            if (generateSequence(node.parent) { it.parent }.none { it.config.getOrNull(ResultBodyPaddingKey) != null }) return@repeat
            val name = node.config.getOrNull(SemanticsProperties.TestTag) ?: node.config.getOrNull(SemanticsProperties.Text).toString()
            add(name to Rect(node.positionInRoot, androidx.compose.ui.geometry.Size(node.size.width.toFloat(), node.size.height.toFloat())))
        }
    }

    private fun assertFocusStaysVisible(direction: FocusDirection): List<String> {
        val focused = focusThroughBody(direction)
        val top = journeyBottom()
        val bottom = visibleBottom()
        for ((name, box) in focused) assertTrue("focused $name $box is between $top and $bottom going $direction", box.top >= top && box.bottom <= bottom)
        return focused.map { it.first }
    }

    // 키보드 포커스로 스크롤해도 포커스를 받은 요소는 시스템 바와 위 캡슐 사이에 온전히 보인다.
    @Test fun keyboardFocusIsNotHiddenBehindTheSystemBarOrTheJourneyCapsule() {
        keyboard = true
        render(1.5f)
        assertInBody()
        val down = assertFocusStaysVisible(FocusDirection.Next)
        assertTrue("both actions get focus: $down", RESTART in down && SHARE in down)
        // 끝에서 거꾸로 올라간다.
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        settle()
        val up = assertFocusStaysVisible(FocusDirection.Previous)
        assertTrue("both actions get focus on the way up: $up", SHARE to RESTART in up.zipWithNext())
        assertTrue("focus goes back through the whole body: $down, $up", up.containsAll(down))
    }

    // 캡슐이 떠 있는 화면에서도 본문에서 포커스를 받은 요소는 두 캡슐 사이에 보인다.
    @Config(qualifiers = "w411dp-h500dp-xxhdpi")
    @Test fun keyboardFocusIsNotHiddenBehindTheFloatingCapsules() {
        keyboard = true
        render(1.5f)
        assertInCapsule()
        assertTrue(assertFocusStaysVisible(FocusDirection.Next).isNotEmpty())
        assertTrue(assertFocusStaysVisible(FocusDirection.Previous).isNotEmpty())
    }

    /** TalkBack이 읽는 본문 요소를 읽는 순서대로. */
    private fun readable(): List<SemanticsNode> {
        fun SemanticsNode.flatten(): List<SemanticsNode> = listOf(this) + children.flatMap { it.flatten() }
        return compose.onNode(body).fetchSemanticsNode().flatten().drop(1)
            .filter { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsProperties.ContentDescription) != null }
    }

    private fun SemanticsNode.box() = Rect(positionInRoot, androidx.compose.ui.geometry.Size(size.width.toFloat(), size.height.toFloat()))

    private fun SemanticsNode.label() = (config.getOrNull(SemanticsProperties.Text) ?: config.getOrNull(SemanticsProperties.ContentDescription)).toString()

    /** TalkBack이 포커스를 옮길 때 부르는 보이기 동작(ACTION_SHOW_ON_SCREEN)을 접근성 트리로 그대로 부른다. */
    private fun showOnScreen(id: Int) {
        val handled = compose.runOnIdle { composeView.accessibilityNodeProvider.performAction(id, android.R.id.accessibilityActionShowOnScreen, null) }
        assertTrue("the element is in the accessibility tree: ${readable().single { it.id == id }.let { "${it.label()} ${it.box()}" }}", handled)
        settle()
    }

    private fun scrollBy(distance: Float) {
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, distance) }
        settle()
    }

    /**
     * 본문 요소마다 절반이 아래([down]) 또는 위 부품에 가린 위치에서 보이게 하며, 위 캡슐과 아래 캡슐(또는 시스템 바) 사이에
     * 들어오는지 본다. 완전히 가린 요소는 접근성 트리에 없어 TalkBack이 먼저 본문을 넘긴다. 보이는 자리보다 큰 요소 수를 돌려준다.
     */
    private fun assertShownBetweenOverlays(down: Boolean): Int {
        val top = journeyBottom()
        val bottom = visibleBottom()
        val (before, after) = compose.onNode(body).fetchSemanticsNode().config[ResultBodyPaddingKey]
        val room = with(compose.density) { bounds(FRAME).height - before.toPx() - after.toPx() }
        fun box(id: Int) = readable().single { it.id == id }.box()
        // 가운데에 두어도 접근성 트리에 없는 것은 TalkBack이 읽지 않는다(테스트 지도 안의 글은 지도 설명에 덮인다).
        val ids = readable().map { it.id }.filter { id ->
            scrollBy(box(id).center.y - (top + bottom) / 2)
            compose.runOnIdle { composeView.accessibilityNodeProvider.createAccessibilityNodeInfo(id)?.isVisibleToUser == true }
        }.let { if (down) it else it.reversed() }
        assertTrue("the body has things to read: ${ids.size}", ids.size > 5)
        var tooTall = 0
        for (id in ids) {
            scrollBy(box(id).center.y - if (down) bottom else top)
            val start = box(id)
            showOnScreen(id)
            val box = box(id)
            val what = "${readable().single { it.id == id }.label()} $start → $box between $top and $bottom"
            if (box.height <= room) assertTrue(what, box.top >= top && box.bottom <= bottom)
            else {
                tooTall++
                assertTrue("part of $what", box.bottom > top && box.top < bottom)
            }
            // 이미 보이는 요소를 다시 보이게 해도 움직이지 않는다.
            val rest = scroll().value()
            repeat(2) {
                showOnScreen(id)
                assertEquals("$what stays still", rest, scroll().value(), 1f)
            }
        }
        return tooTall
    }

    // #358: 버튼이 내비게이션 바에 걸친 위치에서 TalkBack으로 닿으면 바 위로 온전히 올라온다.
    @Test fun screenReaderLiftsAnActionStraddlingTheNavigationBar() {
        render(1.5f)
        assertInBody()
        val barTop = bounds(FRAME).bottom - NAVIGATION_BAR
        for (tag in listOf(RESTART, SHARE)) for (hidden in listOf(18f, 72f, 126f)) {
            scrollBy(fullBounds(tag).bottom - barTop - hidden)
            assertEquals("$tag starts partly behind the bar", barTop + hidden, fullBounds(tag).bottom, 1f)
            showOnScreen(compose.onNodeWithTag(tag).fetchSemanticsNode().id)
            val box = fullBounds(tag)
            assertTrue("$tag $box is above the bar ($barTop) after being ${hidden}px behind it", box.bottom <= barTop && box.top >= journeyBottom())
        }
    }

    // #358: 본문의 모든 요소가 내려갈 때도 거꾸로 올라갈 때도 캡슐과 시스템 바에 가리지 않는다.
    private fun screenReaderSeesTheWholeBody(): Int = assertShownBetweenOverlays(down = true) + assertShownBetweenOverlays(down = false)

    @Test fun screenReaderFocusIsNotHiddenWhenActionsAreInTheBody() {
        render(1.5f)
        assertInBody()
        screenReaderSeesTheWholeBody()
    }

    @Config(qualifiers = "w411dp-h700dp-xxhdpi")
    @Test fun screenReaderFocusIsNotHiddenBehindTheFloatingCapsules() {
        render(1f)
        assertInCapsule()
        screenReaderSeesTheWholeBody()
    }

    // #358: 보이는 자리보다 큰 요소는 일부가 보이고, 다시 불러도 스크롤이 왔다 갔다 하지 않는다.
    @Config(qualifiers = "w480dp-h300dp-xxhdpi")
    @Test fun screenReaderShowsPartOfAnElementTallerThanTheVisibleArea() {
        render(2f)
        assertTrue("some element is taller than the visible area", screenReaderSeesTheWholeBody() > 0)
    }

    private fun enableScreenReader() {
        val manager = org.robolectric.Shadows.shadowOf(org.robolectric.RuntimeEnvironment.getApplication().getSystemService(android.view.accessibility.AccessibilityManager::class.java))
        manager.setEnabled(true)
        manager.setTouchExplorationEnabled(true)
        manager.setEnabledAccessibilityServiceList(listOf(android.accessibilityservice.AccessibilityServiceInfo()))
    }

    private fun screenReaderFocus(id: Int) = compose.runOnIdle {
        composeView.accessibilityNodeProvider.performAction(id, android.view.accessibility.AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
    }

    private fun idOf(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().id

    // #358: TalkBack이 보이기 동작을 늘 부르지는 않는다. 포커스만 받아도 가리지 않는 자리로 들어온다.
    @Test fun screenReaderFocusAloneShowsTheElement() {
        enableScreenReader()
        render(1.5f)
        val barTop = bounds(FRAME).bottom - NAVIGATION_BAR
        val top = journeyBottom()
        val heading = idOf("이동 경로")
        fun box() = readable().single { it.id == heading }.box()
        for (edge in listOf(top, barTop)) {
            scrollBy(box().center.y - edge)
            assertEquals("starts half covered", edge, box().center.y, 1f)
            assertTrue(screenReaderFocus(heading))
            settle()
            assertTrue("${box()} is between $top and $barTop", box().top >= top && box().bottom <= barTop)
            // 다른 곳으로 옮겼다가 다시 온다.
            assertTrue(screenReaderFocus(compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode().children.first().id))
            settle()
        }
    }

    // TalkBack이 본문을 넘기는 도중에 포커스를 옮겨도, 멈춘 자리에서 가린 요소를 다시 들인다.
    @Test fun screenReaderFocusDuringAPageScrollShowsTheElement() {
        enableScreenReader()
        render(1.5f)
        val barTop = bounds(FRAME).bottom - NAVIGATION_BAR
        val heading = idOf("이동 경로")
        fun box() = readable().single { it.id == heading }.box()
        // 넘기기가 끝나면 제목이 내비게이션 바에 걸친다. 도중에는 온전히 보인다.
        scrollBy(box().center.y - barTop)
        val end = scroll().value()
        scrollBy(600f)
        compose.mainClock.autoAdvance = false
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, end - scroll().value()) }
        compose.mainClock.advanceTimeBy(60)
        assertTrue("still scrolling: ${scroll().value()} → $end", scroll().value() > end + 50f)
        assertTrue(screenReaderFocus(heading))
        settle()
        assertTrue("${box()} is above the bar ($barTop)", box().bottom <= barTop && box().top >= journeyBottom())
    }

    // 위 캡슐의 글과 버튼은 본문이 아니므로 포커스를 받아도 본문이 움직이지 않는다.
    @Test fun screenReaderFocusOnTheCapsuleDoesNotScrollTheBody() {
        enableScreenReader()
        render(1.5f)
        scrollTo(900f)
        assertTrue(screenReaderFocus(compose.onNodeWithTag("result_journey_bar").fetchSemanticsNode().children.first().id))
        settle()
        assertEquals(900f, scroll().value(), 0.5f)
    }

    // 손가락으로 더듬는 동안에는 본문이 움직이지 않고, 손을 떼면 포커스를 받은 요소가 보인다.
    @Test fun exploringByTouchWaitsForTheFingerToLift() {
        enableScreenReader()
        render(1.5f)
        val top = journeyBottom()
        val heading = idOf("이동 경로")
        fun box() = readable().single { it.id == heading }.box()
        scrollBy(box().center.y - top)
        val rest = scroll().value()
        val finger = Offset(box().center.x, box().bottom - 4f)
        fun hover(action: Int) = compose.runOnIdle {
            val now = android.os.SystemClock.uptimeMillis()
            val event = android.view.MotionEvent.obtain(now, now, action, finger.x, finger.y, 0)
            event.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            composeView.dispatchGenericMotionEvent(event)
            event.recycle()
        }
        hover(android.view.MotionEvent.ACTION_HOVER_ENTER)
        assertTrue(screenReaderFocus(heading))
        settle()
        assertEquals("nothing moves under the finger", rest, scroll().value(), 0.5f)
        hover(android.view.MotionEvent.ACTION_HOVER_EXIT)
        settle()
        assertTrue("${box()} is below $top", box().top >= top)
    }

    // #358: 보이는 자리를 따로 알려도 캡슐·시스템 바 자리에서 시작한 손가락 스크롤은 그대로 본문을 움직인다.
    @Test fun fingerScrollStartsAnywhereInTheBody() {
        render(1.5f)
        val height = bounds(FRAME).height
        for (start in listOf(height - NAVIGATION_BAR / 2f, height * 0.6f)) {
            val before = scroll().value()
            compose.onNodeWithTag(FRAME).performTouchInput { swipe(Offset(Spacing.s.toPx(), start), Offset(Spacing.s.toPx(), start - 600f)) }
            settle()
            assertTrue("a swipe from $start scrolls the body: $before → ${scroll().value()}", scroll().value() > before + 300f)
        }
    }

    /** 시간 막대("오른쪽" 줄)가 그려진 자리의 픽셀. */
    private fun timelinePixels(): List<androidx.compose.ui.graphics.Color> {
        val ticks = bounds("timeline_ticks")
        val height = with(compose.density) { Spacing.xl.roundToPx() }
        val map = compose.onRoot().captureToImage().toPixelMap()
        return (ticks.top.toInt() - height until ticks.top.toInt() step 4).flatMap { y ->
            (ticks.left.toInt() until ticks.right.toInt() step 4).map { x -> map[x, y] }
        }
    }

    // #358: 다시 만든 화면에서는 시간 막대도 첫 프레임부터 다 찬 모습이다. 처음 열 때는 차오른다.
    @Config(qualifiers = "w411dp-h2400dp-xxhdpi")
    @Test fun recreatedTimelineStartsFull() {
        compose.mainClock.autoAdvance = false
        render(1f, settle = false, animateIn = true)
        compose.mainClock.advanceTimeBy(700)
        val filling = timelinePixels()
        settle()
        val full = timelinePixels()
        assertNotEquals("the bar fills the first time", full, filling)

        compose.mainClock.autoAdvance = true
        recreate { compose.mainClock.autoAdvance = false }
        nextFrames()
        assertEquals("the recreated bar starts full", full, timelinePixels())
    }

    /** 화면이 다시 만들어진다(회전·글자 크기 변경). [change]는 앞 화면이 없어진 뒤에 바뀐다. */
    private fun recreate(change: () -> Unit) {
        var disposed = false
        whileRecreating = { disposed = true; change() }
        restoration.emulateSavedInstanceStateRestore()
        whileRecreating = {}
        assertTrue("the first screen is gone", disposed)
    }

    private fun scrollTo(value: Float) {
        compose.onNode(body).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, value - scroll().value()) }
        settle()
        assertEquals("scrolled before the change", value, scroll().value(), 1f)
    }

    // 나타나는 움직임이 있는 실제 설정에서 화면이 다시 만들어져도 보던 위치가 남는다.
    @Config(qualifiers = "w900dp-h900dp-xxhdpi")
    @Test fun recreatedScreenKeepsTheScrollPosition() {
        val portrait = DpSize(320.dp, 800.dp)
        render(1.5f, size = portrait, animateIn = true)
        val start = 900f
        fun check(what: String, change: () -> Unit) {
            scrollTo(start)
            recreate(change)
            settle()
            scroll().let { assertEquals("$what keeps the scroll position", minOf(start, it.maxValue()), it.value(), 1f) }
            assertOneOfEach()
        }
        check("rotating to landscape") { frame = DpSize(800.dp, 320.dp) }
        check("rotating back") { frame = portrait }
        check("larger text") { fontScale = 2f }
        check("smaller text") { fontScale = 1.3f }
    }

    private val shadeNumber get() = compose.onNodeWithTag("result_shade_tile").fetchSemanticsNode().config[SemanticsProperties.Text].first().text

    /** 그늘 숫자 타일이 끝내 보이는 값. */
    private val shadeTarget = "${advise().shadeIfFollowed.toMinutes()}분"

    /** 결과가 나타나는 움직임이 있다: 처음에는 숫자가 작고, 다 움직이면 결과 값이 된다. */
    private fun assertAppearsWithMotion() {
        compose.mainClock.advanceTimeBy(100)
        val early = shadeNumber
        settle()
        assertEquals("the number ends at the result", shadeTarget, shadeNumber)
        assertNotEquals("the number counts up", shadeTarget, early)
    }

    /** 바뀐 상태를 알리고 두 프레임만 넘긴다. */
    private fun nextFrames() {
        compose.waitForIdle()
        repeat(2) { compose.mainClock.advanceTimeByFrame() }
    }

    // 처음 열 때와 새 결과를 받았을 때는 움직임이 있고, 다시 만들어질 때는 첫 프레임부터 끝난 모습이다.
    @Test fun onlyANewResultAppearsWithMotion() {
        compose.mainClock.autoAdvance = false
        render(1.5f, settle = false, animateIn = true)
        assertAppearsWithMotion()

        // 앞 화면이 없어지는 순간 시계를 멈춰, 다시 만든 화면의 첫 프레임부터 직접 넘긴다.
        compose.mainClock.autoAdvance = true
        recreate { compose.mainClock.autoAdvance = false }
        nextFrames()
        assertEquals("recreated screen starts settled", shadeTarget, shadeNumber)
        val first = fullBounds(SHARE)
        settle()
        assertEquals("nothing moves after the recreation", first, fullBounds(SHARE))

        // 출발 시각 변경: 앞 결과가 사라지고 새 결과가 온다. 맨 위에서 다시 나타난다.
        scrollTo(900f)
        shownResult = null
        nextFrames()
        compose.onAllNodes(body).assertCountEquals(0)
        shownResult = advise()
        nextFrames()
        assertAppearsWithMotion()
        assertEquals("a new result starts at the top", 0f, scroll().value(), 0f)
    }

    // 다시 만들어졌을 때 결과가 아직 없어 불러오는 화면이 먼저 나와도, 결과가 오면 보던 위치로 돌아간다.
    @Test fun recreatedScreenKeepsTheScrollPositionWhenTheResultLoadsAgain() {
        render(1.5f, animateIn = true)
        scrollTo(900f)
        recreate { shownResult = null }
        settle()
        compose.onAllNodes(body).assertCountEquals(0)
        shownResult = advise()
        settle()
        assertEquals("scroll position after loading again", 900f, scroll().value(), 1f)
    }

    /**
     * 두 버튼이 반 폭씩 한 줄로 들어가는 가장 좁은 화면 폭(px)을 화면에 그려진 글자 폭에서 따로 구한다:
     * 글자 + 아이콘 + 사이 + 버튼 안쪽 여백이 두 번, 캡슐 안 여백 세 번, 캡슐 바깥 여백 두 번, 옆 인셋.
     */
    private fun narrowestCapsuleScreen(): Int = with(compose.density) {
        fun label(text: String) = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().size.width
        fun padding(values: androidx.compose.foundation.layout.PaddingValues) =
            values.calculateLeftPadding(androidx.compose.ui.unit.LayoutDirection.Ltr).roundToPx() + values.calculateRightPadding(androidx.compose.ui.unit.LayoutDirection.Ltr).roundToPx()
        val icon = Sizes.iconMedium.roundToPx() + Spacing.s.roundToPx()
        val button = icon + maxOf(label("다시 찾기") + padding(ButtonDefaults.TextButtonContentPadding), label("공유하기") + padding(ButtonDefaults.ContentPadding))
        2 * button + 3 * Spacing.s.roundToPx() + 2 * Spacing.m.roundToPx() + sideInsets.first + sideInsets.second
    }

    /** 경계 폭에서는 캡슐, 1px 좁으면 본문이다. */
    private fun assertSwitchesExactlyWhenThePairFits() {
        render(1f, size = DpSize(320.dp, 640.dp))
        for (scale in listOf(1f, 1.5f, 2f)) {
            fontScale = scale
            settle()
            val fits = narrowestCapsuleScreen()
            fun widthOf(px: Int) = with(compose.density) { DpSize(px.toDp(), 640.dp) }
            frame = widthOf(fits - 1)
            settle()
            assertEquals("${scale}x at ${fits - 1}px, 1px too narrow", 0, capsules().fetchSemanticsNodes().size)
            assertInBody()
            frame = widthOf(fits)
            settle()
            assertEquals("${scale}x at ${fits}px, just wide enough", 1, capsules().fetchSemanticsNodes().size)
            assertInCapsule()
        }
    }

    @Config(qualifiers = "w900dp-h844dp-xxhdpi")
    @Test fun placementCountsTheSpaceAroundTheCapsule() = assertSwitchesExactlyWhenThePairFits()

    @Config(qualifiers = "w900dp-h844dp-xxhdpi")
    @Test fun placementCountsTheSideInsets() {
        sideInsets = 90 to 144
        assertSwitchesExactlyWhenThePairFits()
    }
}
