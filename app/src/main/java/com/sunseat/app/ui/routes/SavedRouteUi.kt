package com.sunseat.app.ui.routes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import com.sunseat.app.R
import com.sunseat.app.data.routes.DataStoreSavedRoutesRepository
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.input.travelModeLabel
import com.sunseat.app.ui.theme.CapsuleShape
import com.sunseat.app.ui.theme.Sizes
import com.sunseat.app.ui.theme.Spacing
import com.sunseat.app.ui.theme.SunSeatTheme

const val SAVED_ROUTES_SECTION_TAG = "saved_routes_section"
fun savedRouteChipTag(id: String) = "saved_route_$id"

/** 출발 이름. 현재 위치 출발은 저장한 좌표가 없으므로 "현재 위치"로 읽는다. */
fun SavedRoute.originName(currentLocationName: String): String = origin?.name ?: currentLocationName

/** "햇빛 피하기"·"햇빛 받기" */
@Composable
fun goalLabel(goal: SunGoal): String = stringResource(if (goal == SunGoal.AVOID) R.string.input_goal_chip_avoid else R.string.input_goal_chip_seek)

/** 경로 조건 요약: "대중교통 · 햇빛 피하기". */
@Composable
fun savedRouteConditions(route: SavedRoute): String = stringResource(R.string.saved_routes_summary, travelModeLabel(route.mode), goalLabel(route.goal))

/** 칩·관리 행이 함께 읽는 전체 설명: 이름, 출발 → 도착, 수단, 목적. */
@Composable
fun savedRouteDescription(route: SavedRoute, currentLocationName: String): String = stringResource(
    R.string.saved_routes_chip_description, route.name, route.originName(currentLocationName), route.destination.name,
    travelModeLabel(route.mode), goalLabel(route.goal),
)

private val PhraseBreak = LineBreak(LineBreak.Strategy.HighQuality, LineBreak.Strictness.Normal, LineBreak.WordBreak.Phrase)

/** 한국어 글을 어절 단위로 줄바꿈한다(DESIGN 4.4). 음절 사이에서 꺾이지 않게 한다. */
internal fun TextStyle.phrase(): TextStyle = copy(lineBreak = PhraseBreak, localeList = LocaleList("ko-KR"))

/**
 * 첫 화면 입력 헤더 표면 맨 아래의 저장한 경로(#222, DESIGN 5.1).
 * 헤더 아래 여백은 헤더가 둔다. 제목 줄(저장한 경로 · 관리) 아래에 경로마다 선택 톤 캡슐 칩. 줄이 넘치면 다음 줄로 흐르고 가로 스크롤로 숨기지 않는다(DESIGN 4.4).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavedRoutesSection(
    routes: List<SavedRoute>,
    currentLocationName: String,
    onChoose: (SavedRoute) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val scheme = SunSeatTheme.scheme
    Column(modifier.fillMaxWidth().testTag(SAVED_ROUTES_SECTION_TAG), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        HorizontalDivider(color = scheme.outlineVariant, thickness = Sizes.hairline)
        Row(Modifier.fillMaxWidth().padding(start = Spacing.s), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.saved_routes_title), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
            val manage = stringResource(R.string.saved_routes_manage_description)
            QuietButton(onClick = onManage, modifier = Modifier.semantics { contentDescription = manage }) {
                // 제목이 앞서도록 관리는 보조 색으로 둔다(독립 리뷰).
                Text(stringResource(R.string.saved_routes_manage), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            routes.forEach { route -> SavedRouteChip(route, currentLocationName, enabled) { onChoose(route) } }
        }
    }
}

/** 저장한 경로 칩. 보조 행동과 같은 선택 톤 캡슐(DESIGN 4.3), 터치 48 이상. 긴 이름은 어절 단위로 줄바꿈한다. */
@Composable
private fun SavedRouteChip(route: SavedRoute, currentLocationName: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = SunSeatTheme.scheme
    val description = savedRouteDescription(route, currentLocationName)
    val action = stringResource(R.string.saved_routes_find)
    Surface(
        onClick = onClick, enabled = enabled, shape = CapsuleShape,
        color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer,
        modifier = Modifier.testTag(savedRouteChipTag(route.id)).clearAndSetSemantics {
            contentDescription = description
            role = Role.Button
            onClick(label = action) { if (enabled) onClick(); enabled }
        },
    ) {
        Row(Modifier.heightIn(min = Spacing.touch).padding(start = Spacing.m, end = Spacing.l, top = Spacing.s, bottom = Spacing.s),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Icon(painterResource(if (route.fromCurrentLocation) R.drawable.ic_ms_my_location else R.drawable.ic_ms_bookmark_filled), null, Modifier.size(Sizes.iconSmall))
            Text(route.name, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge.phrase())
        }
    }
}

/** 경로 이름 입력 칸. 빈 이름은 저장·변경하지 않는다. */
@Composable
internal fun RouteNameField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(value, { onValueChange(it.take(DataStoreSavedRoutesRepository.MAX_NAME)) }, modifier.fillMaxWidth().testTag("saved_route_name"),
        label = { Text(stringResource(R.string.saved_routes_name)) }, singleLine = true, shape = MaterialTheme.shapes.medium)
}

/** 이름 입력 상태. 화면 회전에도 남긴다. */
@Composable
internal fun rememberRouteName(key: String, initial: String) = rememberSaveable(key) { mutableStateOf(initial) }
