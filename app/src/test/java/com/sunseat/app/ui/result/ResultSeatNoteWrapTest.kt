package com.sunseat.app.ui.result

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.sunseat.app.ui.WordJoinerRule
import com.sunseat.app.ui.wordJoinerPaths
import com.sunseat.app.domain.GroundLevel
import com.sunseat.app.domain.LatLng
import com.sunseat.app.domain.Leg
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Route
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.ui.components.SectionCard
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * #254: 결과 "구간별 추천" 카드의 버스 구간 설명 글(`SeatDetails`의 `Note`, "…좌석 배치는 버스마다 달라요")이
 * 글자 1배에서도 "…달라 / 요"처럼 어절 안에서 꺾였다(기준 이미지 result_mixed_full_light).
 * 같은 `Note`를 쓰는 구간 설명 글과 같은 카드의 다른 회색 설명 글(지하철 안내 "…자리 선호는 설정에서…", 벤치 등 뒤·정면, 반대쪽 등)은
 * 띄어쓰기·줄바꿈 사이에서만 줄을 바꾼다(DESIGN 4.4). 글자 1배(390dp)와 320dp·1.5배를 본다.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h1900dp-xxhdpi")
class ResultSeatNoteWrapTest(private val wordJoiner: Boolean) {
    @get:Rule val compose = createComposeRule()

