package com.sunseat.app.ui.components

import androidx.compose.ui.res.stringResource
import com.sunseat.app.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.border
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.sunseat.app.domain.*
import com.sunseat.app.ui.icons.SunSeatIcons
import com.sunseat.app.ui.theme.CapsuleShape
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import kotlin.math.cos
import kotlin.math.sin

/**
 * 테스트가 도식 글자(좌우 이름·노출 알약·추천 라벨)의 줄바꿈 결과를 받는 곳. 도식은 낭독을 한 문장으로 바꾸므로(`clearAndSetSemantics`)
 * 이 글자들은 의미 트리에 없다(#243). 앱에서는 null이다.
 */
internal val LocalDiagramTextLayout = staticCompositionLocalOf<((TextLayoutResult) -> Unit)?> { null }

/** 해가 주로 있는 곳. */
enum class DiagramSun { LEFT, RIGHT, AHEAD }

/**
 * 위에서 내려다본 차량과 해 위치. 진행 방향은 항상 위쪽이다.
 * 해가 드는 쪽 좌석은 해 색, 반대쪽은 그늘 색으로 칠하고 양옆에 글자 라벨을 둔다.
 * [recommended] 쪽 좌석에는 체크 테두리와 "추천" 라벨을 겹친다(색 외 표시).
 * [car]면 운전석·조수석·뒷좌석 2개로 그린다(운전석은 추천 대상 아님).
 */
