package com.streamvault.app.update

import android.content.Context
import androidx.lifecycle.ViewModel
import com.streamvault.app.BuildConfig
import com.streamvault.data.preferences.PreferencesRepository
import com.streamvault.domain.model.Result
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withTimeoutOrNull

private const val DAY_MS = 24 * 60 * 60 * 1000L

internal fun reminderSnoozed(version: String, dismissed: String?, at: Long, now: Long): Boolean =
    version == dismissed && now - at in 0 until DAY_MS

internal fun canContinueUpdate(
    target: String, pending: String?, requestedAt: Long, now: Long, granted: Boolean,
): Boolean = granted && pending == target && now - requestedAt in 0 until 10 * 60_000L

/** Only the stable channel's own, versioned asset is eligible for a one-click update. */
internal fun reminderRelease(
    enabled: Boolean,
    version: String?,
    code: Int?,
    url: String?,
    digest: String?,
    currentCode: Int,
): GitHubReleaseInfo? {
    if (!enabled || version == null || code == null || code <= currentCode || url == null) return null
    if (!version.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+"""))) return null
    val base = "https://github.com/katito0720-lab/Sokatito-IPTV/releases/"
    val tag = "v$version%2B$code"
    if (url.replace("+", "%2B").replace("%2b", "%2B") != "${base}download/$tag/Sokatito.apk") return null
    val hash = parseReleaseAssetSha256Digest("sha256:$digest") ?: return null
    return GitHubReleaseInfo(version, code, "${base}tag/$tag", url, hash, "", null)
}

@HiltViewModel
internal class UpdateReminderViewModel @Inject constructor(
    @ApplicationContext context: Context,
    preferences: PreferencesRepository,
    val installer: AppUpdateInstaller,
) : ViewModel() {
    private val reminders = context.getSharedPreferences("update_reminders", Context.MODE_PRIVATE)

    val offer = combine(
        preferences.autoCheckAppUpdates,
        preferences.cachedAppUpdateVersionName,
        preferences.cachedAppUpdateVersionCode,
        preferences.cachedAppUpdateDownloadUrl,
        preferences.cachedAppUpdateDownloadSha256,
    ) { enabled, name, code, url, digest ->
        reminderRelease(enabled, name, code, url, digest, BuildConfig.VERSION_CODE)
            ?.takeUnless {
                reminderSnoozed(
                    it.versionName, reminders.getString("version", null),
                    reminders.getLong("dismissedAt", 0L), System.currentTimeMillis()
                )
            }
    }.distinctUntilChanged().flowOn(Dispatchers.IO)

    // Some TVs terminate the requesting process when the user grants install permission.
    // Bind the user's click to this specific APK, and only resume for a short return window.
    fun waitingForPermission(release: GitHubReleaseInfo) {
        reminders.edit().putString("pendingPackage", release.downloadSha256)
            .putLong("requestedAt", System.currentTimeMillis()).apply()
    }

    fun shouldContinue(release: GitHubReleaseInfo): Boolean {
        val pending = reminders.getString("pendingPackage", null) ?: return false
        return canContinueUpdate(
            release.downloadSha256 ?: return false, pending, reminders.getLong("requestedAt", 0L),
            System.currentTimeMillis(), !installer.requiresInstallPermission()
        )
    }

    fun snooze(version: String) {
        reminders.edit().remove("pendingPackage").remove("requestedAt").putString("version", version)
            .putLong("dismissedAt", System.currentTimeMillis()).apply()
    }
}

/** A click can join an existing download. No other version can satisfy this request. */
internal suspend fun prepareReminderUpdate(
    release: GitHubReleaseInfo,
    installer: AppUpdateInstaller,
): Boolean {
    val current = installer.refreshState()
    if (isLatestAppUpdateDownloaded(release.versionName, current)) return true
    if (current.status != AppUpdateDownloadStatus.Downloading || current.versionName != release.versionName) {
        if (installer.startDownload(release) !is Result.Success) return false
    }
    val completed = withTimeoutOrNull(10 * 60_000L) {
        installer.downloadState.first {
            it.status != AppUpdateDownloadStatus.Downloading || it.versionName != release.versionName
        }
    } ?: return false
    return isLatestAppUpdateDownloaded(release.versionName, completed)
}
