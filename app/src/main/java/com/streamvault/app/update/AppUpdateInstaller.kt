package com.streamvault.app.update

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.streamvault.app.BuildConfig
import com.streamvault.data.preferences.PreferencesRepository
import com.streamvault.domain.model.Result
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton

data class AppUpdateDownloadState(
    val status: AppUpdateDownloadStatus = AppUpdateDownloadStatus.Idle,
    val versionName: String? = null,
    val downloadId: Long? = null,
    val installPermissionRequired: Boolean = false
)

enum class AppUpdateDownloadStatus {
    Idle,
    Downloading,
    Downloaded,
    Failed
}

enum class UpdateLaunch { Installer, Permission, Deferred, Failed }

internal class UpdatePackageIdentity(
    val packageName: String,
    val versionName: String?,
    val versionCode: Long,
    val signers: Set<String>
) {
    fun canUpgrade(installed: UpdatePackageIdentity, requestedVersion: String): Boolean =
        requestedVersion.isNotBlank() && versionName == requestedVersion &&
            packageName == installed.packageName && versionCode > installed.versionCode &&
            signers.isNotEmpty() && signers == installed.signers
}

internal fun matchesUpdateDigest(expected: String, actual: String): Boolean {
    val normalized = expected.trim().lowercase().removePrefix("sha256:")
    return normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'a'..'f' } &&
        normalized.equals(actual, ignoreCase = true)
}

