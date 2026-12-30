package com.sunseat.app.ui.simulation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sunseat.app.ui.components.ScrollEdgeCue
import com.sunseat.app.ui.components.measuredOr
import com.sunseat.app.ui.components.overlay
import com.sunseat.app.R
import com.sunseat.app.domain.*
import com.sunseat.app.ui.components.*
import com.sunseat.app.ui.map.*
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme
import com.sunseat.app.ui.theme.TransitLineColors
import com.sunseat.app.ui.theme.headingByWords
import com.sunseat.app.ui.icons.SunSeatIcons
import java.time.ZoneId
import java.time.format.DateTimeFormatter


data class SimulationActions(
    val back: () -> Unit = {}, val seek: (Float) -> Unit = {}, val toggle: () -> Unit = {},
    val speed: (Int) -> Unit = {}, val unfollow: () -> Unit = {}, val follow: () -> Unit = {},
    val seat: (Int,String) -> Unit = { _,_ -> }, val camera: (Boolean) -> Unit = {},
    val busModel: (Int,CabinKind,SeatCarry) -> Unit = { _,_,_ -> },
)

@Composable
fun SimulationScreen(
    request: TripRequest, route: Route, result: TripResult, state: SimulationUiState,
    point: TimelinePoint?, boundaries: List<Float>, actions: SimulationActions,
    modifier: Modifier = Modifier, zone: ZoneId = ZoneId.systemDefault(),
) {
    val configuration=LocalConfiguration.current
    val landscape=configuration.screenWidthDp>configuration.screenHeightDp
    val scheme = SunSeatTheme.scheme
    val duration = java.time.Duration.between(result.departure, result.modeledArrival).toMillis().coerceAtLeast(1)
    val current = result.departure.plusMillis(state.elapsedMillis)
    fun time(value: java.time.Instant) = value.atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm"))
    val currentTime = time(current)
    val ride = point?.takeIf { state.elapsedMillis < duration }?.let { RouteLinePolicy.rideCue(route, it.legIndex) }
    val rideName = ride?.let { cue -> when {
        cue.lines.isEmpty() -> stringResource(if (cue.mode == Mode.SUBWAY) R.string.common_subway else R.string.common_bus)
        cue.lines.size == 1 -> cue.lines.first()
        else -> stringResource(R.string.map_line_more, cue.lines.first(), cue.lines.size - 1)
    } }
    val rideLabel = if (ride != null && rideName != null)
        stringResource(if (ride.riding) R.string.simulation_ride_now else R.string.simulation_ride_next, rideName)
    else if (point?.leg?.mode == Mode.CAR && state.elapsedMillis < duration)
        stringResource(if (request.mode == TravelMode.TAXI) R.string.common_taxi else R.string.common_car)
    else null
    val rideColor = ride?.lines?.firstOrNull()?.let(TransitLineColors::of) ?: SunSeatTheme.route.transit
    val currentAngle=point?.sun?.let { sun -> point.heading?.let { ExposureAnalyzer.normalize(sun.azimuth-it) } }
    val currentDirection=when {
        currentAngle==null -> R.string.simulation_ahead
        currentAngle<TripAdvisor.AHEAD_CONE_DEG || currentAngle>360-TripAdvisor.AHEAD_CONE_DEG -> R.string.seat_front
        currentAngle>180-TripAdvisor.AHEAD_CONE_DEG && currentAngle<180+TripAdvisor.AHEAD_CONE_DEG -> R.string.seat_rear
        currentAngle<180 -> R.string.common_right
        else -> R.string.common_left
    }
    val sunLabel=when {
        point?.heading==null -> stringResource(R.string.simulation_no_geometry)
        point.leg.mode==Mode.WALK -> stringResource(R.string.result_leg_walk)
        point.undergroundOrUnknown -> stringResource(if(point.leg.groundLevel==GroundLevel.BELOW) R.string.result_leg_underground else R.string.result_leg_unknown_ground)
        point.sun==null || point.sun.altitude<=0 -> stringResource(R.string.simulation_night)
        else -> stringResource(R.string.simulation_map_sun,stringResource(currentDirection),point.sun.altitude.toInt())
    }
    val cursor = point?.let { p ->
        if (p.position == null || p.heading == null) null
        else MapCursor(p.position, p.heading, p.sun?.azimuth ?: 0.0, if (p.undergroundOrUnknown) -90.0 else p.sun?.altitude ?: -90.0)
    }
    // #161 #172: 지도 위 정보 카드(오버레이)의 측정 아래끝. 지도 보이는 영역은 그 아래에서 시작하고, 고정값은 측정 전 첫 프레임 어림으로만 쓴다.
    var infoCardBottom by remember { mutableStateOf(0.dp) }
    val mapTop = measuredOr(infoCardBottom, Sizes.simulationMapInfo)
    // #180: 지도를 쓸 수 없으면 카메라를 다시 따라가게 하는 따라가기 줄을 두지 않는다(정보 카드는 글자 정보라 남긴다).
    var mapUnavailable by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    @Composable fun JourneyMap(mapModifier: Modifier) {
        Column(mapModifier) {
            Box(Modifier.fillMaxWidth().weight(1f).clipToBounds().testTag("simulation_map")) {
                SunSeatMap(MapState(routes = listOf(route), origin = request.origin, destination = request.destination,
                    cursor = cursor, followCursor = state.following, onGesture = actions.unfollow, onUnavailable = { mapUnavailable = true },
                    routeProgress = point?.routeProgress ?: 0f, showDecorations = false,
                    padding=MapPadding(top=mapTop,bottom=Spacing.s),
                    // #255: 따라가기를 끈 차량 둘레 맞춤(#183)을 배율·뷰 크기·표식 크기가 바뀌면 다시 맞춘다(#247). 따라가는 동안(#146)과 사용자가 옮긴 지도는 그대로 둔다.
                    refitOnMeasure = true), Modifier.fillMaxSize())
                Surface(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(Spacing.s).testTag("simulation_info_card").overlay("simulation_info_card") { _, bottom -> infoCardBottom = bottom + Spacing.s },color=scheme.surface,shape=MaterialTheme.shapes.large,border=androidx.compose.foundation.BorderStroke(Sizes.hairline,scheme.outlineVariant)) {
                    Column(Modifier.padding(horizontal=Spacing.m,vertical=Spacing.s),verticalArrangement=Arrangement.spacedBy(Spacing.xs)) {
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(stringResource(if(state.elapsedMillis>=duration) R.string.simulation_arrived_time else if(state.playing) R.string.simulation_moving_time else R.string.simulation_paused_time,currentTime),style=MaterialTheme.typography.titleSmall)
                            Text(stringResource(R.string.simulation_progress,(point?.routeProgress?.times(100) ?: 0f).toInt()),style=MaterialTheme.typography.labelSmall)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(Spacing.s)) {
                            Icon(SunSeatIcons.Sun,null,Modifier.size(Sizes.iconMedium),tint=scheme.onSurfaceVariant)
                            Text(sunLabel,style=MaterialTheme.typography.bodySmall)
                        }
                        // #152: the map hides a line badge under the vehicle (#146), so the line being ridden or boarded next stays here.
                        // Line names are never ellipsized (DESIGN 4.4): the cue takes its full width first (wrapping if it must) and only the trip text is shortened.
                        Row(horizontalArrangement=Arrangement.spacedBy(Spacing.s)) {
                            if(ride!=null && rideName!=null) Text(stringResource(if(ride.riding) R.string.simulation_ride_now else R.string.simulation_ride_next,rideName),style=MaterialTheme.typography.labelSmall)
                            Text(stringResource(R.string.simulation_route_overview,request.origin.name,request.destination.name),Modifier.weight(1f,fill=false),style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            // A separate row cannot cover the SDK logo or any map marker, at any font size.
            if (!state.following && !mapUnavailable) Surface(Modifier.fillMaxWidth().testTag("simulation_follow_row"), color = scheme.surface) {
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.s), horizontalArrangement = Arrangement.End) {
                    QuietButton(onClick = actions.follow) { Text(stringResource(R.string.simulation_follow)) }
                }
            }
        }
    }
    @Composable fun CabinDetails(detailModifier: Modifier) {
        // #155: 조작 패널 위에서 끝나는 스크롤 본문. 더 내릴 내용이 있으면 경계에 "더 있음" 구분선을 둔다(DESIGN 4.5).
        val detailScroll = rememberScrollState()
        Box(detailModifier) {
            Column(Modifier.fillMaxSize().testTag("simulation_details").verticalScroll(detailScroll).padding(horizontal=Spacing.screen,vertical=if(landscape) Spacing.xs else Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                if (point != null && point.leg.mode != Mode.WALK) CabinPanel(point, request.mode, state, actions, currentTime, rideLabel, rideColor)
                else SimulationMomentSummary(currentTime, rideLabel, rideColor, null,
                    stringResource(if (point?.leg?.mode == Mode.WALK) R.string.result_leg_walk else R.string.simulation_no_geometry))
                if (result.arrival != result.modeledArrival) Text(stringResource(R.string.simulation_modeled_note, time(result.arrival)), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            ScrollEdgeCue(detailScroll, "simulation_details", Modifier.align(Alignment.BottomCenter), trailingPadding = if (landscape) Spacing.xs else Spacing.screen)
        }
    }
    Surface(modifier.fillMaxSize(), color = scheme.background, contentColor = scheme.onSurface) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = actions.back) { Icon(painterResource(R.drawable.ic_ms_arrow_back), stringResource(R.string.common_back)) }
                WordText(stringResource(R.string.simulation_title), MaterialTheme.typography.titleLarge.headingByWords(), Modifier.weight(1f))
                if (!SunSeatTheme.reduceMotion) Text(stringResource(R.string.simulation_speed_hint, state.speed), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if(landscape) Row(Modifier.fillMaxWidth().weight(1f)) {
                JourneyMap(Modifier.weight(1f).fillMaxHeight())
                CabinDetails(Modifier.weight(1f).fillMaxHeight())
            } else {
                JourneyMap(Modifier.fillMaxWidth().weight(2f))
                CabinDetails(Modifier.fillMaxWidth().weight(3f))
            }
            SimulationControls(result, boundaries, state, point != null, actions, currentTime,
                time(result.departure), time(result.modeledArrival), landscape)
        }
    }
}
