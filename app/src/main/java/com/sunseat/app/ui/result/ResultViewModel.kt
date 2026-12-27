package com.sunseat.app.ui.result

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TripAdvisor
import com.sunseat.app.domain.TripRequest
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.departureInstant
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherRules
import com.sunseat.app.ui.candidates.ChosenRoute
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

data class ResultUiState(
    val goal: SunGoal,
    /** 출발 시각(계산 전에도 부제에 쓴다) */
    val departure: Instant,
    val result: TripResult? = null,
    /**
     * [result]의 날씨 판정(#263). null은 아직 받는 중, [TripWeather.EMPTY]는 안내 없음(받지 못함 포함)이다.
     * 언제나 지금 [result]에 대한 값이다. 결과가 바뀌면 앞선 판정은 지우고 새로 받는다.
     * 공유 카드·공유 글(#264)도 이 값을 읽는다.
     */
    val weather: TripWeather? = null,
)

/**
 * 결과 계산. 출발 시각이 없으면 "지금". 피하기/받기를 바꾸면 바로 다시 계산한다.
 *
 * 날씨(#263, WTH-10): 결과를 상태에 넣은 뒤 따로 [weather]를 부른다. 추천은 예보를 기다리지 않는다.
 * 결과가 바뀌면 앞선 요청을 취소하고 새 결과로 다시 부른다. 예보를 볼 구간(승차 지점·시각)이 같으면
 * (피하기/받기 전환 등) 이미 받은 판정을 그대로 둔다. 늦게 온 판정은 지금 결과의 구간과 다르면 버린다.
 * 출발 시각·경로가 바뀌면 화면이 다른 키로 새 ViewModel을 만들어 새로 부르고, 화면은 새 ViewModel의 상태만 읽는다.
 * 앞 ViewModel은 새 ViewModel이 화면에 반영되면 바로 정리되어 계산·설정 구독·날씨 요청이 멈춘다([ResultSlot], #273). 화면 회전·재구성에서는 ViewModel이 남아 다시 부르지 않는다.
 */
class ResultViewModel(
    private val request: TripRequest,
    private val chosen: ChosenRoute,
    private val advisor: TripAdvisor = TripAdvisor(),
    now: () -> Instant = { Instant.now() },
    zone: ZoneId = ZoneId.systemDefault(),
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    settings: kotlinx.coroutines.flow.Flow<com.sunseat.app.data.settings.Settings> = kotlinx.coroutines.flow.flowOf(com.sunseat.app.data.settings.Settings.DEFAULT),
    /** 결과의 날씨 판정. 예외를 던지지 않는다(취소만 전파). 앱은 `WeatherAdvisor.weather`를 넘긴다. */
    private val weather: suspend (TripResult) -> TripWeather = { TripWeather.EMPTY },
) : ViewModel() {

    private val departure: Instant = request.departureInstant(chosen.cachedResult?.departure ?: now(), zone)
    private val cached = chosen.cachedResult?.takeIf { it.goal == request.goal && it.departure == departure }
    private val _state = MutableStateFlow(ResultUiState(goal = request.goal, departure = departure, result = cached))
    val state: StateFlow<ResultUiState> = _state.asStateFlow()
    private var job: Job? = null
    private var weatherJob: Job? = null

    private var benchPreference = chosen.preference
    init {
        if (cached == null) recompute() else fetchWeather(cached)
        viewModelScope.launch {
            settings.collect { defaults ->
                if (benchPreference != defaults.benchPreference) {
                    benchPreference = defaults.benchPreference
                    recompute()
                }
            }
        }
    }

    fun setGoal(goal: SunGoal) {
        if (goal == _state.value.goal) return
        _state.update { it.copy(goal = goal) }
        recompute()
    }

    private fun recompute() {
        job?.cancel()
        val goal = _state.value.goal
        val preference = benchPreference
        job = viewModelScope.launch {
            val result = withContext(compute) { advisor.advise(chosen.route, departure, goal, benchPreference = preference, totalDuration = chosen.totalDuration, travelMode = request.mode) }
            show(result)
        }
    }

    /** 새 결과를 보이고 날씨를 맞춘다. 예보를 볼 구간이 같으면 받은 판정(또는 진행 중인 요청)을 이어 쓴다. */
    private fun show(result: TripResult) {
        val previous = _state.value.result
        val sameTargets = previous != null && WeatherRules.targets(previous) == WeatherRules.targets(result)
        _state.update { it.copy(result = result, weather = if (sameTargets) it.weather else null) }
        if (!sameTargets) fetchWeather(result)
    }

    private fun fetchWeather(result: TripResult) {
        weatherJob?.cancel()
        weatherJob = viewModelScope.launch {
            val value = weather(result)
            // 취소가 늦어 옛 결과의 판정이 돌아와도 지금 결과의 것이 아니면 버린다.
            _state.update { current -> if (current.result?.let(WeatherRules::targets) == WeatherRules.targets(result)) current.copy(weather = value) else current }
        }
    }
}
