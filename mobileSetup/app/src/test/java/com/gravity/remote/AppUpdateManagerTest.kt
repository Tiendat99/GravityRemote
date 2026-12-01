package com.gravity.remote

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.gravity.remote.update.AppUpdateManager
import com.gravity.remote.update.AppUpdateState
import com.gravity.remote.update.GitHubAssetDto
import com.gravity.remote.update.SemVer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = GravityRemoteApp::class)
class AppUpdateManagerTest {
    private lateinit var context: Context
    private lateinit var server: MockWebServer
    private lateinit var okClient: OkHttpClient

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        server = MockWebServer()
        server.start()
        okClient = OkHttpClient()
    }

    @After
    fun tearDown() {
        okClient.dispatcher.executorService.shutdown()
        okClient.connectionPool.evictAll()
        server.shutdown()
        File(context.cacheDir, "updates").deleteRecursively()
    }

    @Test
    fun semVer_comparesVersionsAndPrereleasesAccurately() {
        assertTrue(SemVer.isNewer("v1.0.1", "1.0.0"))
        assertTrue(SemVer.isNewer("1.1.0", "1.0.9"))
        assertTrue(SemVer.isNewer("2.0.0", "1.9.9"))
        assertFalse(SemVer.isNewer("1.0.0", "1.0.0"))
        assertFalse(SemVer.isNewer("1.0.0", "v1.0.1"))
        assertTrue(SemVer.isNewer("1.0.1", "1.0.1-rc.1"))
        assertFalse(SemVer.isNewer("1.0.1-beta.1", "1.0.1"))
        assertTrue(SemVer.isNewer("1.0.1-beta.10", "1.0.1-beta.2"))
    }

    @Test
    fun assetAndChecksumSelection_andUrlPolicyWorkProperly() {
        val assets = listOf(
            GitHubAssetDto(
                name = "app-debug.apk",
                browser_download_url = "https://github.com/Tiendat99/GravityRemote/releases/download/v1.1.0/app-debug.apk",
                size = 10_000_000L,
            ),
            GitHubAssetDto(
                name = "GravityRemote.apk",
                browser_download_url = "https://github.com/Tiendat99/GravityRemote/releases/download/v1.1.0/GravityRemote.apk",
                size = 8_000_000L,
                digest = "sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            ),
        )
        val picked = AppUpdateManager.selectApkAsset(assets)
        assertNotNull(picked)
        assertEquals("GravityRemote.apk", picked!!.name)
        assertEquals(
            "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            AppUpdateManager.extractDigestSha256(picked),
        )

        val sums = """
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  Gravity-Remote-Setup.exe
            bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb  GravityRemote.apk
        """.trimIndent()
        assertEquals(
            "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
            AppUpdateManager.parseSha256ForAsset(sums, "GravityRemote.apk"),
        )

        assertTrue(AppUpdateManager.isAllowedUrl("https://github.com/Tiendat99/GravityRemote/releases", false))
        assertFalse(AppUpdateManager.isAllowedUrl("http://example.com/GravityRemote.apk", true))
        assertFalse(AppUpdateManager.isAllowedUrl("http://127.0.0.1:8080/GravityRemote.apk", false))
        assertTrue(AppUpdateManager.isAllowedUrl("http://127.0.0.1:8080/GravityRemote.apk", true))
    }

    @Test
    fun checkForUpdates_handles404_rateLimit_andDownloadVerification() = runBlocking {
        val baseUrl = server.url("/").toString().trimEnd('/')
        val manager = AppUpdateManager(
            context = context,
            httpClient = okClient,
            apiBaseUrl = baseUrl,
            currentVersionName = "1.0.0",
            allowLocalhostHttp = true,
            minApkSizeBytes = 64L,
        )

        // 1. No releases yet (404)
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"message":"Not Found"}"""))
        val st404 = manager.runCheckForUpdates()
        assertTrue(st404 is AppUpdateState.UpToDate)
        server.takeRequest()

        // 2. Rate limited (429)
        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"message":"Rate limit"}"""))
        val st429 = manager.runCheckForUpdates()
        assertTrue(st429 is AppUpdateState.Error)
        server.takeRequest()

        // 3. Valid update + SHA256SUMS + valid APK payload
        val fakeApkBytes = ByteArray(256) { 0x41.toByte() }.apply {
            this[0] = 0x50.toByte() // 'P'
            this[1] = 0x4B.toByte() // 'K'
            this[2] = 0x03.toByte()
            this[3] = 0x04.toByte()
        }
        val shaHex = MessageDigest.getInstance("SHA-256")
            .digest(fakeApkBytes)
            .joinToString("") { "%02x".format(it) }

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "v1.2.0",
                  "name": "Gravity Remote v1.2.0",
                  "body": "Auto-update support",
                  "html_url": "https://github.com/Tiendat99/GravityRemote/releases/tag/v1.2.0",
                  "draft": false,
                  "assets": [
                    {
                      "name": "GravityRemote.apk",
                      "browser_download_url": "$baseUrl/download/GravityRemote.apk",
                      "size": ${fakeApkBytes.size}
                    },
                    {
                      "name": "SHA256SUMS.txt",
                      "browser_download_url": "$baseUrl/download/SHA256SUMS.txt",
                      "size": 100
                    }
                  ]
                }
                """.trimIndent()
            )
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("$shaHex  GravityRemote.apk\n")
        )
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(Buffer().write(fakeApkBytes))
        )

        val avail = manager.runCheckForUpdates() as? AppUpdateState.Available
        assertNotNull(avail)
        assertEquals("1.2.0", avail!!.info.latestVersion)
        assertEquals(shaHex, avail.info.expectedSha256)

        val dlState = manager.downloadApkUpdate(avail.info)
        val apkPath = when (dlState) {
            is AppUpdateState.ReadyToInstall -> dlState.apkPath
            is AppUpdateState.NeedsInstallPermission -> dlState.apkPath
            else -> error("Expected ready/permission state, got $dlState")
        }
        val apkFile = File(apkPath)
        assertTrue(apkFile.isFile)

        // Verify manifest FileProvider + REQUEST_INSTALL_PACKAGES wiring on all hosts,
        // and verify FileProvider URI construction on POSIX hosts (Android/Linux; AndroidX FileProvider
        // hardcodes '/' in belongsToRoot which differs from Windows '\' canonical paths).
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        assertTrue(
            pkgInfo.requestedPermissions?.contains(android.Manifest.permission.REQUEST_INSTALL_PACKAGES) == true
        )
        val providerInfo = pm.resolveContentProvider(
            "${context.packageName}.fileprovider",
            android.content.pm.PackageManager.GET_META_DATA,
        )
        assertNotNull(providerInfo)
        assertEquals("androidx.core.content.FileProvider", providerInfo!!.name)
        if (File.separatorChar == '/') {
            val installIntent = AppUpdateManager.buildInstallIntent(context, apkFile)
            assertEquals(Intent.ACTION_VIEW, installIntent.action)
            assertEquals("application/vnd.android.package-archive", installIntent.type)
            assertTrue((installIntent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
            assertEquals("content", installIntent.data?.scheme)
        }

        // 4. Tampered SHA-256 fails and deletes file
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(Buffer().write(fakeApkBytes))
        )
        val tamperedInfo = avail.info.copy(expectedSha256 = "0".repeat(64))
        val errState = manager.downloadApkUpdate(tamperedInfo)
        assertTrue(errState is AppUpdateState.Error)
        assertFalse(apkFile.exists())
    }
}
