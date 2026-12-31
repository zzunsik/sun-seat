package com.sunseat.app.ui.result

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import com.sunseat.app.ui.icons.SunSeatIcons
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.sunseat.app.ui.text.word
import com.sunseat.app.ui.text.label
import com.sunseat.app.R
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.LegResult
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.Side
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.SunPlacement
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import com.sunseat.app.ui.components.ChoiceGroup
import com.sunseat.app.ui.components.ChoiceOption
import com.sunseat.app.ui.components.DiagramSun
import com.sunseat.app.ui.components.Exposure
import com.sunseat.app.ui.components.ExposurePill
import com.sunseat.app.ui.components.FloatingCapsule
import com.sunseat.app.ui.components.overlay
import androidx.compose.ui.unit.dp
import com.sunseat.app.ui.components.PrimaryButton
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.components.SeatSunDiagram
import com.sunseat.app.ui.components.SectionCard
import com.sunseat.app.ui.components.SideTimeline
import com.sunseat.app.ui.components.SunLoader
import com.sunseat.app.ui.components.SunSpan
import com.sunseat.app.ui.components.Tick
import com.sunseat.app.ui.formatDuration
import com.sunseat.app.ui.theme.CapsuleShape
import com.sunseat.app.ui.theme.Motion
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.bodyByWords
import com.sunseat.app.ui.theme.ellipsizedByWords
import com.sunseat.app.ui.theme.headingByWords
import com.sunseat.app.ui.theme.SunSeatTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class ResultActions(
    val onSimulation: () -> Unit = {},
    val onSchedule: (java.time.LocalDateTime?) -> Unit = {},
    val onSettings: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onRestart: () -> Unit = {},
    val onShare: () -> Unit = {},
    val setGoal: (SunGoal) -> Unit = {},
    /** 이 경로 저장(#222). 이미 저장했으면 저장한 이름을 알린다. */
    val onSaveRoute: () -> Unit = {},
)

internal val TimeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** 눈금 생략 기준: 양 끝 시각과 이만큼 가까운 정각 눈금은 겹치므로 그리지 않는다 */
private const val TICK_EDGE_MARGIN = 0.18f


/** 결론 문장. 대중교통은 "진행 방향 왼쪽에 앉으세요"(버스 창가·지하철 벤치 모두), 자가용은 좌석 이름. */
internal fun headlineRes(context: android.content.Context, request: TripRequest, result: TripResult): Pair<Int, String?> = when (val a = result.advice) {
    is TripAdvice.Sit ->
        if (request.mode != TravelMode.TRANSIT) R.string.result_sit_car to a.carSeats.label(context)
        else R.string.result_sit_side to a.side.word(context)
    TripAdvice.Mixed -> R.string.result_mixed to null
    TripAdvice.NoDifference -> R.string.result_no_difference to null
    TripAdvice.NoSun -> (if (result.onlyExcludedRides()) R.string.result_no_outdoor else R.string.result_no_sun) to null
}

internal fun TripResult.onlyExcludedRides(): Boolean = legs.isNotEmpty() &&
    legs.all { it.advice in setOf(LegAdvice.Walk, LegAdvice.Underground, LegAdvice.UnknownGround) }

/** 자리 결과 이동 경로 카드의 노선 범례 줄(#286). */
const val RESULT_LINE_LEGEND_TAG = "result_line_legend"

