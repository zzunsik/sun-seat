package com.sunseat.app.ui.components

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme

/**
 * 높이를 넘으면 스크롤되는 대화상자 본문(#349, docs/DESIGN.md 4.4·4.5). 안내·바뀐 점·저장 알림·새 버전이 함께 쓴다.
 * - 넘칠 때만 아래 경계에 "더 있음" 구분선([ScrollEdgeCue])을 두고, 끝까지 내리면 없앤다.
 * - 넘칠 때만 키보드 포커스를 받아 방향키·Page Up·Page Down·Home·End로 내린다. 끝에서 아래 방향키를 누르면 포커스가 버튼으로 넘어간다.
 * - 다 들어가면 모양과 포커스 순서는 스크롤 없는 본문과 같다.
 */
@Composable
fun DialogBody(
    scrollTag: String,
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    // 재기 전에는 maxValue가 Int.MAX_VALUE다. 첫 프레임에 표시가 깜빡이지 않게 넘치지 않는 것으로 본다.
    val overflows by remember(scroll) { derivedStateOf { scroll.maxValue in 1 until Int.MAX_VALUE } }
    val inputMode = LocalInputModeManager.current
    val step = with(LocalDensity.current) { Spacing.touch.toPx() }
    val interactions = remember { MutableInteractionSource() }
    var focus by remember { mutableStateOf<FocusInteraction.Focus?>(null) }
    Box(
        modifier
            .onFocusChanged { state ->
                if (state.isFocused && focus == null) focus = FocusInteraction.Focus().also { interactions.tryEmit(it) }
                else if (!state.isFocused) focus = focus?.let { interactions.tryEmit(FocusInteraction.Unfocus(it)); null }
            }
            .onKeyEvent { event -> overflows && scroll.scrollBy(event, step, arrows = focus != null) }
            // 버튼처럼 키보드 모드에서만 포커스를 받는다. focusable()은 TalkBack이 본문을 한 덩어리로 읽게 하므로 쓰지 않는다.
            .focusProperties { canFocus = overflows && inputMode.inputMode != InputMode.Touch }
            .focusTarget()
            .indication(interactions, LocalIndication.current),
    ) {
        Column(Modifier.testTag(scrollTag).verticalScroll(scroll), verticalArrangement = verticalArrangement, content = content)
        // 구분선이 본문 폭을 넓히지 않도록 본문 크기에 맞춘 상자 안에 둔다. 옅은 면을 쓰는 대화상자에서 outlineVariant는 보이지 않아(대비 1.08) outline을 쓴다.
        if (overflows) Box(Modifier.matchParentSize(), contentAlignment = Alignment.BottomCenter) { ScrollEdgeCue(scroll, scrollTag, color = SunSeatTheme.scheme.outline) }
    }
}

/**
 * 키로 민다. 방향키는 더 갈 곳이 없으면 false를 돌려주어 포커스가 버튼으로 옮겨 가게 한다. 본문 안 버튼에 포커스가 있으면 방향키는
 * 포커스 이동에 남긴다([arrows]). 나머지 키는 끝에서도 본문에 머문다(Page Up·Page Down은 그냥 두면 포커스를 옮긴다).
 */
private fun ScrollState.scrollBy(event: KeyEvent, step: Float, arrows: Boolean): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    // 앞뒤 글이 이어지도록 한 화면에서 한 걸음을 남긴다.
    val page = (viewportSize - step).coerceAtLeast(step)
    when (event.key) {
        Key.DirectionDown -> return arrows && dispatchRawDelta(step) != 0f
        Key.DirectionUp -> return arrows && dispatchRawDelta(-step) != 0f
        Key.PageDown -> dispatchRawDelta(page)
        Key.PageUp -> dispatchRawDelta(-page)
        Key.MoveHome -> dispatchRawDelta(-value.toFloat())
        Key.MoveEnd -> dispatchRawDelta((maxValue - value).toFloat())
        else -> return false
    }
    return true
}
