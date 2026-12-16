package com.hyperstream.downloadmanager.core

import android.content.Context
import dev.ffmpegkit_maintained.ytdlp.DownloadProgressCallback
import dev.ffmpegkit_maintained.ytdlp.LogCallback
import com.chaquo.python.Python
import dev.ffmpegkit_maintained.ytdlp.YtDlp
import dev.ffmpegkit_maintained.ytdlp.YtDlpException
import dev.ffmpegkit_maintained.ytdlp.YtDlpRequest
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
import java.util.concurrent.atomic.AtomicLong

data class YtDlpDownloadUi(
    val id: Long,
    val url: String,
    val category: String,
    val outputDirectory: String,
    val progress: Float = 0f,
    val etaSeconds: Long? = null,
    val speedBytesPerSecond: Long = 0L,
    val status: String = "Queued",
    val errorMessage: String? = null
)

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
    private val mutableDownloads = MutableStateFlow<List<YtDlpDownloadUi>>(emptyList())
    val downloads = mutableDownloads.asStateFlow()

    fun hasActiveDownloads(): Boolean = mutableDownloads.value.any { it.status !in setOf("Completed", "Failed") }

    fun enqueue(
        context: Context,
        url: String,
        baseDirectory: String,
        category: String,
        useCategoryFolders: Boolean
    ): Long {
        val id = ids.incrementAndGet()
        val safeCategory = category.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "Video" }
        val outputDirectory = if (useCategoryFolders) {
            File(baseDirectory, safeCategory).absolutePath
        } else {
            File(baseDirectory).absolutePath
        }
        mutableDownloads.update { (listOf(YtDlpDownloadUi(id, url, safeCategory, outputDirectory)) + it).take(50) }

        scope.launch {
            update(id) { it.copy(status = "Waiting for yt-dlp slot") }
            try {
                slots.withPermit {
                    update(id) { it.copy(status = "Initializing Android runtime") }
                    val directory = File(outputDirectory)
                    if (!directory.exists() && !directory.mkdirs()) {
                        throw IOException("Cannot create download directory: $outputDirectory")
                    }
                    if (!directory.isDirectory || !directory.canWrite()) {
                        throw IOException("Download directory is not writable: $outputDirectory")
                    }

                    YtDlp.init(context.applicationContext)
                    YtDlpRuntimeUpdater.activateInstalled(context.applicationContext)
                    update(id) { it.copy(status = "Downloading") }

                    // "best" selects a single combined format, avoiding an FFmpeg dependency.
                    // Ship a site-specific Beeg extractor plugin without modifying the
                    // bundled yt-dlp package or the native HyperBH download engine.
                    val pluginDirectory = ensureBeegPlugin(context)
                    // The Android wrapper silently ignores unknown CLI flags such as --plugin-dirs.
                    // Register the private plugin parent on Python's import path instead.
                    (Python.getInstance().getModule("sys").get("path") ?: throw IllegalStateException("Python sys.path is unavailable"))
                        .callAttr("insert", 0, pluginDirectory.absolutePath)

                    val request = YtDlpRequest(url)
                        .setOutputTemplate(File(directory, "%(title)s [%(id)s].%(ext)s").absolutePath)
                        .addOption("-f", "best")
                        .addOption("--no-playlist")

                    val callback = DownloadProgressCallback { progress, etaSeconds, _ ->
                        mutableDownloads.update { list ->
                            list.map { item ->
                                if (item.id == id) item.copy(
                                    progress = progress.coerceIn(0f, 100f),
                                    etaSeconds = etaSeconds.coerceAtLeast(0L),
                                    status = "Downloading"
                                ) else item
                            }
                        }
                    }

                    val logCallback = LogCallback { _, message ->
                        val speed = parseSpeedBytesPerSecond(message)
                        if (speed > 0L) {
                            mutableDownloads.update { list ->
                                list.map { item ->
                                    if (item.id == id) item.copy(speedBytesPerSecond = speed) else item
                                }
                            }
                        }
                    }
                    val response = withContext(Dispatchers.IO) {
                        YtDlp.executeDebug(request, logCallback, callback).get()
                    }
                    if (!response.isSuccess) {
                        throw YtDlpException("yt-dlp exited with code ${response.exitCode}")
                    }
                    update(id) { it.copy(progress = 100f, etaSeconds = 0L, speedBytesPerSecond = 0L, status = "Completed") }
                }
            } catch (error: Exception) {
                update(id) { it.copy(status = "Failed", speedBytesPerSecond = 0L, errorMessage = error.message ?: "yt-dlp download failed") }
            }
        }
        return id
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
        webpage = self._download_webpage(url, video_id)
        headers = {
            "User-Agent": "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 Chrome/131.0.0.0 Mobile Safari/537.36",
            "Accept": "application/json, text/plain, */*",
            "Accept-Language": "en-US,en;q=0.9",
            "Origin": "https://beeg.com",
            "Referer": "https://beeg.com/",
        }

        # Beeg moved playback manifests to this endpoint. Do not call the
        # obsolete /facts/file endpoint, which is the source of HTTP 400.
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

        title = self._og_search_title(webpage, default=f"Beeg {video_id}")
        return {
            "id": video_id,
            "title": title,
            "display_id": video_id,
            "formats": formats,
            "age_limit": self._rta_search(webpage),
        }
"""
        File(extractorDir, "beeg.py").writeText(plugin, Charsets.UTF_8)
        return root
    }

    /** Parse the actual transfer speed reported by yt-dlp's progress logger. */
    internal fun parseSpeedBytesPerSecond(line: String): Long {
        val match = Regex("""\\bat\\s+([0-9]+(?:\\.[0-9]+)?)\\s*(B|kB|MB|GB|KiB|MiB|GiB)/s\\b""").find(line) ?: return 0L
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

    private inline fun update(id: Long, transform: (YtDlpDownloadUi) -> YtDlpDownloadUi) {
        mutableDownloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }
}
