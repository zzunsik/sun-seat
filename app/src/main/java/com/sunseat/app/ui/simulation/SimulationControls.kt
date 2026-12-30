package com.sunseat.app.ui.simulation

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import com.sunseat.app.R
import com.sunseat.app.domain.*
import com.sunseat.app.ui.components.*
import com.sunseat.app.ui.theme.*
import java.time.Duration

@Composable
internal fun SimulationMomentSummary(time: String, ride: String?, rideColor: Color, exposure: Exposure?, neutral: String) {
    val scheme=SunSeatTheme.scheme
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(Spacing.s),
        verticalArrangement=Arrangement.spacedBy(Spacing.xs),itemVerticalAlignment=Alignment.CenterVertically) {
        Text(time,Modifier.testTag("simulation_current_time"),style=MaterialTheme.typography.displaySmall)
        if(ride!=null) Row(Modifier.background(scheme.surfaceContainerHigh,MaterialTheme.shapes.small).padding(Spacing.s),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(Spacing.xs)) {
            Box(Modifier.size(Sizes.lineDot).background(if(rideColor==Color.Unspecified) scheme.onSurfaceVariant else rideColor,CapsuleShape))
            Text(ride,style=MaterialTheme.typography.labelMedium)
        }
        if(exposure!=null) ExposurePill(exposure,stringResource(if(exposure==Exposure.Sun) R.string.common_sun else R.string.common_shade))
        else Text(neutral,Modifier.background(scheme.surfaceContainerHigh,CapsuleShape).padding(horizontal=Spacing.m,vertical=Spacing.xs),style=MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun SimulationControls(result: TripResult, boundaries: List<Float>, state: SimulationUiState,
    available: Boolean, actions: SimulationActions, currentTime: String, startTime: String, endTime: String, landscape: Boolean) {
    val duration=Duration.between(result.departure,result.modeledArrival).toMillis().coerceAtLeast(1)
    val progress=(state.elapsedMillis.toFloat()/duration).coerceIn(0f,1f)
    val label=stringResource(R.string.simulation_slider)
    val labelWidth=timelineLabelWidth(MaterialTheme.typography.labelSmall)
    @Composable fun Timeline(modifier: Modifier) {
        Column(modifier,verticalArrangement=Arrangement.spacedBy(Spacing.xs)) {
            ExposureTracks(result,boundaries,progress,labelWidth)
            SunSeatSlider(progress,actions.seek,Modifier.fillMaxWidth().padding(start=labelWidth)
                .semantics { contentDescription=label; stateDescription=currentTime })
            FlowRow(Modifier.fillMaxWidth().padding(start=labelWidth+Sizes.sliderThumbWidth/2,end=Sizes.sliderThumbWidth/2),
                horizontalArrangement=Arrangement.SpaceBetween,verticalArrangement=Arrangement.spacedBy(Spacing.xs)) {
                Text(startTime,style=MaterialTheme.typography.labelSmall)
                Text(stringResource(R.string.simulation_scrub_time,currentTime),style=MaterialTheme.typography.labelSmall)
                Text(endTime,style=MaterialTheme.typography.labelSmall)
            }
        }
    }
    Surface(Modifier.fillMaxWidth().testTag("simulation_controls"),color=SunSeatTheme.scheme.surface) {
        if(landscape) Row(Modifier.navigationBarsPadding().padding(horizontal=Spacing.screen,vertical=Spacing.xs),
            horizontalArrangement=Arrangement.spacedBy(Spacing.s),verticalAlignment=Alignment.CenterVertically) {
            Timeline(Modifier.weight(1f))
            if(!SunSeatTheme.reduceMotion) PlaybackButtons(state,available,actions,Modifier.weight(1f,fill=false))
        } else Column(Modifier.navigationBarsPadding().padding(horizontal=Spacing.screen,vertical=Spacing.s),verticalArrangement=Arrangement.spacedBy(Spacing.xs)) {
            Timeline(Modifier.fillMaxWidth())
            if(!SunSeatTheme.reduceMotion) PlaybackButtons(state,available,actions,Modifier.fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlaybackButtons(state: SimulationUiState, available: Boolean, actions: SimulationActions, modifier: Modifier = Modifier) {
    val scheme=SunSeatTheme.scheme
    val haptics=rememberSunSeatHaptics()
    val options=listOf(1,2,4).map { ChoiceOption(stringResource(R.string.simulation_speed,it)) }
    val widths=choiceWidths(options)
    val groupLabel=stringResource(R.string.simulation_speed_group)
    FlowRow(modifier,horizontalArrangement=Arrangement.spacedBy(Spacing.s),verticalArrangement=Arrangement.spacedBy(Spacing.xs),itemVerticalAlignment=Alignment.CenterVertically) {
        FilledIconButton(onClick={haptics.press();actions.toggle()},enabled=available,modifier=Modifier.size(Sizes.playButton),shape=CapsuleShape,
            colors=IconButtonDefaults.filledIconButtonColors(containerColor=scheme.primary,contentColor=scheme.onPrimary)) {
            Icon(painterResource(if(state.playing) R.drawable.ic_ms_pause else R.drawable.ic_ms_play_arrow),
                stringResource(if(state.playing) R.string.simulation_pause else R.string.simulation_play),Modifier.size(Sizes.iconLarge))
        }
        Row(Modifier.selectableGroup().semantics { contentDescription=groupLabel }.testTag("simulation_speed_group"),
            horizontalArrangement=Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            listOf(1,2,4).forEachIndexed { index,speed ->
                val checked=state.speed==speed
                ToggleButton(checked=checked,onCheckedChange={if(!checked) {haptics.selectionChanged();actions.speed(speed)}},
                    shapes=ToggleButtonShapes(CapsuleShape,CapsuleShape,CapsuleShape),
                    colors=ToggleButtonDefaults.colors(containerColor=scheme.surfaceContainerHighest,contentColor=scheme.onSurface,checkedContainerColor=scheme.primary,checkedContentColor=scheme.onPrimary),
                    contentPadding=PaddingValues(horizontal=Spacing.l),
                    modifier=Modifier.width(widths[index]).heightIn(min=Spacing.touch).border(Sizes.hairline,scheme.outline,CapsuleShape).semantics {role=Role.RadioButton;selected=checked}) {
                    if(checked) {Icon(painterResource(R.drawable.ic_ms_check),null,Modifier.size(Sizes.iconSmall));Spacer(Modifier.size(Spacing.xs))}
                    Text(options[index].label,style=MaterialTheme.typography.labelLarge,maxLines=1,softWrap=false)
                }
            }
        }
    }
}

@Composable
private fun ExposureTracks(result: TripResult, boundaries: List<Float>, progress: Float, labelWidth: Dp) {
    val colors=SunSeatTheme.colors
    val scheme=SunSeatTheme.scheme
    val duration=Duration.between(result.departure,result.modeledArrival).toMillis().coerceAtLeast(1)
    // Sampling boundaries are not visual gaps. Paint each continuous state in one rectangle.
    val intervals=remember(result.recommendedIntervals) {
        result.recommendedIntervals.sortedBy {it.start}.fold(mutableListOf<RecommendedInterval>()) { merged, interval ->
            val next=interval.copy(exposure=if(interval.exposure==RecommendedExposure.NO_SUN) RecommendedExposure.NO_SUN else RecommendedExposure.SHADE)
            val last=merged.lastOrNull()
            if(last!=null && last.exposure==next.exposure && last.end>=next.start)
                merged[merged.lastIndex]=last.copy(end=maxOf(last.end,next.end))
            else merged.add(next)
            merged
        }
    }
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {},verticalArrangement=Arrangement.spacedBy(Spacing.xs)) {
        listOf(result.leftSpans,result.rightSpans).forEachIndexed { index,spans ->
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(if(index==0) R.string.common_left else R.string.common_right),Modifier.width(labelWidth),style=MaterialTheme.typography.labelSmall)
                Canvas(Modifier.weight(1f).padding(horizontal=Sizes.sliderThumbWidth/2).height(Sizes.exposureBar).testTag("simulation_exposure_bar").clip(CapsuleShape)) {
                    drawRect(scheme.surfaceContainerHigh)
                    intervals.forEach { interval ->
                        val start=(Duration.between(result.departure,interval.start).toMillis().toFloat()/duration).coerceIn(0f,1f)
                        val end=(Duration.between(result.departure,interval.end).toMillis().toFloat()/duration).coerceIn(start,1f)
                        drawRect(if(interval.exposure==RecommendedExposure.NO_SUN) scheme.outlineVariant else colors.shade,Offset(start*size.width,0f),Size((end-start)*size.width,size.height))
                    }
                    spans.forEach { span ->
                        val left=span.start*size.width;val right=span.end*size.width
                        drawRect(colors.sun,Offset(left,0f),Size(right-left,size.height))
                        var x=left
                        while(x<right) {drawLine(colors.onSun.copy(alpha=.35f),Offset(x,size.height),Offset(minOf(x+size.height,right),0f),Sizes.hairline.toPx());x+=Spacing.s.toPx()}
                    }
                    boundaries.forEach {x ->drawLine(scheme.outlineVariant,Offset(x*size.width,0f),Offset(x*size.width,size.height),Sizes.hairline.toPx())}
                    val x=(progress*size.width).coerceIn(Sizes.hairline.toPx()/2,size.width-Sizes.hairline.toPx()/2)
                    drawLine(scheme.onSurface,Offset(x,0f),Offset(x,size.height),Sizes.hairline.toPx())
                }
            }
        }
    }
}
