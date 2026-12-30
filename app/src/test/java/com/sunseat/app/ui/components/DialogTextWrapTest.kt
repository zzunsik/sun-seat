package com.sunseat.app.ui.components

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.sunseat.app.data.favorites.Favorite
import com.sunseat.app.data.favorites.FavoriteKind
import com.sunseat.app.data.routes.RemovedSavedRoute
import com.sunseat.app.data.routes.SaveRouteResult
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.data.routes.SavedRouteDraft
import com.sunseat.app.data.routes.SavedRouteLimitException
import com.sunseat.app.data.routes.SavedRoutesRepository
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.assertBreaksOnlyBetweenWords
import com.sunseat.app.ui.candidates.CandidateSort
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesFixtures
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.favorites.FavoritesActions
import com.sunseat.app.ui.favorites.FavoritesScreen
import com.sunseat.app.ui.favorites.FavoritesUiState
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.routes.rememberSaveRoute
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.update.UpdateDialog
import com.sunseat.app.ui.update.WhatsNewDialog
import com.sunseat.app.ui.wordLayout
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ErrorCollector
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #346: 큰 글자에서 "구간·햇빛 안내" 대화상자 본문이 "않아 / 요"처럼 낱말 중간에서 꺾였다.
 * 앱의 모든 대화상자(안내·경로 저장·즐겨찾기 이름·새 버전·바뀐 점)의 제목·본문·버튼 글이
 * 411dp·320dp × 1.5배·2배에서 띄어쓰기 사이에서만 줄을 바꾸고 끝까지 보이는지 본다(DESIGN 4.4).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w411dp-h2600dp-xxhdpi")