@Singleton
class AppUpdateInstaller @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository
) {
    private val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _downloadState = MutableStateFlow(AppUpdateDownloadState())
    // Keep DownloadManager operations, preference changes and publication in the same order.
    private val transferMutex = Mutex()
    private val downloadCompleteReceiver = object : BroadcastReceiver() {
        override fun onReceive(receiverContext: Context?, intent: Intent?) {
            if (intent?.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
            val completedDownloadId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            val trackedDownloadId = _downloadState.value.downloadId ?: return
            if (completedDownloadId != trackedDownloadId) return
            scope.launch {
                refreshState()
            }
        }
    }

    val downloadState: StateFlow<AppUpdateDownloadState> = _downloadState.asStateFlow()

    init {
        registerDownloadReceiver()
        scope.launch {
            refreshState()
            // One sleeping observer. A completion cannot cancel the coroutine publishing it.
            while (isActive) {
                downloadState.first { it.status == AppUpdateDownloadStatus.Downloading }
                delay(1500)
                if (downloadState.value.status == AppUpdateDownloadStatus.Downloading) refreshState()
            }
        }
    }

    suspend fun refreshState(): AppUpdateDownloadState = withContext(Dispatchers.IO) {
        transferMutex.withLock { refreshLocked() }
    }

    private suspend fun refreshLocked(): AppUpdateDownloadState = withContext(NonCancellable) {
        val downloadId = preferencesRepository.appUpdateDownloadId.first()
        val downloadingVersionName = preferencesRepository.appUpdateDownloadVersionName.first()
        val downloadedVersionName = preferencesRepository.downloadedAppUpdateVersionName.first()
        val apkFile = downloadedVersionName?.let(::apkFileForVersion)

        if (downloadId == null) {
            if (downloadingVersionName != null) preferencesRepository.setAppUpdateDownloadVersionName(null)
            val restoredState = if (downloadedVersionName != null && apkFile?.isFile == true) {
                downloadedState(downloadedVersionName)
            } else if (downloadedVersionName != null) {
                preferencesRepository.setDownloadedAppUpdateVersionName(null)
                AppUpdateDownloadState(AppUpdateDownloadStatus.Failed, downloadedVersionName)
            } else {
                // A delayed completion broadcast can arrive just after polling reported failure.
                _downloadState.value.takeIf { it.status == AppUpdateDownloadStatus.Failed }
                    ?: AppUpdateDownloadState()
            }
            _downloadState.value = restoredState
            return@withContext restoredState
        }

        val trackedVersionName = downloadingVersionName ?: downloadedVersionName
        val query = DownloadManager.Query().setFilterById(downloadId)
        val status = try {
            downloadManager.query(query)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                else DownloadManager.STATUS_FAILED
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: RuntimeException) {
            // A temporary failure to query the provider is not a failed download.
            null
        }
        val state = when (status) {
            null, DownloadManager.STATUS_PENDING, DownloadManager.STATUS_PAUSED, DownloadManager.STATUS_RUNNING ->
                AppUpdateDownloadState(AppUpdateDownloadStatus.Downloading, trackedVersionName, downloadId)
            else -> {
                val completed = when {
                    status == DownloadManager.STATUS_SUCCESSFUL && trackedVersionName != null &&
                        apkFileForVersion(trackedVersionName).isFile -> trackedVersionName
                    downloadedVersionName != null && apkFile?.isFile == true -> downloadedVersionName
                    else -> null
                }
                // Commit the completed version before clearing the in-flight id, even on process death.
                preferencesRepository.setDownloadedAppUpdateVersionName(completed)
                preferencesRepository.setAppUpdateDownloadId(null)
                preferencesRepository.setAppUpdateDownloadVersionName(null)
                completed?.let(::downloadedState)
                    ?: AppUpdateDownloadState(AppUpdateDownloadStatus.Failed, trackedVersionName)
            }
        }
        _downloadState.value = state
        state
    }

    suspend fun startDownload(releaseInfo: GitHubReleaseInfo): Result<Unit> = withContext(Dispatchers.IO) {
        val downloadUrl = releaseInfo.downloadUrl
            ?: return@withContext Result.error("Update download is unavailable for this release")
        if (!isHttpsUrl(downloadUrl)) {
            return@withContext Result.error("Update download is unavailable because the download URL is not HTTPS")
        }

        transferMutex.withLock {
            withContext(NonCancellable) { startDownloadLocked(releaseInfo, downloadUrl) }
        }
    }

    private suspend fun startDownloadLocked(releaseInfo: GitHubReleaseInfo, downloadUrl: String): Result<Unit> {
        val current = refreshLocked()
        if (current.versionName == releaseInfo.versionName &&
            (current.status == AppUpdateDownloadStatus.Downloading || current.status == AppUpdateDownloadStatus.Downloaded)
        ) {
            return Result.success(Unit)
        }
        try {
            val targetFile = apkFileForVersion(releaseInfo.versionName)
            targetFile.parentFile?.mkdirs()
            if (targetFile.exists()) {
                targetFile.delete()
            }

            val existingVersion = preferencesRepository.downloadedAppUpdateVersionName.first()
            if (existingVersion != null && existingVersion != releaseInfo.versionName) {
                apkFileForVersion(existingVersion).delete()
            }
            preferencesRepository.appUpdateDownloadId.first()?.let { oldDownloadId ->
                runCatching { downloadManager.remove(oldDownloadId) }
            }

            val request = DownloadManager.Request(Uri.parse(downloadUrl))
                .setTitle("Sokatito ${releaseInfo.versionName}")
                .setDescription("Downloading the latest Sokatito update")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setMimeType("application/vnd.android.package-archive")
                .setAllowedOverMetered(true)
                .setAllowedOverRoaming(true)
                .setDestinationInExternalFilesDir(
                    context,
                    Environment.DIRECTORY_DOWNLOADS,
                    targetFile.name
                )

            preferencesRepository.setAppUpdateDownloadId(null)
            preferencesRepository.setDownloadedAppUpdateVersionName(null)
            preferencesRepository.setAppUpdateDownloadVersionName(releaseInfo.versionName)
            val downloadId = downloadManager.enqueue(request)
            preferencesRepository.setAppUpdateDownloadId(downloadId)
            val state = AppUpdateDownloadState(
                status = AppUpdateDownloadStatus.Downloading,
                versionName = releaseInfo.versionName,
                downloadId = downloadId
            )
            _downloadState.value = state
            return Result.success(Unit)
        } catch (error: IllegalArgumentException) {
            _downloadState.value = AppUpdateDownloadState(AppUpdateDownloadStatus.Failed, releaseInfo.versionName)
            return Result.error("Failed to start update download", error)
        } catch (error: SecurityException) {
            _downloadState.value = AppUpdateDownloadState(AppUpdateDownloadStatus.Failed, releaseInfo.versionName)
            return Result.error("Update download requires additional permissions", error)
        }
    }

    suspend fun installDownloadedUpdate(expectedSha256: String? = null): Result<Unit> = withContext(Dispatchers.IO) {
        transferMutex.withLock { installLocked(expectedSha256) }
    }

    private suspend fun installLocked(expectedSha256: String?): Result<Unit> {
        val currentState = refreshLocked()
        if (currentState.status != AppUpdateDownloadStatus.Downloaded || currentState.versionName.isNullOrBlank()) {
            return Result.error("No downloaded update is ready to install")
        }

        val apkFile = apkFileForVersion(currentState.versionName)
        if (currentState.installPermissionRequired) {
            return try {
                handOff(apkFile, permissionRequired = true) { true }
                Result.error("Allow installs from this app, then try Install update again")
            } catch (error: ActivityNotFoundException) {
                Result.error("Open Android settings, allow installs from this app, then try Install update again", error)
            } catch (error: SecurityException) {
                Result.error("The install permission settings screen could not be opened", error)
            }
        }

        if (!apkFile.isFile) {
            rejectDownloadLocked(currentState.versionName)
            return Result.error("Downloaded update file is missing")
        }

        // SEC-L02: Verify SHA-256 integrity before handing the APK to the package manager.
        // This guards against a truncated download, a network MITM, or a tampered file in
        // the external storage directory (which is world-readable on unencrypted devices).
        if (!expectedSha256.isNullOrBlank()) {
            val actualHash = computeSha256Hex(apkFile)
            if (!matchesUpdateDigest(expectedSha256, actualHash)) {
                rejectDownloadLocked(currentState.versionName)
                return Result.error(
                    "Downloaded update failed integrity check. The file has been removed; please download again."
                )
            }
        }

        return try {
            handOff(apkFile, permissionRequired = false) { true }
            Result.success(Unit)
        } catch (error: ActivityNotFoundException) {
            Result.error("No package installer is available on this device", error)
        } catch (error: SecurityException) {
            Result.error("The package installer could not be launched", error)
        }
    }

    /** A reminder may open Android's confirmation screen only while the user is in the app. */
    suspend fun launchVerifiedUpdate(
        versionName: String,
        expectedSha256: String,
        isForeground: () -> Boolean
    ): UpdateLaunch = withContext(Dispatchers.IO) {
        try {
            transferMutex.withLock {
                val state = refreshLocked()
                if (state.status == AppUpdateDownloadStatus.Downloading ||
                    (state.versionName != null && state.versionName != versionName)
                ) return@withLock UpdateLaunch.Deferred
                if (state.status != AppUpdateDownloadStatus.Downloaded || state.versionName != versionName) {
                    return@withLock UpdateLaunch.Failed
                }

                val apkFile = apkFileForVersion(versionName)
                if (!matchesUpdateDigest(expectedSha256, computeSha256Hex(apkFile)) ||
                    !isUpgradeForThisApp(apkFile, versionName)
                ) {
                    rejectDownloadLocked(versionName)
                    return@withLock UpdateLaunch.Failed
                }
                handOff(apkFile, state.installPermissionRequired, isForeground)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // A missing installer, revoked access or unreadable archive must never trigger a fallback launch.
            UpdateLaunch.Failed
        }
    }

    private suspend fun rejectDownloadLocked(versionName: String) = withContext(NonCancellable) {
        apkFileForVersion(versionName).delete()
        preferencesRepository.setDownloadedAppUpdateVersionName(null)
        _downloadState.value = AppUpdateDownloadState(AppUpdateDownloadStatus.Failed, versionName)
    }

    @Suppress("DEPRECATION")
    private fun isUpgradeForThisApp(apkFile: File, versionName: String): Boolean {
        val manager = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val installed = manager.getPackageInfo(context.packageName, flags).identity()
        val archive = manager.getPackageArchiveInfo(apkFile.absolutePath, flags) ?: return false
        return archive.identity().canUpgrade(installed, versionName)
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.identity(): UpdatePackageIdentity {
        // Compare the complete current signer set, never just a past certificate in a rotation history.
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners
        } else {
            signatures
        }
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()
        return UpdatePackageIdentity(packageName, versionName, code, signers.orEmpty().map { it.toCharsString() }.toSet())
    }

    private suspend fun handOff(
        apkFile: File,
        permissionRequired: Boolean,
        isForeground: () -> Boolean
    ): UpdateLaunch {
        val intent = if (permissionRequired) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        } else {
            val apkUri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", apkFile)
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return withContext(Dispatchers.Main.immediate) {
            if (!isForeground()) return@withContext UpdateLaunch.Deferred
            context.startActivity(intent)
            if (permissionRequired) UpdateLaunch.Permission else UpdateLaunch.Installer
        }
    }

    private fun isHttpsUrl(url: String): Boolean {
        val normalized = url.trim()
        if (normalized.isBlank()) return false
        return runCatching {
            val parsed = URI(normalized)
            parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()
        }.getOrDefault(false)
    }

    private fun computeSha256Hex(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered(DEFAULT_BUFFER_SIZE).use { stream ->
            val buffer = ByteArray(8192)
            var read: Int
            while (stream.read(buffer).also { read = it } != -1) {
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun apkFileForVersion(versionName: String): File {
        val sanitizedVersion = versionName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val downloadsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.cacheDir, "downloads")
        return File(downloadsDir, "Sokatito-$sanitizedVersion.apk")
    }

    private fun downloadedState(versionName: String): AppUpdateDownloadState {
        return AppUpdateDownloadState(
            status = AppUpdateDownloadStatus.Downloaded,
            versionName = versionName,
            downloadId = null,
            installPermissionRequired = requiresInstallPermission()
        )
    }

    internal fun requiresInstallPermission(): Boolean {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
    }

    private fun registerDownloadReceiver() {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(downloadCompleteReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(downloadCompleteReceiver, filter)
        }
    }

    /**
     * Unregisters the [DownloadManager] broadcast receiver.
     * Must be called when this singleton is torn down (e.g. in instrumentation tests that
     * destroy and recreate the DI graph) to prevent duplicate receiver registrations.
     */
    fun unregister() {
        runCatching { context.unregisterReceiver(downloadCompleteReceiver) }
        scope.cancel()
    }
}
