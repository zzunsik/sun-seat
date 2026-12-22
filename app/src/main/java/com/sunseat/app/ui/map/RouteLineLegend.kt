package com.sunseat.app.ui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.sunseat.app.R
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Route
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.TransitLineColors
import com.sunseat.app.ui.theme.normalByWords

/** 범례 줄의 한 탑승: 노선 이름(글자)과 그 구간의 경로 색(#286). */
@Immutable
internal data class LineLegendEntry(val name: String, val color: Color)

/** 범례 줄이 보이는 노선 이름들(테스트 관측용, #286). 낭독 여부와 관계없이 둔다. */
internal val LineLegendNamesKey = SemanticsPropertyKey<List<String>>("LineLegendNames")

/** 범례 항목 한 줄의 테스트 태그. */
internal fun lineLegendEntryTag(index: Int) = "line_legend_entry_$index"

/**
 * 범례 줄의 노선 이름(#286). 지하철은 노선 이름(없으면 "지하철"), 버스는 "버스"와 번호(없으면 "버스")를 쓴다.
 * 여러 노선은 모두 적는다("버스 402 / 405"). 줄이는 꼴("402 외 1")은 막대 라벨·지도 이름표가 쓰고, 범례는 줄이지 않는다.
 * 후보 미리보기의 노선 조합 글("버스 140 → 2호선", DESIGN 16.2)과 같은 꼴이다.
 */
internal fun legendLineName(mode: Mode, lineName: String?, modeName: String): String {
    val name = lineName?.trim().orEmpty()
    return if (mode == Mode.SUBWAY) name.ifBlank { modeName } else listOf(modeName, name).filter { it.isNotBlank() }.joinToString(" ")
}

/** 범례 점의 색: 지도 선과 같은 규칙(한 노선으로 확정되는 지하철만 공식 색, 그 밖은 [transit]). 지도 밖 UI라 화면 모드 값을 쓴다(DESIGN 2.5). */
internal fun legendLineColor(mode: Mode, lineName: String?, transit: Color): Color {
    if (mode != Mode.SUBWAY || lineName.isNullOrBlank()) return transit
    return lineName.split(" / ").map { TransitLineColors.of(it.trim()) }.distinct().singleOrNull() ?: transit
}

/** 선택 경로의 탑승마다 범례 항목 하나(지도 이름표와 같은 탑승 묶음, [RouteLinePolicy.rideSteps]). 탑승이 없으면(도보만·자가용) 빈 목록. */
@Composable
internal fun routeLineLegend(route: Route?): List<LineLegendEntry> {
    val steps = route?.let { RouteLinePolicy.rideSteps(it) }.orEmpty().filter { it.kind != StopKind.ALIGHT }
    if (steps.isEmpty()) return emptyList()
    val bus = stringResource(R.string.common_bus)
    val subway = stringResource(R.string.common_subway)
    val transit = SunSeatTheme.route.transit
    return steps.map { step ->
        LineLegendEntry(legendLineName(step.mode, step.line, if (step.mode == Mode.SUBWAY) subway else bus), legendLineColor(step.mode, step.line, transit))
    }
}

/** 점이 놓인 면 [background] 대비 3:1 미만이라 `outline` 테두리가 필요한지(WCAG 대비, DESIGN 2.2 글자가 아닌 요소). */
internal fun legendDotNeedsOutline(color: Color, background: Color): Boolean =
    (maxOf(color.luminance(), background.luminance()) + .05f) / (minOf(color.luminance(), background.luminance()) + .05f) < 3f

/**
 * 지도 경로선 색과 노선 이름을 잇는 범례 줄(#286, DESIGN 11.1 안 A): "● 버스 402 → ● 2호선". 지도 위가 아니라 지도 아래·정보 영역에 늘 둔다
 * (지도 위에 뜬 범례 상자는 출발 표식을 가려 #100에서 없앴다). 점은 연결 타임라인의 정류장 점과 같은 크기(`Sizes.timelineNode`)이고,
 * 놓인 면 [background] 대비 3:1 미만이면 `outline` 1dp 테두리를 두른다(DESIGN 2.5·6.2). 색만으로 구분하지 않도록 항목마다 노선 이름 글자가 있다.
 * 넘치면 항목 단위로 다음 줄로 흐르고(앞 항목에서 이어지는 "→"는 다음 항목 앞에 붙는다), 긴 이름은 어절 사이에서 꺾는다(4.4).
 *
 * 낭독: [spoken]이 있으면 줄 전체를 그 글로 한 번 읽고, 없으면 읽지 않는다(지도 경로 요약이 같은 노선을 이미 읽는 곳). 항목 글은 낭독에서 숨긴다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RouteLineLegend(entries: List<LineLegendEntry>, background: Color, modifier: Modifier = Modifier, spoken: String? = null) {
    val scheme = SunSeatTheme.scheme
    val style = MaterialTheme.typography.bodyMedium
    val words = style.normalByWords()
    val hidden = Modifier.semantics { hideFromAccessibility() }
    val names = entries.map { it.name }
    // 점은 첫 줄 가운데에 둔다(이름이 여러 줄이어도 첫 줄과 나란하다).
    val dotTop = with(LocalDensity.current) { ((style.lineHeight.toDp() - Sizes.timelineNode) / 2).coerceAtLeast(0.dp) }
    FlowRow(
        modifier.semantics {
            this[LineLegendNamesKey] = names
            if (spoken != null) text = AnnotatedString(spoken) else hideFromAccessibility()
        },
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        entries.forEachIndexed { index, entry ->
            Row(Modifier.testTag(lineLegendEntryTag(index)), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                if (index > 0) Text("→", hidden, style = style, color = scheme.onSurfaceVariant)
                LineDot(entry.color, background, Modifier.padding(top = dotTop))
                WordText(entry.name, words, hidden, color = scheme.onSurface)
            }
        }
    }
}

/** 노선 색 점. 놓인 면 대비 3:1 미만이면 `outline` 테두리(Sizes.hairline)를 두른다. */
@Composable
private fun LineDot(color: Color, background: Color, modifier: Modifier = Modifier) {
    val outline = SunSeatTheme.scheme.outline
    val ring = legendDotNeedsOutline(color, background)
    Canvas(modifier.size(Sizes.timelineNode).clearAndSetSemantics { }) {
        val radius = size.minDimension / 2
        if (ring) drawCircle(outline, radius = radius, center = Offset(size.width / 2, size.height / 2))
        drawCircle(color, radius = radius - if (ring) Sizes.hairline.toPx() else 0f, center = Offset(size.width / 2, size.height / 2))
    }
}
