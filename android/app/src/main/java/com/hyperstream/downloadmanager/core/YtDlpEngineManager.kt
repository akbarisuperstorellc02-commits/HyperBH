package com.hyperstream.downloadmanager.core

import android.content.Context
import android.os.Environment
import dev.ffmpegkit_maintained.ytdlp.DownloadProgressCallback
import com.chaquo.python.Python
import dev.ffmpegkit_maintained.ytdlp.YtDlp
import dev.ffmpegkit_maintained.ytdlp.YtDlpException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import org.json.JSONArray
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

data class YtDlpDownloadUi(
    val id: Long,
    val url: String,
    val category: String,
    val outputDirectory: String,
    val progress: Float = 0f,
    val etaSeconds: Long? = null,
    val speedBytesPerSecond: Long = 0L,
    val currentFragmentIndex: Int = 0,
    val totalFragments: Int = 0,
    val fragmentConcurrency: Int = 8,
    val outputFilePath: String? = null,
    val outputTempFilePath: String? = null,
    val status: String = "Queued",
    val errorMessage: String? = null
)

data class YtDlpFormat(val formatId: String, val label: String, val height: Int, val ext: String)
interface YtDlpControlCallback {
    fun checkpoint(): Boolean
    fun reportMetrics(speedBytesPerSecond: Int, fragmentIndex: Int, fragmentCount: Int, outputPath: String, tempPath: String)
}


/**
 * Independent yt-dlp queue. It never calls MdmNative and never mutates the native
 * download engine or its database. Downloads are deliberately limited to two concurrent
 * yt-dlp jobs to avoid overwhelming the embedded Python runtime.
 */
object YtDlpEngineManager {
    const val BUNDLED_YTDLP_VERSION = "2026.6.9"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicLong(System.currentTimeMillis())
    private val slots = Semaphore(2)
    private val controls = ConcurrentHashMap<Long, YtDlpJobControl>()
    private val mutableDownloads = MutableStateFlow<List<YtDlpDownloadUi>>(emptyList())
    val downloads = mutableDownloads.asStateFlow()

    fun hasActiveDownloads(): Boolean = mutableDownloads.value.any { it.status !in setOf("Completed", "Failed", "Cancelled") }