/** 결과 화면: 결론 → (눈부심) → 해 위치 → 앉은 쪽 기준 타임라인 → 구간별. 상태 없음. */
@Composable
fun ResultScreen(
    request: TripRequest,
    state: ResultUiState,
    actions: ResultActions,
    modifier: Modifier = Modifier,
    now: java.time.LocalDateTime = java.time.LocalDateTime.now(),
    animateIn: Boolean = true,
    zone: ZoneId = ZoneId.systemDefault(),
    /** 이 경로 저장(#222): null이면 저장할 수 없는 여정(도착이 현재 위치)이라 숨긴다. true면 이미 저장한 경로. */
    routeSaved: Boolean? = null,
) {
    val scheme = SunSeatTheme.scheme
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    var showSchedule by rememberSaveable { mutableStateOf(false) }
    val result = state.result
    if (showSchedule) com.sunseat.app.ui.input.TimeSheet(request.departure, request.mode, { showSchedule = false }, actions.onSchedule, now = now)
    Surface(modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onSurface) {
        // #172: 떠 있는 위·아래 캡슐(오버레이)의 측정 높이로 본문 여백을 정한다(큰 글자에서 캡슐이 커져도 글이 깔리지 않음).
        // #283: 캡슐을 본문보다 먼저 재서(SubcomposeLayout) 여백과 이름 잘림을 같은 측정에서 안다. 본문 이름 줄이 첫 그림 뒤에
        // 나타나 결론 카드를 밀지 않고, 첫 프레임에 어림 여백으로 그렸다가 옮기지도 않는다. namesTruncated는 위 캡슐 측정 중에
        // JourneySummary가 적고 같은 측정의 본문 구성이 읽는다(상태로 두면 한 프레임 늦는다).
        val namesTruncated = remember { BooleanArray(1) }
        val topCapsule: @Composable () -> Unit = {
            FloatingCapsule(
                Modifier
                    // 위 캡슐 슬롯은 위·옆 인셋만 받는다(아래 인셋까지 받으면 슬롯 높이로 구한 본문 위 여백이 내비게이션 바만큼 커진다).
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .padding(horizontal = Spacing.m, vertical = Spacing.s)
                    .fillMaxWidth()
                    .overlay("result_journey_capsule"),
            ) {
                Row(Modifier.padding(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = actions.onBack) {
                        Icon(painterResource(R.drawable.ic_ms_arrow_back), contentDescription = stringResource(R.string.common_back))
                    }
                    // #103: 축약 여정 바와 같은 글(2줄까지 줄바꿈 + 조건 줄, DESIGN 5.1). 시각은 오른쪽 아이콘으로 고친다.
                    val mode = com.sunseat.app.ui.input.travelModeLabel(request.mode)
                    com.sunseat.app.ui.input.JourneySummary(
                        request.origin.name, request.destination.name,
                        if (result != null) stringResource(R.string.result_schedule, mode,
                            state.departure.atZone(zone).format(TimeFormat), result.arrival.atZone(zone).format(TimeFormat))
                        else stringResource(
                            if (request.mode != TravelMode.TRANSIT) R.string.result_subtitle_car else R.string.result_subtitle_transit,
                            state.departure.atZone(zone).format(TimeFormat),
                        ),
                        Modifier.weight(1f).testTag("result_journey_bar"),
                        onNamesTruncated = { namesTruncated[0] = it },
                    )
                    IconButton(onClick = { showSchedule = true }) { Icon(painterResource(R.drawable.ic_ms_schedule), stringResource(R.string.input_time_title)) }
                }
            }
        }
        // 아래 캡슐 슬롯은 아래·옆 인셋만 받는다(위 인셋까지 받으면 본문 아래 여백이 상태 표시줄만큼 커진다).
        val bottomCapsuleSpace = Modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = Spacing.m, vertical = Spacing.m)
        val bottomCapsule: @Composable () -> Unit = {
            FloatingCapsule(bottomCapsuleSpace.fillMaxWidth().overlay("result_actions_capsule")) {
                ActionRow(actions)
            }
        }
        androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val top = subcompose(ResultScreenSlot.Top, topCapsule).map { it.measure(loose) }
            // #347: 두 버튼이 나란히 들어가지 않으면 아래 캡슐을 띄우지 않고 본문 맨 끝에 둔다. 판단은 여기 한 곳에서만 하고,
            // 본문보다 먼저 재므로 첫 프레임부터 배치가 정해져 있다.
            val actionsInBody = result != null && subcompose(ResultScreenSlot.ActionsWidth) { ActionRowWidth(bottomCapsuleSpace) }
                .maxOf { it.measure(Constraints()).width } > constraints.maxWidth
            val bottom = if (result == null || actionsInBody) emptyList()
                else subcompose(ResultScreenSlot.Bottom, bottomCapsule).map { it.measure(loose) }
            val showNames = namesTruncated[0]
            // 슬롯 높이에는 캡슐 바깥 여백(위 Spacing.s·아래 Spacing.m, 시스템 바 쪽 여백 포함)이 들어 있다. 본문 쪽 바깥 여백은 빼고
            // 캡슐 끝에서 Spacing.l을 둔다(#172의 측정 위치 기준과 같은 값).
            val topPadding = (top.maxOf { it.height } - Spacing.s.roundToPx()).toDp() + Spacing.l
            // 캡슐이 없으면 시스템 바 위에서 같은 간격을 둔다.
            val bottomPadding = if (bottom.isEmpty()) insets.calculateBottomPadding() + Spacing.l
                else (bottom.maxOf { it.height } - Spacing.m.roundToPx()).toDp() + Spacing.l
            val body = subcompose(ResultScreenSlot.Body) {
                if (result == null) {
                    Loading(insets.calculateTopPadding(), animateIn)
                } else {
                    val bodyScroll = rememberBodyScroll()
                    UncoveredArea(bodyScroll, constraints, topPadding, bottomPadding) {
                        ResultContent(request, result, actions, bodyScroll, animateIn, zone, topPadding, bottomPadding, routeSaved, state.weather, showNames, actionsInBody)
                    }
                }
            }.map { it.measure(constraints) }
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            layout(width, height) {
                // 그리는 순서: 본문 → 위 캡슐 → 아래 캡슐(캡슐이 본문 위에 뜬다).
                body.forEach { it.place(0, 0) }
                top.forEach { it.place((width - it.width) / 2, 0) }
                bottom.forEach { it.place((width - it.width) / 2, height - it.height) }
            }
        }
    }
}

private enum class ResultScreenSlot { Top, ActionsWidth, Bottom, Body }

/** 테스트가 결과 본문의 위·아래 여백(캡슐 측정값에서 구한 값)을 읽는 의미 속성(낭독에는 쓰이지 않는다, #283). */
val ResultBodyPaddingKey = androidx.compose.ui.semantics.SemanticsPropertyKey<Pair<Dp, Dp>>("ResultBodyPadding")

/**
 * 결과 본문의 스크롤. TalkBack의 보이기 동작은 포커스를 받은 요소에서 위로 올라가며 만나는 스크롤 영역마다 모자란 거리를 구해
 * 차례로 스크롤을 부탁한다. 본문([byBody])은 화면 전체를, [UncoveredArea]([byUncoveredArea])는 가리지 않는 자리를 기준으로 하므로
 * 뒤의 부탁은 앞 거리에 이어지는 나머지다. 스크롤은 새로 시작하면 앞의 것을 멈추므로 두 거리를 더해 한 번에 움직인다(#358).
 */
private class BodyScroll(val state: ScrollState, private val scope: CoroutineScope) {
    private var bodyDistance = 0f
    private var waiting: Job? = null

    fun byBody(distance: Float): Boolean {
        bodyDistance = distance
        return start(distance)
    }

    /** 움직이던 본문이 멈춘 뒤 [action]을 부른다. 뒤에 온 부탁이 앞의 것을 대신한다. */
    fun afterRest(action: () -> Unit) {
        waiting?.cancel()
        waiting = scope.launch {
            snapshotFlow { state.isScrollInProgress }.first { !it }
            action()
        }
    }

    fun byUncoveredArea(rest: Float): Boolean = rest != 0f && start(bodyDistance + rest)

    private fun start(distance: Float): Boolean {
        scope.launch { state.animateScrollBy(distance) }
        return true
    }
}

