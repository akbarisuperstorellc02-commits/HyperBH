package com.hyperstream.downloadmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperstream.downloadmanager.core.YtDlpRuntimeUpdater
import kotlinx.coroutines.launch

@Composable
fun YtDlpReleaseCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by YtDlpRuntimeUpdater.state.collectAsState()
    val updateAvailable = YtDlpRuntimeUpdater.isUpdateAvailable(state.latestVersion, state.currentVersion)

    LaunchedEffect(Unit) {
        YtDlpRuntimeUpdater.checkForUpdate(context.applicationContext)
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("به‌روزرسانی موتور yt-dlp", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "HyperBH نسخه پایدار رسمی را خودکار بررسی می‌کند. برای نصب نسخه تازه فقط دکمه دانلود و جایگزینی را بزنید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("نسخه فعال موتور: " + state.currentVersion, style = MaterialTheme.typography.bodyMedium)
            state.latestVersion?.let {
                Text("آخرین نسخه پایدار: " + it, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (updateAvailable) "نسخه جدید آماده دریافت است."
                    else "موتور شما به‌روز است.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (updateAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (state.checking) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator()
                    Text("در حال بررسی نسخه رسمی…")
                }
            }

            if (state.downloading) {
                LinearProgressIndicator(
                    progress = state.progress / 100f,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("دریافت و اعتبارسنجی موتور: " + state.progress.toInt() + "%")
            }

            state.error?.let {
                Text("خطا: " + it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Text(
                "فقط بسته Python موتور yt-dlp در فضای اختصاصی برنامه به‌روزرسانی می‌شود؛ فایل اجرایی لینوکس نصب نمی‌شود. فایل دانلودی با SHA-256 بررسی می‌شود و تا تأیید نسخه جدید، نسخه قبلی حفظ خواهد شد. موتور اصلی دانلود HyperBH جدا و بدون تغییر می‌ماند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { scope.launch { YtDlpRuntimeUpdater.checkForUpdate(context.applicationContext) } },
                    enabled = !state.checking && !state.downloading
                ) { Text("بررسی دوباره") }

                Button(
                    onClick = { scope.launch { YtDlpRuntimeUpdater.downloadAndReplace(context.applicationContext) } },
                    enabled = updateAvailable && !state.checking && !state.downloading
                ) {
                    Text(if (state.downloading) "در حال به‌روزرسانی…" else "دانلود و جایگزینی موتور")
                }
            }
        }
    }
}