    fun enqueue(
        context: Context,
        url: String,
        baseDirectory: String,
        category: String,
        useCategoryFolders: Boolean,
        formatId: String = "best",
        fragmentConcurrency: Int = 8
    ): Long {
        val id = ids.incrementAndGet()
        val safeCategory = category.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "Video" }
        // The caller supplies either the default HyperBH root or a user-selected
        // custom directory. A custom directory is used directly (no category child).
        val selectedRoot = File(baseDirectory.ifBlank {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "HyperBH"
            ).absolutePath
        })
        val outputDirectory = if (useCategoryFolders) {
            File(selectedRoot, safeCategory).absolutePath
        } else {
            selectedRoot.absolutePath
        }
        val effectiveFragmentConcurrency = fragmentConcurrency.coerceIn(1, 128)
        mutableDownloads.update {
            (listOf(YtDlpDownloadUi(id, url, safeCategory, outputDirectory, fragmentConcurrency = effectiveFragmentConcurrency)) + it).take(50)
        }
        val control = YtDlpJobControl(id)
        controls[id] = control

        scope.launch {
            update(id) { it.copy(status = "Waiting for yt-dlp slot") }
            try {
                slots.withPermit {
                    if (!control.checkpoint()) throw YtDlpCancelledException()
                    update(id) { it.copy(status = "Initializing Android runtime") }
                    val directory = File(outputDirectory)
                    if (!directory.exists() && !directory.mkdirs()) {
                        throw IOException("Cannot create download directory: $outputDirectory")
                    }
                    if (!directory.isDirectory || !directory.canWrite()) {
                        throw IOException("Download directory is not writable: $outputDirectory")
                    }

                    YtDlp.init(context.applicationContext)

                    // Register the plugin path before activating/importing yt-dlp so its
                    // extractor discovery sees the private Beeg plugin on first import.
                    val pluginDirectory = ensureBeegPlugin(context)
                    val sysPath = Python.getInstance().getModule("sys").get("path")
                        ?: throw IllegalStateException("Python sys.path is unavailable")
                    sysPath.callAttr("insert", 0, pluginDirectory.absolutePath)
                    YtDlpRuntimeUpdater.activateInstalled(context.applicationContext)
                    update(id) { it.copy(status = "Downloading") }

                    // Use the app-private Python bridge because the Android wrapper drops
                    // unsupported CLI flags. This keeps yt-dlp isolated from the Rust engine.
                    ensureHyperBhRunner(context)

                    val callback = DownloadProgressCallback { progress, etaSeconds, line ->
                        val speed = parseSpeedBytesPerSecond(line)
                        mutableDownloads.update { list ->
                            list.map { item ->
                                if (item.id == id) item.copy(
                                    progress = progress.coerceIn(0f, 100f),
                                    etaSeconds = etaSeconds.coerceAtLeast(0L),
                                    speedBytesPerSecond = speed,
                                    status = "Downloading"
                                ) else item
                            }
                        }
                    }
                    val responseCode = withContext(Dispatchers.IO) {
                        Python.getInstance().getModule("hyperbh_ytdlp_runner")
                            .callAttr(
                                "download",
                                url,
                                File(directory, "%(title)s [%(id)s].%(ext)s").absolutePath,
                                formatId,
                                callback,
                                control,
                                effectiveFragmentConcurrency
                            ).toJava(Int::class.javaObjectType)
                    }
                    if (responseCode != 0) {
                        if (control.isCancelled()) throw YtDlpCancelledException()
                        throw YtDlpException("yt-dlp exited with code $responseCode")
                    }
                    update(id) { it.copy(progress = 100f, etaSeconds = 0L, speedBytesPerSecond = 0L, status = "Completed") }
                }
            } catch (error: Exception) {
                val cancelled = control.isCancelled() || error is YtDlpCancelledException
                update(id) {
                    it.copy(
                        status = if (cancelled) "Cancelled" else "Failed",
                        speedBytesPerSecond = 0L,
                        errorMessage = if (cancelled) null else error.message ?: "yt-dlp download failed"
                    )
                }
            } finally {
                controls.remove(id)
            }
        }
        return id
    }

    
    fun pause(id: Long) {
        controls[id]?.pause()
        update(id) { it.copy(status = "Paused", speedBytesPerSecond = 0L) }
    }

    fun resume(id: Long) {
        controls[id]?.resume()
        update(id) { it.copy(status = "Downloading") }
    }

    fun cancel(id: Long) {
        controls[id]?.cancel()
        update(id) { it.copy(status = "Stopping", speedBytesPerSecond = 0L) }
    }

    fun remove(id: Long, deleteFile: Boolean) {
        val item = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        if (item.status !in setOf("Completed", "Failed", "Cancelled")) return
        if (deleteFile) {
            val root = runCatching { File(item.outputDirectory).canonicalFile }.getOrNull()
            listOfNotNull(item.outputFilePath, item.outputTempFilePath).distinct().forEach { path ->
                runCatching {
                    val candidate = File(path).canonicalFile
                    // Never allow a queue cleanup action to delete outside this job's folder.
                    if (root != null && candidate.path.startsWith(root.path + File.separator)) {
                        candidate.deleteRecursively()
                    }
                }
            }
        }
        mutableDownloads.update { list -> list.filterNot { it.id == id } }
    }

    suspend fun listFormats(context: Context, url: String): List<YtDlpFormat> =
        withContext(Dispatchers.IO) {
            YtDlp.init(context.applicationContext)
            val pluginRoot = ensureBeegPlugin(context)
            val sysPath = Python.getInstance().getModule("sys").get("path")
                ?: throw IllegalStateException("Python sys.path is unavailable")
            sysPath.callAttr("insert", 0, pluginRoot.absolutePath)
            YtDlpRuntimeUpdater.activateInstalled(context.applicationContext)
            ensureHyperBhRunner(context)
            val json = Python.getInstance().getModule("hyperbh_ytdlp_runner")
                .callAttr("list_formats_json", url).toJava(String::class.java)
            val rows = JSONArray(json)
            buildList {
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    add(
                        YtDlpFormat(
                            formatId = row.optString("format_id"),
                            label = row.optString("label"),
                            height = row.optInt("height"),
                            ext = row.optString("ext")
                        )
                    )
                }
            }
        }

    private fun ensureHyperBhRunner(context: Context): File {
        val root = File(context.filesDir, "hyperbh-ytdlp-runtime")
        if (!root.exists() && !root.mkdirs()) throw IOException("Cannot create yt-dlp runtime directory")
        val module = File(root, "hyperbh_ytdlp_runner.py")
        // Refresh the bundled bridge on app upgrades so resume-related yt-dlp
        // options are not stuck behind an older app-private copy.
        val staged = File(root, "hyperbh_ytdlp_runner.py.new")
        context.assets.open("hyperbh_ytdlp_runner.py").use { input ->
            staged.outputStream().use { output -> input.copyTo(output) }
        }
        if (module.exists() && !module.delete()) {
            staged.delete()
            throw IOException("Cannot replace the installed yt-dlp bridge")
        }
        if (!staged.renameTo(module)) {
            staged.delete()
            throw IOException("Cannot install the updated yt-dlp bridge")
        }
        val sysPath = Python.getInstance().getModule("sys").get("path")
            ?: throw IllegalStateException("Python sys.path is unavailable")
        sysPath.callAttr("insert", 0, root.absolutePath)
        return module
    }

    /**
     * Installs a private yt-dlp extractor plugin into app-private storage.
     * The Beeg extractor uses the site's play_url endpoint instead of the retired
     * facts/file JSON endpoint that currently returns HTTP 400 for many videos.
     * It is loaded only by the independent yt-dlp queue via --plugin-dirs.
     */
    private fun ensureBeegPlugin(context: Context): File {
        val root = File(context.filesDir, "ytdlp-plugins")
        val extractorDir = File(root, "yt_dlp_plugins/extractor")
        if (!extractorDir.exists() && !extractorDir.mkdirs()) {
            throw IOException("Cannot create yt-dlp plugin directory")
        }

        File(root, "yt_dlp_plugins/__init__.py").writeText(
            "# HyperBH private yt-dlp plugins\\n",
            Charsets.UTF_8
        )
        File(extractorDir, "__init__.py").writeText(
            "# HyperBH site extractors\\n",
            Charsets.UTF_8
        )

        val plugin = """from urllib.parse import urljoin

from yt_dlp.extractor.common import InfoExtractor


class BeegIE(InfoExtractor):
    IE_NAME = "beeg"
    _VALID_URL = r"https?://(?:www\.)?beeg\.com/(?:video/)?-?(?P<id>0?\d+)(?:[/?#].*)?$"
    _TESTS = [{
        "url": "https://beeg.com/-0862688532009639",
        "only_matching": True,
    }]

    def _real_extract(self, url):
        video_id = self._match_id(url)
        headers = {
            "User-Agent": "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36",
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,image/avif,image/webp,*/*;q=0.8",
            "Accept-Language": "en-US,en;q=0.9",
            "Upgrade-Insecure-Requests": "1",
            "Origin": "https://beeg.com",
            "Referer": "https://beeg.com/",
        }
        # Do not fetch the public HTML page first: Beeg currently returns
        # HTTP 400 for some Android/yt-dlp page requests. The playback API
        # provides the stream manifest directly, so avoid the failing request.
        # Also do not call the obsolete /facts/file endpoint.
        play_path = self._download_webpage(
            f"https://store.externulls.com/video/play_url/{video_id}",
            video_id, "Downloading Beeg playback URL", headers=headers)
        play_path = (play_path or "").strip().strip('"')
        if not play_path:
            self.raise_no_formats("Beeg returned an empty playback URL", expected=True)

        manifest_url = urljoin("https://video.beeg.com/", play_path)
        formats = self._extract_m3u8_formats(
            manifest_url, video_id, ext="mp4", m3u8_id="hls",
            headers=headers, fatal=True)
        if not formats:
            self.raise_no_formats("Beeg did not provide playable HLS formats", expected=True)

        return {
            "id": video_id,
            "title": f"Beeg {video_id}",
            "display_id": video_id,
            "formats": formats,
            "age_limit": 18,
        }
"""
        File(extractorDir, "beeg.py").writeText(plugin, Charsets.UTF_8)
        return root
    }

    /** Parse the actual transfer speed reported by yt-dlp's progress logger. */
    internal fun parseSpeedBytesPerSecond(line: String): Long {
        val match = Regex("""\bat\s+([0-9]+(?:\.[0-9]+)?)\s*(B|kB|MB|GB|KiB|MiB|GiB)/s\b""").find(line) ?: return 0L
        val value = match.groupValues[1].toDoubleOrNull() ?: return 0L
        val multiplier = when (match.groupValues[2]) {
            "B" -> 1.0
            "kB" -> 1_000.0
            "MB" -> 1_000_000.0
            "GB" -> 1_000_000_000.0
            "KiB" -> 1_024.0
            "MiB" -> 1_048_576.0
            "GiB" -> 1_073_741_824.0
            else -> return 0L
        }
        return (value * multiplier).toLong().coerceAtLeast(0L)
    }

    private class YtDlpJobControl(private val downloadId: Long) : YtDlpControlCallback {
        private val lock = ReentrantLock()
        private val changed = lock.newCondition()
        @Volatile private var paused = false
        @Volatile private var cancelled = false

        fun pause() = lock.withLock { paused = true }
        fun resume() = lock.withLock { paused = false; changed.signalAll() }
        fun cancel() = lock.withLock { cancelled = true; paused = false; changed.signalAll() }
        fun isCancelled(): Boolean = cancelled

        override fun checkpoint(): Boolean = lock.withLock {
            while (paused && !cancelled) changed.await()
            !cancelled
        }

        override fun reportMetrics(speedBytesPerSecond: Int, fragmentIndex: Int, fragmentCount: Int, outputPath: String, tempPath: String) {
            mutableDownloads.update { list ->
                list.map { item ->
                    if (item.id == downloadId) item.copy(
                        speedBytesPerSecond = speedBytesPerSecond.coerceAtLeast(0).toLong(),
                        currentFragmentIndex = fragmentIndex.coerceAtLeast(0),
                        totalFragments = fragmentCount.coerceAtLeast(0),
                        outputFilePath = outputPath.takeIf { it.isNotBlank() } ?: item.outputFilePath,
                        outputTempFilePath = tempPath.takeIf { it.isNotBlank() } ?: item.outputTempFilePath
                    ) else item
                }
            }
        }
    }

    private class YtDlpCancelledException : Exception("Download cancelled")

    private inline fun update(id: Long, transform: (YtDlpDownloadUi) -> YtDlpDownloadUi) {
        mutableDownloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }
}
