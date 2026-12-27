package com.sunseat.app.domain.update

import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 새 버전 확인의 버전 비교와 확인 시점(#219, UPD-01, UPD-02, UPD-04, UPD-05). */
class UpdateRulesTest {
    private val now = Instant.parse("2026-12-01T09:00:00Z")

    @Test
    fun parsesVersionNamesLikeTheReleaseScript() {
        assertEquals(ReleaseVersion(0, 1, 0), ReleaseVersion.parse("0.1.0"))
        assertEquals(ReleaseVersion(0, 2, 0, rc = 1), ReleaseVersion.parse("0.2.0-rc.1"))
        assertEquals(ReleaseVersion(1, 99, 99), ReleaseVersion.parse("1.99.99"))
        assertEquals(ReleaseVersion(0, 2, 1), ReleaseVersion.parseTag("v0.2.1"))
        assertEquals(201, ReleaseVersion.parseTag("v0.2.1")!!.versionCode)
    }

    @Test
    fun ignoresMalformedTags() {
        listOf("0.01.0", "0.1", "0.1.0.0", "0.100.0", "0.1.100", "0.2.0-beta", "0.2.0-rc", "0.2.0-rc.0", "v0.1.0", "", "x.y.z", "0.1.0-debug")
            .forEach { assertNull(it, ReleaseVersion.parse(it)) }
        assertNull(ReleaseVersion.parseTag("0.1.0"))
        assertNull(ReleaseVersion.parseTag("latest"))
        assertNull(ReleaseVersion.parseTag("v99999999999999999999.0.0"))
    }

    @Test
    fun comparesEachPartAsAnInteger() {
        assertTrue(ReleaseVersion.parse("0.10.0")!! > ReleaseVersion.parse("0.9.0")!!)
        assertTrue(ReleaseVersion.parse("1.0.0")!! > ReleaseVersion.parse("0.99.99")!!)
        assertTrue(ReleaseVersion.parse("0.2.1")!! > ReleaseVersion.parse("0.2.0")!!)
        // 같은 자리면 시험판이 정식판보다 낮고, 시험판끼리는 번호로 견준다.
        assertTrue(ReleaseVersion.parse("0.2.0")!! > ReleaseVersion.parse("0.2.0-rc.2")!!)
        assertTrue(ReleaseVersion.parse("0.2.0-rc.10")!! > ReleaseVersion.parse("0.2.0-rc.9")!!)
        assertEquals("0.2.0-rc.1", ReleaseVersion.parse("0.2.0-rc.1")!!.name)
    }

    @Test
    fun announcesOnlyAStableReleaseNewerThanInstalled() {
        assertEquals("0.2.0", availableUpdate("0.1.0", "0.2.0", null)?.name)
        assertEquals("0.10.0", availableUpdate("0.9.0", "0.10.0", null)?.name)
        // 시험판을 설치했으면 같은 번호의 정식판을 알린다.
        assertEquals("0.2.0", availableUpdate("0.2.0-rc.1", "0.2.0", null)?.name)
    }

    @Test
    fun doesNotAnnounceSameOlderOrPrerelease() {
        assertNull(availableUpdate("0.2.0", "0.2.0", null))
        assertNull(availableUpdate("0.2.0", "0.1.0", null))
        assertNull(availableUpdate("0.10.0", "0.9.0", null))
        assertNull(availableUpdate("0.1.0", "0.2.0-rc.1", null))
    }

    @Test
    fun skippedVersionIsNotAnnouncedButANewerOneIs() {
        assertNull(availableUpdate("0.1.0", "0.2.0", skippedVersionName = "0.2.0"))
        assertEquals("0.3.0", availableUpdate("0.1.0", "0.3.0", skippedVersionName = "0.2.0")?.name)
    }

    @Test
    fun doesNotAnnounceWhenAVersionCannotBeRead() {
        assertNull(availableUpdate("0.1.0", null, null))
        assertNull(availableUpdate("0.1.0", "next", null))
        assertNull(availableUpdate("", "0.2.0", null))
        assertNull(availableUpdate("0.1.0-debug", "0.2.0", null))
    }

    @Test
    fun checksOncePerDayWhenEnabled() {
        assertTrue(isUpdateCheckDue(enabled = true, lastCheckedAt = null, now = now))
        assertFalse(isUpdateCheckDue(enabled = true, lastCheckedAt = now.minus(Duration.ofHours(23)), now = now))
        assertFalse(isUpdateCheckDue(enabled = true, lastCheckedAt = now.minus(Duration.ofHours(24)).plusSeconds(1), now = now))
        assertTrue(isUpdateCheckDue(enabled = true, lastCheckedAt = now.minus(Duration.ofHours(24)), now = now))
        assertTrue(isUpdateCheckDue(enabled = true, lastCheckedAt = now.minus(Duration.ofDays(3)), now = now))
    }

    @Test
    fun neverChecksAutomaticallyWhenDisabled() {
        assertFalse(isUpdateCheckDue(enabled = false, lastCheckedAt = null, now = now))
        assertFalse(isUpdateCheckDue(enabled = false, lastCheckedAt = now.minus(Duration.ofDays(3)), now = now))
    }

    @Test
    fun checksWhenTheDeviceClockMovedBackBeforeTheLastCheck() {
        assertTrue(isUpdateCheckDue(enabled = true, lastCheckedAt = now.plus(Duration.ofHours(1)), now = now))
        assertTrue(isUpdateCheckDue(enabled = true, lastCheckedAt = now.plus(Duration.ofDays(30)), now = now))
    }
}