@Composable
private fun rememberBodyScroll(): BodyScroll {
    val state = rememberScrollState()
    val scope = rememberCoroutineScope()
    return remember(state, scope) { BodyScroll(state, scope) }
}

/**
 * 본문 요소가 접근성 포커스를 받으면 보이기 동작을 부른다(#358). TalkBack이 이 동작을 늘 부르지는 않아, 캡슐이나
 * 시스템 바에 걸친 요소가 가린 채 포커스를 받는다(에뮬레이터에서 확인). Compose에는 접근성 포커스를 알려 주는 수단이 없어 [compose] 화면이 부모로 보내는 접근성 이벤트를 본다.
 * 손가락으로 화면을 더듬는 동안 움직이면 손가락 밑의 요소가 계속 바뀌므로 손을 뗀 뒤에 부른다. TalkBack은 본문을 한 쪽 넘기는
 * 도중에 포커스를 옮기기도 하므로, 움직임이 끝난 자리에서 거리를 구한다.
 */
private class ShowAccessibilityFocus(private val compose: View, private val scroll: BodyScroll) : View.AccessibilityDelegate() {
    private var hovered = 0
    private var waiting = false

    override fun onRequestSendAccessibilityEvent(host: ViewGroup, child: View, event: AccessibilityEvent): Boolean {
        when (event.eventType) {
            // 다른 요소로 옮겨 가면 새 요소의 ENTER가 앞 요소의 EXIT보다 먼저 온다.
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> hovered++
            AccessibilityEvent.TYPE_VIEW_HOVER_EXIT -> hovered = (hovered - 1).coerceAtLeast(0)
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> waiting = true
        }
        if (waiting && hovered == 0) {
            waiting = false
            scroll.afterRest(::show)
        }
        return super.onRequestSendAccessibilityEvent(host, child, event)
    }

    private fun show() {
        val provider = compose.accessibilityNodeProvider ?: return
        val nodes = (compose as? RootForTest)?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = true) ?: return
        val focused = nodes.firstOrNull { node ->
            generateSequence(node.parent) { it.parent }.any { ResultBodyPaddingKey in it.config } &&
                provider.createAccessibilityNodeInfo(node.id)?.isAccessibilityFocused == true
        } ?: return
        provider.performAction(focused.id, android.R.id.accessibilityActionShowOnScreen, null)
    }
}

/**
 * 결과 본문에서 떠 있는 부품과 시스템 바에 가리지 않는 자리(#347, #358). 본문은 위 캡슐과 시스템 바(또는 아래 캡슐) 밑까지
 * 이어지므로, 포커스를 받은 요소를 화면 전체가 아니라 [top]과 [bottom] 여백을 뺀 영역에 들인다. 키보드 포커스는
 * [BringIntoViewSpec]으로, TalkBack은 이 영역 크기의 스크롤 의미로 같은 여백을 쓴다. [body]는 화면 전체 크기([screen])로 재고 자르지
 * 않으므로 그려지는 자리와 터치 영역은 그대로다.
 */
@Composable
private fun UncoveredArea(scroll: BodyScroll, screen: Constraints, top: Dp, bottom: Dp, body: @Composable () -> Unit) {
    val view = LocalView.current
    DisposableEffect(view, scroll) {
        val parent = view.parent as? ViewGroup
        parent?.accessibilityDelegate = ShowAccessibilityFocus(view, scroll)
        onDispose { parent?.accessibilityDelegate = null }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberBringBetween(top, bottom)) {
        Layout(
            content = body,
            modifier = Modifier.padding(top = top, bottom = bottom).semantics { scrollBy { _, y -> scroll.byUncoveredArea(y) } },
        ) { measurables, area ->
            val placeables = measurables.map { it.measure(screen) }
            layout(area.maxWidth, area.maxHeight) { placeables.forEach { it.place(0, -top.roundToPx()) } }
        }
    }
}

/**
 * 키보드 포커스가 옮겨 갈 때 본문을 스크롤하는 거리(#347). 본문은 위 캡슐과 시스템 바(또는 아래 캡슐) 밑까지 이어지므로,
 * 화면 전체가 아니라 [top]과 [bottom] 여백을 뺀 영역에 포커스를 받은 요소를 들인다. 거리 계산은 기기 기본값에 맡긴다.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberBringBetween(top: Dp, bottom: Dp): BringIntoViewSpec {
    val platform = LocalBringIntoViewSpec.current
    val density = LocalDensity.current
    return remember(platform, density, top, bottom) {
        val before = with(density) { top.toPx() }
        val after = with(density) { bottom.toPx() }
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                platform.calculateScrollDistance(offset - before, size, containerSize - before - after)
        }
    }
}

@Composable
private fun RestartButton(onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable (Int) -> Unit = { ActionLabel(it) }) {
    QuietButton(onClick = onClick, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_ms_refresh), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium))
        Spacer(Modifier.size(Spacing.s))
        label(R.string.result_restart)
    }
}

@Composable
private fun ShareButton(onClick: () -> Unit, modifier: Modifier = Modifier, label: @Composable (Int) -> Unit = { ActionLabel(it) }) {
    PrimaryButton(onClick = onClick, modifier = modifier) {
        Icon(painterResource(R.drawable.ic_ms_share), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium))
        Spacer(Modifier.size(Spacing.s))
        label(R.string.result_share)
    }
}

/** 두 행동의 글자. 한 줄로만 둔다(#231). */
@Composable
private fun ActionLabel(textRes: Int) {
    Text(stringResource(textRes), style = MaterialTheme.typography.labelLarge, softWrap = false)
}

