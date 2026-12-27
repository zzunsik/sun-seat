package com.sunseat.app.ui.map

import android.content.Context
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * 네이티브 지도 뷰를 담는 틀(#227). 지도 위에서 시작한 터치는 손을 뗄 때까지 지도가 갖는다.
 *
 * Compose `AndroidView`는 뷰에 터치를 Final 단계에서 넘기므로, 부모 `verticalScroll`이 Main 단계에서 끌기를 먼저 가져가고
 * 지도에는 취소만 간다(자리 결과 화면의 지도를 끌면 화면이 스크롤됐다). 누를 때 `requestDisallowInterceptTouchEvent(true)`를
 * 부르면 Compose가 이후 이동을 Initial 단계에서 지도에 넘기고 소비해 부모 스크롤이 가로채지 않는다. 이 요청은 손을 모두 떼면 풀린다.
 * 지도 밖에서 시작한 끌기는 그대로 화면 스크롤이 된다.
 */
internal class MapGestureHost(context: Context) : FrameLayout(context) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
        return super.dispatchTouchEvent(event)
    }
}