    /** 두 경로에서 돈다: 기본(Android 14 이상, `Phrase`)과 Android 13 이하 대체 경로(단어 결합 문자, #284). 기준 이미지는 기본 경로에서만 찍는다. */
    @get:Rule val joiner = WordJoinerRule(wordJoiner)

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "wordJoiner={0}")
        fun paths() = wordJoinerPaths
    }

    /** 구간별 추천 카드 설명 글을 알아볼 조각. 같은 화면의 다른 카드 글과 겹치지 않는다. */
    private val noteFragments = listOf(
        // SeatDetails의 Note
        "좌석 배치는 버스마다 달라요", "광역버스는 앞을 보는", "역 사이 시각·위치는 추정", "좌우 차이는 작아요",
        "유리로 들어와요", "옆 창과 앞유리로", "뒤쪽 옆 창으로 해가", "차 폭을 건너와", "오른쪽 문으로 타고",
        "자리가 없으면", "맞은편 창으로 해가 들어와요", "벤치 앞에서 해를 등져요",
        // LegRow의 회색 설명 글
        "자리 선호는 설정에서", "· 등 뒤 ", "반대쪽: ", "옆 창 햇빛 · 왼쪽", "지하 구간 · 자리 추천", "지상 여부를 확인할 수 없어",
        "도보 · 자리 추천 없음", "해 없음 · 자리 추천 없음",
    )

    private fun withScale(fontScale: Float, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
                LocalMapRenderer provides MapRenderer.PREVIEW,
            ) { SunSeatTheme { content() } }
        }
        compose.waitForIdle()
    }

    private fun renderResult(route: Route, azimuth: Double, altitude: Double, fontScale: Float) {
        val result = ResultFixtures.advisor(azimuth, altitude).advise(route, ResultFixtures.departure, SunGoal.AVOID)
        withScale(fontScale) {
            ResultScreen(ResultFixtures.transitRequest, ResultUiState(SunGoal.AVOID, ResultFixtures.departure, result), ResultActions(),
                animateIn = false, zone = ResultFixtures.zone)
        }
    }

    /** 택시 구간 설명 글(문 안내·좌석 위치)은 결과 화면 고정값으로 나오지 않아 `SeatDetails`만 그린다. */
    private fun renderTaxi(fontScale: Float) {
        val leg = Leg(Mode.CAR, listOf(LatLng(37.0, 127.0), LatLng(37.1, 127.0)), Duration.ofMinutes(20), "성수", "건대입구", GroundLevel.ABOVE)
        val detail = ResultFixtures.advisor(90.0, 10.0).advise(Route(listOf(leg)), ResultFixtures.departure, SunGoal.AVOID, travelMode = TravelMode.TAXI).legs.single()
        withScale(fontScale) {
            SectionCard { SeatDetails(detail, detail.advice as LegAdvice.Sit, TravelMode.TAXI, ResultFixtures.departure, ResultFixtures.zone) }
        }
    }

    /**
     * 화면의 `Note` 글이 띄어쓰기·줄바꿈 사이에서만 줄을 바꾸고 잘리지 않는다.
     * [required]의 글은 반드시 있어야 하고(조용히 건너뛰지 않는다), 나머지는 있으면 함께 본다. 확인한 글을 돌려준다.
     */
    private fun assertNotesBreakBetweenWords(vararg required: String): List<String> {
        val checked = (required.toList() + noteFragments).distinct().flatMap { fragment ->
            val nodes = compose.onAllNodes(hasText(fragment, substring = true), useUnmergedTree = true).fetchSemanticsNodes()
            if (fragment in required) assertTrue("note '$fragment' is shown", nodes.isNotEmpty())
            nodes.map { node ->
                val layouts = mutableListOf<TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
                val layout = layouts.single()
                val shown = layout.layoutInput.text.text
                for (line in 0 until layout.lineCount - 1) {
                    val end = layout.getLineEnd(line)
                    assertTrue(
                        "'$shown' breaks inside a word at line $line: '${shown.take(end)}' / …",
                        shown[end - 1].isWhitespace() || shown.getOrNull(end)?.isWhitespace() == true,
                    )
                }
                for (line in 0 until layout.lineCount) assertFalse("'$shown' is ellipsized", layout.isLineEllipsized(line))
                shown
            }
        }.distinct()
        assertTrue("notes checked", checked.isNotEmpty())
        return checked
    }

    // 기준 이미지 result_mixed_full_light와 같은 입력: 버스(서울역 → 시청) + 지하철.
    @Test fun mixedBusNoteDefaultScale() {
        renderResult(ResultFixtures.mixedRoute, 90.0, 20.0, 1f)
        assertNotesBreakBetweenWords("좌석 배치는 버스마다 달라요", "차 폭을 건너와", "자리가 없으면", "도보 · 자리 추천 없음")
    }

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun mixedBusNoteSmallLarge() {
        renderResult(ResultFixtures.mixedRoute, 90.0, 20.0, 1.5f)
        assertNotesBreakBetweenWords("좌석 배치는 버스마다 달라요", "차 폭을 건너와", "자리가 없으면", "도보 · 자리 추천 없음")
    }

    // 서울역 → 광화문(지하철 + 버스). 기준 이미지 result_transit_full_light에서 지하철 안내가 "자리 선호 / 는"으로 꺾였다.
    @Test fun transitBusNoteDefaultScale() {
        renderResult(ResultFixtures.transitRoute, 90.0, 30.0, 1f)
        assertNotesBreakBetweenWords("좌석 배치는 버스마다 달라요", "자리 선호는 설정에서", "· 등 뒤 ", "반대쪽: ")
    }

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun transitBusNoteSmallLarge() {
        renderResult(ResultFixtures.transitRoute, 90.0, 30.0, 1.5f)
        assertNotesBreakBetweenWords("좌석 배치는 버스마다 달라요", "자리 선호는 설정에서", "· 등 뒤 ", "반대쪽: ")
    }

    @Test fun taxiNotesDefaultScale() {
        renderTaxi(1f)
        assertNotesBreakBetweenWords("오른쪽 문으로 타고")
    }

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun taxiNotesSmallLarge() {
        renderTaxi(1.5f)
        assertNotesBreakBetweenWords("오른쪽 문으로 타고")
    }

    /** 지하 구간·지상 여부를 모르는 구간의 추천 제외 안내. */
    private val groundRoute = Route(listOf(
        Leg(Mode.SUBWAY, listOf(LatLng(37.50, 127.0), LatLng(37.55, 127.0)), Duration.ofMinutes(12), "서울역", "시청", GroundLevel.BELOW),
        Leg(Mode.SUBWAY, listOf(LatLng(37.55, 127.0), LatLng(37.60, 127.0)), Duration.ofMinutes(12), "시청", "광화문", GroundLevel.UNKNOWN),
    ))

    @Test fun groundNotesDefaultScale() {
        renderResult(groundRoute, 90.0, 20.0, 1f)
        assertNotesBreakBetweenWords("지하 구간 · 자리 추천", "지상 여부를 확인할 수 없어")
    }

    @Config(qualifiers = "w320dp-h2600dp-xxhdpi")
    @Test fun groundNotesSmallLarge() {
        renderResult(groundRoute, 90.0, 20.0, 1.5f)
        assertNotesBreakBetweenWords("지하 구간 · 자리 추천", "지상 여부를 확인할 수 없어")
    }
}
