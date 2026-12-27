package com.sunseat.app.ui.candidates

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import com.sunseat.app.R
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.RecommendedExposure
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.ui.formatDuration
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.TransitLineColors
import com.sunseat.app.ui.theme.normalByWords
import java.time.Duration

/** 막대 라벨이 그려진 줄들(테스트 관측용, #286). 어절 대체 경로면 단어 결합 문자(U+2060)가 들어 있다. */
internal val RouteBarLabelLinesKey = SemanticsPropertyKey<List<String>>("RouteBarLabelLines")

/** Original boarding groups, with exact provided duration. Zero stays zero. */
internal data class RouteTimePart(val range: IntRange, val duration: Duration)
internal fun routeTimeParts(item: CandidateUi): List<RouteTimePart> = routeLegGroups(item).map { range ->
    RouteTimePart(range, range.fold(Duration.ZERO) { sum, index -> sum + item.chosen.route.legs[index].duration })
}
internal fun routeTimeFractions(item: CandidateUi): List<Float> {
    val seconds = routeTimeParts(item).map { (it.duration.seconds.toDouble() + it.duration.nano / 1_000_000_000.0).coerceAtLeast(0.0) }
    val total = seconds.sum()
    return seconds.map { if (total > 0) (it / total).toFloat() else 0f }
}

internal data class SunBandCell(val start: Float, val end: Float, val exposure: RecommendedExposure)

/** Each cell is relative to its original boarding's time-bar column, not the API total/remainder. */
internal fun routeSunCells(item: CandidateUi): List<List<SunBandCell>> {
    val result = item.chosen.cachedResult
    var offset = Duration.ZERO
    return routeTimeParts(item).map { part ->
        val partStart = offset
        offset += part.duration
        if (result == null || part.duration.isZero) emptyList() else {
            fun position(time: java.time.Instant): Float =
                (Duration.between(result.departure + partStart, time).toNanos().toDouble() / part.duration.toNanos()).toFloat().coerceIn(0f, 1f)
            val cells = result.recommendedIntervals.filter { it.legIndex in part.range }.map {
                SunBandCell(position(it.start), position(it.end), it.exposure)
            }.filter { it.end > it.start }
            buildList {
                cells.forEach { cell ->
                    val previous = lastOrNull()
                    if (previous != null && previous.exposure == cell.exposure && previous.end == cell.start)
                        set(lastIndex, previous.copy(end = cell.end))
                    else add(cell)
                }
            }
        }
    }
}

@Composable
private fun modeLabel(mode: Mode, taxi: Boolean): String = stringResource(when (mode) {
    Mode.WALK -> R.string.common_walk
    Mode.BUS -> R.string.common_bus
    Mode.SUBWAY -> R.string.common_subway
    Mode.CAR -> if (taxi) R.string.common_taxi else R.string.common_car
})
@Composable
private fun partDuration(duration: Duration): String =
    if (!duration.isZero && duration < Duration.ofMinutes(1)) stringResource(R.string.candidates_under_minute)
    else formatDuration(duration, zeroOk = true)

/** 이음 공백(U+00A0): 이 자리에서는 줄을 바꾸지 않는다. */
private const val NBSP = '\u00A0'

/**
 * 막대 라벨의 구간 이름(#286, DESIGN 6.2). 버스·지하철은 노선 이름을 쓰고, 여러 노선이면 지도 이름표처럼 첫 노선만 적어 "402 외 1"로 줄인다
 * ([more]는 `map_line_more` 꼴, "외 1" 부분은 이음 공백으로 붙인다). 노선 이름이 없을 때만 수단 이름([modeName], "버스"·"지하철")이다.
 * 도보·자가용·택시는 수단 이름이다. 버스는 모두 같은 색(2.5)이라 이 글자가 구간을 구분한다.
 */
internal fun barPartName(mode: Mode, lineName: String?, modeName: String, more: (first: String, rest: Int) -> String): String {
    if (mode != Mode.BUS && mode != Mode.SUBWAY) return modeName
    val lines = lineName.orEmpty().split(" / ").map { it.trim() }.filter { it.isNotEmpty() }
    return when (lines.size) {
        0 -> modeName
        1 -> lines.single()
        else -> lines.first() + more(lines.first(), lines.size - 1).removePrefix(lines.first()).replace(' ', NBSP)
    }
}

