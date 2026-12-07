package com.sunseat.app.domain.update

/**
 * 앱을 열 때 "바뀐 점"을 어떻게 할지(#221).
 * 버전 비교는 새 버전 확인(#219)과 같은 [ReleaseVersion] 규칙을 쓴다(각 자리를 정수로, `0.10.0` > `0.9.0`).
 */
sealed interface WhatsNewLaunch {
    /** [version]의 바뀐 점을 보인다. 닫으면 설치된 버전을 본 것으로 남긴다. */
    data class Show(val version: String) : WhatsNewLaunch

    /** 보이지 않고 설치된 버전만 본 것으로 남긴다(처음 설치, 보일 내용이 없는 업데이트). */
    data object Record : WhatsNewLaunch

    /** 아무것도 하지 않는다(같은 버전·낮은 버전, 버전 규칙에 맞지 않음). */
    data object Nothing : WhatsNewLaunch
}

/**
 * 앱을 열 때 바뀐 점을 보일지 정한다(#221).
 *
 * - 설치된 [installedVersionName]이 마지막으로 본 [lastSeenVersionName]보다 높으면, 그 사이(마지막으로 본 버전 초과 ~
 *   설치된 버전 이하)에 내용이 있는 가장 높은 버전을 보인다. 사이에 내용이 없으면(버그 수정 릴리스) 기록만 한다.
 * - 같거나 낮은 버전이면 아무것도 하지 않는다. 낮은 버전으로 되돌렸다가 다시 올려도 이미 본 내용을 또 띄우지 않도록
 *   기록도 낮추지 않는다.
 * - 기록이 없으면 처음 설치로 보고 기록만 한다. 단 [installedAsUpdate]가 true면(기록을 남기기 전 버전, 예: 0.1.0에서
 *   업데이트했다) 처음 설치가 아니므로 설치된 버전까지의 내용을 보인다.
 * - 시험판(`0.2.0-rc.1`)은 같은 자리의 정식판 내용을 보인다. 시험판에서 본 내용은 정식판으로 올라와도 다시 보이지 않는다.
 *
 * @param notedVersions 앱 리소스에 내용이 있는 버전 이름들(예: `0.2.0`).
 */
fun whatsNewOnLaunch(
    installedVersionName: String,
    lastSeenVersionName: String?,
    installedAsUpdate: Boolean,
    notedVersions: Collection<String>,
): WhatsNewLaunch {
    val installed = ReleaseVersion.parse(installedVersionName) ?: return WhatsNewLaunch.Nothing
    val lastSeen = when {
        lastSeenVersionName != null -> ReleaseVersion.parse(lastSeenVersionName) ?: return WhatsNewLaunch.Record
        installedAsUpdate -> null
        else -> return WhatsNewLaunch.Record
    }
    if (lastSeen != null && installed <= lastSeen) return WhatsNewLaunch.Nothing
    val shown = notedVersions
        .mapNotNull(ReleaseVersion::parse)
        .filter { !it.isPrerelease && it <= installed.release && (lastSeen == null || it > lastSeen.release) }
        .maxOrNull()
    return if (shown != null) WhatsNewLaunch.Show(shown.name) else WhatsNewLaunch.Record
}

/** 설정의 "바뀐 점 보기"가 보일 버전: 설치된 버전 이하에서 내용이 있는 가장 높은 버전. 없으면 null이다. */
fun latestWhatsNew(installedVersionName: String, notedVersions: Collection<String>): String? {
    val installed = ReleaseVersion.parse(installedVersionName) ?: return null
    return notedVersions
        .mapNotNull(ReleaseVersion::parse)
        .filter { !it.isPrerelease && it <= installed.release }
        .maxOrNull()?.name
}

/** 시험판 번호를 뗀 정식판. */
private val ReleaseVersion.release: ReleaseVersion get() = copy(rc = null)
