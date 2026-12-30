package com.sunseat.app.ui.components

import android.app.Application
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.RoborazziTaskType
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.sunseat.app.ui.candidates.CandidatesActions
import com.sunseat.app.ui.candidates.CandidatesFixtures
import com.sunseat.app.ui.candidates.CandidatesScreen
import com.sunseat.app.ui.candidates.CandidatesState
import com.sunseat.app.ui.candidates.toUi
import com.sunseat.app.ui.map.LocalMapRenderer
import com.sunseat.app.ui.map.MapRenderer
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.update.UpdateDialog
import java.io.File
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** #349: 넘치는 대화상자의 모양. "더 있음" 구분선이 대화상자 바탕 위에서 실제로 보이는지(대비 3:1) 그린 픽셀로 본다(DESIGN 4.5). */
@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalRoborazziApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w640dp-h320dp-xxhdpi")
class DialogScrollScreenshotTest {
    @get:Rule val compose = createComposeRule()
    @get:Rule val temporary = TemporaryFolder()

    @After fun resetFontScale() = RuntimeEnvironment.setFontScale(1f)

    private fun render(dark: Boolean, scale: Float, content: @Composable () -> Unit) {
        // 대화상자 창은 창 설정의 글자 배율을 따르므로 기기 글자 배율도 함께 바꾼다.
        RuntimeEnvironment.setFontScale(scale)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale), LocalMapRenderer provides MapRenderer.PREVIEW) {
                SunSeatTheme(darkTheme = dark) { content() }
            }
        }
        compose.waitForIdle()
    }

    private fun assertCueIsVisible() {
        val file = File(temporary.root, "dialog.png")
        captureScreenRoboImage(file.absolutePath, roborazziOptions = RoborazziOptions(taskType = RoborazziTaskType.Record))
        val screen = BitmapFactory.decodeFile(file.absolutePath)
        val cue = compose.onNode(SemanticsMatcher.keyIsDefined(ScrollEdgeKey), useUnmergedTree = true).fetchSemanticsNode()
        val box = cue.boundsInRoot
        // 대화상자 창은 화면 가운데에 놓인다. Robolectric은 창 위치를 알려 주지 않으므로 창 크기로 왼쪽 위를 구한다.
        val window = compose.onNode(isDialog()).fetchSemanticsNode().size
        val left = (screen.width - window.width) / 2f
        val top = (screen.height - window.height) / 2f
        val x = (left + box.left + 2f).toInt()
        val line = Color(screen.getPixel(x, (top + box.center.y).toInt()))
        val below = Color(screen.getPixel(x, (top + box.bottom + 6f).toInt()))
        val (light, dim) = listOf(line.luminance(), below.luminance()).sortedDescending()
        val contrast = (light + 0.05f) / (dim + 0.05f)
        assertTrue("the line $line on $below has contrast $contrast", contrast >= 3f)
    }

    private fun update(dark: Boolean, name: String) {
        render(dark, 1f) { UpdateDialog("0.2.0", onDownload = {}, onOpen = {}, onDismiss = {}, onSkip = {}) }
        assertCueIsVisible()
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test fun updateLandscapeLight() = update(false, "update_dialog_landscape_light")
    @Test fun updateLandscapeDark() = update(true, "update_dialog_landscape_dark")

    private fun scope(dark: Boolean, name: String) {
        render(dark, 2f) {
            CandidatesScreen(CandidatesFixtures.transitRequest, CandidatesState.Options(CandidatesFixtures.options.toUi(null)), CandidatesActions(), animateLoader = false)
        }
        compose.onNodeWithTag("walk_scope_notice").performClick()
        compose.waitForIdle()
        assertCueIsVisible()
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopeSmallLargeLight() = scope(false, "candidates_scope_dialog_small_large_light")
    @Test @Config(qualifiers = "w320dp-h592dp-xxhdpi")
    fun scopeSmallLargeDark() = scope(true, "candidates_scope_dialog_small_large_dark")
}
