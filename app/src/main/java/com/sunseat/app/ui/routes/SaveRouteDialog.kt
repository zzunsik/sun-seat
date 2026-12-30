package com.sunseat.app.ui.routes

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.sunseat.app.R
import com.sunseat.app.data.routes.SaveRouteResult
import com.sunseat.app.data.routes.SavedPlace
import com.sunseat.app.data.routes.SavedRoute
import com.sunseat.app.data.routes.SavedRouteDraft
import com.sunseat.app.data.routes.SavedRouteLimitException
import com.sunseat.app.data.routes.SavedRoutesRepository
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.ui.components.DialogBody
import com.sunseat.app.ui.components.QuietButton
import com.sunseat.app.ui.components.WordText
import com.sunseat.app.ui.theme.bodyByWords
import com.sunseat.app.ui.theme.headingByWords
import kotlinx.coroutines.launch

/**
 * 지금 보고 있는 여정으로 저장할 경로를 만든다(#222). 출발 시각은 넣지 않는다.
 * 출발이 현재 위치면 좌표 대신 현재 위치로 남긴다. 도착이 현재 위치(맞바꾼 경우)면 그 순간의 좌표뿐이라 저장하지 않는다(null).
 */
fun savedRouteDraft(request: TripRequest, goal: SunGoal, name: String, originIsCurrentLocation: Boolean, destinationIsCurrentLocation: Boolean): SavedRouteDraft? {
    if (destinationIsCurrentLocation) return null
    if (!originIsCurrentLocation && request.origin.location == request.destination.location) return null
    return SavedRouteDraft(name, if (originIsCurrentLocation) null else SavedPlace.of(request.origin), SavedPlace.of(request.destination), request.mode, goal)
}

/** 결과 화면의 "이 경로 저장" 상태: 저장할 경로(null이면 저장할 수 없음), 이미 저장한 경로, 누름 동작. */
class SaveRouteState internal constructor(val draft: SavedRouteDraft?, val saved: SavedRoute?, val onClick: () -> Unit)

/** 저장 뒤 알림. 이름은 저장 직후의 값이다. */
private enum class SaveNotice { SAVED, ALREADY, LIMIT, ERROR }

/**
 * "이 경로 저장"(#222): 누르면 기본 이름("출발 → 도착")으로 바로 저장하고 결과를 알린다. 이름은 첫 화면의 관리에서 바꾼다.
 * 이미 저장한 경로면 다시 만들지 않고 저장한 이름을 알린다. 10개가 찼거나 저장하지 못하면 이유를 알린다.
 */
@Composable
fun rememberSaveRoute(repository: SavedRoutesRepository, routes: List<SavedRoute>, draft: SavedRouteDraft?): SaveRouteState {
    val scope = rememberCoroutineScope()
    var notice by rememberSaveable { mutableStateOf<SaveNotice?>(null) }
    var noticeName by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val saved = draft?.let { d -> routes.firstOrNull { it.matches(d) } }
    notice?.let { shown -> SaveRouteNotice(shown, noticeName) { notice = null } }
    val onClick: () -> Unit = click@{
        val target = draft ?: return@click
        if (saved != null) { noticeName = saved.name; notice = SaveNotice.ALREADY; return@click }
        if (saving) return@click
        saving = true
        scope.launch {
            try {
                when (val result = repository.save(target)) {
                    is SaveRouteResult.Saved -> { noticeName = result.route.name; notice = SaveNotice.SAVED }
                    is SaveRouteResult.AlreadySaved -> { noticeName = result.route.name; notice = SaveNotice.ALREADY }
                }
            } catch (_: SavedRouteLimitException) { notice = SaveNotice.LIMIT }
            catch (_: java.io.IOException) { notice = SaveNotice.ERROR }
            finally { saving = false }
        }
    }
    return SaveRouteState(draft, saved, onClick)
}

@Composable
private fun SaveRouteNotice(notice: SaveNotice, name: String, onDismiss: () -> Unit) {
    val title = when (notice) {
        SaveNotice.SAVED -> R.string.saved_routes_saved_title
        SaveNotice.ALREADY -> R.string.saved_routes_already_title
        SaveNotice.LIMIT, SaveNotice.ERROR -> R.string.saved_routes_save
    }
    val body = when (notice) {
        SaveNotice.SAVED -> stringResource(R.string.saved_routes_saved_detail, name)
        SaveNotice.ALREADY -> stringResource(R.string.saved_routes_already_detail, name)
        SaveNotice.LIMIT -> stringResource(R.string.saved_routes_limit)
        SaveNotice.ERROR -> stringResource(R.string.saved_routes_save_error)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("saved_route_notice"),
        // 제목과 본문은 어절 사이에서만 줄을 바꾸고, 대화상자 높이를 넘으면 본문만 스크롤한다(DESIGN 4.4, #346, #349).
        title = { WordText(stringResource(title), style = LocalTextStyle.current.headingByWords()) },
        text = { DialogBody("saved_route_notice_body") { WordText(body, style = MaterialTheme.typography.bodyMedium.bodyByWords()) } },
        confirmButton = { QuietButton(onClick = onDismiss) { Text(stringResource(R.string.common_ok)) } },
    )
}
