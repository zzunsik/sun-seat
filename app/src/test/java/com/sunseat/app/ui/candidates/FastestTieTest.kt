package com.sunseat.app.ui.candidates

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import com.sunseat.app.ui.formatDuration
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #354: "가장 빠름"은 화면에 보이는 총시간(분 단위)이 가장 짧은 후보에 붙고, 같은 총시간으로 보이면 모두 붙는다(DESIGN 12.2). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h1600dp-xxhdpi")
class FastestTieTest {
    @get:Rule val compose = createComposeRule()

    private fun items(vararg seconds: Long) =
        seconds.map { CandidatesFixtures.busOnly.copy(totalDuration = Duration.ofSeconds(it)) }.toUi(null)

    private fun badges(vararg seconds: Long) = items(*seconds).map { it.fastest }

    @Test fun candidatesShowingTheSameTotalTimeAllShowTheBadge() {
        val items = items(34 * 60 + 40, 34 * 60 + 5, 35 * 60)
        compose.setContent {
            SunSeatTheme { Column { items.forEach { CandidateCard(it, false, CandidatesFixtures.transitRequest, {}, {}) } } }
        }
        val shown = items.map { item ->
            compose.onNodeWithTag("candidate_${item.id}").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
                .let { it.first() to ("가장 빠름" in it) }
        }
        assertEquals(listOf("34분" to true, "34분" to true, "35분" to false), shown)
    }

    @Test fun secondsDoNotSeparateCandidates() {
        assertEquals(listOf(true, true), badges(34 * 60, 34 * 60 + 59))
        // 1시간이 넘어도, 세 후보가 모두 같아 보여도 같다.
        assertEquals(listOf(false, true, true), badges(84 * 60, 83 * 60 + 30, 83 * 60 + 1))
        assertEquals(listOf(true, true, true), badges(34 * 60 + 3, 34 * 60 + 2, 34 * 60 + 1))
    }

    /** 1분 미만은 화면에 "1분"으로 보이므로 1분대 후보와 같다. */
    @Test fun underOneMinuteTiesWithOneMinute() = assertEquals(listOf(true, true, false), badges(30, 90, 120))

    /** 초 차이는 작아도 화면의 분이 다르면 짧게 보이는 쪽에만 붙는다. */
    @Test fun differentShownMinutesKeepOneBadge() {
        assertEquals(listOf(true, false), badges(34 * 60 + 59, 35 * 60))
        assertEquals(listOf(false, true), badges(52 * 60, 38 * 60))
    }

    @Test fun singleCandidateHasNoBadge() = assertEquals(listOf(false), badges(34 * 60))

    /** 표시 글과 배지가 어긋나지 않는다: 어떤 두 총시간이든 글이 같으면 둘 다, 다르면 짧은 쪽만 붙는다. */
    @Test fun badgeAlwaysAgreesWithTheShownText() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        for (a in 0L..4000L step 37) for (b in a..a + 130 step 13) {
            val same = formatDuration(context, Duration.ofSeconds(a)) == formatDuration(context, Duration.ofSeconds(b))
            assertEquals("$a s and $b s", listOf(true, same), badges(a, b))
        }
    }
}
