package com.sunseat.app.data.weather

import com.sunseat.app.data.network.ApiError
import com.sunseat.app.data.network.ApiResult
import com.sunseat.app.data.network.kakaoCall
import com.sunseat.app.domain.weather.ForecastBase
import com.sunseat.app.domain.weather.ForecastSlot
import com.sunseat.app.domain.weather.KmaGrid
import com.sunseat.app.domain.weather.WeatherRules
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Query

/** 단기예보 한 발표분에서 격자 하나의 `SKY`·`PTY`를 받는다(요구사항 WTH-02, WTH-09). */
fun interface ForecastApi {
    suspend fun forecast(grid: KmaGrid, base: ForecastBase): ApiResult<List<ForecastSlot>>
}

/** 게이트웨이 `kma/vilage-fcst`(`workers/api/src/index.ts` `GROUPS.kma`). 앱은 이 네 인자만 보낸다. 키는 게이트웨이가 붙인다. */
internal interface KmaVilageForecastService {
    @GET(KmaForecastApi.ROUTE)
    suspend fun vilageForecast(
        @Query("nx") nx: Int,
        @Query("ny") ny: Int,
        @Query("base_date") baseDate: String,
        @Query("base_time") baseTime: String,
    ): Response<KmaResponse>
}

/**
 * 게이트웨이 `kma` 묶음으로 단기예보를 받는다. 기준 주소는 `<앱 API>/kma/`다.
 * 응답은 기상청 본문 그대로다(최대 약 140KB). Retrofit의 suspend 호출은 OkHttp 작업 스레드에서 본문을 읽어 해석하고,
 * 항목 고르기는 [Dispatchers.Default]에서 한다. 메인 스레드에서 해석하지 않는다.
 */
class KmaForecastApi internal constructor(private val service: KmaVilageForecastService) : ForecastApi {
    constructor(retrofit: Retrofit) : this(retrofit.create(KmaVilageForecastService::class.java))

    override suspend fun forecast(grid: KmaGrid, base: ForecastBase): ApiResult<List<ForecastSlot>> {
        // 게이트웨이 오류(403·404·429·502·503)와 네트워크 오류는 카카오 호출과 같은 방식으로 Failure가 된다.
        val response = kakaoCall({ service.vilageForecast(grid.nx, grid.ny, base.baseDate, base.baseTime) }) { ApiResult.Success(it) }
        if (response !is ApiResult.Success) return response as ApiResult.Failure
        val body = response.value.response
        if (body?.header?.resultCode != RESULT_OK) return ApiResult.Failure(ApiError.UNKNOWN, 200)
        val slots = withContext(Dispatchers.Default) { slots(body.body?.items?.item.orEmpty()) }
        // 정상 코드인데 쓸 값이 하나도 없으면 실패로 본다(성공으로 기억해 발표분 내내 다시 부르지 않는 일을 막는다).
        if (slots.isEmpty()) return ApiResult.Failure(ApiError.UNKNOWN, 200)
        return ApiResult.Success(slots)
    }

    companion object {
        /** 게이트웨이 `kma` 묶음 안의 경로. */
        const val ROUTE = "vilage-fcst"

        /** 기상청 정상 응답 코드. HTTP 200이어도 이 값이 아니면 실패다. */
        const val RESULT_OK = "00"

        /** 같은 예보 시각의 `SKY`·`PTY`를 묶는다. 둘 중 하나라도 없거나 숫자가 아닌 시각은 버린다. */
        internal fun slots(items: List<KmaItem>): List<ForecastSlot> {
            val sky = HashMap<Instant, Int>()
            val pty = HashMap<Instant, Int>()
            for (item in items) {
                val target = when (item.category) {
                    "SKY" -> sky
                    "PTY" -> pty
                    else -> continue
                }
                val time = WeatherRules.forecastTime(item.fcstDate ?: continue, item.fcstTime ?: continue) ?: continue
                val value = item.fcstValue?.trim()?.toIntOrNull() ?: continue
                target[time] = value
            }
            return sky.mapNotNull { (time, s) -> pty[time]?.let { ForecastSlot(time, s, it) } }.sortedBy { it.time }
        }
    }
}

@Serializable
internal data class KmaResponse(val response: KmaBody? = null)

@Serializable
internal data class KmaBody(val header: KmaHeader? = null, val body: KmaItemsBody? = null)

@Serializable
internal data class KmaHeader(val resultCode: String? = null)

@Serializable
internal data class KmaItemsBody(val items: KmaItems? = null)

@Serializable
internal data class KmaItems(val item: List<KmaItem> = emptyList())

/** 쓰는 칸만 읽는다. 나머지(`baseDate`, `nx` 등)는 무시한다. */
@Serializable
internal data class KmaItem(
    val category: String? = null,
    val fcstDate: String? = null,
    val fcstTime: String? = null,
    val fcstValue: String? = null,
)
