package com.sunseat.app.ui.navigation

import android.app.Application
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import com.sunseat.app.AppGraph
import com.sunseat.app.data.KakaoApis
import com.sunseat.app.data.favorites.DataStoreFavoritesRepository
import com.sunseat.app.data.favorites.FavoritesRepository
import com.sunseat.app.data.network.fixture
import com.sunseat.app.data.recent.DataStoreRecentPlacesRepository
import com.sunseat.app.data.recent.RecentPlacesRepository
import com.sunseat.app.data.settings.Settings
import com.sunseat.app.data.settings.SettingsRepository
import com.sunseat.app.data.update.ReleaseRepository
import com.sunseat.app.location.LocationProvider
import com.sunseat.app.location.LocationResult
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.FileSystem
import okio.Path.Companion.toPath

/** 메모리 설정 저장소. 화면 흐름 테스트에서 설정 화면이 바꾼 값을 그대로 다른 화면에 흘린다. */
class InMemorySettings(initial: Settings = Settings.DEFAULT) : SettingsRepository {
    override val settings = MutableStateFlow(initial)
    override val loaded = MutableStateFlow(true)
    override suspend fun update(transform: (Settings) -> Settings) = settings.update(transform)
}

/**
 * 가짜 앱 API 게이트웨이(#189: 앱은 앱 API 게이트웨이 하나로 네 API를 부른다). 응답은 모두 직접 만든 값(`src/test/resources/kakao`)이고 실제 응답이 아니다.
 * 경로별로 응답을 바꿔 끼워 오류·경로 없음 상태를 만든다.
 */
class FakeKakaoServer : AutoCloseable {
    private val server = MockWebServer()
    @Volatile var placeRequests = 0
    @Volatile var transitRequests = 0
    @Volatile var carRequests = 0
    @Volatile var places: () -> MockResponse = { json(fixture("kakao/place_keyword.json")) }
    @Volatile var transit: () -> MockResponse = { json(fixture("kakao/transit_routes.json")) }
    @Volatile var car: () -> MockResponse = { json(fixture("kakao/car_directions.json")) }
    /** 좌표→주소(#85). 직접 만든 주소 응답이며 실제 응답이 아니다. */
    @Volatile var addressRequests = 0
    @Volatile var address: () -> MockResponse = { json(fixture("kakao/coord2address.json")) }

    init {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.url.encodedPath) {
                "/kakao/local/search/keyword" -> { placeRequests++; places() }
                "/kakao/routing/publictraffic" -> { transitRequests++; transit() }
                "/kakao/navi/directions" -> { carRequests++; car() }
                "/kakao/local/geo/coord2address" -> { addressRequests++; address() }
                else -> MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    val apis: KakaoApis by lazy {
        val url = server.url("/").toString()
        KakaoApis(apiBaseUrl = url)
    }

    override fun close() = server.close()

    companion object {
        fun json(body: String, code: Int = 200): MockResponse = MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "application/json; charset=UTF-8")
            .body(body)
            .build()

        /** 연결을 끊어 클라이언트에서 네트워크 오류(IOException)가 나게 한다. */
        fun disconnect(): MockResponse = MockResponse.Builder().onResponseStart(SocketEffect.ShutdownConnection).build()
    }
}

/**
 * 가짜 단기예보 API(#263). 기본은 예보를 받지 못함(안내 없음)이라 날씨와 상관없는 흐름 테스트의 화면이 바뀌지 않는다.
 * [answer]를 바꿔 끼워 흐림·비, 지연(suspend), 실패를 만든다. 값은 직접 만든 것이다.
 */
class FakeForecastApi : com.sunseat.app.data.weather.ForecastApi {
    private val count = java.util.concurrent.atomic.AtomicInteger()
    val calls: Int get() = count.get()
    @Volatile var answer: suspend (com.sunseat.app.domain.weather.KmaGrid, com.sunseat.app.domain.weather.ForecastBase) -> com.sunseat.app.data.network.ApiResult<List<com.sunseat.app.domain.weather.ForecastSlot>> =
        { _, _ -> com.sunseat.app.data.network.ApiResult.Failure(com.sunseat.app.data.network.ApiError.NETWORK) }

    override suspend fun forecast(grid: com.sunseat.app.domain.weather.KmaGrid, base: com.sunseat.app.domain.weather.ForecastBase) =
        answer(grid, base).also { count.incrementAndGet() }
}

/** 흐름 테스트용 의존성. 즐겨찾기·최근 장소는 임시 폴더의 실제 DataStore 구현을 쓴다. */
class FlowTestGraph(
    app: Application,
    private val dir: File,
    val server: FakeKakaoServer,
    override val settings: InMemorySettings = InMemorySettings(),
    now: Instant = Instant.parse("2026-11-17T01:00:00Z"),
    override val locationProvider: LocationProvider = LocationProvider { LocationResult.Unavailable },
    /** 최신 릴리스(#219). 기본은 네트워크 없음(null)이라 실제 GitHub에 접속하지 않는다. */
    override val releases: ReleaseRepository = ReleaseRepository { null },
    override val installedVersionName: String = "0.1.0",
    /** 앞 버전 위에 덮어 설치했는지(#221). 기본은 처음 설치라 바뀐 점을 띄우지 않는다. */
    override val installedAsUpdate: Boolean = false,
) : AppGraph(app), AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private fun store(name: String) = PreferenceDataStoreFactory.create(
        storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) { File(dir, "$name.preferences_pb").absolutePath.toPath() },
        scope = scope,
    )
    override val favorites: FavoritesRepository = DataStoreFavoritesRepository(store("favorites"), scope)
    override val recent: RecentPlacesRepository = DataStoreRecentPlacesRepository(store("recent"), scope)
    /** 자주 가는 경로(#222)도 임시 폴더의 실제 DataStore 구현을 쓴다. */
    override val savedRoutes: com.sunseat.app.data.routes.SavedRoutesRepository = com.sunseat.app.data.routes.DataStoreSavedRoutesRepository(store("saved_routes"), scope)
    override val kakao: KakaoApis get() = server.apis
    override var clock: Clock = Clock.fixed(now, ZoneId.systemDefault())
    /** 날씨 판정(#263): 가짜 예보 API와 이 그래프의 시각으로 만든다. */
    val forecast = FakeForecastApi()
    override val weather: com.sunseat.app.data.weather.WeatherAdvisor = com.sunseat.app.data.weather.WeatherAdvisor(forecast) { clock.instant() }

    override fun close() {
        scope.cancel()
        server.close()
    }
}