class DialogTextWrapTest(private val wordJoiner: Boolean, private val scale: Float) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상)과 Android 13 이하 대체 경로(단어 결합 문자, #284). */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    /** 한 대화상자에서 어긋난 글을 모두 알린다. */
    @get:Rule val errors = ErrorCollector()

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0} scale={1}")
        fun cases(): List<Array<Any>> = listOf(false, true).flatMap { joiner -> listOf(1.5f, 2f).map { arrayOf<Any>(joiner, it) } }

        private const val SCOPE_DETAIL = "막대는 제공된 구간 시간 합에 비례해요. 총시간과의 차이를 도보나 대기로 추측하지 않아요. 햇빛·그늘은 계산 가능한 탑승 구간만 표시해 총시간과 다를 수 있어요."
    }

    @After fun resetFontScale() = RuntimeEnvironment.setFontScale(1f)

    private fun render(idle: Boolean = true, content: @Composable () -> Unit) {
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme { content() }
            }
        }
        if (idle) compose.waitForIdle()
    }

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()), useUnmergedTree = true)

    private fun assertWholeWords(vararg texts: String) = texts.forEach { text ->
        errors.checkSucceeds { inDialog(text).wordLayout(text).assertBreaksOnlyBetweenWords("$text ${scale}x") }
    }

    // --- 구간·햇빛 안내 ---

    private fun openScope(sort: CandidateSort) {
        render {
            CandidatesScreen(CandidatesFixtures.transitRequest, CandidatesState.Options(CandidatesFixtures.options.toUi(null), sort = sort),
                CandidatesActions(), animateLoader = false)
        }
        compose.onNodeWithTag("walk_scope_notice").performClick()
        compose.waitForIdle()
    }

    private fun assertScopeWholeWords() {
        openScope(CandidateSort.RECOMMENDED)
        assertWholeWords("구간·햇빛 안내", "도보와 구간 표시는 승차부터 하차까지예요.\n정류장을 오가는 도보와 대기 시간은 빠져요.", SCOPE_DETAIL, "닫기")
    }

    @Test fun scope() = assertScopeWholeWords()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun scopeSmall() = assertScopeWholeWords()

    private fun assertWalkSortScopeWholeWords() {
        openScope(CandidateSort.WALK)
        assertWholeWords("최소 도보는 환승 도보만 비교해요.\n정류장을 오가는 도보와 대기 시간은 빠져요.")
    }

    @Test fun walkSortScope() = assertWalkSortScopeWholeWords()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun walkSortScopeSmall() = assertWalkSortScopeWholeWords()

    /** 320×640dp에서 시스템 바(위아래 24dp)를 뺀 높이다. 본문이 대화상자보다 길면 본문을 밀어 끝까지 읽는다. 마지막 글이 잘리지 않고 버튼 위에 다 나온다. */
    private fun assertReadableToTheEnd(last: String, button: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        inDialog(last).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        assertFalse("'$last' ${scale}x is cut in height", layouts.single().didOverflowHeight)
        inDialog(last).performTouchInput { swipeUp(durationMillis = 1000) }
        compose.waitForIdle()
        val text = inDialog(last).getUnclippedBoundsInRoot()
        val buttonText = inDialog(button).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("'$last' ${scale}x $text ends above the button $buttonText", text.bottom <= buttonText.top)
    }

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopeIsReadableToTheEndOnAShortScreen() {
        openScope(CandidateSort.RECOMMENDED)
        assertReadableToTheEnd(SCOPE_DETAIL, "닫기")
        inDialog("닫기").performTouchInput { click() }
        compose.waitForIdle()
        compose.onAllNodes(isDialog()).assertCountEquals(0)
    }

    // --- 이 경로 저장 ---

    private val origin = SavedPlace("서울역버스환승센터 정문", 37.55, 126.97)
    private val destination = SavedPlace("강남역 신분당선 예시광장", 37.50, 127.02)
    private val name = "${origin.name} → ${destination.name}"
    private val draft = SavedRouteDraft(name, origin, destination, TravelMode.TRANSIT, SunGoal.AVOID)
    private val route = SavedRoute("1", name, origin, destination, TravelMode.TRANSIT, SunGoal.AVOID, createdAt = 1)

    private class FakeRoutes(val onSave: () -> SaveRouteResult) : SavedRoutesRepository {
        override val routes = MutableStateFlow(emptyList<SavedRoute>())
        override suspend fun save(draft: SavedRouteDraft) = onSave()
        override suspend fun rename(id: String, name: String) = Unit
        override suspend fun remove(id: String): RemovedSavedRoute? = null
        override suspend fun restore(removed: RemovedSavedRoute) = Unit
    }

    private fun showSaveNotice(onSave: () -> SaveRouteResult) {
        lateinit var save: () -> Unit
        render { save = rememberSaveRoute(FakeRoutes(onSave), emptyList(), draft).onClick }
        compose.runOnIdle { save() }
        compose.waitForIdle()
    }

    private fun assertSaveNoticeWholeWords(title: String, body: String, onSave: () -> SaveRouteResult) {
        showSaveNotice(onSave)
        assertWholeWords(title, body, "확인")
    }

    private val savedBody = "이름: $name\n첫 화면에서 누르면 지금 출발 기준으로 바로 찾아요. 이름은 첫 화면의 관리에서 바꿀 수 있어요."

    private fun assertSaved() = assertSaveNoticeWholeWords("경로를 저장했어요", savedBody) { SaveRouteResult.Saved(route) }

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun routeSavedIsReadableToTheEndOnAShortScreen() {
        showSaveNotice { SaveRouteResult.Saved(route) }
        assertReadableToTheEnd(savedBody, "확인")
    }

    @Test fun routeSaved() = assertSaved()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun routeSavedSmall() = assertSaved()

    private fun assertAlreadySaved() = assertSaveNoticeWholeWords("이미 저장한 경로예요",
        "이름: $name 첫 화면에서 바로 찾을 수 있어요.") { SaveRouteResult.AlreadySaved(route) }

    @Test fun routeAlreadySaved() = assertAlreadySaved()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun routeAlreadySavedSmall() = assertAlreadySaved()

    private fun assertLimit() = assertSaveNoticeWholeWords("이 경로 저장",
        "경로는 10개까지 저장할 수 있어요. 첫 화면의 관리에서 지운 뒤 다시 저장해 주세요.") { throw SavedRouteLimitException() }

    @Test fun routeLimit() = assertLimit()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun routeLimitSmall() = assertLimit()

    private fun assertSaveError() = assertSaveNoticeWholeWords("이 경로 저장", "경로를 저장하지 못했어요. 다시 시도해 주세요.") { throw IOException() }

    @Test fun routeSaveError() = assertSaveError()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun routeSaveErrorSmall() = assertSaveError()

    // --- 즐겨찾기 이름 바꾸기 ---

    /**
     * 320dp에서 모든 글이 한 줄이므로 더 넓은 411dp에서도 꺾이지 않는다. 폭 360dp 이상에서는 Robolectric이 글 입력 칸이 든 대화상자의
     * 유휴 상태를 끝없이 기다려(글자 1배도 같다) 411dp로는 돌리지 못한다.
     */
    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun favoriteRenameSmall() {
        val cafe = Favorite("cafe", FavoriteKind.CUSTOM, "자주 가는 곳", "카페", "예시로 1", 37.56, 126.98, 2)
        // 글 입력 칸의 깜빡이는 커서 때문에 시계를 멈추고 한 번만 넘긴다.
        compose.mainClock.autoAdvance = false
        render(idle = false) { FavoritesScreen(FavoritesUiState(rename = cafe), FavoritesActions()) }
        compose.mainClock.advanceTimeBy(1000)
        val texts = arrayOf("이름 바꾸기", "이름", "확인", "취소")
        assertWholeWords(*texts)
        texts.forEach { assertEquals("$it ${scale}x on one line", 1, inDialog(it).wordLayout(it).lineCount) }
    }

    // --- 새 버전·바뀐 점 ---

    private fun assertUpdate() {
        render { UpdateDialog("0.2.10", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        assertWholeWords("새 버전 0.2.10", "브라우저에서 받아요. 받은 설치 파일은 직접 설치해 주세요.", "건너뛰면 다음 버전이 나올 때까지 알리지 않아요.",
            "설치 파일 바로 받기", "내려받기 페이지 열기", "이 버전 건너뛰기", "닫기")
    }

    @Test fun update() = assertUpdate()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun updateSmall() = assertUpdate()

    private fun assertWhatsNew() {
        render { WhatsNewDialog("0.2.0", onDismiss = {}) }
        assertWholeWords("0.2.0에서 바뀐 점", "색과 모양을 새로 다듬어 밖에서도 또렷하게 읽혀요.", "새 버전이 나오면 앱을 열 때 알려 드려요. 설정에서 끌 수 있어요.", "닫기")
    }

    @Test fun whatsNew() = assertWhatsNew()

    @Test @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    fun whatsNewSmall() = assertWhatsNew()
}