/**
 * 막대 라벨 한 줄(#286): 구간마다 "이름 시간"을 " · "로 잇는다. 이름 뒤 시간("402 외 1 12분", "도보 1분 미만")과 구분점 앞은 이음 공백으로 붙여
 * 줄이 구간 사이(" · " 뒤)에서 바뀌게 한다. 노선 이름 안의 띄어쓰기는 그대로 둬 긴 이름은 어절 사이에서 꺾는다(4.4).
 */
internal fun barLabelLine(parts: List<Pair<String, String>>): String =
    parts.joinToString("$NBSP· ") { (name, duration) -> name + NBSP + duration.replace(' ', NBSP) }

@Composable
internal fun routeBoardingLabel(item: CandidateUi, index: Int, taxi: Boolean): String {
    val leg = item.chosen.route.legs[index]
    return listOf(modeLabel(leg.mode, taxi), item.chips.getOrNull(index)?.lineName.orEmpty()).filter { it.isNotBlank() }.joinToString(" ")
}

@Composable
internal fun partColor(item: CandidateUi, index: Int): Color = when (item.chosen.route.legs[index].mode) {
    Mode.WALK -> SunSeatTheme.route.walk
    Mode.SUBWAY -> TransitLineColors.of(item.chips.getOrNull(index)?.lineName.orEmpty()) ?: SunSeatTheme.route.transit
    else -> SunSeatTheme.route.transit
}

/** Eight dp graphic; labels wrap below and never live inside proportional segments. */
@Composable
fun RouteSegmentBar(item: CandidateUi, modifier: Modifier = Modifier, taxi: Boolean = false, showSunBand: Boolean = false) {
    val parts = routeTimeParts(item)
    val fractions = routeTimeFractions(item)
    val colors = parts.map { partColor(item, it.range.first) }
    val more = stringResource(R.string.map_line_more)
    val durations = parts.map { partDuration(it.duration) }
    // 낭독 라벨(바꾸지 않음): 버스는 수단 이름. 노선 번호 전체는 앞의 탑승 설명(routeDescription)이 이미 읽어 같은 번호를 두 번 읽지 않는다.
    val labels = parts.mapIndexed { i, part ->
        val index = part.range.first
        val mode = item.chosen.route.legs[index].mode
        val name = if (mode == Mode.SUBWAY) item.chips.getOrNull(index)?.lineName.orEmpty().ifBlank { modeLabel(mode, taxi) }
            else modeLabel(mode, taxi)
        "$name ${durations[i]}"
    }
    // 보이는 라벨(#286): 버스도 노선 번호("402 12분", 여럿이면 "402 외 1 12분"). 색만으로는 어느 버스인지 알 수 없다(DESIGN 2.5, 6.2).
    val visible = barLabelLine(parts.mapIndexed { i, part ->
        val index = part.range.first
        val mode = item.chosen.route.legs[index].mode
        barPartName(mode, item.chips.getOrNull(index)?.lineName, modeLabel(mode, taxi)) { first, rest -> String.format(more, first, rest) } to durations[i]
    })
    val descriptions = parts.map { part ->
        // Keep boarding identity distinct from the short, duration-focused visual label.
        val index = part.range.first
        if (item.chosen.route.legs[index].mode == Mode.WALK) labels[parts.indexOf(part)]
        else routeDescription(item, index, taxi)
    }
    val description = descriptions.joinToString(" → ")
    val scheme = SunSeatTheme.scheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Canvas(Modifier.fillMaxWidth().height(Sizes.routeBar).testTag("route_bar_${item.id}")
            .clearAndSetSemantics { contentDescription = description + "; " + labels.joinToString(" · ") }) {
            val gap = Sizes.routeBarGap.toPx()
            val positive = fractions.count { it > 0 }
            val available = (size.width - gap * (positive - 1).coerceAtLeast(0)).coerceAtLeast(0f)
            var x = 0f
            parts.forEachIndexed { i, part ->
                if (fractions[i] <= 0f) return@forEachIndexed
                val width = available * fractions[i]
                val color = colors[i]
                drawRect(color, Offset(x, 0f), Size(width, size.height))
                if (item.chosen.route.legs[part.range.first].mode == Mode.WALK) {
                    // Clip hatch strokes to this segment; even a short walk keeps its own face.
                    drawContext.canvas.save()
                    drawContext.canvas.clipRect(x, 0f, x + width, size.height)
                    var hatch = x - size.height
                    while (hatch < x + width) {
                        drawLine(scheme.surface, Offset(hatch, size.height), Offset(hatch + size.height, 0f), Sizes.hairline.toPx())
                        hatch += Spacing.xs.toPx()
                    }
                    drawContext.canvas.restore()
                }
                val contrast = (maxOf(color.luminance(), scheme.surface.luminance()) + .05f) /
                    (minOf(color.luminance(), scheme.surface.luminance()) + .05f)
                if (contrast < 3f) drawRect(scheme.outline, Offset(x, 0f), Size(width, size.height), style = Stroke(Sizes.hairline.toPx()))
                x += width + gap
            }
        }
        if (showSunBand) RouteSunBand(item, fractions)
        // 낭독은 위 막대 노드가 맡는다. 어절 규칙(WordText)으로 그려 "2호선 / 20분"·"40 / 2"처럼 음절에서 꺾이지 않는다(DESIGN 4.4).
        var lines by remember(visible) { mutableStateOf(emptyList<String>()) }
        Box(Modifier.testTag("route_bar_label_${item.id}").clearAndSetSemantics { this[RouteBarLabelLinesKey] = lines }) {
            WordText(visible, MaterialTheme.typography.labelMedium.normalByWords(), color = scheme.onSurfaceVariant, onTextLayout = { layout ->
                val text = layout.layoutInput.text.text
                lines = (0 until layout.lineCount).map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
            })
        }
    }
}

