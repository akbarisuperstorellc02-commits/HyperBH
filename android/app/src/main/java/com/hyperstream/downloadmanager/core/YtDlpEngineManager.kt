package com.hyperstream.downloadmanager.core

import android.content.Context
import dev.ffmpegkit_maintained.ytdlp.DownloadProgressCallback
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

                    val response = withContext(Dispatchers.IO) {
                        YtDlp.execute(request, callback)
                    }
                    if (!response.isSuccess) {
                        throw YtDlpException("yt-dlp exited with code ${response.exitCode}")
                    }
                    update(id) { it.copy(progress = 100f, etaSeconds = 0L, status = "Completed") }
                }
            } catch (error: Exception) {
                update(id) { it.copy(status = "Failed", errorMessage = error.message ?: "yt-dlp download failed") }
            }
        }
        return id
    }

    private inline fun update(id: Long, transform: (YtDlpDownloadUi) -> YtDlpDownloadUi) {
        mutableDownloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }
}
