package com.hyperstream.downloadmanager.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperstream.downloadmanager.core.YtDlpEngineManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val YTDLP_RELEASES_API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
private const val YTDLP_RELEASES_PAGE = "https://github.com/yt-dlp/yt-dlp/releases/latest"

/**
 * Release monitor only. Official yt-dlp Linux ARM64 artifacts target glibc Linux,
 * not Android's Bionic runtime; never install those artifacts as Android executables.
 */
@Composable
fun YtDlpReleaseCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var latestVersion by remember { mutableStateOf<String?>(null) }
    var releaseUrl by remember { mutableStateOf(YTDLP_RELEASES_PAGE) }
    var checking by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val updateAvailable = latestVersion?.removePrefix("v")?.let { it != YtDlpEngineManager.BUNDLED_YTDLP_VERSION } == true

    suspend fun checkRelease() {
        checking = true
        errorMessage = null
        try {
            val result = withContext(Dispatchers.IO) {
                val connection = (URL(YTDLP_RELEASES_API).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10000
                    readTimeout = 10000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "HyperBH-Android")
                }
                try {
                    if (connection.responseCode !in 200..299) {
                        throw IllegalStateException("GitHub returned HTTP ${connection.responseCode}")
                    }
                    val body = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(body)
                    val tag = json.optString("tag_name").trim()
                    if (tag.isBlank()) throw IllegalStateException("Release version is missing")
                    tag to json.optString("html_url", YTDLP_RELEASES_PAGE).ifBlank { YTDLP_RELEASES_PAGE }
                } finally {
                    connection.disconnect()
                }
            }
            latestVersion = result.first
            releaseUrl = result.second
        } catch (t: Throwable) {
            errorMessage = t.message ?: "Could not check yt-dlp releases"
        } finally {
            checking = false
        }
    }

    LaunchedEffect(Unit) { checkRelease() }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("yt-dlp • Release Monitor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "آخرین نسخه رسمی را بررسی می‌کند و هنگام انتشار نسخه تازه به شما اطلاع می‌دهد.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "موتور مستقل اندروید: در بسته برنامه ادغام شده؛ راه‌اندازی هنگام نخستین دانلود",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (checking) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text("در حال بررسی نسخه رسمی…")
                }
            } else if (latestVersion != null) {
                Text("نسخه همراه برنامه: ${YtDlpEngineManager.BUNDLED_YTDLP_VERSION}", style = MaterialTheme.typography.bodyMedium)
                Text("آخرین نسخه رسمی: $latestVersion", style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (updateAvailable) "نسخه جدید شناسایی شد؛ برای دریافت نسخه جدید موتور، بروزرسانی HyperBH لازم است."
                    else "موتور همراه برنامه با آخرین نسخه رسمی شناسایی‌شده مطابقت دارد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (updateAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            errorMessage?.let {
                Text("بررسی ناموفق بود: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "نکته سازگاری: فایل رسمی Linux ARM64 برای glibc ساخته می‌شود و مستقیماً روی Android/Bionic قابل اجرا نیست. HyperBH آن فایل لینوکسی را نصب نمی‌کند. موتور اندرویدی جداگانه بسته‌بندی شده و بروزرسانی آن از مسیر نسخه جدید برنامه انجام می‌شود.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { scope.launch { checkRelease() } },
                    enabled = !checking
                ) { Text("بررسی دوباره") }
                Button(
                    onClick = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releaseUrl)))
                        }
                    },
                    enabled = latestVersion != null
                ) { Text("مشاهده نسخه رسمی") }
            }
        }
    }
}
