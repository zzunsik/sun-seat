package com.sunseat.app.ui.components

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sunseat.app.domain.Side
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.SunSeatTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.random.Random

/**
 * #252: 해 방향 도식 옆 라벨(좌석 이름·노출 알약·"비슷해요"·"추천")은 어떤 폭·글자 크기에서도 한 어절 안에서 꺾이지 않는다(DESIGN 4.4).
 * 옆 칸에 라벨이 들어가지 않으면 라벨을 도식 아래로 옮기고, 넓은 화면·1배에서는 차량 양옆 배치를 그대로 둔다.
 * 고정 시드로 폭(카드 안쪽 240~360dp)·글자 크기(1~2배)·해 방향·추천·차종을 섞어 본다.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36], qualifiers = "w400dp-h844dp-xxhdpi")
class SeatSunDiagramLayoutPropertyTest {
    @get:Rule val compose = createComposeRule()

    private data class Case(
        val width: Int,
        val fontScale: Float,
        val sun: DiagramSun,
        val recommended: Side?,
        val car: Boolean,
        val bus: Boolean,
        val sunVisible: Boolean,
        /** 좌석 기준 햇빛(왼쪽, 오른쪽). 해 앞쪽이 아니면 노출 알약을 이것으로 정한다(양쪽 "햇빛"·양쪽 "그늘" 포함). */
        val seatSun: Pair<Boolean, Boolean>? = null,
    )

    private var case by mutableStateOf<Case?>(null)
    /** 그린 라벨의 줄바꿈 결과. 같은 글자(양쪽 "햇빛")가 서로 덮지 않게 목록으로 모은다. */
    private val layouts = mutableListOf<TextLayoutResult>()

    private fun start() {
        compose.setContent {
            val density = LocalDensity.current
            val c = case ?: return@setContent
            key(c) {
                CompositionLocalProvider(
                    LocalDensity provides Density(density.density, c.fontScale),
                    LocalDiagramTextLayout provides { layouts += it },
                ) {
                    SunSeatTheme {
                        SeatSunDiagram(
                            sun = c.sun,
                            modifier = Modifier.width(c.width.dp).testTag(TAG),
                            recommended = c.recommended,
                            car = c.car,
                            bus = c.bus,
                            sunVisible = c.sunVisible,
                            seatSun = c.seatSun,
                        )
                    }
                }
            }
        }
    }

    /** [c]를 그리고 도식 높이(dp)를 돌려준다. 라벨이 모두 한 줄인지 확인한다. */
    private fun check(c: Case): Float {
        layouts.clear()
        case = c
        compose.waitForIdle()
        // 같은 글자·같은 제약의 결과는 줄바꿈도 같으므로 하나로 본다. 양쪽 "햇빛"이라도 제약이 다르면 따로 본다.
        val last = layouts.groupBy { it.layoutInput.text.text to it.layoutInput.constraints }.values.map { it.last() }
        val texts = last.map { it.layoutInput.text.text }
        assertTrue("$c: side names $texts", "왼쪽" in texts && "오른쪽" in texts)
        // 노출 라벨("햇빛"·"그늘"·"비슷해요")이 빠지면 확인 없이 지나가므로 반드시 있어야 한다.
        assertTrue("$c: exposure labels $texts", texts.count { it == "햇빛" || it == "그늘" || it == "비슷해요" } >= 1)
        if (c.recommended != null) assertTrue("$c: recommend label $texts", "추천" in texts)
        last.forEach { layout ->
            val text = layout.layoutInput.text.text
            assertEquals("$c: label '$text' wraps into ${layout.lineCount} lines", 1, layout.lineCount)
            assertFalse("$c: label '$text' is ellipsized", layout.isLineEllipsized(0))
            assertFalse("$c: label '$text' overflows", layout.hasVisualOverflow)
        }
        return compose.onNodeWithTag(TAG).getUnclippedBoundsInRoot().let { it.bottom - it.top }.value
    }

    @Test fun labelsNeverBreakInsideWord() {
        start()
        val random = Random(252)
        val scales = listOf(1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f)
        repeat(60) {
            val car = random.nextInt(4) == 0
            check(
                Case(
                    width = 240 + random.nextInt(121),
                    fontScale = scales.random(random),
                    sun = DiagramSun.entries.random(random),
                    recommended = listOf(null, Side.LEFT, Side.RIGHT).random(random),
                    car = car,
                    bus = !car && random.nextBoolean(),
                    sunVisible = random.nextInt(5) != 0,
                    seatSun = if (random.nextBoolean()) null else random.nextBoolean() to random.nextBoolean(),
                ),
            )
        }
    }

    /** 이슈에 적힌 경우: 320dp 화면의 카드 안쪽 폭(256dp)에서 1.5배 해 앞쪽, 2배 해 옆. */
    @Test fun reportedNarrowCases() {
        start()
        for (sun in DiagramSun.entries) for (scale in listOf(1.5f, 2f)) for (recommended in listOf(null, Side.LEFT, Side.RIGHT)) {
            check(Case(256, scale, sun, recommended, car = false, bus = false, sunVisible = true))
        }
    }

    /** 넓은 화면(390dp 화면의 카드 안쪽 326dp)·1배에서는 라벨을 차량 양옆에 두어 도식 높이가 그대로 148dp다. */
    @Test fun wideDefaultKeepsSideBySide() {
        start()
        for (sun in DiagramSun.entries) for (recommended in listOf(null, Side.LEFT, Side.RIGHT)) for (car in listOf(false, true)) {
            val height = check(Case(326, 1f, sun, recommended, car = car, bus = false, sunVisible = true))
            assertEquals("$sun $recommended car=$car height", Sizes.diagramHeight.value, height, 0.5f)
        }
    }

    /** 좁아서 라벨을 아래로 옮기면 도식이 라벨만큼 높아진다(320dp·2배). 옮기지 않고 꺾이는 회귀를 높이로도 확인한다. */
    @Test fun narrowHugeStacksBelow() {
        start()
        val height = check(Case(256, 2f, DiagramSun.RIGHT, Side.LEFT, car = false, bus = false, sunVisible = true))
        assertTrue("height $height", height > Sizes.diagramHeight.value + 24f)
    }

    private companion object {
        const val TAG = "diagram"
    }
}
