package com.sunseat.app.ui.result

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.sunseat.app.ui.text.word
import com.sunseat.app.ui.text.label
import com.sunseat.app.R
import com.sunseat.app.domain.LegAdvice
import com.sunseat.app.domain.Mode
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import com.sunseat.app.domain.TripAdvice
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.ui.candidates.ChosenRoute
import com.sunseat.app.ui.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 결과 화면을 ViewModel과 연결한다. */
@Composable
fun ResultRoute(
    graph: com.sunseat.app.AppGraph,
    request: TripRequest,
    chosen: ChosenRoute,
    onBack: () -> Unit,
    onRestart: () -> Unit,
    modifier: Modifier = Modifier,
    onSettings: () -> Unit = {},
    onSimulation: (TripResult) -> Unit = {},
    onSchedule: (java.time.LocalDateTime?, SunGoal) -> Unit = { _, _ -> },
    calculationRevision: Long = 0,
    originIsCurrentLocation: Boolean = false,
    destinationIsCurrentLocation: Boolean = false,
    resultSlot: ResultSlot = viewModel { ResultSlot() },
    viewModel: ResultViewModel = viewModel(
        viewModelStoreOwner = resultSlot.owner(resultKey(request, chosen, calculationRevision)),
        factory = viewModelFactory { initializer { ResultViewModel(request, chosen, now = { graph.clock.instant() }, settings = graph.settings.settings, weather = graph.weather::weather) } },
    ),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    // #273: 지금 키가 화면에 반영된 뒤 앞 키(바꾸기 전 출발 시각)의 결과 ViewModel을 정리한다.
    val resultKey = resultKey(request, chosen, calculationRevision)
    SideEffect { resultSlot.keepOnly(resultKey) }
    val context = LocalContext.current
    // #222: 지금 보는 여정(햇빛 목적은 결과에서 바꾼 값)을 저장한다. 기본 이름은 "출발 → 도착".
    val savedRoutes by graph.savedRoutes.routes.collectAsStateWithLifecycle()
    val defaultName = androidx.compose.ui.res.stringResource(R.string.saved_routes_default_name, request.origin.name, request.destination.name)
    val draft = com.sunseat.app.ui.routes.savedRouteDraft(request, state.goal, defaultName, originIsCurrentLocation, destinationIsCurrentLocation)
    val saveRoute = com.sunseat.app.ui.routes.rememberSaveRoute(graph.savedRoutes, savedRoutes, draft)
    val scope = rememberCoroutineScope()
    // 공유를 누르면 카드 그림을 뜨는 동안만 화면 밖 카드를 둔다(#223). 연달아 눌러도 한 번만 공유한다.
    // #264: 누른 순간의 여정·결과·날씨를 함께 잡아 카드와 글이 같은 값을 쓴다. 그 뒤 예보가 와도 이번 공유에는 넣지 않는다.
    var sharing by remember { mutableStateOf<ShareSnapshot?>(null) }
    val chooserTitle = stringResource(R.string.result_share_chooser)
    Box(modifier) {
        // #347: 저장된 화면 상태(스크롤 위치, 이미 나타났는지)는 이 결과 항목의 것만 되살린다.
        key(resultSlot.id) {
            ResultScreen(
                now = java.time.LocalDateTime.now(graph.clock),
                request = request,
                state = state,
                routeSaved = if (saveRoute.draft == null) null else saveRoute.saved != null,
                actions = ResultActions(
                    onSettings = onSettings,
                    onSimulation = { state.result?.let(onSimulation) },
                    onSchedule = { value -> onSchedule(value, state.goal) },
                    onBack = onBack,
                    onRestart = onRestart,
                    onShare = { if (sharing == null) sharing = ShareSnapshot.of(request, state) },
                    setGoal = viewModel::setGoal,
                    onSaveRoute = saveRoute.onClick,
                ),
            )
        }
        sharing?.let { snapshot ->
            ShareHost(snapshot, ZoneId.systemDefault()) { text, image ->
                scope.launch {
                    val uri = image?.let { withContext(Dispatchers.IO) { runCatching { saveShareImage(context, it.asAndroidBitmap()) }.getOrNull() } }
                    try {
                        context.startActivity(shareIntent(text, uri, chooserTitle))
                    } finally {
                        sharing = null
                    }
                }
            }
        }
    }
}

