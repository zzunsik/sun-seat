package com.sunseat.app.ui.map

import android.app.Application
import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * #227: 세로 스크롤 화면(자리 결과) 안의 네이티브 지도를 끌면 지도 대신 화면이 스크롤됐다. 지도 뷰는 Compose의 `AndroidView`라
 * 터치를 Final 단계에서 받는데, 부모 `verticalScroll`이 그보다 먼저(Main 단계) 끌기를 가져가 지도에는 취소(ACTION_CANCEL)만 갔다.
 * 카카오 `MapView`는 Robolectric에서 만들 수 없으므로 터치를 받는(onTouchEvent → true) 뷰를 같은 틀([MapGestureHost])에 넣어
 * 실제 터치 입력(`performTouchInput`)으로 같은 경로를 재현한다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w390dp-h844dp-xxhdpi")
class MapScrollGestureTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var scroll: ScrollState
    private lateinit var map: RecordingMapView

    /** 지도처럼 모든 터치를 받는 뷰. 받은 동작을 기록한다. */
    private class RecordingMapView(context: Context) : View(context) {
        val actions = mutableListOf<Int>()
        override fun onTouchEvent(event: MotionEvent): Boolean { actions += event.actionMasked; return true }
    }

    private fun render() {
        compose.setContent {
            scroll = rememberScrollState()
            Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
                Box(Modifier.fillMaxWidth().height(320.dp).testTag("above_map"))
                AndroidView(factory = { context -> MapGestureHost(context).apply { map = RecordingMapView(context); addView(map, android.widget.FrameLayout.LayoutParams(android.widget.FrameLayout.LayoutParams.MATCH_PARENT, android.widget.FrameLayout.LayoutParams.MATCH_PARENT)) } },
                    Modifier.fillMaxWidth().height(240.dp).testTag("map"))
                Box(Modifier.fillMaxWidth().height(1600.dp))
            }
        }
        compose.waitForIdle()
    }

    private fun settle() { compose.mainClock.advanceTimeBy(2000); compose.waitForIdle() }

    @Test
    fun draggingTheMapMovesTheMapNotTheScreen() {
        render()
        compose.onNodeWithTag("map").performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f, durationMillis = 400) }
        settle()
        assertEquals("지도 위 끌기로 화면이 스크롤되면 안 된다", 0, scroll.value)
        assertFalse("지도가 끌기 도중 취소를 받으면 안 된다: ${map.actions}", MotionEvent.ACTION_CANCEL in map.actions)
        assertTrue("지도가 끌기 이동을 받아야 한다: ${map.actions}", MotionEvent.ACTION_MOVE in map.actions)
        assertEquals(MotionEvent.ACTION_UP, map.actions.last())
    }

    @Test
    fun mapDragThenOutsideScrollThenMapTap() {
        render()
        // 1. 지도 끌기(아래로): 지도만 받는다.
        compose.onNodeWithTag("map").performTouchInput { swipeDown(startY = top + 10f, endY = bottom - 10f, durationMillis = 400) }
        settle()
        assertEquals(0, scroll.value)
        assertFalse(MotionEvent.ACTION_CANCEL in map.actions)
        // 2. 지도 밖 끌기: 화면이 스크롤된다. 지도는 아무것도 받지 않는다.
        map.actions.clear()
        compose.onNodeWithTag("above_map").performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f, durationMillis = 400) }
        settle()
        val scrolled = scroll.value
        assertTrue("지도 밖 끌기는 화면을 스크롤해야 한다", scrolled > 0)
        assertTrue("지도 밖 끌기가 지도에 가면 안 된다: ${map.actions}", map.actions.isEmpty())
        // 3. 지도 누르기: 지도가 누름(DOWN→UP)을 받고 화면은 그대로다.
        compose.onNodeWithTag("map").performTouchInput { click() }
        settle()
        // 테스트 주입 click()은 같은 자리 MOVE를 끼워 보낼 수 있다. 누름의 처음·끝과 취소 없음을 본다.
        assertEquals(MotionEvent.ACTION_DOWN, map.actions.first())
        assertEquals(MotionEvent.ACTION_UP, map.actions.last())
        assertFalse("지도 누르기가 취소되면 안 된다: ${map.actions}", MotionEvent.ACTION_CANCEL in map.actions)
        assertEquals(scrolled, scroll.value)
    }
}
