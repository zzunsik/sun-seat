package com.sunseat.app.domain.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 업데이트 뒤 바뀐 점을 한 번 보이는 규칙(#221). 버전 비교는 새 버전 확인(#219)의 [ReleaseVersion]을 쓴다. */
class WhatsNewRulesTest {
    private val noted = listOf("0.2.0")

    private fun launch(installed: String, lastSeen: String?, asUpdate: Boolean = false, notes: Collection<String> = noted) =
        whatsNewOnLaunch(installed, lastSeen, asUpdate, notes)

    @Test fun upgradeShowsTheNewVersion() {
        assertEquals(WhatsNewLaunch.Show("0.2.0"), launch("0.2.0", "0.1.0"))
    }

    @Test fun freshInstallOnlyRecords() {
        assertEquals(WhatsNewLaunch.Record, launch("0.2.0", null))
    }

    @Test fun sameVersionShowsNothing() {
        assertEquals(WhatsNewLaunch.Nothing, launch("0.2.0", "0.2.0"))
    }

    @Test fun lowerVersionShowsNothingAndKeepsTheRecord() {
        assertEquals(WhatsNewLaunch.Nothing, launch("0.1.0", "0.2.0"))
    }

    /** 0.1.0은 기록을 남기지 않았다. 0.1.0에서 덮어 설치했으면 기록이 없어도 처음 설치가 아니다. */
    @Test fun updateFromAVersionWithoutTheRecordShows() {
        assertEquals(WhatsNewLaunch.Show("0.2.0"), launch("0.2.0", null, asUpdate = true))
    }

    @Test fun eachPlaceIsAnInteger() {
        assertEquals(WhatsNewLaunch.Show("0.10.0"), launch("0.10.0", "0.9.0", notes = listOf("0.10.0")))
        assertEquals(WhatsNewLaunch.Nothing, launch("0.9.0", "0.10.0", notes = listOf("0.10.0")))
    }

    @Test fun bugFixReleaseWithoutNotesOnlyRecords() {
        assertEquals(WhatsNewLaunch.Record, launch("0.2.1", "0.2.0"))
    }

    @Test fun skippingVersionsShowsTheNewestNotesInBetween() {
        assertEquals(WhatsNewLaunch.Show("0.2.0"), launch("0.2.1", "0.1.0"))
        assertEquals(WhatsNewLaunch.Show("0.3.0"), launch("0.3.1", "0.1.0", notes = listOf("0.2.0", "0.3.0", "0.4.0")))
    }

    @Test fun prereleaseShowsItsReleaseNotes() {
        assertEquals(WhatsNewLaunch.Show("0.2.0"), launch("0.2.0-rc.1", "0.1.0"))
        // 시험판을 보고 정식판으로 올라와도 같은 내용을 다시 띄우지 않는다.
        assertEquals(WhatsNewLaunch.Record, launch("0.2.0", "0.2.0-rc.1"))
    }

    @Test fun unreadableVersions() {
        assertEquals(WhatsNewLaunch.Nothing, launch("0.2.0-debug", "0.1.0"))
        assertEquals(WhatsNewLaunch.Record, launch("0.2.0", "garbage"))
    }

    @Test fun settingsShowsTheNewestNotesUpToTheInstalledVersion() {
        assertEquals("0.2.0", latestWhatsNew("0.2.0", noted))
        assertEquals("0.2.0", latestWhatsNew("0.2.3", noted))
        assertEquals("0.2.0", latestWhatsNew("0.2.0-rc.2", noted))
        assertEquals("0.3.0", latestWhatsNew("0.3.0", listOf("0.2.0", "0.3.0", "0.4.0")))
        assertNull(latestWhatsNew("0.1.0", noted))
        assertNull(latestWhatsNew("debug", noted))
    }
}
