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
    /**
     * 자리 결과의 날씨 판정(#263). 같은 격자·발표분 예보를 기억하므로 앱 전체에서 객체 하나를 쓴다.
     * 흐름 테스트는 가짜 예보 API와 고정 시각으로 바꾼다.
     */
    open val weather: com.sunseat.app.data.weather.WeatherAdvisor by lazy { com.sunseat.app.data.weather.WeatherAdvisor.create(now = { clock.instant() }) }
    /** 최신 릴리스 태그를 읽는 곳(#219). 흐름 테스트는 네트워크 없이 가짜로 바꾼다. */
    open val releases: com.sunseat.app.data.update.ReleaseRepository by lazy { com.sunseat.app.data.update.GitHubReleaseRepository() }
    /** 설치된 앱의 versionName. 흐름 테스트는 낮은 값을 넣어 새 버전 안내를 만든다. */
    open val installedVersionName: String get() = BuildConfig.VERSION_NAME
    val updateChecker: com.sunseat.app.data.update.UpdateChecker by lazy {
        com.sunseat.app.data.update.UpdateChecker(settings, releases, installedVersionName) { clock.instant() }
    }

    /**
     * 이 설치가 앞 버전 위에 덮어 설치한 것인지(#221). 바뀐 점 기록을 남기기 전 버전(0.1.0)에서 올라온 사용자는 기록이 없어
     * 처음 설치와 구별되지 않으므로 설치 시각과 마지막 업데이트 시각을 견준다. 흐름 테스트는 값을 넣는다.
     */
    open val installedAsUpdate: Boolean by lazy {
        try {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            info.lastUpdateTime > info.firstInstallTime
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            false
        }
    }
    val whatsNew: com.sunseat.app.data.update.WhatsNewTracker by lazy {
        com.sunseat.app.data.update.WhatsNewTracker(settings, installedVersionName, installedAsUpdate, com.sunseat.app.ui.update.WhatsNewNotes.versions)
    }

    /** 바뀐 점을 닫았다(#221). 화면이 곧 사라져도 저장이 끝나도록 앱 범위에서 남긴다. */
    fun markWhatsNewSeen() {
        applicationScope.launch { whatsNew.markSeen() }
    }

    /** 앱을 열 때 새 버전을 확인한다(UPD-01). 자동 확인이 꺼져 있거나 24시간 안에 확인했으면 하지 않고, 결과를 띄우지 않는다. */
    fun checkForUpdateIfDue() {
        applicationScope.launch { updateChecker.checkIfDue() }
    }
}
