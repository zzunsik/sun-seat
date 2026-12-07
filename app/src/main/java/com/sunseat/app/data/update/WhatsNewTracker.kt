package com.sunseat.app.data.update

import com.sunseat.app.data.settings.SettingsRepository
import com.sunseat.app.domain.update.WhatsNewLaunch
import com.sunseat.app.domain.update.whatsNewOnLaunch
import java.io.IOException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 업데이트 뒤 "바뀐 점"을 한 번 보이는 기록(#221). 마지막으로 본 버전은 설정 저장소에 남긴다.
 *
 * @param installedVersionName 설치된 앱의 `versionName`.
 * @param installedAsUpdate 이 설치가 앞 버전 위에 덮어 설치한 것인지. 기록을 남기기 전 버전(0.1.0)에서 올라온 사용자를
 *   처음 설치와 구별한다.
 * @param notedVersions 앱 리소스에 내용이 있는 버전들.
 */
class WhatsNewTracker(
    private val settings: SettingsRepository,
    private val installedVersionName: String,
    private val installedAsUpdate: Boolean,
    private val notedVersions: Collection<String>,
) {
    private val lock = Mutex()
    // 닫은 뒤 저장이 끝나기 전에 화면이 다시 만들어져도(회전 등) 다시 띄우지 않는다.
    @Volatile private var dismissed = false

    /**
     * 앱을 열 때 부른다. 보일 버전을 돌려주고, 없으면 null이다. 처음 설치처럼 보이지 않을 때 기록이 필요하면 여기서 남긴다.
     * 보인 내용은 [markSeen]을 부를 때까지 본 것으로 남기지 않는다(닫기 전에 앱이 끝나면 다음에 다시 보인다).
     */
    suspend fun onLaunch(): String? = lock.withLock {
        if (dismissed) return@withLock null
        settings.loaded.first { it }
        when (val launch = whatsNewOnLaunch(installedVersionName, settings.settings.value.whatsNewSeenVersion, installedAsUpdate, notedVersions)) {
            is WhatsNewLaunch.Show -> launch.version
            WhatsNewLaunch.Record -> { save(); null }
            WhatsNewLaunch.Nothing -> null
        }
    }

    /** 바뀐 점을 닫았다. 설치된 버전을 본 것으로 남겨 다시 띄우지 않는다. */
    suspend fun markSeen() {
        dismissed = true
        lock.withLock { save() }
    }

    private suspend fun save() {
        try {
            settings.update { it.copy(whatsNewSeenVersion = installedVersionName) }
        } catch (_: IOException) {
            // 저장하지 못하면 다음에 앱을 열 때 다시 보인다. 다른 기능에는 영향이 없다.
        }
    }
}
