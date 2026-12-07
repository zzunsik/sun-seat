package com.sunseat.app.data.settings

import com.sunseat.app.domain.BenchPreference
import com.sunseat.app.domain.SunGoal
import com.sunseat.app.domain.TravelMode
import kotlinx.coroutines.flow.StateFlow

enum class ThemeMode { SYSTEM, LIGHT, DARK }
data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val goal: SunGoal = SunGoal.AVOID,
    val mode: TravelMode = TravelMode.TRANSIT,
    val benchPreference: BenchPreference = BenchPreference.AVOID_BACK,
    /** 앱을 열 때 새 버전 확인(UPD-01, UPD-02). 처음 값은 켬이다. */
    val updateCheckEnabled: Boolean = true,
    /** 마지막으로 최신 릴리스를 읽은 시각. 실패한 확인은 남기지 않는다. */
    val updateCheckedAt: java.time.Instant? = null,
    /** 마지막 확인에서 읽은 최신 정식 릴리스의 `versionName`(예: `0.2.0`). */
    val latestReleaseVersion: String? = null,
    /** "이 버전 건너뛰기"로 고른 `versionName`(UPD-05). */
    val skippedReleaseVersion: String? = null,
    /** "바뀐 점"을 마지막으로 본(또는 처음 설치한) `versionName`(#221). 없으면 기록 전이다. */
    val whatsNewSeenVersion: String? = null,
) {
    companion object { val DEFAULT = Settings() }
}
interface SettingsRepository {
    val settings: StateFlow<Settings>
    val loaded: StateFlow<Boolean>
    suspend fun update(transform: (Settings) -> Settings)
}