/**
 * 두 행동을 같은 폭으로 나란히 두는 데 필요한 폭만 잰다. 배치하지 않으므로 그려지지 않는다(#231, #347).
 * 실제 버튼의 한 줄 폭(글자 크기 반영)을 재고 [modifier]로 캡슐 바깥 여백·인셋까지 더하므로, 잰 폭을 화면 폭과 바로 비교한다.
 * 글자 자리에는 [ActionLabel]과 폭이 같은 빈 칸을 둔다. 글자를 그대로 두면 같은 글이 의미 트리에 두 번 나온다.
 * 배치([ActionRow] 또는 [ActionStack])를 고르는 기준은 이 폭 하나다(DESIGN 4.4 재배치 우선).
 */
@Composable
private fun ActionRowWidth(modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val labelSpace: @Composable (Int) -> Unit = { textRes ->
        val width = measurer.measure(stringResource(textRes), style, softWrap = false).size.width
        Spacer(Modifier.width(with(density) { width.toDp() }))
    }
    androidx.compose.ui.layout.Layout(
        content = {
            RestartButton(onClick = {}, label = labelSpace)
            ShareButton(onClick = {}, label = labelSpace)
        },
        modifier = modifier.clearAndSetSemantics {},
    ) { buttons, _ ->
        layout(2 * buttons.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) } + Spacing.s.roundToPx() + 2 * Spacing.s.roundToPx(), 0) {}
    }
}

/** 떠 있는 아래 캡슐 안의 두 행동. 같은 폭으로 나란히 둔다. [ActionRowWidth]가 들어갈 때만 쓴다. */
@Composable
private fun ActionRow(actions: ResultActions, modifier: Modifier = Modifier) {
    androidx.compose.ui.layout.Layout(
        content = {
            RestartButton(actions.onRestart, Modifier.testTag("result_restart_button"))
            ShareButton(actions.onShare, Modifier.testTag("result_share_button"))
        },
        modifier = modifier,
    ) { (restart, share), constraints ->
        val width = constraints.maxWidth
        val padding = Spacing.s.roundToPx()
        val half = ((width - 2 * padding - Spacing.s.roundToPx()) / 2).coerceAtLeast(0)
        val each = Constraints(minWidth = half, maxWidth = half)
        val a = restart.measure(each)
        val b = share.measure(each)
        val rowHeight = maxOf(a.height, b.height)
        layout(width, rowHeight + 2 * padding) {
            a.placeRelative(padding, padding + (rowHeight - a.height) / 2)
            b.placeRelative(width - padding - half, padding + (rowHeight - b.height) / 2)
        }
    }
}

/** 나란히 들어가지 않을 때 본문 맨 끝에 위아래로 쌓은 두 행동(#347). 순서와 역할은 캡슐과 같다. */
@Composable
private fun ActionStack(actions: ResultActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        RestartButton(actions.onRestart, Modifier.fillMaxWidth().testTag("result_restart_button"))
        ShareButton(actions.onShare, Modifier.fillMaxWidth().testTag("result_share_button"))
    }
}

