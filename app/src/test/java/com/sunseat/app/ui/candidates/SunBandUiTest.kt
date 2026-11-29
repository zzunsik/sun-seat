package com.sunseat.app.ui.candidates

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.captureRoboImage
import com.sunseat.app.domain.*
import com.sunseat.app.ui.theme.SunSeatTheme
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class SunBandUiTest {
    @get:Rule val compose = createComposeRule()
    private fun render(dark: Boolean, large: Boolean = false, night: Boolean = false) {
        compose.enableAccessibilityChecks()
        val base = CandidatesFixtures.busOnly.toUi(0, null, true)
        val result = TripAdvisor(ExposureAnalyzer { _, _, _ -> SunPosition(90.0, if (night) -5.0 else 50.0) })
            .advise(base.chosen.route, Instant.parse("2026-11-16T00:00:00Z"), SunGoal.AVOID)
        val item = base.copy(chosen = base.chosen.copy(cachedResult = result))
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, if (large) 1.5f else 1f)) {
                SunSeatTheme(darkTheme = dark) {
                    CandidateCard(item, true, CandidatesFixtures.transitRequest, {}, {}, mostShade = !night)
                }
            }
        }
        compose.onNodeWithTag("candidate_sun_band_0", useUnmergedTree = true).assertExists()
        if (!night) {
            compose.onNodeWithText("그늘 가장 많음", useUnmergedTree = true).assertIsDisplayed()
            listOf("가장 빠름", "그늘 가장 많음").forEach { label ->
                val layouts = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText(label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                assertTrue("Text layout available: $label", layouts.isNotEmpty())
                // Tight softWrap=false text can report intrinsic-width overflow after pixel rounding.
                // Check the actual drawn line and height, as the input chip tests do.
                layouts.forEach { layout ->
                    assertEquals("One complete badge line: $label", 1, layout.lineCount)
                    assertFalse("No badge ellipsis: $label", layout.isLineEllipsized(0))
                    assertTrue("Full badge width: $label", layout.getLineLeft(0) >= 0f && layout.getLineRight(0) <= layout.size.width)
                    assertTrue("Full badge height: $label", layout.multiParagraph.height <= layout.size.height)
                }
            }
        } else compose.onNodeWithText("그늘 가장 많음", useUnmergedTree = true).assertDoesNotExist()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onRoot().captureRoboImage("src/test/screenshots/candidates_sun_band_${if (night) "night_" else ""}${if (large) "large_" else ""}${if (dark) "dark" else "light"}.png")
    }
    @Test fun light() = render(false)
    @Test fun dark() = render(true)
    @Test fun night() = render(false, night = true)
    @Test @Config(qualifiers = "w320dp-h844dp-xxhdpi") fun largeLight() = render(false, true)
    @Test @Config(qualifiers = "w320dp-h844dp-xxhdpi") fun largeDark() = render(true, true)

    @Test fun previewTimeBarKeepsItsExistingLayoutWithoutSunBand() {
        val item = CandidatesFixtures.busOnly.toUi(0, null, true)
        compose.setContent { SunSeatTheme { RouteSegmentBar(item) } }
        compose.onNodeWithTag("route_bar_0", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("candidate_sun_band_0", useUnmergedTree = true).assertDoesNotExist()
    }
}