@Composable
fun SeatSunDiagram(
    sun: DiagramSun,
    modifier: Modifier = Modifier,
    recommended: Side? = null,
    car: Boolean = false,
    /**
     * 좌석 기준으로 해를 받는지(지하철은 반대쪽 좌석도 정면으로 받을 수 있다).
     * null이면 해가 드는 창 쪽만 해를 받는 것으로 칠한다.
     */
    seatSun: Pair<Boolean, Boolean>? = null,
    sunVisible: Boolean = true,
    bus: Boolean = false,
    spot: SeatSpot? = null,
) {
    val states = if (!sunVisible) SideState.SHADE to SideState.SHADE else seatSun?.let { (l, r) -> (if (l) SideState.SUN else SideState.SHADE) to (if (r) SideState.SUN else SideState.SHADE) }
        ?.takeIf { sun != DiagramSun.AHEAD }
        ?: (sun.state(Side.LEFT) to sun.state(Side.RIGHT))
    val baseDesc = if (!sunVisible) stringResource(R.string.diagram_no_sun) else when (sun) {
        DiagramSun.LEFT -> stringResource(R.string.diagram_left)
        DiagramSun.RIGHT -> stringResource(R.string.diagram_right)
        DiagramSun.AHEAD -> stringResource(R.string.diagram_ahead)
    } + (recommended?.let { if (it == Side.LEFT) stringResource(R.string.diagram_recommend_left) else stringResource(R.string.diagram_recommend_right) } ?: "")
    val desc = baseDesc + (if (bus) stringResource(R.string.seat_diagram_bus) else "") +
        (spot?.let { stringResource(R.string.seat_diagram_spot, stringResource(if (it.side == Side.LEFT) R.string.common_left else R.string.common_right), stringResource(when (it.zone) { SeatZone.FRONT_MIDDLE -> R.string.seat_front_middle; SeatZone.MIDDLE_REAR -> R.string.seat_middle_rear; else -> R.string.common_recommend })) } ?: "")
    val sunLabel = stringResource(R.string.common_sun)
    val shadeLabel = stringResource(R.string.common_shade)
    val similarLabel = stringResource(R.string.common_similar)
    val recommendLabel = stringResource(R.string.common_recommend)
    val leftName = stringResource(R.string.common_left)
    val rightName = stringResource(R.string.common_right)
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium
    val nameStyle = MaterialTheme.typography.titleMedium
    val density = LocalDensity.current
    // 측정은 Row 바깥에서 한다: Row는 높이를 내용에 맞추려고 intrinsic을 묻는데, BoxWithConstraints는 intrinsic을 지원하지 않는다.
    BoxWithConstraints(modifier.fillMaxWidth()) {
        fun width(text: String, style: TextStyle) = with(density) { measurer.measure(text, style, softWrap = false).size.width.toDp() }
        // 측정 폭(px → dp)과 weight 분배의 반올림 오차로 딱 맞는 폭에서 다시 꺾이지 않도록 1dp 여유를 둔다.
        fun fitsIn(column: Dp, text: String, extra: Dp, style: TextStyle = labelStyle) = width(text, style) + extra <= column - 1.dp
        val sideColumn = (maxWidth - Sizes.vehicleWidth - Spacing.m * 2) / 2
        // 옆 라벨은 한 어절이라 한 줄로 둔다. 아이콘을 빼도(가장 좁은 꼴) 차량 옆 칸에 하나라도 안 들어가면 라벨을 도식 아래로 옮긴다(#252).
        fun stateFits(state: SideState) = when (state) {
            SideState.SUN -> fitsIn(sideColumn, sunLabel, exposurePillTextChrome())
            SideState.SHADE -> fitsIn(sideColumn, shadeLabel, exposurePillTextChrome())
            SideState.SIMILAR -> fitsIn(sideColumn, similarLabel, 0.dp)
        }
        val stacked = !(fitsIn(sideColumn, leftName, 0.dp, nameStyle) && fitsIn(sideColumn, rightName, 0.dp, nameStyle) &&
            stateFits(states.first) && stateFits(states.second) &&
            (recommended == null || fitsIn(sideColumn, recommendLabel, RecommendPaddingH * 2)))
        // 아래 두 칸은 320dp에서 약 120dp라 글자 2배(Android 최대)에서도 라벨 한 어절이 들어간다. 그보다 좁은 칸은 더 옮길 곳이 없어
        // 어절 안에서라도 줄을 바꿔 잘리지 않게 둔다(DESIGN 4.4).
        val column = if (stacked) (maxWidth - StackedColumnGap) / 2 else sideColumn
        val sunIcon = fitsIn(column, sunLabel, exposurePillIconChrome())
        val shadeIcon = fitsIn(column, shadeLabel, exposurePillIconChrome())
        // 한 도식 안에서 아이콘 규칙이 섞이지 않게, 알약 아이콘이 하나라도 빠지면 추천 체크도 뺀다.
        val icons = LabelIcons(
            sun = sunIcon,
            shade = shadeIcon,
            recommend = sunIcon && shadeIcon && fitsIn(column, recommendLabel, RecommendIconChrome),
        )
        val semantics = Modifier.clearAndSetSemantics { contentDescription = desc }
        if (stacked) {
            // 좁은 화면·큰 글자: 차량을 가운데 두고 좌우 라벨을 그 아래 두 칸에 둔다. 칸은 차량 가운데 선을 기준으로 나뉘고
            // 라벨은 차량 쪽(왼쪽 칸은 오른쪽 끝, 오른쪽 칸은 왼쪽 끝)에 붙여 어느 쪽 좌석인지 이어 읽게 한다(DESIGN 4.4 재배치).
            Column(
                Modifier.fillMaxWidth().then(semantics),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                Vehicle(sun, states, recommended, car, Modifier.width(Sizes.vehicleWidth).height(Sizes.diagramHeight), sunVisible, bus, spot)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(StackedColumnGap)) {
                    SideLabel(leftName, states.first, recommended == Side.LEFT, alignEnd = true, icons, modifier = Modifier.weight(1f))
                    SideLabel(rightName, states.second, recommended == Side.RIGHT, alignEnd = false, icons, modifier = Modifier.weight(1f))
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    // 큰 글자에서 옆 라벨이 148dp를 넘으면 도식이 내용 높이만큼 늘어난다(DESIGN 4.4 재배치, #243). 그 전에는 추천 라벨이 눌려 잘렸다.
                    .heightIn(min = Sizes.diagramHeight)
                    .height(IntrinsicSize.Min)
                    .then(semantics),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.m),
            ) {
                SideLabel(leftName, states.first, recommended == Side.LEFT, alignEnd = true, icons, modifier = Modifier.weight(1f))
                Vehicle(sun, states, recommended, car, Modifier.width(Sizes.vehicleWidth).fillMaxHeight(), sunVisible, bus, spot)
                SideLabel(rightName, states.second, recommended == Side.RIGHT, alignEnd = false, icons, modifier = Modifier.weight(1f))
            }
        }
    }
}

/**
 * 도식 옆 라벨(노출 알약·추천)에 아이콘을 둘지. 라벨은 단어 중간에서 꺾지 않는다(DESIGN 4.4, #243):
 * 글자(`labelMedium` 한 줄)와 아이콘·여백이 옆 칸 폭에 함께 들어가지 않으면(320dp·1.5배) 아이콘을 빼고 글자만 둔다.
 * 해·그늘은 알약 위 큰 아이콘과 알약 색·글자로, 추천은 테두리 캡슐과 글자·좌석 테두리로 여전히 구분된다.
 */
private class LabelIcons(val sun: Boolean, val shade: Boolean, val recommend: Boolean)

/** 라벨을 도식 아래로 옮겼을 때 좌우 칸 사이. 칸 안 세로 간격(`Spacing.s`)보다 넓혀 "왼쪽 오른쪽"이 한 줄 글처럼 이어 읽히지 않게 한다(#252 디자인 리뷰). */
private val StackedColumnGap = Spacing.l

