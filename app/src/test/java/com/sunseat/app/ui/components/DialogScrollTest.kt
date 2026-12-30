package com.sunseat.app.ui.components

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sunseat.app.data.routes.RemovedSavedRoute
import com.sunseat.app.data.routes.SaveRouteResult
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.data.routes.SavedRouteDraft
import com.sunseat.app.data.routes.SavedRoutesRepository
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesFixtures
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.routes.rememberSaveRoute
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.update.UpdateDialog
import com.sunseat.app.ui.update.WhatsNewDialog
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #349: 작은 화면·큰 글자에서 대화상자 본문이 넘칠 때 끝까지 읽을 수 있고, 더 있음을 알리고, 키보드로도 내려가며, 모든 버튼에 닿는다(DESIGN 4.4·4.5).
 * 넘치지 않으면 표시도 추가 포커스도 없다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(ExperimentalTestApi::class, ExperimentalRoborazziApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w640dp-h320dp-xxhdpi")
class DialogScrollTest(wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()
    @get:Rule val joiner = WordJoinerRule(wordJoiner)
    @get:Rule val temporary = TemporaryFolder()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun cases(): List<Array<Any>> = com.sunseat.app.ui.wordJoinerPaths

        private const val SCOPE_NOTICE = "도보와 구간 표시는 승차부터 하차까지예요.\n정류장을 오가는 도보와 대기 시간은 빠져요."
        private const val SCOPE_DETAIL = "막대는 제공된 구간 시간 합에 비례해요. 총시간과의 차이를 도보나 대기로 추측하지 않아요. 햇빛·그늘은 계산 가능한 탑승 구간만 표시해 총시간과 다를 수 있어요."
        private const val UPDATE_TEXT = "브라우저에서 받아요. 받은 설치 파일은 직접 설치해 주세요."
        private const val UPDATE_SKIP = "건너뛰면 다음 버전이 나올 때까지 알리지 않아요."
        private const val DOWNLOAD = "설치 파일 바로 받기"
        private const val OPEN = "내려받기 페이지 열기"
        private const val SKIP = "이 버전 건너뛰기"
        private const val CLOSE = "닫기"
    }

    @After fun reset() {
        RuntimeEnvironment.setFontScale(1f)
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
    }

    private fun render(scale: Float, content: @Composable () -> Unit) {
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme { content() }
            }
        }
        compose.waitForIdle()
    }

    private val inDialog = hasAnyAncestor(isDialog())
    private fun dialogText(text: String) = compose.onNode(hasText(text) and inDialog, useUnmergedTree = true)
    private fun button(text: String) = compose.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and inDialog)
    private fun cues() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(ScrollEdgeKey) and inDialog, useUnmergedTree = true)
    private fun scrollers() = compose.onAllNodes(hasScrollAction() and inDialog)

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        dialogText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
    }

    /** 지금 화면에 온전히 보이는 줄. */
    private fun visibleLines(text: String): Set<Int> {
        val node = dialogText(text).fetchSemanticsNode()
        val layout = layoutOf(text)
        val shown: Rect = node.boundsInRoot
        val top = node.positionInRoot.y
        return (0 until layout.lineCount).filter { top + layout.getLineTop(it) >= shown.top - 1f && top + layout.getLineBottom(it) <= shown.bottom + 1f }.toSet()
    }

    private fun scrollValue(): Float = scrollers().fetchSemanticsNodes().firstOrNull()?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.value?.invoke() ?: 0f

    private fun drag(up: Boolean) {
        scrollers().onFirst().performTouchInput {
            val step = height * 0.25f
            swipe(center, center.copy(y = center.y + if (up) -step else step), durationMillis = 1000)
        }
        compose.waitForIdle()
    }

    /** [advance]로 끝까지 내리는 동안 [texts]의 모든 줄이 한 번은 온전히 보인다. */
    private fun assertEveryLineIsSeen(texts: List<String>, what: String, advance: () -> Unit) {
        val seen = texts.associateWith { mutableSetOf<Int>() }
        fun look() = texts.forEach { seen.getValue(it) += visibleLines(it) }
        look()
        if (scrollers().fetchSemanticsNodes().isNotEmpty()) for (i in 0 until 60) {
            val before = scrollValue()
            advance()
            look()
            if (scrollValue() == before) break
        }
        texts.forEach { text ->
            val layout = layoutOf(text)
            assertEquals("$what: every line of '$text' can be read", (0 until layout.lineCount).toSet(), seen.getValue(text).toSet())
            layout.assertBreaksOnlyBetweenWords(what)
        }
    }

    /** 버튼이 온전히 보이고 48dp 이상이며 실제로 눌린다. 보이지 않으면 본문을 밀어 찾는다. */
    private fun assertTappable(text: String, what: String) {
        fun whole() = button(text).fetchSemanticsNode().let { it.boundsInRoot.height >= it.size.height - 1f && it.size.height > 0 }
        if (scrollers().fetchSemanticsNodes().isNotEmpty()) {
            for (i in 0 until 40) if (!whole()) drag(up = false)
            for (i in 0 until 40) if (!whole()) drag(up = true)
        }
        assertTrue("$what: '$text' can be brought fully into view", whole())
        val touch = button(text).fetchSemanticsNode().touchBoundsInRoot
        assertTrue("$what: '$text' touch height ${touch.height}", touch.height >= with(compose.density) { 48 * density } - 1f)
        button(text).performTouchInput { click() }
        compose.waitForIdle()
    }

    private fun assertMarkedUntilTheEnd(what: String) {
        assertEquals("$what: more text below is marked", 1, cues().fetchSemanticsNodes().size)
        for (i in 0 until 60) { val before = scrollValue(); drag(up = true); if (scrollValue() == before) break }
        assertEquals("$what: the mark is gone at the end", 0, cues().fetchSemanticsNodes().size)
    }

    // --- 구간·햇빛 안내 --- (320×640dp에서 시스템 바 위아래 24dp를 뺀 높이로 잰다)

    private fun openScope(scale: Float) {
        render(scale) {
            CandidatesScreen(CandidatesFixtures.transitRequest, CandidatesState.Options(CandidatesFixtures.options.toUi(null)), CandidatesActions(), animateLoader = false)
        }
        compose.onNodeWithTag("walk_scope_notice").performClick()
        compose.waitForIdle()
    }

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopeMarksMoreTextUntilTheEnd() {
        openScope(2f)
        assertMarkedUntilTheEnd("scope")
        assertTappable(CLOSE, "scope")
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    private fun press(key: Key) {
        compose.onNode(isDialog()).performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** 터치 모드를 끈다. 버튼은 키보드 모드에서만 포커스를 받는다. 창을 띄우기 전에 부른다. */
    private fun useKeyboard() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    /** 창이 열리며 첫 자리에 포커스가 이미 가 있을 수 있다. 없을 때만 Tab으로 첫 자리에 들어간다. */
    private fun enterDialog() { if (!anyFocused()) press(Key.Tab) }

    /** 창이 열릴 때 포커스는 버튼에 있다. 위 방향키로 본문에 들어간다. */
    private fun enterBody() {
        assertTrue("the button has the focus first", isFocused(CLOSE))
        press(Key.DirectionUp)
        assertTrue("the arrow goes up into the body", !isFocused(CLOSE))
    }

    private fun anyFocused() = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Focused, true) and inDialog).fetchSemanticsNodes().isNotEmpty()

    private fun isFocused(text: String) = button(text).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Focused) == true

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopeArrowKeysReadToTheEndThenReachTheButton() {
        useKeyboard()
        openScope(2f)
        enterBody()
        assertEveryLineIsSeen(listOf(SCOPE_NOTICE, SCOPE_DETAIL), "scope arrows") { press(Key.DirectionDown) }
        if (!isFocused(CLOSE)) press(Key.DirectionDown)
        assertTrue("the arrow leaves the body for the button at the end", isFocused(CLOSE))
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        assertTrue("the arrow goes back into the body", !isFocused(CLOSE))
        press(Key.Tab)
        press(Key.Enter)
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopePageKeysReadToTheEndAndBack() {
        useKeyboard()
        openScope(2f)
        enterBody()
        assertEveryLineIsSeen(listOf(SCOPE_NOTICE, SCOPE_DETAIL), "scope pages") { press(Key.PageDown) }
        press(Key.MoveHome)
        assertEquals("Home returns to the start", 0f, scrollValue())
        press(Key.MoveEnd)
        cues().assertCountEquals(0)
        press(Key.PageUp)
        cues().assertCountEquals(1)
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun scopeThatFitsHasNoMarkAndNoExtraFocusStop() {
        useKeyboard()
        openScope(1f)
        cues().assertCountEquals(0)
        enterDialog()
        assertTrue("the only button is the first focus stop", isFocused(CLOSE))
    }

    // --- 바뀐 점 ---

    @Test fun whatsNewMarksMoreTextAndKeysReachTheEnd() {
        useKeyboard()
        render(2f) { WhatsNewDialog("0.2.0", onDismiss = {}) }
        assertMarkedUntilTheEnd("what's new")
        enterBody()
        press(Key.MoveHome)
        cues().assertCountEquals(1)
        for (i in 0 until 40) if (!isFocused(CLOSE)) press(Key.DirectionDown)
        cues().assertCountEquals(0)
        assertTrue(isFocused(CLOSE))
    }

    // --- 이 경로 저장 ---

    private val origin = SavedPlace("서울역버스환승센터 정문", 37.55, 126.97)
    private val destination = SavedPlace("강남역 신분당선 예시광장", 37.50, 127.02)
    private val name = "${origin.name} → ${destination.name}"
    private val route = SavedRoute("1", name, origin, destination, TravelMode.TRANSIT, SunGoal.AVOID, createdAt = 1)
    private val savedBody = "이름: $name\n첫 화면에서 누르면 지금 출발 기준으로 바로 찾아요. 이름은 첫 화면의 관리에서 바꿀 수 있어요."

    private inner class SavingRoutes : SavedRoutesRepository {
        override val routes = MutableStateFlow(emptyList<SavedRoute>())
        override suspend fun save(draft: SavedRouteDraft) = SaveRouteResult.Saved(route)
        override suspend fun rename(id: String, name: String) = Unit
        override suspend fun remove(id: String): RemovedSavedRoute? = null
        override suspend fun restore(removed: RemovedSavedRoute) = Unit
    }

    private fun assertSaveNotice(scale: Float) {
        lateinit var save: () -> Unit
        render(scale) { save = rememberSaveRoute(SavingRoutes(), emptyList(), SavedRouteDraft(name, origin, destination, TravelMode.TRANSIT, SunGoal.AVOID)).onClick }
        compose.runOnIdle { save() }
        compose.waitForIdle()
        assertEveryLineIsSeen(listOf(savedBody), "saved ${scale}x") { drag(up = true) }
        cues().assertCountEquals(0)
        assertEquals("the title stays", setOf(0), visibleLines("경로를 저장했어요"))
        assertTappable("확인", "saved ${scale}x")
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    @Test fun saveNotice10() = assertSaveNotice(1f)
    @Test fun saveNotice15() = assertSaveNotice(1.5f)
    @Test fun saveNotice20() = assertSaveNotice(2f)

    @Test fun saveNoticeArrowKeysReadToTheEndThenReachTheButton() {
        useKeyboard()
        lateinit var save: () -> Unit
        render(2f) { save = rememberSaveRoute(SavingRoutes(), emptyList(), SavedRouteDraft(name, origin, destination, TravelMode.TRANSIT, SunGoal.AVOID)).onClick }
        compose.runOnIdle { save() }
        compose.waitForIdle()
        enterDialog()
        assertTrue("the button has the focus first", isFocused("확인"))
        press(Key.DirectionUp)
        assertTrue("the arrow goes up into the body", !isFocused("확인"))
        assertEveryLineIsSeen(listOf(savedBody), "saved arrows") { if (cues().fetchSemanticsNodes().isNotEmpty()) press(Key.DirectionDown) }
        press(Key.DirectionDown)
        assertTrue("the arrow leaves the body for the button at the end", isFocused("확인"))
    }

    // --- 새 버전 ---

    private fun assertUpdate(scale: Float, skippable: Boolean = true) {
        val pressed = mutableListOf<String>()
        render(scale) {
            UpdateDialog("0.2.10", onDownload = { pressed += DOWNLOAD }, onOpen = { pressed += OPEN }, onDismiss = { pressed += CLOSE },
                onSkip = if (skippable) ({ pressed += SKIP }) else null)
        }
        assertEveryLineIsSeen(if (skippable) listOf(UPDATE_TEXT, UPDATE_SKIP) else listOf(UPDATE_TEXT), "update ${scale}x") { drag(up = true) }
        val buttons = if (skippable) listOf(DOWNLOAD, OPEN, SKIP, CLOSE) else listOf(DOWNLOAD, OPEN, CLOSE)
        val tops = buttons.map { button(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals("buttons keep their order", tops.sorted(), tops)
        buttons.forEach { assertTappable(it, "update ${scale}x") }
        assertEquals(buttons, pressed.toList())
    }

    @Test fun update10() = assertUpdate(1f)
    @Test fun update15() = assertUpdate(1.5f)
    @Test fun update20() = assertUpdate(2f)
    @Test fun settingsUpdate20() = assertUpdate(2f, skippable = false)
    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun updateSmallPortrait20() = assertUpdate(2f)

    @Test fun updateMarksMoreUntilTheEnd() {
        render(1f) { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        assertMarkedUntilTheEnd("update")
    }

    /** 키보드만으로 본문을 다 읽고 네 버튼을 차례로 지난다. */
    @Test fun updateKeysReadTheBodyAndReachEveryButton() {
        useKeyboard()
        render(2f) { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        assertEveryLineIsSeen(listOf(UPDATE_TEXT, UPDATE_SKIP), "update keys") { downWhileMoreIsBelow("update keys") }
        press(Key.MoveHome)
        val stops = mutableListOf<String>()
        for (i in 0 until 12) {
            focusedButton()?.let { if (it !in stops) stops += it }
            press(Key.Tab)
        }
        assertEquals("Tab passes every button in order", updateButtons, stops.toList())
    }

    private val updateButtons = listOf(DOWNLOAD, OPEN, SKIP, CLOSE)
    private fun focusedButton() = updateButtons.firstOrNull { isFocused(it) }

    /** 끝에 닿기 전까지만 아래 방향키를 누른다. 끝에서 더 누르면 포커스가 버튼으로 간다. */
    private fun downWhileMoreIsBelow(what: String) {
        if (cues().fetchSemanticsNodes().isEmpty()) return
        press(Key.DirectionDown)
        assertEquals("$what: the focus stays in the body while it scrolls", null, focusedButton())
    }

    private fun assertFocusedInFull(text: String, what: String) {
        assertEquals("$what: the focused button", text, focusedButton())
        val node = button(text).fetchSemanticsNode()
        assertTrue("$what: '$text' is shown in full, ${node.boundsInRoot} of ${node.size}", node.boundsInRoot.height >= node.size.height - 1f && node.size.height > 0)
    }

    /** 방향키만으로 본문을 끝까지 읽고 네 버튼을 오간 뒤 본문을 처음까지 다시 읽는다. */
    private fun assertUpdateArrows(scale: Float) {
        val what = "update arrows ${scale}x"
        useKeyboard()
        render(scale) { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        cues().assertCountEquals(1)
        assertEveryLineIsSeen(listOf(UPDATE_TEXT, UPDATE_SKIP), what) { downWhileMoreIsBelow(what) }
        cues().assertCountEquals(0)
        updateButtons.forEach { press(Key.DirectionDown); assertFocusedInFull(it, what) }
        press(Key.DirectionDown)
        assertFocusedInFull(CLOSE, "$what past the last button")
        updateButtons.reversed().drop(1).forEach { press(Key.DirectionUp); assertFocusedInFull(it, "$what back") }
        press(Key.DirectionUp)
        assertEquals("$what: the arrow goes from the first button up into the body", null, focusedButton())
        assertEveryLineIsSeen(listOf(UPDATE_TEXT, UPDATE_SKIP), "$what again") { press(Key.DirectionUp) }
        assertEquals("$what: the body is back at the start", 0f, scrollValue())
    }

    @Test fun updateArrows10() = assertUpdateArrows(1f)
    @Test fun updateArrows20() = assertUpdateArrows(2f)
    /** 세로에서 넘치는 낮은 창. 320×640dp는 2배도 다 들어가므로 아래 테스트가 본다. */
    @Test @Config(qualifiers = "w320dp-h480dp-xxhdpi")
    fun updateArrowsShortPortrait20() = assertUpdateArrows(2f)

    @Test @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun updateArrowsSmallPortrait20() = assertArrowsWhenItFits()
    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun updateArrowsSmallPortraitWithSystemBars20() = assertArrowsWhenItFits()

    /** 다 들어가면 방향키는 버튼 사이만 오간다. */
    private fun assertArrowsWhenItFits() {
        useKeyboard()
        render(2f) { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        cues().assertCountEquals(0)
        enterDialog()
        assertFocusedInFull(DOWNLOAD, "fits")
        updateButtons.drop(1).forEach { press(Key.DirectionDown); assertFocusedInFull(it, "fits down") }
        updateButtons.reversed().drop(1).forEach { press(Key.DirectionUp); assertFocusedInFull(it, "fits up") }
        press(Key.DirectionUp)
        assertFocusedInFull(DOWNLOAD, "fits past the first button")
    }

    /** 키보드로 본문에 들어가면 포커스 표시가 그려지고, 나오면 사라진다. */
    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun bodyShowsItsKeyboardFocus() {
        useKeyboard()
        openScope(2f)
        val before = bodyBackground()
        enterBody()
        assertTrue("the focused body looks different from $before", bodyBackground() != before)
        press(Key.Tab)
        assertTrue("the button has the focus again", isFocused(CLOSE))
        assertEquals("the focus mark goes away", before, bodyBackground())
    }

    /** 터치 모드에서는 누르거나 창이 포커스를 옮겨도 본문이 포커스를 받지 않는다. 받으면 표시가 그려지고 방향키로 밀린다. */
    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun bodyTakesNoFocusInTouchMode() {
        openScope(2f)
        val before = bodyBackground()
        scrollers().onFirst().performTouchInput { click() }
        press(Key.Tab)
        assertEquals("no focus mark", before, bodyBackground())
        press(Key.DirectionDown)
        assertEquals("the arrow does not scroll the body", 0f, scrollValue())
    }

    /** 본문 왼쪽 위 모서리의 바탕색. 글자는 줄 높이 안쪽에 있어 이 자리에 닿지 않는다. */
    private fun bodyBackground(): Int {
        val file = File(temporary.root, "dialog.png")
        captureScreenRoboImage(file.absolutePath, roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        val screen = BitmapFactory.decodeFile(file.absolutePath)
        // 대화상자 창은 화면 가운데에 놓인다. Robolectric은 창 위치를 알려 주지 않으므로 창 크기로 왼쪽 위를 구한다.
        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        val body = scrollers().onFirst().fetchSemanticsNode().boundsInRoot
        return screen.getPixel(((screen.width - window.width) / 2f + body.left + 2f).toInt(), ((screen.height - window.height) / 2f + body.top + 2f).toInt())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun updateThatFitsHasNoMarkAndStartsAtTheFirstButton() {
        useKeyboard()
        render(1f) { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        cues().assertCountEquals(0)
        enterDialog()
        listOf(DOWNLOAD, OPEN, SKIP, CLOSE).forEach {
            assertTrue("'$it' is the next focus stop", isFocused(it))
            press(Key.Tab)
        }
    }
}