/** 결과 ViewModel의 키. 여정·경로·계산 revision이 같으면(회전·재구성) 같은 ViewModel을 쓴다. */
private fun resultKey(request: TripRequest, chosen: ChosenRoute, calculationRevision: Long): String =
    request.toString() + chosen.hashCode() + ":" + calculationRevision

/**
 * 결과 화면 항목의 결과 ViewModel 자리(#273). 키(여정·경로·계산 revision)마다 [ResultViewModel]을 담을 store를 둔다.
 * 출발 시각을 바꿔 새 키가 화면에 반영되면 [keepOnly]로 앞 키의 ViewModel을 정리해 그 계산·설정 구독·날씨 요청을 멈춘다.
 * 이 자리는 내비게이션 항목의 ViewModelStore에 있어 화면 회전·재구성에는 그대로 남고, 결과 화면을 떠나면 함께 정리된다.
 */
class ResultSlot : ViewModel() {
    /**
     * 이 결과 항목의 이름(#347). 회전·글자 크기 변경에는 그대로이고 앱 프로세스가 다시 만들어지면 달라진다.
     * 프로세스가 다시 만들어진 뒤 같은 여정을 새로 열면 앞 프로세스에서 저장한 스크롤 위치가 되살아나지 않는다.
     */
    val id: String = java.util.UUID.randomUUID().toString()
    private val stores = LinkedHashMap<String, ViewModelStore>()

    /** [key]의 ViewModel을 담을 주인. 다른 키의 ViewModel은 [keepOnly]가 부를 때까지 그대로 둔다. */
    fun owner(key: String): ViewModelStoreOwner {
        val store = stores.getOrPut(key) { ViewModelStore() }
        return object : ViewModelStoreOwner {
            override val viewModelStore: ViewModelStore = store
        }
    }

    /** [key]가 화면에 반영된 뒤 부른다. 다른 키의 ViewModel을 모두 정리한다. */
    fun keepOnly(key: String) {
        stores.keys.filter { it != key }.forEach { stores.remove(it)?.clear() }
    }

    override fun onCleared() {
        stores.values.forEach { it.clear() }
        stores.clear()
    }
}

/**
 * 공유 한 번에 보낼 값(#264). 공유를 누른 순간의 [ResultUiState]에서 결과와 그 결과의 날씨 판정을 함께 잡는다.
 * 카드([ShareCard])와 글([shareText])이 이 값 하나를 읽어 둘의 안내가 어긋나지 않는다. 결과가 없으면 공유하지 않는다.
 */
internal data class ShareSnapshot(val request: TripRequest, val result: TripResult, val weather: TripWeather?) {
    companion object {
        fun of(request: TripRequest, state: ResultUiState): ShareSnapshot? = state.result?.let { ShareSnapshot(request, it, state.weather) }
    }
}

/**
 * 공유 한 번: [snapshot]의 카드를 화면 밖에서 떠서 같은 [snapshot]으로 만든 글과 함께 [onReady]에 넘긴다(#223, #264).
 * 카드와 글은 이 스냅숏만 읽는다. 그림을 뜨지 못하면 그림 없이(null) 넘긴다.
 */
@Composable
internal fun ShareHost(snapshot: ShareSnapshot, zone: ZoneId, onReady: (text: String, image: ImageBitmap?) -> Unit) {
    val context = LocalContext.current
    OffscreenCapture(onCaptured = { image ->
        onReady(shareText(context, snapshot.request, snapshot.result, zone, snapshot.weather), image)
    }) { ShareCard(snapshot.request, snapshot.result, zone, weather = snapshot.weather) }
}

