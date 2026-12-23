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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.onDispose
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hyperstream.downloadmanager.core.Aria2PackageUpdater
import kotlinx.coroutines.launch

@Composable
fun Aria2PackageReleaseCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by Aria2PackageUpdater.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val updateAvailable = Aria2PackageUpdater.isUpdateAvailable(state.latestVersion, state.currentVersion)

    LaunchedEffect(Unit) {
        Aria2PackageUpdater.checkForUpdate(context.applicationContext)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { Aria2PackageUpdater.checkForUpdate(context.applicationContext) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("به‌روزرسانی موتور aria2", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "HyperBH نسخه پایدار ARM64 موتور aria2 را خودکار بررسی می‌کند. برای نصب یا به‌روزرسانی، دکمه زیر را بزنید.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text("نسخه نصب‌شده: " + state.currentVersion, style = MaterialTheme.typography.bodyMedium)
            state.latestVersion?.let { version ->
                Text("آخرین نسخه پایدار: " + version, style = MaterialTheme.typography.bodyMedium)
                Text(
                    if (updateAvailable) "نسخه جدید آماده دریافت است."
                    else "موتور aria2 به‌روز است.",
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
                Text("دریافت و اعتبارسنجی بسته aria2: " + state.progress.toInt() + "%")
            }

            state.error?.let { message ->
                Text(
                    message,
                    color = if (message.startsWith("فایل معتبر است")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall
                )
            }

            Text(
                "موتور aria2 در یک بسته کمکی مستقل نصب می‌شود تا محدودیت اجرای فایل‌های اجرایی اندروید رعایت شود. فایل با SHA-256 و شناسه بسته بررسی می‌شود؛ نصب نهایی فقط با تأیید اندروید انجام می‌شود. موتور اصلی HyperBH و موتور yt-dlp تغییر نمی‌کنند.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { scope.launch { Aria2PackageUpdater.checkForUpdate(context.applicationContext) } },
                    enabled = !state.checking && !state.downloading
                ) { Text("بررسی دوباره") }

                Button(
                    onClick = { scope.launch { Aria2PackageUpdater.downloadAndInstall(context.applicationContext) } },
                    enabled = updateAvailable && !state.checking && !state.downloading
                ) {
                    Text(
                        when {
                            state.downloading -> "در حال دریافت…"
                            state.currentVersion == "نصب نشده" -> "دانلود و نصب aria2"
                            else -> "دانلود و به‌روزرسانی aria2"
                        }
                    )
                }
            }
        }
    }
}
