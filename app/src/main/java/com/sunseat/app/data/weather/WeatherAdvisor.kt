package com.sunseat.app.data.weather

import com.sunseat.app.BuildConfig
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.network.KakaoHttp
import com.sunseat.app.domain.TripResult
import com.sunseat.app.domain.weather.ForecastBase
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KmaGrid
import com.sunseat.app.domain.weather.LegWeather
import com.sunseat.app.domain.weather.TripWeather
import com.sunseat.app.domain.weather.WeatherNotice
import com.sunseat.app.domain.weather.WeatherRules
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 추천 결과의 탑승 구간마다 날씨 안내를 판정한다(요구사항 WTH-03~05, WTH-09, WTH-10).
 *
 * - 예보를 볼 구간은 [WeatherRules.targets], 발표분은 [ForecastBase.latestAt]으로 고른다.
 * - 같은 격자·같은 발표분은 한 번만 부른다. 한 경로 안에서도, 같은 객체로 다른 경로를 볼 때도 그렇다.
 *   동시에 같은 격자를 물어도 호출은 하나다. 먼저 부른 쪽이 취소되면 기다리던 쪽이나 새로 온 쪽 하나가 한 번 다시 부른다(#274). 받은 예보는 [MAX_CACHED]개까지 기억하고(넣은 순서로 밀어냄),
 *   실패는 기억하지 않아 다음 조회에서 다시 부른다. 캐시는 객체마다 있으므로 앱에서는 객체 하나를 계속 쓴다.
 * - 발표분은 기기 시각으로 고른다. 기기 시각이 발표 10분 뒤보다 앞서 있거나 기상청 게시가 늦으면 그 발표분은
 *   `resultCode` 오류로 실패하고 안내 없음이다. 직전 발표분으로 다시 부르지 않는다(호출 수를 늘리지 않으려고).
 * - 예보를 받지 못하면(앱 API 주소 없음, 네트워크 없음, 시간 초과, 429, 그 밖의 HTTP 오류, `resultCode` 오류,
 *   해석할 수 없는 응답) 그 격자의 구간은 [WeatherNotice.NONE]이다. 오류를 올리지 않는다. 취소만 그대로 전파한다.
 *
 * 화면은 추천을 먼저 보이고 이 결과를 따로 기다린다(WTH-10 "예보를 기다리느라 추천 표시를 늦추지 않는다").
 */
class WeatherAdvisor(
    private val api: ForecastApi,
    private val now: () -> Instant = Instant::now,
) {
    private val mutex = Mutex()
    private val cache = LinkedHashMap<Pair<KmaGrid, ForecastBase>, Slot>()

    suspend fun weather(result: TripResult): TripWeather {
        val targets = WeatherRules.targets(result).filter { it.grid.inForecastArea }
        if (targets.isEmpty()) return TripWeather.EMPTY
        val base = ForecastBase.latestAt(now())
        val byGrid = coroutineScope {
            targets.map { it.grid }.distinct().map { grid -> async { grid to slots(grid, base) } }.awaitAll().toMap()
        }
        return TripWeather(
            targets.map { target ->
                val slot = byGrid[target.grid]?.let { WeatherRules.nearest(it, target.boardingTime) }
                LegWeather(target.legIndex, WeatherRules.notice(slot))
            },
        )
    }

    /**
     * 이 격자·발표분의 예보. 받지 못하면 null.
     *
     * 같은 격자·발표분의 자리([Slot])는 하나이고, 먼저 맡은 한 쪽만 부르고 나머지는 그 결과를 기다린다.
     * 맡은 쪽이 실패하면 기다리던 쪽도 같은 실패(null)를 받고 다시 부르지 않는다.
     * 맡은 쪽이 취소되면(#274) 새 자리를 넘겨주고, 기다리던 쪽과 새로 온 쪽 중 한 쪽만 그 자리를 맡아 다시 부른다.
     * 그래서 취소 한 번에 다시 부르는 것은 많아야 한 번이다(게이트웨이 `kma` 묶음의 호출 한도).
     */
    private suspend fun slots(grid: KmaGrid, base: ForecastBase): List<ForecastSlot>? {
        val key = grid to base
        var slot = mutex.withLock {
            // 지난 발표분은 다시 쓰지 않으므로 지운다.
            cache.keys.removeAll { it.second != base }
            cache.getOrPut(key) { Slot() }.also {
                while (cache.size > MAX_CACHED) cache.remove(cache.keys.first())
            }
        }
        while (true) {
            if (slot.claim()) return fetch(key, slot)
            when (val fetched = slot.result.await()) {
                is Fetch.Done -> return fetched.slots
                is Fetch.Abandoned -> slot = fetched.next
            }
        }
    }

    /** 맡은 [slot]의 예보를 부른다. 끝나면(취소 포함) [slot]을 반드시 끝낸다. */
    private suspend fun fetch(key: Pair<KmaGrid, ForecastBase>, slot: Slot): List<ForecastSlot>? {
        var value: List<ForecastSlot>? = null
        var abandoned = false
        try {
            value = try {
                (api.forecast(key.first, key.second) as? ApiResult.Success)?.value
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            return value
        } catch (e: CancellationException) {
            // 이 코루틴이 취소됐을 때만 넘겨준다. 호출이 스스로 던진 취소(코루틴은 살아 있음)는 실패와 같다.
            abandoned = !currentCoroutineContext().isActive
            throw e
        } finally {
            // 취소되어도 정리는 끝까지 한다. 취소된 코루틴의 withLock은 락을 기다려야 하면 바로 던져서,
            // 실패 항목이 캐시에 남거나 [slot]이 끝나지 않아 함께 기다리던 쪽이 멈출 수 있다.
            withContext(NonCancellable) {
                val fetched = mutex.withLock {
                    if (abandoned) {
                        Fetch.Abandoned(Slot()).also { if (cache[key] === slot) cache[key] = it.next }
                    } else {
                        if (value == null && cache[key] === slot) cache.remove(key)
                        Fetch.Done(value)
                    }
                }
                slot.result.complete(fetched)
            }
        }
    }

    /** 격자·발표분 하나의 예보 자리. [claim]에 처음 성공한 한 쪽만 부른다. */
    private class Slot {
        private val claimed = AtomicBoolean(false)
        val result = CompletableDeferred<Fetch>()
        fun claim(): Boolean = claimed.compareAndSet(false, true)
    }

    /** 자리 하나의 결과. 실패도 [Done]이다(값이 null). 맡은 쪽이 취소되면 [Abandoned]로 다음 자리를 넘긴다. */
    private sealed interface Fetch {
        data class Done(val slots: List<ForecastSlot>?) : Fetch
        class Abandoned(val next: Slot) : Fetch
    }

    companion object {
        /** 기억해 두는 격자 수. 경로 하나의 탑승 구간은 대개 1~4개다. */
        const val MAX_CACHED = 16

        /** 게이트웨이 `kma/` 묶음 이름. 게이트웨이 `GROUPS.kma`와 같다. */
        const val GROUP_PATH = "kma/"

        /**
         * 빌드 설정의 앱 API 주소로 만든다. 주소가 비어 있으면 요청을 보내지 않고 모든 구간이 안내 없음이다.
         * 연결·읽기 시간 제한은 카카오 호출과 같다(연결 10초, 읽기 20초).
         */
        fun create(apiBaseUrl: String = BuildConfig.SUNSEAT_API_BASE_URL, now: () -> Instant = Instant::now): WeatherAdvisor {
            val baseUrl = KakaoHttp.apiBaseUrl(apiBaseUrl)
            val retrofit = KakaoHttp.retrofit(
                (baseUrl ?: KakaoHttp.UNCONFIGURED_BASE_URL) + GROUP_PATH,
                KakaoHttp.okHttpClient(configured = baseUrl != null),
            )
            return WeatherAdvisor(KmaForecastApi(retrofit), now)
        }
    }
}
