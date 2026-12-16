package com.hyperstream.downloadmanager.core

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import dev.ffmpegkit_maintained.ytdlp.YtDlp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

data class YtDlpUpdateState(
    val checking: Boolean = false,
    val downloading: Boolean = false,
    val progress: Float = 0f,
    val currentVersion: String = YtDlpEngineManager.BUNDLED_YTDLP_VERSION,
    val latestVersion: String? = null,
    val error: String? = null
)

private data class WheelRelease(val version: String, val url: String, val sha256: String)

object YtDlpRuntimeUpdater {
    private const val PYPI_API = "https://pypi.org/pypi/yt-dlp/json"
    private const val PREFS = "hyperbh_ytdlp_runtime"
    private const val ACTIVE_VERSION = "active_version"
    private const val MAX_WHEEL_BYTES = 20L * 1024L * 1024L
    private val installMutex = Mutex()
    @Volatile private var activatedVersion: String? = null
    private val mutableState = MutableStateFlow(YtDlpUpdateState())
    val state = mutableState.asStateFlow()

    fun currentVersion(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(ACTIVE_VERSION, null) ?: YtDlpEngineManager.BUNDLED_YTDLP_VERSION

    suspend fun checkForUpdate(context: Context) = withContext(Dispatchers.IO) {
        mutableState.value = mutableState.value.copy(checking = true, latestVersion = null, error = null)
        try {
            val release = fetchLatestRelease()
            mutableState.value = mutableState.value.copy(
                checking = false,
                currentVersion = currentVersion(context),
                latestVersion = release.version,
                error = null
            )
        } catch (t: Throwable) {
            mutableState.value = mutableState.value.copy(
                checking = false,
                currentVersion = currentVersion(context),
                error = t.message ?: "بررسی نسخه جدید ناموفق بود"
            )
        }
    }

    suspend fun downloadAndReplace(context: Context) = installMutex.withLock {
        if (YtDlpEngineManager.hasActiveDownloads()) {
            mutableState.value = mutableState.value.copy(error = "ابتدا دانلودهای yt-dlp فعلی را تمام کنید.")
            return@withLock
        }
        withContext(Dispatchers.IO) {
            mutableState.value = mutableState.value.copy(downloading = true, progress = 0f, error = null)
            var stagedDirectory: File? = null
            var previousVersion = currentVersion(context)
            var runtimeSwitched = false
            try {
                val release = fetchLatestRelease()
                val oldVersion = previousVersion
                mutableState.value = mutableState.value.copy(latestVersion = release.version, currentVersion = oldVersion)
                if (compareVersions(release.version, oldVersion) <= 0) {
                    mutableState.value = mutableState.value.copy(downloading = false, progress = 100f)
                    return@withContext
                }

                val root = File(context.filesDir, "ytdlp-runtime/versions")
                if (!root.exists() && !root.mkdirs()) error("ساخت پوشه موتور ناموفق بود")
                val target = File(root, release.version)
                val zipFile = File(root, "." + release.version + ".whl.part")
                stagedDirectory = File(root, "." + release.version + ".staging")
                zipFile.delete()
                stagedDirectory.deleteRecursively()
                if (!stagedDirectory.mkdirs()) error("ساخت پوشه موقت ناموفق بود")

                downloadWheel(release, zipFile)
                if (!sha256(zipFile).equals(release.sha256, ignoreCase = true)) {
                    error("اعتبارسنجی SHA-256 فایل موتور ناموفق بود")
                }
                extractWheel(zipFile, stagedDirectory)
                zipFile.delete()

                YtDlp.init(context.applicationContext)
                runtimeSwitched = true
                activatePythonPath(stagedDirectory)
                if (loadedYtDlpVersion() != release.version) {
                    activateBundledOrPrevious(context, oldVersion)
                    error("نسخه نصب‌شده با نسخه مورد انتظار مطابقت ندارد")
                }

                if (target.exists()) target.deleteRecursively()
                if (!stagedDirectory.renameTo(target)) {
                    activateBundledOrPrevious(context, oldVersion)
                    error("انتقال نسخه جدید به پوشه نهایی ناموفق بود")
                }
                stagedDirectory = null
                activatePythonPath(target)
                if (loadedYtDlpVersion() != release.version) {
                    activateBundledOrPrevious(context, oldVersion)
                    target.deleteRecursively()
                    error("تأیید نهایی موتور جدید ناموفق بود")
                }
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(ACTIVE_VERSION, release.version).commit()
                activatedVersion = release.version
                mutableState.value = mutableState.value.copy(
                    downloading = false,
                    progress = 100f,
                    currentVersion = release.version,
                    latestVersion = release.version,
                    error = null
                )
            } catch (t: Throwable) {
                if (runtimeSwitched) runCatching {
                    YtDlp.init(context.applicationContext)
                    activateBundledOrPrevious(context, previousVersion)
                }
                stagedDirectory?.deleteRecursively()
                mutableState.value = mutableState.value.copy(
                    downloading = false,
                    error = t.message ?: "به‌روزرسانی موتور ناموفق بود"
                )
            }
        }
    }

    @Synchronized
    fun activateInstalled(context: Context) {
        var version = currentVersion(context)
        if (activatedVersion == version) return
        val directory = File(context.filesDir, "ytdlp-runtime/versions/" + version)
        if (directory.isDirectory && File(directory, "yt_dlp").isDirectory) {
            try {
                activatePythonPath(directory)
                if (loadedYtDlpVersion() != version) error("نسخه ذخیره‌شده موتور معتبر نیست")
            } catch (_: Throwable) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE_VERSION).commit()
                activateBundledPython()
                version = YtDlpEngineManager.BUNDLED_YTDLP_VERSION
            }
        } else if (version != YtDlpEngineManager.BUNDLED_YTDLP_VERSION) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE_VERSION).commit()
            activateBundledPython()
            version = YtDlpEngineManager.BUNDLED_YTDLP_VERSION
        }
        activatedVersion = version
        mutableState.value = mutableState.value.copy(currentVersion = version)
    }

    private fun activateBundledOrPrevious(context: Context, version: String) {
        val directory = File(context.filesDir, "ytdlp-runtime/versions/" + version)
        if (directory.isDirectory) {
            activatePythonPath(directory)
            activatedVersion = version
        } else {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE_VERSION).commit()
            activateBundledPython()
            activatedVersion = YtDlpEngineManager.BUNDLED_YTDLP_VERSION
        }
    }

    /**
     * Manipulate sys.path and sys.modules through Chaquopy's Java API.
     * Calling builtins.exec from Java can fail on embedded Python with
     * "SystemError: frame does not exist".
     */
    private fun clearRuntimeModules() {
        val sys = Python.getInstance().getModule("sys")
        val modules = requireNotNull(sys.get("modules")).asMap()
        val staleNames = modules.keys.mapNotNull { key ->
            val name = key.toJava(String::class.java)
            if (name == "ytdlp_runner" || name == "yt_dlp" || name.startsWith("yt_dlp.")) name else null
        }
        staleNames.forEach { name -> modules.remove(PyObject.fromJava(name)) }
    }

    private fun removeRuntimePaths() {
        val sys = Python.getInstance().getModule("sys")
        val paths = requireNotNull(sys.get("path")).asList()
        for (index in paths.indices.reversed()) {
            val path = paths[index].toJava(String::class.java)
            if (path.contains("/ytdlp-runtime/versions/")) {
                paths.removeAt(index)
            }
        }
        Python.getInstance().getModule("importlib").callAttr("invalidate_caches")
    }

    private fun activateBundledPython() {
        removeRuntimePaths()
        clearRuntimeModules()
    }

    private fun activatePythonPath(directory: File) {
        removeRuntimePaths()
        val paths = requireNotNull(Python.getInstance().getModule("sys").get("path")).asList()
        paths.add(0, PyObject.fromJava(directory.absolutePath))
        Python.getInstance().getModule("importlib").callAttr("invalidate_caches")
        clearRuntimeModules()
    }

    fun isUpdateAvailable(latest: String?, current: String): Boolean =
        latest != null && compareVersions(latest, current) > 0

    private fun loadedYtDlpVersion(): String =
        requireNotNull(Python.getInstance().getModule("yt_dlp.version").get("__version__"))
            .toJava(String::class.java)

    private fun fetchLatestRelease(): WheelRelease {
        val connection = (URL(PYPI_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "HyperBH-Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("PyPI پاسخ HTTP " + code + " داد")
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val version = json.getJSONObject("info").getString("version")
            if (!Regex("^\\d{4}\\.\\d{1,2}\\.\\d{1,2}$").matches(version)) {
                error("نسخه پایدار استاندارد yt-dlp پیدا نشد")
            }
            val files = json.getJSONArray("urls")
            for (i in 0 until files.length()) {
                val file = files.getJSONObject(i)
                if (file.optString("filename") == "yt_dlp-" + version + "-py3-none-any.whl") {
                    return WheelRelease(version, file.getString("url"), file.getJSONObject("digests").getString("sha256"))
                }
            }
            error("فایل wheel سازگار yt-dlp در PyPI پیدا نشد")
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadWheel(release: WheelRelease, destination: File) {
        val connection = (URL(release.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HyperBH-Android")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("دانلود موتور با HTTP " + code + " متوقف شد")
            val expected = connection.contentLengthLong
            if (expected > MAX_WHEEL_BYTES) error("حجم فایل موتور از حد مجاز بیشتر است")
            connection.inputStream.use { input ->
                FileOutputStream(destination).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_WHEEL_BYTES) error("حجم فایل موتور از حد مجاز بیشتر است")
                        output.write(buffer, 0, count)
                        if (expected > 0) mutableState.value = mutableState.value.copy(
                            progress = (total * 100f / expected).coerceIn(0f, 99f)
                        )
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun extractWheel(archive: File, destination: File) {
        var extracted = 0L
        val root = destination.canonicalFile
        ZipInputStream(FileInputStream(archive)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name.startsWith("/") || name.split('/').any { it == ".." }) error("مسیر غیرمجاز داخل بسته موتور")
                val allowed = name.startsWith("yt_dlp/") || (name.startsWith("yt_dlp-") && name.contains(".dist-info/"))
                if (allowed && !entry.isDirectory) {
                    val output = File(destination, name).canonicalFile
                    if (!output.toPath().startsWith(root.toPath())) error("مسیر استخراج خارج از پوشه مجاز است")
                    output.parentFile?.mkdirs()
                    FileOutputStream(output).use { stream ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            extracted += count
                            if (extracted > 30L * 1024L * 1024L) error("حجم استخراج موتور بیش از حد مجاز است")
                            stream.write(buffer, 0, count)
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        if (!File(destination, "yt_dlp").isDirectory) error("ساختار بسته yt-dlp معتبر نیست")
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
        val a = Regex("\\d+").findAll(left).map { it.value.toIntOrNull() ?: 0 }.toList()
        val b = Regex("\\d+").findAll(right).map { it.value.toIntOrNull() ?: 0 }.toList()
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrNull(i) ?: 0).compareTo(b.getOrNull(i) ?: 0)
            if (difference != 0) return difference
        }
        return 0
    }
}
