package com.sunseat.app.data.update

import com.sunseat.app.data.settings.SettingsRepository
import com.sunseat.app.domain.update.ReleaseVersion
import com.sunseat.app.domain.update.availableUpdate
import com.sunseat.app.domain.update.isUpdateCheckDue
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 설정에서 직접 확인한 결과(UPD-02, UPD-06). */
sealed interface UpdateCheckResult {
    /** 설치된 것보다 높은 정식판이 있다. */
    data class Available(val version: ReleaseVersion) : UpdateCheckResult

    /** 설치된 버전이 최신이다. */
    data object UpToDate : UpdateCheckResult

    /** 네트워크가 없거나 응답을 읽지 못했다. */
    data object Failed : UpdateCheckResult
}

/**
 * 새 버전 확인(UPD-01~UPD-06, #219). 읽은 최신 버전과 확인한 시각은 설정 저장소에 남기고,
 * 첫 화면은 그 값으로 안내 줄을 보인다([availableUpdate]).
 *
 * 확인에 실패하면 시각을 남기지 않는다. 다음에 앱을 열 때 다시 확인한다.
 *
 * @param installedVersionName 설치된 앱의 `versionName`.
 */
class UpdateChecker(
    private val settings: SettingsRepository,
    private val releases: ReleaseRepository,
    private val installedVersionName: String,
    private val clock: () -> Instant = Instant::now,
) {
    // 화면이 다시 만들어지며 거의 동시에 두 번 불러도 요청은 한 번만 보낸다(두 번째는 기록된 시각을 보고 건너뛴다).
    private val lock = Mutex()

    /** 앱을 열 때 부른다. 자동 확인이 켜져 있고 차례가 됐을 때만 확인한다. 결과를 띄우지 않는다(UPD-06). */
    suspend fun checkIfDue() = lock.withLock {
        settings.loaded.first { it }
        val current = settings.settings.value
        if (!isUpdateCheckDue(current.updateCheckEnabled, current.updateCheckedAt, clock())) return@withLock
        fetch()
    }

    /**
     * 설정의 "새 버전 확인". 자동 확인 설정과 상관없이 바로 확인한다(UPD-02).
     * 건너뛰기로 고른 버전도 알린다. 사용자가 직접 물었기 때문이다.
     */
    suspend fun checkNow(): UpdateCheckResult = lock.withLock {
        val latest = fetch() ?: return@withLock UpdateCheckResult.Failed
        val update = availableUpdate(installedVersionName, latest.name, skippedVersionName = null)
        if (update != null) UpdateCheckResult.Available(update) else UpdateCheckResult.UpToDate
    }

    /** 최신 릴리스를 읽어 남긴다. 실패하거나 태그가 버전 규칙에 맞지 않으면 null이다. */
    private suspend fun fetch(): ReleaseVersion? {
        val latest = releases.latestReleaseTag()?.let(ReleaseVersion::parseTag) ?: return null
        val at = clock()
        try {
            settings.update { it.copy(updateCheckedAt = at, latestReleaseVersion = latest.name) }
        } catch (_: IOException) {
            // 저장하지 못하면 다음에 다시 확인한다. 읽은 결과는 직접 확인한 사용자에게 그대로 알린다.
        }
        return latest
    }
}