@Composable
private fun Loading(topInset: Dp, animate: Boolean) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Spacing.screen).padding(top = topInset + Sizes.topCapsuleClearance),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            SunLoader(description = stringResource(R.string.result_loading), playing = animate)
            Text(stringResource(R.string.result_loading), style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ResultContent(
    request: TripRequest,
    result: TripResult,
    actions: ResultActions,
    scroll: BodyScroll,
    animateIn: Boolean,
    zone: ZoneId,
    topPadding: Dp,
    bottomPadding: Dp,
    routeSaved: Boolean? = null,
    weather: TripWeather? = null,
    /** #283: 위 캡슐에서 출발·도착 이름이 잘렸으면 본문 맨 위에 전체 이름 줄을 둔다. */
    showJourneyNames: Boolean = false,
    /** #347: 두 행동이 아래 캡슐에 나란히 들어가지 않으면 본문 맨 끝에 둔다. */
    showActions: Boolean = false,
) {
    val scheme = SunSeatTheme.scheme
    val reduce = SunSeatTheme.reduceMotion || !animateIn
    // #347: 이미 나타난 결과는 화면이 다시 만들어져도(회전·글자 크기 변경) 다시 움직이지 않는다. 카드가 없는 첫 배치에서는
    // 본문이 짧아 복원한 스크롤 위치가 0으로 잘린다. 새 결과를 불러오면 이 구성이 새로 시작하므로 움직임이 있다.
    var shown by rememberSaveable { mutableStateOf(reduce) }
    val settled = remember { shown }
    val shadeMin = remember { Animatable(if (settled) result.shadeIfFollowed.toMinutes().toFloat() else 0f) }
    val sunMin = remember { Animatable(if (settled) result.sunIfFollowed.toMinutes().toFloat() else 0f) }
    LaunchedEffect(result.shadeIfFollowed, result.sunIfFollowed) {
        shown = true
        val shadeTarget = result.shadeIfFollowed.toMinutes().toFloat()
        val sunTarget = result.sunIfFollowed.toMinutes().toFloat()
        if (reduce) {
            shadeMin.snapTo(shadeTarget)
            sunMin.snapTo(sunTarget)
        } else {
            launch { shadeMin.animateTo(shadeTarget, tween(Motion.COUNT_UP_MS)) }
            launch { sunMin.animateTo(sunTarget, tween(Motion.COUNT_UP_MS)) }
        }
    }
    val sit = result.advice as? TripAdvice.Sit
    val noSun = result.advice == TripAdvice.NoSun
    var index = 0
    // #233: 결론 문장·카드 제목은 어절 사이에서만 줄을 바꾼다(DESIGN 4.4).
    val cardTitle = MaterialTheme.typography.titleMedium.headingByWords()
    // #243: 해 방향·앉은 쪽 카드 설명 글도 어절 사이에서만 줄을 바꾼다.
    val cardBody = MaterialTheme.typography.bodyMedium.bodyByWords()
    val cardNote = MaterialTheme.typography.bodySmall.bodyByWords()

    Column(
        Modifier
            .fillMaxSize()
            .semantics {
                this[ResultBodyPaddingKey] = topPadding to bottomPadding
                // verticalScroll의 같은 동작을 덮는다. 움직이는 거리는 같고, 보이기 동작의 나머지 거리와 이어진다(#358).
                scrollBy { _, y -> scroll.byBody(y) }
            }
            .verticalScroll(scroll.state)
            .padding(horizontal = Spacing.screen)
            .padding(top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        if (showJourneyNames) JourneyNames(request.origin.name, request.destination.name)
        Stagger(shown, index++) {
            SectionCard {
                val hasAdvice = result.advice is TripAdvice.Sit || result.advice == TripAdvice.Mixed
                if (hasAdvice) {
                    Text(
                        stringResource(if (result.goal == SunGoal.AVOID) R.string.result_label_avoid else R.string.result_label_seek),
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                    )
                }
                val (res, arg) = headlineRes(androidx.compose.ui.platform.LocalContext.current, request, result)
                WordText(
                    if (arg != null) stringResource(res, arg) else stringResource(res),
                    style = MaterialTheme.typography.headlineMedium.headingByWords(),
                    color = scheme.onSurface,
                    modifier = Modifier.semantics { heading() },
                )
                when {
                    noSun -> {
                        // 큰 글자에서도 어절 사이에서만 줄을 바꾼다. docs/DESIGN.md 4.4 (#325)
                        WordText(stringResource(if (result.onlyExcludedRides()) R.string.result_no_outdoor_detail else R.string.result_no_sun_detail), style = MaterialTheme.typography.bodyMedium.bodyByWords(), color = scheme.onSurfaceVariant)
                        QuietButton(onClick = actions.onRestart, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(if (result.onlyExcludedRides()) R.string.result_find_route else R.string.result_change_time), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    else -> {
                        if (result.advice == TripAdvice.Mixed) {
                            Text(mixedSummary(result), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurface)
                        }
                        if (hasAdvice) {
                            Text(stringResource(R.string.result_if_followed), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                            ExposureTiles(
                                shade = formatDuration(Duration.ofMinutes(shadeMin.value.toLong()), zeroOk = true),
                                sun = formatDuration(Duration.ofMinutes(sunMin.value.toLong()), zeroOk = true),
                                // 최종 숫자 폭으로 배치해 숫자 애니메이션 도중 타일이 재배치되지 않는다.
                                shadeTarget = formatDuration(result.shadeIfFollowed, zeroOk = true),
                                sunTarget = formatDuration(result.sunIfFollowed, zeroOk = true),
                            )
                        }
                        if (!result.aheadSun.isZero) {
                            // 큰 글자에서도 "22 / 분"으로 꺾이지 않는다. docs/DESIGN.md 4.4 (#342)
                            ExposurePill(Exposure.Sun, stringResource(R.string.result_ahead_sun, formatDuration(result.aheadSun)), byWords = true)
                        }
                        // #263: 날씨 안내는 결론·숫자 타일 아래에 늦게 붙는다. 위쪽은 밀리지 않고 아래 묶음만 내려간다(DESIGN 12.4).
                        WeatherSummaryAppear(result, weather, reduce)
                        ChoiceGroup(
                            label = stringResource(R.string.common_sun),
                            options = listOf(ChoiceOption(stringResource(R.string.input_goal_avoid)), ChoiceOption(stringResource(R.string.input_goal_seek))),
                            selected = result.goal.ordinal,
                            onSelect = { actions.setGoal(SunGoal.entries[it]) },
                        )
                    }
                }
                // 위 선택지 묶음(피하기/받기)의 한 항목으로 읽히지 않게 묶음 사이를 Spacing.xl로 벌린다(#226 디자인 리뷰).
                SimulationEntryRow(onClick = actions.onSimulation, modifier = Modifier.padding(top = Spacing.xl - Spacing.m))
                // #222: 여정 저장은 조용한 행동(DESIGN 4.3). 여정 캡슐에 아이콘을 더하면 좁은 화면·큰 글자에서 제목이 단어 중간에서 꺾여 결론 카드 아래에 둔다.
                if (routeSaved != null) SaveRouteAction(routeSaved, actions.onSaveRoute)
            }
        }
        if (result.glare.isNotEmpty()) {
            Stagger(shown, index++) {
                SectionCard(title = stringResource(R.string.result_glare_title), titleStyle = cardTitle) {
                    Text(stringResource(R.string.result_glare_detail), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    result.glare.forEach { g ->
                        Text(
                            glareText(g, result, zone),
                            style = MaterialTheme.typography.titleSmall,
                            color = scheme.onSurface,
                        )
                    }
                }
            }
        }
        Stagger(shown, index++) {
            SectionCard(title = stringResource(R.string.map_title), titleStyle = cardTitle) {
                val route = com.sunseat.app.domain.Route(result.legs.map { it.leg })
                // #286: 지도 아래 노선 범례 줄(색 점 + 노선 이름). 지도 이름표가 숨어도 각 색 구간이 어떤 노선인지 화면에 남는다(DESIGN 11.1 안 A).
                val legend = if (request.mode == TravelMode.TRANSIT) com.sunseat.app.ui.map.routeLineLegend(route) else emptyList()
                // 지도를 못 쓰면(키 없음·오류) 경로 요약 낭독도 없어지므로, 그때만 범례 줄이 노선을 한 번 읽는다(#286).
                var mapUnavailable by remember { mutableStateOf(false) }
                val onMapUnavailable = remember { { mapUnavailable = true } }
                com.sunseat.app.ui.map.SunSeatMap(
                    com.sunseat.app.ui.map.MapState(
                        routes = listOf(route),
                        origin = request.origin,
                        destination = request.destination,
                        // #247: 글자 크기 변경(재구성) 뒤 새 지도의 첫 배율이 틀려도, 다시 잰 배율로 경로를 다시 맞춘다.
                        refitOnMeasure = true,
                        lineLegend = legend.isNotEmpty(),
                        onUnavailable = onMapUnavailable,
                    ),
                    Modifier.fillMaxWidth().height(Sizes.mapHeight),
                )
                // 지도를 쓸 수 있으면 낭독하지 않는다: 바로 위 지도의 경로 요약("선택 경로: 버스 402 … 승차 → …")이 같은 노선을 이미 읽는다.
                if (legend.isNotEmpty()) com.sunseat.app.ui.map.RouteLineLegend(legend, scheme.surfaceContainer, Modifier.testTag(RESULT_LINE_LEGEND_TAG),
                    spoken = if (mapUnavailable) legend.joinToString(" → ") { it.name } else null)
            }
        }
        result.sunPlacement?.let { placement ->
            Stagger(shown, index++) {
                val title = when (placement) {
                    SunPlacement.AHEAD -> stringResource(R.string.result_sun_ahead)
                    SunPlacement.LEFT -> stringResource(R.string.result_sun_side, Side.LEFT.word())
                    SunPlacement.RIGHT -> stringResource(R.string.result_sun_side, Side.RIGHT.word())
                }
                SectionCard(title = title, titleStyle = cardTitle) {
                    if (placement == SunPlacement.AHEAD) {
                        WordText(stringResource(R.string.result_sun_ahead_detail), style = cardBody, color = scheme.onSurfaceVariant)
                    }
                    SeatSunDiagram(
                        sun = when (placement) {
                            SunPlacement.AHEAD -> DiagramSun.AHEAD
                            SunPlacement.LEFT -> DiagramSun.LEFT
                            SunPlacement.RIGHT -> DiagramSun.RIGHT
                        },
                        recommended = sit?.side,
                        car = request.mode != TravelMode.TRANSIT,
                        bus = result.legs.firstOrNull { it.advice is LegAdvice.Sit }?.leg?.mode == Mode.BUS,
                        spot = (result.legs.firstOrNull { it.advice is LegAdvice.Sit }?.advice as? LegAdvice.Sit)?.spot,
                        seatSun = (!result.leftSeatSun.isZero) to (!result.rightSeatSun.isZero),
                    )
                }
            }
            Stagger(shown, index++) {
                SectionCard(title = stringResource(R.string.result_timeline), titleStyle = cardTitle) {
                    if (result.arrival != result.modeledArrival) WordText(stringResource(R.string.result_unmodeled_time), style = cardNote, color = scheme.onSurfaceVariant)
                    WordText(stringResource(R.string.result_timeline_detail), style = cardNote, color = scheme.onSurfaceVariant)
                    SideTimeline(
                        leftSun = result.leftSpans.map { SunSpan(it.start, it.end) },
                        rightSun = result.rightSpans.map { SunSpan(it.start, it.end) },
                        ticks = ticks(result.departure, result.modeledArrival, zone),
                        selectedRight = if (sit?.side == Side.RIGHT) 1f else 0f,
                        showSelection = sit != null,
                        gaps = result.walkSpans.map { SunSpan(it.start, it.end) },
                        animateIn = !settled,
                    )
                }
            }
        }
        Stagger(shown, index++) {
            SectionCard(title = stringResource(R.string.result_legs), titleStyle = cardTitle) {
                // #263: 자리 추천 구간이 둘 이상일 때만 구간마다 날씨 안내를 두고, 출처는 묶음 끝에 한 번 둔다.
                val legWeather = weather?.takeIf { showLegWeather(result, it) }
                result.legs.forEachIndexed { i, leg ->
                    if (i > 0) HorizontalDivider(color = scheme.outlineVariant)
                    LegRow(leg, request.mode, result.departure, zone, actions.onSettings, legWeather?.notice(leg.index) ?: WeatherNotice.NONE)
                }
                // 출처는 마지막 구간이 아니라 묶음 전체의 각주로 읽히게 구분선 아래에 둔다(디자인 리뷰).
                if (legWeather != null) {
                    HorizontalDivider(color = scheme.outlineVariant)
                    WeatherSource(Modifier.testTag("result_legs_weather_source"))
                }
            }
        }
        // 카드와 같은 시점에 나타나야 카드가 붙기 전 화면 위쪽에 먼저 그려졌다가 밀려나지 않는다.
        if (showActions) Stagger(shown, index) { ActionStack(actions) }
    }
}

/** 숫자·라벨의 실제 폭으로 가로/세로 배치를 골라 글자 축소 없이 표시한다. */
@Composable
internal fun ExposureTiles(shade: String, sun: String, shadeTarget: String = shade, sunTarget: String = sun) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val numberStyle = MaterialTheme.typography.displaySmall
    val labelStyle = MaterialTheme.typography.labelMedium
    val shadeLabel = stringResource(R.string.common_shade)
    val sunLabel = stringResource(R.string.common_sun)
    val requiredWidth = with(density) {
        maxOf(
            measurer.measure(shadeTarget, numberStyle, softWrap = false).size.width.toDp(),
            measurer.measure(sunTarget, numberStyle, softWrap = false).size.width.toDp(),
            measurer.measure(shadeLabel, labelStyle, softWrap = false).size.width.toDp() + Sizes.iconSmall + Spacing.s,
            measurer.measure(sunLabel, labelStyle, softWrap = false).size.width.toDp() + Sizes.iconSmall + Spacing.s,
        ) + Spacing.xl * 2
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (requiredWidth * 2 + Spacing.s <= maxWidth) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ExposureTile(Exposure.Shade, shade, shadeLabel, Modifier.weight(1f))
                ExposureTile(Exposure.Sun, sun, sunLabel, Modifier.weight(1f))
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                ExposureTile(Exposure.Shade, shade, shadeLabel, Modifier.fillMaxWidth())
                ExposureTile(Exposure.Sun, sun, sunLabel, Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ExposureTile(exposure: Exposure, duration: String, label: String, modifier: Modifier = Modifier) {
    val colors = SunSeatTheme.colors
    val shade = exposure == Exposure.Shade
    Surface(
        modifier.testTag(if (shade) "result_shade_tile" else "result_sun_tile").semantics(mergeDescendants = true) {},
        shape = MaterialTheme.shapes.medium,
        color = if (shade) colors.shadeContainer else colors.sunContainer,
        contentColor = if (shade) colors.onShadeContainer else colors.onSunContainer,
    ) {
        Column(Modifier.padding(Spacing.xl), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(duration, style = MaterialTheme.typography.displaySmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Icon(if (shade) SunSeatIcons.Shade else SunSeatIcons.Sun, contentDescription = null, modifier = Modifier.size(Sizes.iconSmall))
                Text(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * 햇빛 따라가기 진입 행(#226). 보조 행동 단계의 선택 톤 면 캡슐을 가로 전체로 편다.
 * 행 전체가 누름 대상 하나이고 낭독은 제목과 보조 문구를 함께 읽는다. 큰 글자에서는 줄바꿈한다.
 * docs/DESIGN.md 4.3, 12.4
 */
/** 이 경로 저장(#222): 글자 버튼 + 북마크. 저장했으면 채운 북마크와 "저장한 경로"(누르면 저장한 이름을 알린다). */
@Composable
private fun SaveRouteAction(saved: Boolean, onClick: () -> Unit) {
    QuietButton(onClick = onClick, modifier = Modifier.testTag("result_save_route")) {
        Icon(painterResource(if (saved) R.drawable.ic_ms_bookmark_filled else R.drawable.ic_ms_bookmark), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium))
        Spacer(Modifier.size(Spacing.s))
        Text(stringResource(if (saved) R.string.saved_routes_saved else R.string.saved_routes_save), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SimulationEntryRow(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = SunSeatTheme.scheme
    Surface(
        onClick = onClick,
        shape = CapsuleShape,
        color = scheme.primaryContainer,
        contentColor = scheme.onPrimaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = Spacing.touch)
            .testTag("result_simulation_entry")
            .semantics { role = Role.Button },
    ) {
        Row(
            Modifier.padding(horizontal = Spacing.l, vertical = Spacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Icon(painterResource(R.drawable.ic_ms_play_arrow), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.simulation_title), style = MaterialTheme.typography.titleSmall)
                WordText(stringResource(R.string.result_simulation_entry_detail), style = MaterialTheme.typography.bodySmall.bodyByWords()) // #325
            }
            Icon(painterResource(R.drawable.ic_ms_chevron_right), contentDescription = null, modifier = Modifier.size(Sizes.iconMedium))
        }
    }
}

@Composable
private fun LegRow(leg: LegResult, mode: TravelMode, departure: Instant, zone: ZoneId, onSettings: () -> Unit, weather: WeatherNotice = WeatherNotice.NONE) {
    val scheme = SunSeatTheme.scheme
    // 구간 설명 글은 어절 사이에서만 줄을 바꾼다. docs/DESIGN.md 4.4 (#254)
    val legNote = MaterialTheme.typography.bodySmall.bodyByWords()
    val icon = when (leg.leg.mode) {
        Mode.SUBWAY -> R.drawable.ic_ms_directions_subway
        Mode.BUS -> R.drawable.ic_ms_directions_bus
        Mode.CAR -> R.drawable.ic_ms_directions_car
        Mode.WALK -> R.drawable.ic_ms_directions_walk
    }
    Column(Modifier.fillMaxWidth().heightIn(min = Sizes.listRow), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Icon(painterResource(icon), contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(Sizes.iconMedium))
            val name = if (leg.leg.startName.isBlank()) stringResource(R.string.result_car_leg) else "${leg.leg.startName} → ${leg.leg.endName}"
            // 정류장 이름은 말줄임하지 않고 어절 사이에서 다음 줄로 넘긴다. docs/DESIGN.md 4.4 (#354)
            WordText(name, style = MaterialTheme.typography.titleSmall.ellipsizedByWords(), color = scheme.onSurface, modifier = Modifier.weight(1f))
            Text(formatDuration(leg.leg.duration), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        when (val a = leg.advice) {
            LegAdvice.Underground -> WordText(stringResource(R.string.result_leg_underground), style = legNote, color = scheme.onSurfaceVariant)
            LegAdvice.UnknownGround -> WordText(stringResource(R.string.result_leg_unknown_ground), style = legNote, color = scheme.onSurfaceVariant)
            LegAdvice.Walk -> WordText(stringResource(R.string.result_leg_walk), style = legNote, color = scheme.onSurfaceVariant)
            LegAdvice.NoSun -> WordText(stringResource(R.string.result_leg_no_sun), style = legNote, color = scheme.onSurfaceVariant)
            LegAdvice.NoDifference -> {
                Text(stringResource(R.string.result_leg_no_difference), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurface)
                WordText(
                    stringResource(
                        if (leg.leg.mode == Mode.SUBWAY) R.string.result_leg_both else R.string.result_leg_side_window,
                        formatDuration(leg.leftSun, zeroOk = true),
                        formatDuration(leg.rightSun, zeroOk = true),
                    ),
                    style = legNote,
                    color = scheme.onSurfaceVariant,
                )
                if (!leg.aheadSun.isZero) ExposurePill(Exposure.Sun, stringResource(R.string.result_ahead_sun, formatDuration(leg.aheadSun)), byWords = true)
                LegWeatherLine(weather, leg.index)
            }
            is LegAdvice.Sit -> {
                val subway = leg.leg.mode == Mode.SUBWAY
                val advice = when {
                    mode != TravelMode.TRANSIT -> stringResource(R.string.result_leg_sit_car, a.carSeats.label())
                    subway -> stringResource(R.string.result_leg_sit_bench, a.side.word())
                    else -> stringResource(R.string.result_leg_sit_window, a.side.word())
                }
                // "오 / 른쪽"처럼 낱말 중간에서 꺾이지 않는다. docs/DESIGN.md 4.4 (#344)
                WordText(advice, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold).bodyByWords(), color = scheme.onSurface)
                SeatDetails(leg, a, mode, departure, zone)
                val got = leg.followedSun ?: leg.sun(a.side)
                if (got.isZero) ExposurePill(Exposure.Shade, stringResource(R.string.result_leg_shade))
                else ExposurePill(Exposure.Sun, stringResource(R.string.result_leg_sun, formatDuration(got)), byWords = true)
                // #263: 구간 결론(노출 알약) 바로 아래. 버스·지하철 모두 "구간 결론 → 날씨 → 세부" 순서다.
                LegWeatherLine(weather, leg.index)
                if (subway) {
                    QuietButton(onClick = onSettings) { Text(stringResource(R.string.settings_bench_change)) }
                    listOf(Side.LEFT, Side.RIGHT).forEach { side ->
                        val b = leg.bench(side) ?: return@forEach
                        WordText(
                            stringResource(
                                if (side == a.side) R.string.result_leg_bench_recommended else R.string.result_leg_bench,
                                side.word(),
                                formatDuration(b.back, zeroOk = true),
                                formatDuration(b.front, zeroOk = true),
                            ),
                            style = legNote,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    if ((leg.bench(a.side)?.front ?: Duration.ZERO) > Duration.ZERO) {
                        WordText(stringResource(R.string.result_subway_front_note), style = legNote, color = scheme.onSurfaceVariant)
                    }
                } else {
                    val other = leg.sun(a.side.opposite)
                    WordText(
                        stringResource(R.string.result_leg_other, if (other.isZero) stringResource(R.string.common_shade) else stringResource(R.string.result_sun, formatDuration(other))),
                        style = legNote,
                        color = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** 구간마다 다를 때 한 줄 요약: "시청까지 왼쪽, 시청부터 오른쪽" */
@Composable
internal fun mixedSummary(result: TripResult): String {
    val sits = result.legs.mapNotNull { l -> (l.advice as? LegAdvice.Sit)?.let { l to it } }
    val parts = sits.mapIndexed { i, (l, a) ->
        if (a.switches.isNotEmpty()) {
            (listOf(stringResource(R.string.seat_initial, a.side.word())) + a.switches.map {
                stringResource(R.string.seat_switch, it.stopName ?: stringResource(R.string.seat_after_minutes, Duration.between(result.departure, it.at).toMinutes()), it.to.label())
            }).joinToString(", ")
        } else if (i == 0) stringResource(R.string.result_mixed_part, l.leg.endName, a.side.word())
        else stringResource(R.string.result_mixed_then, l.leg.startName, a.side.word())
    }
    return parts.joinToString(", ")
}

/** 눈부심 시간대: 이동 내내 / 출발 직후 / 출발 후 N–M분 */
@Composable
internal fun glareText(g: com.sunseat.app.domain.GlareWindow, result: TripResult, zone: ZoneId): String {
    val a = g.start.atZone(zone).format(TimeFormat)
    val b = g.end.atZone(zone).format(TimeFormat)
    val totalMin = Duration.between(result.departure, result.modeledArrival).toMinutes()
    return when {
        g.fromMinute == 0L && g.toMinute >= totalMin -> stringResource(R.string.result_glare_whole, a, b)
        g.fromMinute == 0L -> stringResource(R.string.result_glare_start, g.toMinute, a, b)
        else -> stringResource(R.string.result_glare_interval, g.fromMinute, g.toMinute, a, b)
    }
}

/** 출발·도착 시각과 그 사이 정각 눈금(양 끝과 가까우면 생략). */
internal fun ticks(departure: Instant, arrival: Instant, zone: ZoneId): List<Tick> {
    val total = Duration.between(departure, arrival).toMillis().toFloat().coerceAtLeast(1f)
    val out = mutableListOf(Tick(0f, departure.atZone(zone).format(TimeFormat)))
    var hour = departure.atZone(zone).truncatedTo(ChronoUnit.HOURS).plusHours(1)
    while (hour.toInstant().isBefore(arrival)) {
        val p = Duration.between(departure, hour.toInstant()).toMillis() / total
        if (p > TICK_EDGE_MARGIN && p < 1f - TICK_EDGE_MARGIN) out += Tick(p, hour.format(TimeFormat))
        hour = hour.plusHours(1)
    }
    out += Tick(1f, arrival.atZone(zone).format(TimeFormat))
    return out
}

/** 결론 카드의 날씨 안내 줄. 예보가 늦게 오면 펼치며 나타난다(움직임 줄이기면 바로). 안내가 없으면 자리를 차지하지 않는다. */
@Composable
private fun WeatherSummaryAppear(result: TripResult, weather: TripWeather?, reduce: Boolean) {
    val visible = weather != null && weatherSummaryRes(result, weather) != null
    // 사라질 때는 움직이지 않는다. 결과가 바뀌면 앞선 안내가 한 프레임도 남지 않는다.
    AnimatedVisibility(
        visible = visible,
        enter = if (reduce) EnterTransition.None else fadeIn(Motion.enterFade(0)) + expandVertically(Motion.enterExpand()),
        exit = ExitTransition.None,
    ) {
        if (weather != null) WeatherSummaryLine(result, weather)
    }
}

@Composable
private fun Stagger(shown: Boolean, index: Int, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = shown,
        enter = fadeIn(Motion.enterFade(index)) + slideInVertically(Motion.enterSlide()) { it / Motion.ENTER_SLIDE_DIVISOR },
    ) { content() }
}
