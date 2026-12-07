package com.sunseat.app

import android.app.Application
import com.sunseat.app.data.KakaoApis
import com.sunseat.app.location.LocationProvider
import kotlinx.coroutines.launch

/** 앱 전역 의존성. 화면은 인터페이스만 받아서 테스트에서 가짜로 바꾼다. */
class SunSeatApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.KAKAO_NATIVE_APP_KEY.isNotBlank()) {
            com.kakao.vectormap.KakaoMapSdk.init(this, BuildConfig.KAKAO_NATIVE_APP_KEY)
        }
    }

    val graph: AppGraph by lazy { AppGraph(this) }
}

/** 화면 흐름 테스트(#60)는 하위 클래스로 저장소·카카오 API·위치를 가짜로 바꾼다. */
open class AppGraph(app: Application) {
    private val applicationScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    open val favorites: com.sunseat.app.data.favorites.FavoritesRepository by lazy { com.sunseat.app.data.favorites.DataStoreFavoritesRepository(app, applicationScope) }
    open val settings: com.sunseat.app.data.settings.SettingsRepository by lazy { com.sunseat.app.data.settings.DataStoreSettingsRepository(app, applicationScope) }
    open val recent: com.sunseat.app.data.recent.RecentPlacesRepository by lazy { com.sunseat.app.data.recent.DataStoreRecentPlacesRepository(app, applicationScope) }
    /** 자주 가는 경로(#222). 기기에만 저장한다. */
    open val savedRoutes: com.sunseat.app.data.routes.SavedRoutesRepository by lazy { com.sunseat.app.data.routes.DataStoreSavedRoutesRepository(app, applicationScope) }
    open val kakao: KakaoApis by lazy { KakaoApis() }
    open val locationProvider: LocationProvider by lazy { LocationProvider(app) }
    /** 경로 후보·결과의 "지금". 흐름 테스트는 고정 시각을 넣어 해 위치를 정한다. */
    open val clock: java.time.Clock get() = java.time.Clock.systemDefaultZone()
    /** 최신 릴리스 태그를 읽는 곳(#219). 흐름 테스트는 네트워크 없이 가짜로 바꾼다. */
    open val releases: com.sunseat.app.data.update.ReleaseRepository by lazy { com.sunseat.app.data.update.GitHubReleaseRepository() }
    /** 설치된 앱의 versionName. 흐름 테스트는 낮은 값을 넣어 새 버전 안내를 만든다. */
    open val installedVersionName: String get() = BuildConfig.VERSION_NAME
    val updateChecker: com.sunseat.app.data.update.UpdateChecker by lazy {
        com.sunseat.app.data.update.UpdateChecker(settings, releases, installedVersionName) { clock.instant() }
    }

    /** 앱을 열 때 새 버전을 확인한다(UPD-01). 자동 확인이 꺼져 있거나 24시간 안에 확인했으면 하지 않고, 결과를 띄우지 않는다. */
    fun checkForUpdateIfDue() {
        applicationScope.launch { updateChecker.checkIfDue() }
    }
}
