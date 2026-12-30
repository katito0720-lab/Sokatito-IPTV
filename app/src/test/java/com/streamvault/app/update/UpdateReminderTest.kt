package com.streamvault.app.update

import com.streamvault.domain.model.Result
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class UpdateReminderTest {
    private val hash = "abcd".repeat(16)
    private val url = "https://github.com/katito0720-lab/Sokatito-IPTV/releases/download/v1.3.7%2B31/Sokatito.apk"
    private fun offer(enabled: Boolean = true, version: String = "1.3.7", build: Int = 31,
                      link: String = url, digest: String? = hash, current: Int = 30) =
        reminderRelease(enabled, version, build, link, digest, current)

    @Test fun reminderNeedsOptInAndANewerBuild() {
        assertEquals(hash, offer()?.downloadSha256)
        assertEquals("1.3.7", offer(link = url.replace("%2B", "+"))?.versionName)
        assertNull(offer(enabled = false))
        assertNull(offer(current = 31))
        assertNull(offer(current = 32))
    }

    @Test fun refusesMixedMetadataOrAnotherRepository() {
        assertNull(offer(version = "1.3.8"))
        assertNull(offer(version = "1.3.7-beta"))
        assertNull(offer(build = 32))
        assertNull(offer(link = url.replace("katito0720-lab", "someone")))
        assertNull(offer(link = url.replace("https://", "http://")))
        assertNull(offer(digest = null))
        assertNull(offer(digest = "123"))
    }

    @Test fun laterAppliesOnlyToOneReleaseAndExpiresAfterADay() {
        val day = 86400000L
        assertTrue(reminderSnoozed("1.3.7", "1.3.7", 100, 100 + day - 1))
        assertFalse(reminderSnoozed("1.3.7", "1.3.7", 100, 100 + day))
        assertFalse(reminderSnoozed("1.3.8", "1.3.7", 100, 102))
        assertFalse(reminderSnoozed("1.3.7", "1.3.7", 100, 50))
    }

    @Test fun permissionReturnNeedsRecentConsentForTheExactFile() {
        assertTrue(canContinueUpdate(hash, hash, 1, 10, true))
        assertFalse(canContinueUpdate(hash, null, 1, 10, true))
        assertFalse(canContinueUpdate(hash, hash, 1, 10, false))
        assertFalse(canContinueUpdate(hash, "other", 1, 10, true))
        assertFalse(canContinueUpdate(hash, hash, 10, 600010, true))
        assertFalse(canContinueUpdate(hash, hash, 10, 9, true))
    }

    @Test fun updateStartsDownloadAndWaitsForSelectedVersion() = runTest {
        val installer = mock<AppUpdateInstaller>()
        val release = requireNotNull(offer())
        whenever(installer.refreshState()).thenReturn(AppUpdateDownloadState())
        whenever(installer.startDownload(release)).thenReturn(Result.Success(Unit))
        whenever(installer.downloadState).thenReturn(MutableStateFlow(
            AppUpdateDownloadState(AppUpdateDownloadStatus.Downloaded, release.versionName)
        ))
        assertTrue(prepareReminderUpdate(release, installer))
        verify(installer).startDownload(release)
    }

    @Test fun joinsAnExistingTransferButNeverInstallsAnotherVersion() = runTest {
        val installer = mock<AppUpdateInstaller>()
        val release = requireNotNull(offer())
        val downloading = AppUpdateDownloadState(AppUpdateDownloadStatus.Downloading, release.versionName)
        whenever(installer.refreshState()).thenReturn(downloading)
        val state = MutableStateFlow(downloading.copy(status = AppUpdateDownloadStatus.Downloaded, versionName = "1.3.6"))
        whenever(installer.downloadState).thenReturn(state)
        assertFalse(prepareReminderUpdate(release, installer))
        state.value = downloading.copy(status = AppUpdateDownloadStatus.Failed)
        assertFalse(prepareReminderUpdate(release, installer))
        state.value = downloading.copy(status = AppUpdateDownloadStatus.Downloaded)
        assertTrue(prepareReminderUpdate(release, installer))
        verify(installer, never()).startDownload(any())
    }

    @Test fun retryReusesACompletedDownload() = runTest {
        val installer = mock<AppUpdateInstaller>()
        val release = requireNotNull(offer())
        whenever(installer.refreshState()).thenReturn(
            AppUpdateDownloadState(AppUpdateDownloadStatus.Downloaded, release.versionName)
        )
        assertTrue(prepareReminderUpdate(release, installer))
        verify(installer, never()).startDownload(any())
    }
}