/**
 * 공유 문구: 경로·출발 시각·목적·결론·추천대로 앉았을 때 시간·구간별·눈부심.
 * [weather]에 안내가 있으면 서명 바로 앞에 결과 화면과 같은 요약 한 줄과 "출처: 기상청"을 한 줄씩 둔다(#264, WTH-07·08).
 * 없으면(null·안내 없음·해 없음) 그 두 줄 없이 #263 전과 같다. docs/DESIGN.md 12.4 "공유 카드"
 */
internal fun shareText(context: Context, request: TripRequest, result: TripResult, zone: ZoneId = ZoneId.systemDefault(), weather: TripWeather? = null): String {
    val time = result.departure.atZone(zone).format(DateTimeFormatter.ofPattern("M/d HH:mm"))
    val (res, arg) = headlineRes(context, request, result)
    val conclusion = if (arg != null) context.getString(res, arg) else context.getString(res)
    val goal = context.getString(if (result.goal == SunGoal.AVOID) R.string.input_goal_avoid else R.string.input_goal_seek)
    fun oneLine(value: String) = value.replace(Regex("\\s+"), " ").trim()
    fun brief(value: String): String {
        val text = oneLine(value)
        return if (text.length <= 12) text else text.take(11) + "…"
    }
    val lines = mutableListOf(
        context.getString(R.string.share_route, oneLine(request.origin.name), oneLine(request.destination.name), time),
        context.getString(R.string.share_goal, goal, conclusion),
        if (!(result.shadeIfFollowed + result.sunIfFollowed).isZero) context.getString(R.string.share_exposure, formatDuration(context, result.shadeIfFollowed, zeroOk = true), formatDuration(context, result.sunIfFollowed, zeroOk = true))
        else context.getString(R.string.result_no_outdoor_detail),
    )
    val recommendations = result.legs.mapNotNull { leg ->
        val sit = leg.advice as? LegAdvice.Sit ?: return@mapNotNull null
        val where = when {
            request.mode != TravelMode.TRANSIT -> sit.carSeats.label(context)
            leg.leg.mode == Mode.SUBWAY -> context.getString(R.string.share_bench, sit.side.word(context))
            else -> context.getString(R.string.share_window, sit.side.word(context))
        }
        val name = if (leg.leg.startName.isBlank()) context.getString(R.string.common_car) else brief(leg.leg.endName)
        "$name: $where"
    }
    if (recommendations.isNotEmpty()) {
        val parts = recommendations.take(2).toMutableList()
        if (recommendations.size > 2) parts += context.getString(R.string.share_more, recommendations.size - 2)
        lines += "- " + parts.joinToString(" · ")
    }
    val risks = mutableListOf<String>()
    if (!result.aheadSun.isZero) risks += context.getString(R.string.share_ahead, formatDuration(context, result.aheadSun))
    result.glare.firstOrNull()?.let { g ->
        val totalMin = java.time.Duration.between(result.departure, result.modeledArrival).toMinutes()
        var text = when {
            g.fromMinute == 0L && g.toMinute >= totalMin -> context.getString(R.string.share_glare_whole)
            g.fromMinute == 0L -> context.getString(R.string.share_glare_start, g.toMinute)
            else -> context.getString(R.string.share_glare_after, g.fromMinute, g.toMinute)
        }
        if (result.glare.size > 1) text += " · " + context.getString(R.string.share_more, result.glare.size - 1)
        risks += text
    }
    if (risks.isNotEmpty()) lines += risks.joinToString(" · ")
    weather?.let { weatherSummaryRes(result, it) }?.let { res ->
        lines += context.getString(res)
        lines += context.getString(R.string.result_weather_source)
    }
    lines += "— " + context.getString(R.string.app_name)
    return lines.joinToString("\n") { oneLine(it) }
}
