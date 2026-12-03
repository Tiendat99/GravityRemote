package com.gravity.remote.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.gravity.remote.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class AppUpdateManager(
    private val context: Context,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
    private val apiBaseUrl: String = GITHUB_API_BASE,
    private val currentVersionName: String = BuildConfig.VERSION_NAME,
    private val allowLocalhostHttp: Boolean = false,
    private val minApkSizeBytes: Long = 100 * 1024L,
    private val isVietnameseProvider: () -> Boolean = { java.util.Locale.getDefault().language.equals("vi", ignoreCase = true) },
) {
    private fun vi(): Boolean = isVietnameseProvider()
    private fun tr(viText: String, enText: String): String = if (vi()) viText else enText
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    fun checkForUpdates() {
        if (_state.value is AppUpdateState.Checking || _state.value is AppUpdateState.Downloading) {
            return
        }
        _state.value = AppUpdateState.Checking
        scope.launch {
            _state.value = runCheckForUpdates()
        }
    }

    suspend fun runCheckForUpdates(): AppUpdateState = withContext(Dispatchers.IO) {
        val latestUrl = "${apiBaseUrl.trimEnd('/')}/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
        if (!isAllowedUrl(latestUrl, allowLocalhostHttp)) {
            return@withContext AppUpdateState.Error(tr("URL kiểm tra cập nhật phải dùng HTTPS.", "Update URL must use HTTPS."))
        }

        val req = Request.Builder()
            .url(latestUrl)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "GravityRemote-Android/${SemVer.normalize(currentVersionName)}")
            .get()
            .build()

        val release = try {
            httpClient.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 404) {
                    val cur = SemVer.normalize(currentVersionName)
                    return@withContext AppUpdateState.UpToDate(
                        AppUpdateInfo(
                            currentVersion = cur,
                            latestVersion = cur,
                            updateAvailable = false,
                            releaseName = "",
                            releaseNotes = "",
                            releaseUrl = GITHUB_RELEASES_PAGE,
                            publishedAt = "",
                            apkName = null,
                            apkDownloadUrl = null,
                            apkSizeBytes = 0L,
                            expectedSha256 = null,
                            message = tr("Chưa có bản Release nào được phát hành trên GitHub.", "No GitHub releases published yet."),
                        )
                    )
                }
                if (resp.code == 403 || resp.code == 429) {
                    return@withContext AppUpdateState.Error(
                        tr(
                            "GitHub API tạm giới hạn tốc độ truy vấn (HTTP ${resp.code}). Vui lòng thử lại sau.",
                            "GitHub API rate limit reached (HTTP ${resp.code}). Please try again later.",
                        )
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateState.Error(tr("Lỗi GitHub API HTTP ${resp.code}", "GitHub API error HTTP ${resp.code}"))
                }
                runCatching { json.decodeFromString<GitHubReleaseDto>(raw) }.getOrElse {
                    return@withContext AppUpdateState.Error(tr("Dữ liệu Release từ GitHub không hợp lệ.", "Invalid GitHub release payload."))
                }
            }
        } catch (e: Exception) {
            return@withContext AppUpdateState.Error(
                tr(
                    "Không thể kết nối GitHub: ${e.message ?: "Lỗi mạng"}",
                    "Cannot reach GitHub: ${e.message ?: "Network error"}",
                )
            )
        }

        val curNorm = SemVer.normalize(currentVersionName)
        val latestNorm = SemVer.normalize(release.tag_name)
        val isNewer = !release.draft && SemVer.isNewer(latestNorm, curNorm)
        val apkAsset = selectApkAsset(release.assets)?.takeIf {
            isAllowedUrl(it.browser_download_url, allowLocalhostHttp)
        }

        var expectedSha = apkAsset?.let { extractDigestSha256(it) }
        if (isNewer && expectedSha == null && apkAsset != null) {
            val csAsset = selectChecksumAsset(release.assets, apkAsset.name)?.takeIf {
                isAllowedUrl(it.browser_download_url, allowLocalhostHttp)
            }
            if (csAsset != null) {
                val csText = fetchSmallText(csAsset.browser_download_url)
                if (csText != null) {
                    expectedSha = parseSha256ForAsset(csText, apkAsset.name)
                }
            }
        }

        val releaseUrl = release.html_url?.takeIf { it.isNotBlank() } ?: GITHUB_RELEASES_PAGE
        val msg = when {
            isNewer && apkAsset != null ->
                tr("Đã có phiên bản mới v$latestNorm (hiện tại v$curNorm).", "New version v$latestNorm available (current v$curNorm).")
            isNewer ->
                tr("Có bản phát hành mới v$latestNorm, nhưng chưa có tệp .apk đính kèm.", "New release v$latestNorm found, but no .apk asset is attached.")
            else ->
                tr("Bạn đang sử dụng phiên bản mới nhất (v$curNorm).", "You are on the latest version (v$curNorm).")
        }

        val info = AppUpdateInfo(
            currentVersion = curNorm,
            latestVersion = latestNorm,
            updateAvailable = isNewer,
            releaseName = release.name?.takeIf { it.isNotBlank() } ?: release.tag_name,
            releaseNotes = release.body.orEmpty(),
            releaseUrl = releaseUrl,
            publishedAt = release.published_at.orEmpty(),
            apkName = apkAsset?.name,
            apkDownloadUrl = apkAsset?.browser_download_url,
            apkSizeBytes = apkAsset?.size ?: 0L,
            expectedSha256 = expectedSha,
            message = msg,
        )

        if (isNewer) AppUpdateState.Available(info) else AppUpdateState.UpToDate(info)
    }

    fun downloadAndInstall(info: AppUpdateInfo) {
        if (_state.value is AppUpdateState.Downloading) return
        scope.launch {
            val resultState = downloadApkUpdate(info)
            _state.value = resultState
            if (resultState is AppUpdateState.ReadyToInstall) {
                launchApkInstaller(File(resultState.apkPath))
            }
        }
    }

    suspend fun downloadApkUpdate(info: AppUpdateInfo): AppUpdateState = withContext(Dispatchers.IO) {
        val url = info.apkDownloadUrl
            ?: return@withContext AppUpdateState.Error(tr("Bản phát hành không có tệp APK để tải.", "Release has no APK file."), info)
        if (!isAllowedUrl(url, allowLocalhostHttp)) {
            return@withContext AppUpdateState.Error(tr("URL tải APK phải sử dụng HTTPS.", "APK download URL must use HTTPS."), info)
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeVer = info.latestVersion.replace(Regex("[^0-9A-Za-z._-]"), "_")
        val partFile = File(updatesDir, "GravityRemote-$safeVer.apk.part")
        val finalFile = File(updatesDir, "GravityRemote-$safeVer.apk")
        partFile.delete()
        finalFile.delete()

        val req = Request.Builder()
            .url(url)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "GravityRemote-Android/${SemVer.normalize(currentVersionName)}")
            .get()
            .build()

        try {
            _state.value = AppUpdateState.Downloading(info, 0L, info.apkSizeBytes)
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext AppUpdateState.Error(tr("Tải APK thất bại (HTTP ${resp.code}).", "APK download failed (HTTP ${resp.code})."), info)
                }
                val body = resp.body
                    ?: return@withContext AppUpdateState.Error(tr("Nội dung APK trả về rỗng.", "Empty APK response body."), info)
                val total = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(32 * 1024)
                var downloaded = 0L
                var lastEmitBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            digest.update(buf, 0, read)
                            downloaded += read
                            if (downloaded - lastEmitBytes >= 65_536L || (total > 0L && downloaded >= total)) {
                                lastEmitBytes = downloaded
                                _state.value = AppUpdateState.Downloading(info, downloaded, total)
                            }
                        }
                        output.fd.sync()
                    }
                }

                if (partFile.length() < minApkSizeBytes) {
                    partFile.delete()
                    return@withContext AppUpdateState.Error(
                        tr("Tệp APK tải về quá nhỏ (${partFile.length()} bytes).", "Downloaded APK is too small (${partFile.length()} bytes)."),
                        info,
                    )
                }

                if (!hasZipMagicHeader(partFile)) {
                    partFile.delete()
                    return@withContext AppUpdateState.Error(
                        tr("Tệp tải về không phải gói APK/ZIP hợp lệ.", "Downloaded file is not a valid APK/ZIP archive."),
                        info,
                    )
                }

                val actualSha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!info.expectedSha256.isNullOrBlank() &&
                    !actualSha.equals(info.expectedSha256.trim(), ignoreCase = true)
                ) {
                    partFile.delete()
                    return@withContext AppUpdateState.Error(
                        tr("Sai mã kiểm tra SHA-256! Tệp tải về đã bị xóa để đảm bảo an toàn.", "SHA-256 mismatch! Downloaded file was removed for safety."),
                        info,
                    )
                }

                val pkgError = validateArchivePackage(partFile)
                if (pkgError != null) {
                    partFile.delete()
                    return@withContext AppUpdateState.Error(pkgError, info)
                }

                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                cleanupOldApks(updatesDir, keep = finalFile)
            }
        } catch (e: Exception) {
            partFile.delete()
            return@withContext AppUpdateState.Error(
                tr("Lỗi tải APK: ${e.message ?: "Không xác định"}", "APK download error: ${e.message ?: "Unknown"}"),
                info,
            )
        }

        if (canRequestPackageInstalls()) {
            AppUpdateState.ReadyToInstall(info, finalFile.absolutePath)
        } else {
            AppUpdateState.NeedsInstallPermission(info, finalFile.absolutePath)
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(true)
        } else {
            true
        }
    }

    fun buildUnknownSourcesSettingsIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }
    }

    fun retryPendingInstallIfAllowed() {
        val current = _state.value
        val (info, path) = when (current) {
            is AppUpdateState.NeedsInstallPermission -> current.info to current.apkPath
            is AppUpdateState.ReadyToInstall -> current.info to current.apkPath
            else -> return
        }
        val file = File(path)
        if (!file.isFile) {
            _state.value = AppUpdateState.Error(tr("Tệp APK đã bị xóa khỏi cache. Hãy tải lại.", "Cached APK file was removed. Please download again."), info)
            return
        }
        if (canRequestPackageInstalls()) {
            _state.value = AppUpdateState.ReadyToInstall(info, path)
            launchApkInstaller(file)
        }
    }

    fun launchApkInstaller(apkFile: File): Boolean {
        return runCatching {
            val intent = buildInstallIntent(context, apkFile)
            context.startActivity(intent)
            true
        }.getOrElse { err ->
            val prevInfo = when (val st = _state.value) {
                is AppUpdateState.ReadyToInstall -> st.info
                is AppUpdateState.NeedsInstallPermission -> st.info
                else -> null
            }
            _state.value = AppUpdateState.Error(
                tr("Không mở được trình cài đặt APK: ${err.message ?: "Không rõ"}", "Cannot open APK installer: ${err.message ?: "Unknown"}"),
                prevInfo,
            )
            false
        }
    }

    private fun validateArchivePackage(apkFile: File): String? {
        val info = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, 0)
            }
        }.getOrNull() ?: return null

        if (info.packageName != context.packageName) {
            return tr(
                "APK tải về có mã gói '${info.packageName}', không khớp '${context.packageName}'.",
                "Downloaded APK package '${info.packageName}' does not match '${context.packageName}'.",
            )
        }
        return null
    }

    private fun fetchSmallText(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "GravityRemote-Android/${SemVer.normalize(currentVersionName)}")
            .get()
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) resp.body?.string() else null
            }
        }.getOrNull()
    }

    private fun cleanupOldApks(dir: File, keep: File) {
        dir.listFiles()?.forEach { f ->
            if (f != keep && f.isFile) {
                f.delete()
            }
        }
    }

    private fun hasZipMagicHeader(file: File): Boolean {
        val hdr = ByteArray(4)
        file.inputStream().use {
            if (it.read(hdr) < 4) return false
        }
        return hdr[0] == 0x50.toByte() &&
            hdr[1] == 0x4B.toByte() &&
            hdr[2] == 0x03.toByte() &&
            hdr[3] == 0x04.toByte()
    }

    companion object {
        const val GITHUB_OWNER = "Tiendat99"
        const val GITHUB_REPO = "GravityRemote"
        const val GITHUB_API_BASE = "https://api.github.com"
        const val GITHUB_RELEASES_PAGE = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"

        fun isAllowedUrl(url: String, allowLocalhostHttp: Boolean): Boolean {
            val trimmed = url.trim()
            if (trimmed.startsWith("https://")) return true
            if (!allowLocalhostHttp || !trimmed.startsWith("http://")) return false
            if (trimmed.startsWith("http://127.0.0.1:") ||
                trimmed.startsWith("http://localhost:") ||
                trimmed.startsWith("http://[::1]:")
            ) {
                return true
            }
            val host = runCatching { java.net.URI(trimmed).host }.getOrNull() ?: return false
            return host.equals("localhost", ignoreCase = true) ||
                host == "127.0.0.1" ||
                host == "::1" ||
                runCatching { java.net.InetAddress.getByName(host).isLoopbackAddress }.getOrDefault(false)
        }

        fun selectApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null
            return apks.maxByOrNull { asset ->
                val low = asset.name.lowercase()
                when {
                    low == "gravityremote.apk" || low == "gravity-remote.apk" -> 4
                    low.contains("gravity") && !low.contains("debug") -> 3
                    !low.contains("debug") -> 2
                    else -> 1
                }
            }
        }

        fun selectChecksumAsset(assets: List<GitHubAssetDto>, apkName: String): GitHubAssetDto? {
            val specific = "${apkName.lowercase()}.sha256"
            return assets.firstOrNull { a ->
                val low = a.name.lowercase()
                low == "sha256sums.txt" || low == "sha256sums" || low == "checksums.txt" || low == specific
            }
        }

        fun extractDigestSha256(asset: GitHubAssetDto): String? {
            val raw = asset.digest?.trim() ?: return null
            val hex = raw.removePrefix("sha256:").trim()
            return hex.takeIf { isValidSha256Hex(it) }?.lowercase()
        }

        fun parseSha256ForAsset(checksumText: String, assetName: String): String? {
            val targetNorm = assetName.trim().lowercase()
            val targetDots = targetNorm.replace(' ', '.')
            val targetDashes = targetNorm.replace(' ', '-')
            var singleHash: String? = null
            var count = 0

            for (rawLine in checksumText.lines()) {
                val line = rawLine.trim()
                if (line.isEmpty() || line.startsWith('#')) continue
                count++
                val parts = line.split(Regex("\\s+"))
                val hash = parts.firstOrNull() ?: continue
                if (!isValidSha256Hex(hash)) continue
                if (parts.size >= 2) {
                    val fname = parts[1]
                        .trimStart('*')
                        .substringAfterLast('/')
                        .substringAfterLast('\\')
                        .lowercase()
                    if (fname == targetNorm ||
                        fname.replace(' ', '.') == targetDots ||
                        fname.replace(' ', '-') == targetDashes
                    ) {
                        return hash.lowercase()
                    }
                } else {
                    singleHash = hash.lowercase()
                }
            }
            return if (count == 1) singleHash else null
        }

        private fun isValidSha256Hex(s: String): Boolean =
            s.length == 64 && s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

        fun buildInstallIntent(context: Context, apkFile: File): Intent {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile,
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
            }
        }
    }
}
