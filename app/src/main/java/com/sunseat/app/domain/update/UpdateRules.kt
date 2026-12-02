package com.sunseat.app.domain.update

import java.time.Duration
import java.time.Instant

/**
 * 릴리스 버전(`AGENTS.md` "릴리스" > "버전 번호"). `MAJOR.MINOR.PATCH` 또는 시험판 `MAJOR.MINOR.PATCH-rc.N`이다.
 *
 * 규칙은 `scripts/release-version.mjs`의 `parseVersionName`과 같다. 앞자리에 0을 붙이지 않고, MINOR와 PATCH는 0~99,
 * versionCode(`MAJOR × 10000 + MINOR × 100 + PATCH`)는 [MAX_VERSION_CODE] 이하다.
 * 두 구현이 어긋나면 `ReleaseVersionScriptParityTest`와 `node --test scripts/release-version.test.mjs`가 같은 사례 파일
 * (`scripts/release-version-cases.json`)로 실패한다.
 */
data class ReleaseVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    /** 시험판 번호(`-rc.N`). 정식판이면 null이다. */
    val rc: Long? = null,
) : Comparable<ReleaseVersion> {
    val isPrerelease: Boolean get() = rc != null

    /** `versionName`으로 적는 값. 예: `0.2.0`, `0.2.0-rc.1`. */
    val name: String get() = "$major.$minor.$patch" + (rc?.let { "-rc.$it" } ?: "")

    /** 릴리스 규칙의 versionCode. 시험판은 정식판과 같다. */
    val versionCode: Int get() = major * 10_000 + minor * 100 + patch

    /** 각 자리를 정수로 견준다(`0.10.0` > `0.9.0`). 같은 자리면 시험판이 정식판보다 낮고, 시험판끼리는 번호로 견준다. */
    override fun compareTo(other: ReleaseVersion): Int = compareValuesBy(
        this,
        other,
        { it.major },
        { it.minor },
        { it.patch },
        { it.rc == null },
        { it.rc ?: 0 },
    )

    companion object {
        /** Android가 받는 versionCode의 최댓값. `release-version.mjs`의 `MAX_VERSION_CODE`와 같다. */
        const val MAX_VERSION_CODE = 2_100_000_000L

        private const val NUM = "(0|[1-9][0-9]*)"
        private val VERSION = Regex("^$NUM\\.$NUM\\.$NUM(?:-rc\\.([1-9][0-9]*))?$")

        /** `versionName`을 읽는다. 규칙에 맞지 않으면 null이다. */
        fun parse(name: String): ReleaseVersion? {
            val match = VERSION.matchEntire(name) ?: return null
            val (majorText, minorText, patchText, rcText) = match.destructured
            // 자릿수 제한이 없는 정규식이라 매우 긴 숫자는 Int로 읽지 못한다. 그런 값은 versionCode 한도도 넘는다.
            val major = majorText.toLongOrNull() ?: return null
            val minor = minorText.toLongOrNull() ?: return null
            val patch = patchText.toLongOrNull() ?: return null
            if (minor > 99 || patch > 99) return null
            if (major > MAX_VERSION_CODE / 10_000 || major * 10_000 + minor * 100 + patch > MAX_VERSION_CODE) return null
            // 시험판 번호는 release-version.mjs처럼 크기 한도가 없다. Long을 넘는 번호만 읽지 못한다.
            val rc = if (rcText.isEmpty()) null else rcText.toLongOrNull() ?: return null
            return ReleaseVersion(major.toInt(), minor.toInt(), patch.toInt(), rc)
        }

        /** 태그(`v` + `versionName`)를 읽는다. `v`로 시작하지 않거나 규칙에 맞지 않으면 null이다. */
        fun parseTag(tag: String): ReleaseVersion? = if (tag.startsWith("v")) parse(tag.removePrefix("v")) else null
    }
}

/** 새 버전 확인 사이의 간격(UPD-01). */
val UPDATE_CHECK_INTERVAL: Duration = Duration.ofHours(24)

/**
 * 앱을 열 때 새 버전을 확인할 차례인지(UPD-01, UPD-02). 자동 확인을 껐으면 하지 않는다.
 * 확인한 적이 없거나 마지막 확인에서 [UPDATE_CHECK_INTERVAL]이 지났으면 한다.
 * 기기 시각이 마지막 확인보다 앞으로 돌아갔으면 간격을 잴 수 없으므로 한다.
 */
fun isUpdateCheckDue(enabled: Boolean, lastCheckedAt: Instant?, now: Instant): Boolean {
    if (!enabled) return false
    if (lastCheckedAt == null || now.isBefore(lastCheckedAt)) return true
    return Duration.between(lastCheckedAt, now) >= UPDATE_CHECK_INTERVAL
}

/**
 * 알릴 새 버전(UPD-04, UPD-05). 최신 릴리스 [latestVersionName]이 정식판이고 설치된 [installedVersionName]보다 높으며
 * 건너뛰기로 고른 [skippedVersionName]이 아니면 그 버전이다. 아니면 null이다.
 * 어느 쪽이든 버전 규칙에 맞지 않으면 알리지 않는다.
 */
fun availableUpdate(installedVersionName: String, latestVersionName: String?, skippedVersionName: String?): ReleaseVersion? {
    val latest = latestVersionName?.let(ReleaseVersion::parse) ?: return null
    val installed = ReleaseVersion.parse(installedVersionName) ?: return null
    if (latest.isPrerelease || latest <= installed) return null
    if (latest.name == skippedVersionName) return null
    return latest
}