/** 추천 라벨 좌우 여백. */
private val RecommendPaddingH = Spacing.s
/** 추천 라벨에서 글자 외 폭: 체크 아이콘 + 간격 + 좌우 여백(그리는 값과 같은 상수). */
private val RecommendIconChrome = Sizes.iconSmall + Spacing.xs + RecommendPaddingH * 2

private enum class SideState { SUN, SHADE, SIMILAR }

private fun DiagramSun.state(side: Side): SideState = when (this) {
    DiagramSun.AHEAD -> SideState.SIMILAR
    DiagramSun.LEFT -> if (side == Side.LEFT) SideState.SUN else SideState.SHADE
    DiagramSun.RIGHT -> if (side == Side.RIGHT) SideState.SUN else SideState.SHADE
}

@Composable
private fun SideLabel(side: String, state: SideState, recommended: Boolean, alignEnd: Boolean, icons: LabelIcons, modifier: Modifier = Modifier) {
    val c = SunSeatTheme.colors
    val scheme = SunSeatTheme.scheme
    val probe = LocalDiagramTextLayout.current
    val onTextLayout: (TextLayoutResult) -> Unit = { probe?.invoke(it) }
    Column(
        modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        when (state) {
            SideState.SUN -> Icon(SunSeatIcons.Sun, contentDescription = null, tint = c.sun, modifier = Modifier.size(Sizes.iconLarge))
            SideState.SHADE -> Icon(SunSeatIcons.Shade, contentDescription = null, tint = c.shade, modifier = Modifier.size(Sizes.iconLarge))
            SideState.SIMILAR -> Unit
        }
        Text(side, style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, onTextLayout = onTextLayout)
        when (state) {
            SideState.SUN -> ExposurePill(Exposure.Sun, stringResource(R.string.common_sun), showIcon = icons.sun, onTextLayout = onTextLayout)
            SideState.SHADE -> ExposurePill(Exposure.Shade, stringResource(R.string.common_shade), showIcon = icons.shade, onTextLayout = onTextLayout)
            SideState.SIMILAR -> Text(stringResource(R.string.common_similar), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, onTextLayout = onTextLayout)
        }
        if (recommended) {
            Row(
                Modifier
                    .border(Sizes.hairline * 2, scheme.onSurface, CapsuleShape)
                    .padding(
                        horizontal = RecommendPaddingH,
                        // 체크를 뺀 좁은 경우에는 글자가 테두리에 붙지 않게 알약과 같은 세로 여백을 준다(#243).
                        vertical = if (icons.recommend) Sizes.pillVertical / 2 else Sizes.pillVertical,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                if (icons.recommend) Icon(painterResource(R.drawable.ic_ms_check), contentDescription = null, tint = scheme.onSurface, modifier = Modifier.size(Sizes.iconSmall))
                Text(stringResource(R.string.common_recommend), style = MaterialTheme.typography.labelMedium, color = scheme.onSurface, onTextLayout = onTextLayout)
            }
        }
    }
}

@Composable
private fun Vehicle(sun: DiagramSun, states: Pair<SideState, SideState>, recommended: Side?, car: Boolean, modifier: Modifier = Modifier, sunVisible: Boolean = true, bus: Boolean = false, spot: SeatSpot? = null) {
    val c = SunSeatTheme.colors
    val scheme = SunSeatTheme.scheme
    Canvas(modifier) {
        val d = density
        val w = size.width
        val h = size.height
        val ax = w / 2f
        val top = (if (sun == DiagramSun.AHEAD) Sizes.diagramSunArea else Sizes.diagramArrowArea).toPx()

        if (sunVisible && sun == DiagramSun.AHEAD) drawSun(c.sun, Offset(ax, 10f * d), 6f * d)
        // 진행 방향 화살표
        val arrowTop = top - 18f * d
        drawLine(scheme.onSurface, Offset(ax, top - 6f * d), Offset(ax, arrowTop), 2.5f * d, StrokeCap.Round)
        drawLine(scheme.onSurface, Offset(ax, arrowTop), Offset(ax - 6f * d, arrowTop + 6f * d), 2.5f * d, StrokeCap.Round)
        drawLine(scheme.onSurface, Offset(ax, arrowTop), Offset(ax + 6f * d, arrowTop + 6f * d), 2.5f * d, StrokeCap.Round)

        // 차체
        val bodyW = w - 2 * Sizes.diagramBodyInset.toPx()
        val left = (w - bodyW) / 2f
        val bodyH = h - top - 2f * d
        val bodyR = CornerRadius(Sizes.diagramBodyRadius.toPx())
        drawRoundRect(scheme.surfaceContainerHigh, Offset(left, top), Size(bodyW, bodyH), bodyR)
        drawRoundRect(scheme.outline, Offset(left, top), Size(bodyW, bodyH), bodyR, style = Stroke(Sizes.diagramStroke.toPx()))

        fun color(side: Side): Color = when (if (side == Side.LEFT) states.first else states.second) {
            SideState.SUN -> c.sun
            SideState.SHADE -> c.shade
            SideState.SIMILAR -> scheme.surfaceContainerHighest
        }
        val rows = if (car) 2 else 3
        val seatW = Sizes.diagramSeat.toPx() / (if (bus) 2f else 1f)
        val seatH = (if (car) Sizes.diagramCarSeatHeight else Sizes.diagramSeat).toPx()
        val gap = (if (car) Sizes.diagramCarSeatGap else Sizes.diagramSeatGap).toPx()
        val seatR = CornerRadius(Sizes.diagramSeatRadius.toPx())
        val startY = top + (bodyH - (rows * seatH + (rows - 1) * gap)) / 2f
        val leftX = left + Sizes.diagramBodyInset.toPx()
        val rightX = left + bodyW - Sizes.diagramBodyInset.toPx() - seatW
        val ring = Stroke(Sizes.diagramRing.toPx())
        repeat(rows) { i ->
            val y = startY + i * (seatH + gap)
            val positions = if (bus) listOf(Triple(Side.LEFT, leftX, SeatPosition.WINDOW), Triple(Side.LEFT, leftX + seatW + Spacing.xs.toPx(), SeatPosition.AISLE), Triple(Side.RIGHT, rightX - seatW - Spacing.xs.toPx(), SeatPosition.AISLE), Triple(Side.RIGHT, rightX, SeatPosition.WINDOW))
                else listOf(Triple(Side.LEFT, leftX, SeatPosition.WINDOW), Triple(Side.RIGHT, rightX, SeatPosition.WINDOW))
            positions.forEach { (side, x, position) ->
                val driver = car && i == 0 && side == Side.LEFT
                if (driver) {
                    // 운전석: 운전대(바퀴살 3개)로 그려 추천 테두리와 구분한다(추천 대상 아님)
                    val cx = x + seatW / 2
                    val cy = y + seatH / 2
                    val wr = seatW * 0.42f
                    val sw = Sizes.diagramStroke.toPx() * 1.4f
                    drawCircle(scheme.onSurfaceVariant, wr, Offset(cx, cy), style = Stroke(sw))
                    drawLine(scheme.onSurfaceVariant, Offset(cx - wr, cy), Offset(cx + wr, cy), sw)
                    drawLine(scheme.onSurfaceVariant, Offset(cx, cy), Offset(cx, cy + wr), sw)
                } else {
                    drawRoundRect(color(side), Offset(x, y), Size(seatW, seatH), seatR)
                    val inZone = when (spot?.zone) {
                        SeatZone.FRONT_MIDDLE -> i <= 1
                        SeatZone.MIDDLE_REAR -> i >= 1
                        SeatZone.FRONT -> i == 0
                        SeatZone.MIDDLE -> i == 1
                        SeatZone.REAR -> i == rows - 1
                        null -> true
                    }
                    val inSeat = when (spot?.carSeat) { CarSeat.PASSENGER -> i == 0 && side == Side.RIGHT; CarSeat.REAR_LEFT -> i == 1 && side == Side.LEFT; CarSeat.REAR_RIGHT -> i == 1 && side == Side.RIGHT; null -> true }
                    if (side == recommended && inZone && inSeat && (!bus || spot?.position == null || spot.position == position)) {
                        val o = Sizes.diagramRingOffset.toPx()
                        drawRoundRect(scheme.onSurface, Offset(x - o, y - o), Size(seatW + 2 * o, seatH + 2 * o), CornerRadius(seatR.x + o), style = ring)
                    }
                }
            }
        }

        // 해 쪽 창으로 들어오는 햇살(점선)
        if (sunVisible && sun != DiagramSun.AHEAD) {
            val onRight = sun == DiagramSun.RIGHT
            val edge = if (onRight) left + bodyW else left
            val dir = if (onRight) 1f else -1f
            repeat(rows) { i ->
                val y = startY + i * (seatH + gap) + seatH / 2f
                drawLine(
                    c.sun, Offset(edge + dir * 3f * d, y), Offset(edge + dir * 10f * d, y),
                    2f * d, StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(3f * d, 3f * d)),
                )
            }
        }
    }
}

private fun DrawScope.drawSun(color: Color, center: Offset, r: Float) {
    drawCircle(color, r, center)
    for (i in 0 until 8) {
        val a = i * Math.PI / 4
        val v = Offset(cos(a).toFloat(), sin(a).toFloat())
        drawLine(color, center + v * (r * 1.5f), center + v * (r * 2.1f), r * 0.4f, StrokeCap.Round)
    }
}
