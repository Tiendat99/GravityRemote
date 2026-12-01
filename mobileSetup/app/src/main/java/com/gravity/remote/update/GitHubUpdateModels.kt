package com.gravity.remote.update

import kotlinx.serialization.Serializable

@Serializable
data class GitHubAssetDto(
    val name: String = "",
    val browser_download_url: String = "",
    val size: Long = 0L,
    val content_type: String? = null,
    val digest: String? = null,
)

@Serializable
data class GitHubReleaseDto(
    val tag_name: String = "",
    val name: String? = null,
    val body: String? = null,
    val html_url: String? = null,
    val published_at: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAssetDto> = emptyList(),
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val updateAvailable: Boolean,
    val releaseName: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val publishedAt: String,
    val apkName: String?,
    val apkDownloadUrl: String?,
    val apkSizeBytes: Long,
    val expectedSha256: String?,
    val message: String,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val info: AppUpdateInfo) : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(
        val info: AppUpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState {
        val progress: Float?
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else null
    }
    data class NeedsInstallPermission(
        val info: AppUpdateInfo,
        val apkPath: String,
    ) : AppUpdateState
    data class ReadyToInstall(
        val info: AppUpdateInfo,
        val apkPath: String,
    ) : AppUpdateState
    data class Error(
        val message: String,
        val lastInfo: AppUpdateInfo? = null,
    ) : AppUpdateState
}