/** Decorative duplicate of the row's exposure summary; excluded sections remain genuinely empty. */
@Composable
private fun RouteSunBand(item: CandidateUi, fractions: List<Float>) {
    val parts = remember(item.chosen.cachedResult, item.chosen.route) { routeSunCells(item) }
    val colors = SunSeatTheme.colors
    val noSun = SunSeatTheme.scheme.surfaceContainerHighest
    Canvas(Modifier.fillMaxWidth().height(Sizes.sunBand).testTag("candidate_sun_band_${item.id}").clearAndSetSemantics { }) {
        val gap = Sizes.routeBarGap.toPx()
        val available = (size.width - gap * (fractions.count { it > 0 } - 1).coerceAtLeast(0)).coerceAtLeast(0f)
        var x = 0f
        parts.forEachIndexed { index, cells ->
            if (fractions[index] <= 0f) return@forEachIndexed
            val width = available * fractions[index]
            cells.forEachIndexed { cellIndex, cell ->
                // Inset separators without changing the shared time coordinate system.
                val left = x + width * cell.start + if (cellIndex > 0) gap / 2 else 0f
                val right = x + width * cell.end - if (cellIndex < cells.lastIndex) gap / 2 else 0f
                if (right > left) {
                    val color = when (cell.exposure) {
                        RecommendedExposure.SUN -> colors.sun
                        RecommendedExposure.SHADE -> colors.shade
                        RecommendedExposure.NO_SUN -> noSun
                    }
                    drawRect(color, Offset(left, 0f), Size(right - left, size.height))
                    if (cell.exposure == RecommendedExposure.SUN) {
                        drawContext.canvas.save()
                        drawContext.canvas.clipRect(left, 0f, right, size.height)
                        var hatch = left - size.height
                        while (hatch < right) {
                            drawLine(colors.onSun.copy(alpha = .35f), Offset(hatch, size.height), Offset(hatch + size.height, 0f), Sizes.hairline.toPx())
                            hatch += Spacing.xs.toPx()
                        }
                        drawContext.canvas.restore()
                    }
                }
            }
            x += width + gap
        }
    }
}

@Composable
private fun routeDescription(item: CandidateUi, index: Int, taxi: Boolean) = routeBoardingLabel(item, index, taxi)

