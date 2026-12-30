package com.sunseat.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import com.sunseat.app.ui.icons.SunSeatIcons
import com.sunseat.app.ui.theme.CapsuleShape
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.ellipsizedByWords

enum class Exposure { Sun, Shade }

/**
 * 햇빛·그늘 시간 알약. 색과 함께 아이콘·글자로 구분한다. [showIcon]이 false면 글자만 둔다(폭이 좁은 해 방향 도식, #243).
 * [byWords]면 한 줄에 안 들어갈 때 띄어쓰기 사이에서만 줄을 바꾼다("그늘 23 / 분"이 아니라 "그늘 / 23분").
 * 후보 카드(#325)와 자리 결과의 결론 카드·구간별 추천의 햇빛 시간(#342)이 켠다. docs/DESIGN.md 4.4
 */
@Composable
fun ExposurePill(
    exposure: Exposure,
    text: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showIcon: Boolean = true,
    byWords: Boolean = false,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val c = SunSeatTheme.colors
    val (bg, fg) = when (exposure) {
        Exposure.Sun -> c.sunContainer to c.onSunContainer
        Exposure.Shade -> c.shadeContainer to c.onShadeContainer
    }
    Row(
        modifier = modifier
            .then(if (compact) Modifier.heightIn(min = Sizes.compactPillHeight) else Modifier)
            .background(bg, CapsuleShape)
            .padding(horizontal = pillHorizontalPadding(compact), vertical = if (compact) Spacing.xs else Sizes.pillVertical),
        horizontalArrangement = Arrangement.spacedBy(Sizes.pillGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) Icon(
            imageVector = if (exposure == Exposure.Sun) SunSeatIcons.Sun else SunSeatIcons.Shade,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(Sizes.iconSmall),
        )
        if (byWords) WordText(text, style = MaterialTheme.typography.labelMedium.ellipsizedByWords(), color = fg, onTextLayout = onTextLayout)
        else Text(text, style = MaterialTheme.typography.labelMedium, color = fg, onTextLayout = onTextLayout)
    }
}

private fun pillHorizontalPadding(compact: Boolean): Dp = if (compact) Spacing.s else Spacing.m

/** 알약에서 글자 외 폭(아이콘 + 간격 + 좌우 여백). 그리는 값과 같은 출처를 쓴다(해 방향 도식의 아이콘 빼기 판단, #243). */
internal fun exposurePillIconChrome(compact: Boolean = false): Dp = Sizes.iconSmall + Sizes.pillGap + exposurePillTextChrome(compact)

/** 아이콘을 뺀 알약에서 글자 외 폭(좌우 여백). 해 방향 도식이 라벨을 옆에 둘지 아래로 옮길지 판단할 때 쓴다(#252). */
internal fun exposurePillTextChrome(compact: Boolean = false): Dp = pillHorizontalPadding(compact) * 2
