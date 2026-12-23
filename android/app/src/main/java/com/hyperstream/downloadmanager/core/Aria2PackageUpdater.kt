package com.hyperstream.downloadmanager.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class Aria2PackageUpdateState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val currentVersion: String = "نصب نشده",
    val latestVersion: String? = null,
    val error: String? = null
)

private data class Aria2PackageRelease(
    val version: String,
    val downloadUrl: String,
    val sha256: String
)

/**
 * Updates the separately installed ARM64 aria2 helper APK. The helper package
 * owns the native executable; HyperBH never replaces its own downloader or
 * the independent yt-dlp runtime.
 */
object Aria2PackageUpdater {
    const val HELPER_PACKAGE = "com.deniscerri.ytdl.aria2c"
    private const val RELEASES_API =
        "https://api.github.com/repos/deniscerri/ytdlnis-packages/releases?per_page=100"
    private const val APK_ASSET = "app-aria2c-arm64-v8a-release.apk"
    private const val MAX_APK_BYTES = 45L * 1024L * 1024L
    private val mutex = Mutex()
    @Volatile private var cachedRelease: Aria2PackageRelease? = null
    private val mutableState = MutableStateFlow(Aria2PackageUpdateState())
    val state = mutableState.asStateFlow()

    fun installedVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(HELPER_PACKAGE, 0).versionName
            ?.takeIf { it.isNotBlank() } ?: "نامشخص"
    }.getOrDefault("نصب نشده")

    fun isUpdateAvailable(latest: String?, current: String): Boolean {
        if (latest.isNullOrBlank()) return false
        if (current == "نصب نشده") return true
        return compareVersions(latest, current) > 0
    }

    suspend fun checkForUpdate(context: Context) = withContext(Dispatchers.IO) {
        mutableState.value = mutableState.value.copy(
            checking = true,
            currentVersion = installedVersion(context),
            latestVersion = null,
            error = null
        )
        try {
            val release = fetchLatestRelease()
            cachedRelease = release
            mutableState.value = mutableState.value.copy(
                checking = false,
                currentVersion = installedVersion(context),
                latestVersion = release.version,
                error = null
            )
        } catch (error: Throwable) {
            mutableState.value = mutableState.value.copy(
                checking = false,
                currentVersion = installedVersion(context),
                error = error.message ?: "بررسی نسخه aria2 ناموفق بود"
            )
        }
    }

    suspend fun downloadAndInstall(context: Context) = mutex.withLock {
        if (Aria2EngineManager.hasActiveDownloads()) {
            mutableState.value = mutableState.value.copy(
                error = "برای به‌روزرسانی aria2 ابتدا دانلودهای فعال این موتور را متوقف یا کامل کنید."
            )
            return@withLock
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            mutableState.value = mutableState.value.copy(
                error = "اجازه نصب برنامه از این منبع را برای HyperBH فعال کنید و دوباره دکمه نصب را بزنید."
            )
            return@withLock
        }

        withContext(Dispatchers.IO) {
            mutableState.value = mutableState.value.copy(downloading = true, progress = 0f, error = null)
            val apk = File(context.cacheDir, "aria2-helper-update.apk")
            val partial = File(context.cacheDir, "aria2-helper-update.apk.part")
            try {
                val release = cachedRelease ?: fetchLatestRelease().also { cachedRelease = it }
                val current = installedVersion(context)
                mutableState.value = mutableState.value.copy(
                    currentVersion = current,
                    latestVersion = release.version
                )
                if (!isUpdateAvailable(release.version, current)) {
                    mutableState.value = mutableState.value.copy(downloading = false, progress = 100f)
                    return@withContext
                }

                partial.delete()
                downloadApk(release, partial)
                val actualHash = sha256(partial)
                if (!actualHash.equals(release.sha256, ignoreCase = true)) {
                    error("اعتبارسنجی SHA-256 فایل aria2 ناموفق بود.")
                }

                val archiveInfo = context.packageManager.getPackageArchiveInfo(partial.absolutePath, 0)
                    ?: error("فایل دریافتی یک APK معتبر نیست.")
                if (archiveInfo.packageName != HELPER_PACKAGE) {
                    error("شناسه بسته APK با موتور کمکی aria2 مطابقت ندارد.")
                }
                if (archiveInfo.versionName != release.version) {
                    error("نسخه داخل APK با نسخه منتشرشده مطابقت ندارد.")
                }

                // No active aria2 transfers are allowed during updates. Stop the idle
                // process so the next start loads the newly installed native library.
                Aria2EngineManager.stopRuntimeForUpdate()

                if (apk.exists()) apk.delete()
                if (!partial.renameTo(apk)) error("ذخیره فایل نصب aria2 ناموفق بود.")

                val apkUri = FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    apk
                )
                val installIntent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(apkUri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(installIntent)
                mutableState.value = mutableState.value.copy(
                    downloading = false,
                    progress = 100f,
                    error = "فایل معتبر است؛ نصب را در پنجره اندروید تأیید کنید."
                )
            } catch (error: Throwable) {
                partial.delete()
                mutableState.value = mutableState.value.copy(
                    downloading = false,
                    error = error.message ?: "دانلود یا آماده‌سازی نصب aria2 ناموفق بود."
                )
            }
        }
    }

    private fun fetchLatestRelease(): Aria2PackageRelease {
        val connection = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("User-Agent", "HyperBH-Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("سرور انتشار aria2 پاسخ HTTP $code داد.")
            val releases = JSONArray(connection.inputStream.bufferedReader().use { it.readText() })
            val candidates = mutableListOf<Aria2PackageRelease>()
            for (index in 0 until releases.length()) {
                val release = releases.optJSONObject(index) ?: continue
                if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
                val tag = release.optString("tag_name")
                if (!tag.startsWith("aria2c-")) continue
                val version = tag.removePrefix("aria2c-")
                if (!Regex("^\\d+\\.\\d+\\.\\d+$").matches(version)) continue
                val assets = release.optJSONArray("assets") ?: continue
                for (assetIndex in 0 until assets.length()) {
                    val asset = assets.optJSONObject(assetIndex) ?: continue
                    if (asset.optString("name") != APK_ASSET) continue
                    val digest = asset.optString("digest")
                    if (!digest.startsWith("sha256:")) continue
                    val url = asset.optString("browser_download_url")
                    if (url.startsWith("https://github.com/")) {
                        candidates += Aria2PackageRelease(version, url, digest.removePrefix("sha256:"))
                    }
                }
            }
            return candidates.maxWithOrNull { left, right -> compareVersions(left.version, right.version) }
                ?: error("نسخه پایدار ARM64 موتور aria2 پیدا نشد.")
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadApk(release: Aria2PackageRelease, destination: File) {
        val connection = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HyperBH-Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("دانلود APK aria2 با HTTP $code متوقف شد.")
            val expected = connection.contentLengthLong
            if (expected > MAX_APK_BYTES) error("حجم فایل aria2 از حد مجاز بیشتر است.")
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_APK_BYTES) error("حجم فایل aria2 از حد مجاز بیشتر است.")
                        output.write(buffer, 0, count)
                        if (expected > 0L) {
                            mutableState.value = mutableState.value.copy(
                                progress = (total * 100f / expected).coerceIn(0f, 99f)
                            )
                        }
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun compareVersions(left: String, right: String): Int {
        val a = left.split('.').map { it.toIntOrNull() ?: 0 }
        val b = right.split('.').map { it.toIntOrNull() ?: 0 }
        for (index in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrNull(index) ?: 0).compareTo(b.getOrNull(index) ?: 0)
            if (difference != 0) return difference
        }
        return 0
    }
}