/** Fold only known estimated intervals from the same original boarding, never a transfer. */
internal fun routeLegGroups(item: CandidateUi): List<IntRange> {
    val legs = item.chosen.route.legs
    return buildList {
        var first = 0
        while (first < legs.size) {
            val leg = legs[first]
            var last = first
            while (last + 1 < legs.size && leg.mode == Mode.SUBWAY && leg.transitStepIndex != null &&
                legs[last].estimatedStationTiming && legs[last + 1].estimatedStationTiming &&
                legs[last + 1].transitStepIndex == leg.transitStepIndex && legs[last + 1].mode == leg.mode &&
                item.chips.getOrNull(last + 1)?.lineName == item.chips.getOrNull(first)?.lineName &&
                legs[last].endName.isNotBlank() && legs[last].endName == legs[last + 1].startName) last++
            add(first..last)
            first = last + 1
        }
    }
}


/** One node per original boarding, connected through walks, and one final alighting node. */
@Composable
internal fun RouteLegSummary(item: CandidateUi, taxi: Boolean) {
    val legs = item.chosen.route.legs
    val groups = routeLegGroups(item)
    val rides = groups.filter { legs[it.first].mode != Mode.WALK }
    Column(Modifier.testTag("route_timeline_${item.id}")) {
        groups.forEach { range ->
            val leg = legs[range.first]
            val walk = leg.mode == Mode.WALK
            val label = if (walk) "${modeLabel(leg.mode, taxi)} ${partDuration(range.fold(Duration.ZERO) { sum, i -> sum + legs[i].duration })}"
                else routeBoardingLabel(item, range.first, taxi)
            val board = leg.startName.ifBlank { if (range == rides.firstOrNull()) item.boardAt else "" }
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) { }, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                TimelineRail(partColor(item, range.first), walk, terminal = false, Modifier.fillMaxHeight())
                Column(Modifier.weight(1f).padding(bottom = Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    Text(label, style = if (walk) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall)
                    if (!walk && board.isNotBlank()) Text(stringResource(R.string.candidates_board, board), style = MaterialTheme.typography.bodyMedium, color = SunSeatTheme.scheme.onSurfaceVariant)
                    // Keep known transfer alighting stops; never invent missing names.
                    val end = legs[range.last].endName
                    if (!walk && range != rides.lastOrNull() && end.isNotBlank())
                        Text(stringResource(R.string.candidates_alight, end), style = MaterialTheme.typography.bodySmall, color = SunSeatTheme.scheme.onSurfaceVariant)
                }
            }
        }
        rides.lastOrNull()?.let { last ->
            val end = legs[last.last].endName.ifBlank { item.alightAt }
            if (end.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                TimelineRail(partColor(item, last.first), false, true, Modifier.height(Sizes.timelineNode))
                Text(stringResource(R.string.candidates_alight, end), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun TimelineRail(color: Color, walk: Boolean, terminal: Boolean, modifier: Modifier = Modifier) {
    val scheme = SunSeatTheme.scheme
    val background = SunSeatTheme.route.selectionContainer
    val contrast = (maxOf(color.luminance(), background.luminance()) + .05f) /
        (minOf(color.luminance(), background.luminance()) + .05f)
    Canvas(modifier.width(Sizes.timelineNode).clearAndSetSemantics { }) {
        val center = size.width / 2
        val pattern = if (walk) PathEffect.dashPathEffect(floatArrayOf(Spacing.xs.toPx(), Spacing.xs.toPx())) else null
        if (!terminal) {
            if (contrast < 3f) drawLine(scheme.outline, Offset(center, 0f), Offset(center, size.height),
                (Sizes.timelineConnector + Sizes.hairline * 2).toPx(), pathEffect = pattern)
            drawLine(color, Offset(center, 0f), Offset(center, size.height), Sizes.timelineConnector.toPx(), pathEffect = pattern)
        }
        if (!walk) {
            if (contrast < 3f) drawCircle(scheme.outline, radius = size.width / 2, center = Offset(center, size.width / 2))
            drawCircle(color, radius = size.width / 2 - if (contrast < 3f) Sizes.hairline.toPx() else 0f,
                center = Offset(center, size.width / 2))
        }
    }
}
