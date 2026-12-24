package com.hyperstream.downloadmanager.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.TimeUnit

data class Aria2DownloadUi(
    val id: Long,
    val gid: String = "",
    val url: String,
    val name: String,
    val category: String,
    val savePath: String,
    val totalBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSecond: Long = 0L,
    val status: String = "Queued",
    val errorMessage: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Isolated aria2 process + JSON-RPC queue. This manager never calls MdmNative
 * and does not share IDs, persistence, or control operations with HyperBH/yt-dlp.
 */
object Aria2EngineManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ids = AtomicLong(System.currentTimeMillis())
    private val activeGids = ConcurrentHashMap<Long, String>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<Long>()
    @Volatile private var applicationContext: Context? = null
    private val mutableDownloads = MutableStateFlow<List<Aria2DownloadUi>>(emptyList())
    val downloads = mutableDownloads.asStateFlow()

    @Volatile private var process: Process? = null
    @Volatile private var rpcPort: Int = 0
    @Volatile private var rpcSecret: String = ""
    private val processLock = Any()
    private const val HELPER_PACKAGE = "com.deniscerri.ytdl.aria2c"

    fun hasActiveDownloads(): Boolean = mutableDownloads.value.any {
        it.status in setOf("Queued", "Starting aria2", "Downloading", "Paused")
    }

    fun isHelperInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(HELPER_PACKAGE, 0)
    }.isSuccess

    fun stopRuntimeForUpdate() {
        synchronized(processLock) {
            val running = process ?: return
            runCatching {
                RpcClient(rpcPort).call("aria2.shutdown", JSONArray().put("token:$rpcSecret"))
            }
            runCatching {
                if (!running.waitFor(2, TimeUnit.SECONDS)) running.destroy()
                if (running.isAlive) running.destroyForcibly()
            }
            process = null
            rpcPort = 0
            rpcSecret = ""
        }
    }

    fun enqueue(
        context: Context,
        url: String,
        baseDirectory: String,
        category: String,
        useCategoryFolders: Boolean,
        fileName: String? = null,
        connections: Int = 4,
        userAgent: String? = null,
        referer: String? = null,
        cookie: String? = null
    ): Long {
        applicationContext = context.applicationContext
        val id = ids.incrementAndGet()
        val safeCategory = category.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "General" }
        val root = File(baseDirectory.ifBlank {
            File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS), "HyperBH").absolutePath
        })
        val outputDir = if (useCategoryFolders) File(root, safeCategory) else root
        val resolvedName = fileName?.takeIf { it.isNotBlank() } ?: nameFromUrl(url)
        val safeName = resolvedName.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().ifBlank { "download" }
        val targetPath = File(outputDir, safeName).absolutePath
        val item = Aria2DownloadUi(id, url = url, name = safeName, category = safeCategory, savePath = targetPath)
        mutableDownloads.update { (listOf(item) + it).take(100) }

        scope.launch {
            update(id) { it.copy(status = "Starting aria2") }
            try {
                val rpc = ensureStarted(context.applicationContext)
                if (id in cancelledIds) return@launch
                if (!outputDir.exists() && !outputDir.mkdirs()) {
                    error("Cannot create download folder: ${outputDir.absolutePath}")
                }
                if (!outputDir.isDirectory || !outputDir.canWrite()) {
                    error("Download folder is not writable: ${outputDir.absolutePath}")
                }
                val options = JSONObject().apply {
                    put("dir", outputDir.absolutePath)
                    put("out", safeName)
                    put("continue", "true")
                    put("always-resume", "true")
                    put("auto-file-renaming", "true")
                    put("allow-overwrite", "false")
                    put("check-certificate", "true")
                    // Conservative parallelism avoids hosts closing simultaneous range requests.
                    val safeConnections = connections.coerceIn(1, 4)
                    put("split", safeConnections.toString())
                    put("max-connection-per-server", safeConnections.toString())
                    put("min-split-size", "8M")
                    // Retry transient empty replies/timeouts while preserving aria2 resume data.
                    put("max-tries", "20")
                    put("retry-wait", "5")
                    put("connect-timeout", "30")
                    put("timeout", "60")
                    put("lowest-speed-limit", "0")
                    put("file-allocation", "none")
                    val headers = JSONArray()
                    userAgent?.takeIf { it.isNotBlank() }?.let { headers.put("User-Agent: $it") }
                    referer?.takeIf { it.isNotBlank() }?.let { headers.put("Referer: $it") }
                    cookie?.takeIf { it.isNotBlank() }?.let { headers.put("Cookie: $it") }
                    if (headers.length() > 0) put("header", headers)
                }
                val params = JSONArray()
                    .put("token:$rpcSecret")
                    .put(JSONArray().put(url))
                    .put(options)
                val result = rpc.call("aria2.addUri", params)
                val gid = result.optString("result")
                require(gid.isNotBlank()) { "aria2 did not return a download ID" }
                activeGids[id] = gid
                if (id in cancelledIds) {
                    rpc.call("aria2.forceRemove", JSONArray().put("token:$rpcSecret").put(gid))
                    activeGids.remove(id)
                    return@launch
                }
                update(id) { it.copy(gid = gid, status = "Downloading") }
                poll(id, gid, rpc)
            } catch (error: Exception) {
                val wasCancelled = id in cancelledIds
                update(id) {
                    it.copy(
                        status = if (wasCancelled) "Cancelled" else "Failed",
                        speedBytesPerSecond = 0L,
                        errorMessage = if (wasCancelled) null else error.message ?: "aria2 error"
                    )
                }
            }
        }
        return id
    }

    fun togglePauseResume(id: Long) {
        val item = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        val gid = activeGids[id] ?: item.gid
        if (gid.isBlank()) return
        scope.launch {
            runCatching {
                val rpc = ensureStarted(null)
                if (item.status == "Paused") {
                    rpc.call("aria2.unpause", JSONArray().put("token:$rpcSecret").put(gid))
                } else {
                    rpc.call("aria2.pause", JSONArray().put("token:$rpcSecret").put(gid))
                }
            }.onFailure { error ->
                update(id) { it.copy(errorMessage = error.message) }
            }
        }
    }

    fun cancel(id: Long, deleteFile: Boolean = false) {
        val item = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        cancelledIds.add(id)
        val gid = activeGids[id] ?: item.gid
        update(id) { it.copy(status = "Cancelled", speedBytesPerSecond = 0L) }
        scope.launch {
            if (gid.isNotBlank()) {
                runCatching {
                    val rpc = ensureStarted(null)
                    rpc.call("aria2.forceRemove", JSONArray().put("token:$rpcSecret").put(gid))
                    rpc.call("aria2.removeDownloadResult", JSONArray().put("token:$rpcSecret").put(gid))
                }
            }
            activeGids.remove(id)
            if (deleteFile) runCatching { File(item.savePath).delete() }
            update(id) { it.copy(status = "Cancelled", speedBytesPerSecond = 0L) }
        }
    }

    fun removeFromList(id: Long, deleteFile: Boolean) {
        val item = mutableDownloads.value.firstOrNull { it.id == id } ?: return
        if (item.status !in setOf("Completed", "Failed", "Cancelled")) return
        if (deleteFile) runCatching { File(item.savePath).delete() }
        activeGids.remove(id)
        cancelledIds.remove(id)
        mutableDownloads.update { list -> list.filterNot { it.id == id } }
    }

    private suspend fun poll(id: Long, gid: String, rpc: RpcClient) {
        while (id !in cancelledIds) {
            delay(900)
            if (id in cancelledIds) break
            val result = rpc.call(
                "aria2.tellStatus",
                JSONArray().put("token:$rpcSecret").put(gid).put(
                    JSONArray().put("status").put("totalLength").put("completedLength")
                        .put("downloadSpeed").put("errorMessage").put("files")
                )
            ).optJSONObject("result") ?: error("aria2 returned an invalid status")
            val status = result.optString("status")
            val total = result.optString("totalLength").toLongOrNull() ?: 0L
            val done = result.optString("completedLength").toLongOrNull() ?: 0L
            val speed = result.optString("downloadSpeed").toLongOrNull() ?: 0L
            val fileArray = result.optJSONArray("files")
            val actualPath = fileArray?.optJSONObject(0)?.optString("path")?.takeIf { it.isNotBlank() }
            var mapped = when (status) {
                "active" -> "Downloading"
                "waiting" -> "Queued"
                "paused" -> "Paused"
                "complete" -> "Completed"
                "error" -> "Failed"
                "removed" -> "Cancelled"
                else -> status.replaceFirstChar { it.uppercase() }
            }
            // Never show "Completed" solely because aria2 returned status=complete.
            // Some hosts immediately return an empty response; require real bytes
            // and a non-empty output file before accepting completion.
            val expectedPath = mutableDownloads.value.firstOrNull { it.id == id }?.savePath
            val outputFile = File(actualPath ?: expectedPath.orEmpty())
            val hasDownloadedData = done > 0L && outputFile.isFile && outputFile.length() > 0L
            val lengthIsConsistent = total <= 0L || done >= total
            val falseCompletion = status == "complete" && !(hasDownloadedData && lengthIsConsistent)
            if (falseCompletion) mapped = "Failed"
            val reportedError = result.optString("errorMessage").takeIf { it.isNotBlank() }
            val displayError = when {
                falseCompletion -> "aria2 reported completion but the server returned no complete file. Check the URL, headers, and server response."
                mapped == "Failed" -> reportedError ?: "aria2 download failed without a server error message."
                else -> reportedError
            }
            update(id) {
                it.copy(
                    totalBytes = total,
                    downloadedBytes = done,
                    speedBytesPerSecond = if (mapped == "Downloading") speed else 0L,
                    status = mapped,
                    savePath = actualPath ?: it.savePath,
                    errorMessage = displayError
                )
            }
            if (mapped in setOf("Completed", "Failed", "Cancelled")) {
                activeGids.remove(id)
                runCatching { rpc.call("aria2.removeDownloadResult", JSONArray().put("token:$rpcSecret").put(gid)) }
                return
            }
        }
    }

    private suspend fun ensureStarted(context: Context?): RpcClient = withContext(Dispatchers.IO) {
        synchronized(processLock) {
            if (process?.isAlive != true) {
                val app = context ?: applicationContext ?: throw IllegalStateException("aria2 runtime is not running")
                val binary = resolveExecutable(app)
                val runtimeDir = File(app.noBackupFilesDir, "aria2-runtime").apply { mkdirs() }
                val log = File(runtimeDir, "aria2.log")
                val processOutput = File(runtimeDir, "process-output.log")
                rpcPort = ServerSocket(0).use { it.localPort }
                rpcSecret = UUID.randomUUID().toString().replace("-", "")
                val caBundle = prepareAndroidCaBundle(runtimeDir)
                val command = arrayListOf(
                    binary.absolutePath,
                    "--ca-certificate=${caBundle.absolutePath}",
                    "--enable-rpc=true",
                    "--rpc-listen-all=false",
                    "--rpc-listen-port=${rpcPort}",
                    "--rpc-secret=${rpcSecret}",
                    "--rpc-max-request-size=2M",
                    "--console-log-level=warn",
                    "--log=${log.absolutePath}",
                    "--continue=true",
                    "--auto-file-renaming=true",
                    "--allow-overwrite=false",
                    "--check-certificate=true"
                )
                val processBuilder = ProcessBuilder(command)
                    .redirectErrorStream(true)
                    .redirectOutput(processOutput)
                processBuilder.environment()["HOME"] = runtimeDir.absolutePath
                processBuilder.environment()["SSL_CERT_FILE"] = caBundle.absolutePath
                val androidCaDirectory = listOf(
                    "/apex/com.android.conscrypt/cacerts",
                    "/system/etc/security/cacerts"
                ).map(::File).firstOrNull { it.isDirectory }
                if (androidCaDirectory != null) {
                    processBuilder.environment()["SSL_CERT_DIR"] = androidCaDirectory.absolutePath
                }
                process = processBuilder.start()
            }
        }
        val client = RpcClient(rpcPort)
        var ready = false
        for (attempt in 0 until 35) {
            if (process?.isAlive != true) error("aria2 process stopped. See aria2 log.")
            if (runCatching { client.call("aria2.getVersion", JSONArray().put("token:$rpcSecret")) }.isSuccess) {
                ready = true
                break
            }
            delay(200)
        }
        check(ready) { "aria2 JSON-RPC did not become ready" }
        client
    }

    /**
     * Exports Android's active system trust store as a PEM bundle for the
     * separately packaged OpenSSL/aria2 runtime.
     */
    private fun prepareAndroidCaBundle(runtimeDir: File): File {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        val certificates = factory.trustManagers
            .filterIsInstance<X509TrustManager>()
            .flatMap { it.acceptedIssuers.asList() }
            .distinctBy { cert -> cert.subjectX500Principal.name + ":" + cert.serialNumber }

        check(certificates.isNotEmpty()) {
            "Android system trusted CA certificates are unavailable."
        }

        val bundle = File(runtimeDir, "android-system-ca-bundle.pem")
        bundle.bufferedWriter(Charsets.US_ASCII).use { writer ->
            certificates.forEach { certificate: X509Certificate ->
                val encoded = android.util.Base64.encodeToString(
                    certificate.encoded,
                    android.util.Base64.NO_WRAP
                )
                writer.append("-----BEGIN CERTIFICATE-----\n")
                encoded.chunked(64).forEach { line -> writer.append(line).append('\n') }
                writer.append("-----END CERTIFICATE-----\n")
            }
        }
        return bundle
    }

    private fun resolveExecutable(context: Context): File {
        val helperInfo = try {
            context.packageManager.getApplicationInfo(HELPER_PACKAGE, 0)
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            error("بسته مستقل aria2 نصب نیست. از بخش به‌روزرسانی موتور aria2 آن را نصب کنید.")
        }
        val nativeDir = File(helperInfo.nativeLibraryDir)
        val launcher = File(nativeDir, "libaria2c.so")
        check(launcher.isFile && launcher.length() > 1024L) {
            "فایل اجرایی aria2 در بسته کمکی پیدا نشد: ${launcher.absolutePath}"
        }
        val magic = launcher.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
        check(
            magic[0] == 0x7f.toByte() && magic[1] == 'E'.code.toByte() &&
                magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()
        ) {
            "فایل اجرایی بسته کمکی aria2 معتبر نیست."
        }
        check(launcher.canExecute()) { "مجوز اجرای موتور aria2 از بسته کمکی در دسترس نیست." }
        return launcher
    }

    private fun nameFromUrl(url: String): String {
        val raw = runCatching { Uri.parse(url).lastPathSegment }.getOrNull().orEmpty()
        return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: "download"
    }

    private inline fun update(id: Long, transform: (Aria2DownloadUi) -> Aria2DownloadUi) {
        mutableDownloads.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private class RpcClient(private val port: Int) {
        private val sequence = AtomicLong(0L)

        fun call(method: String, params: JSONArray): JSONObject {
            val connection = URL("http://127.0.0.1:$port/jsonrpc").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 2500
                connection.readTimeout = 5000
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                val payload = JSONObject()
                    .put("jsonrpc", "2.0")
                    .put("id", sequence.incrementAndGet().toString())
                    .put("method", method)
                    .put("params", params)
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val response = JSONObject(body)
                if (response.has("error")) {
                    val error = response.optJSONObject("error")
                    throw IllegalStateException(error?.optString("message") ?: "aria2 RPC error ($code)")
                }
                return response
            } finally {
                connection.disconnect()
            }
        }
    }
}
