package com.sunseat.app.ui.result

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import com.sunseat.app.R
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.bodyByWords

const val RESULT_JOURNEY_NAMES_TAG = "result_journey_names"

/**
 * 결과 본문 맨 위의 출발·도착 전체 이름 줄(#283, DESIGN 5.1). 위 캡슐에서 이름이 잘렸을 때만 둔다.
 * 라벨("출발"/"도착", `bodyMedium` `onSurfaceVariant`) 오른쪽에 이름(`bodyMedium` `onSurface`)을 말줄임 없이 어절 사이에서 줄바꿈하고,
 * 이어지는 줄은 이름이 시작한 자리에 맞춘다(두 줄의 이름 시작점도 같다). 면·테두리 없이 본문과 함께 스크롤된다.
 * 낭독: 위 캡슐이 "출발 → 도착" 전체를 이미 읽으므로 이 줄은 TalkBack에서 숨긴다(같은 이름을 두 번 읽지 않는다).
 */
@Composable
internal fun JourneyNames(origin: String, destination: String, modifier: Modifier = Modifier) {
    val scheme = SunSeatTheme.scheme
    val label = MaterialTheme.typography.bodyMedium
    val name = MaterialTheme.typography.bodyMedium.bodyByWords()
    val hidden = Modifier.semantics { hideFromAccessibility() }
    Layout(
        contents = listOf(
            {
                Text(stringResource(R.string.input_origin), hidden, style = label, color = scheme.onSurfaceVariant)
                Text(stringResource(R.string.input_destination), hidden, style = label, color = scheme.onSurfaceVariant)
            },
            {
                WordText(origin, modifier = hidden, style = name, color = scheme.onSurface)
                WordText(destination, modifier = hidden, style = name, color = scheme.onSurface)
            },
        ),
        modifier = modifier.testTag(RESULT_JOURNEY_NAMES_TAG),
    ) { (labels, names), constraints ->
        val width = constraints.maxWidth
        val gap = Spacing.s.roundToPx()
        val rowGap = Spacing.xs.roundToPx()
        val labelPlaceables = labels.map { it.measure(Constraints()) }
        val labelWidth = labelPlaceables.maxOf { it.width }
        val nameWidth = (width - labelWidth - gap).coerceAtLeast(0)
        val namePlaceables = names.map { it.measure(Constraints(maxWidth = nameWidth)) }
        val rowHeights = labelPlaceables.indices.map { maxOf(labelPlaceables[it].height, namePlaceables[it].height) }
        val height = rowHeights.sum() + rowGap * (rowHeights.size - 1)
        layout(width, height) {
            var y = 0
            for (i in labelPlaceables.indices) {
                labelPlaceables[i].placeRelative(0, y)
                namePlaceables[i].placeRelative(labelWidth + gap, y)
                y += rowHeights[i] + rowGap
            }
        }
    }
}
