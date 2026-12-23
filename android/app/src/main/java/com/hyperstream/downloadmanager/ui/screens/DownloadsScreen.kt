package com.hyperstream.downloadmanager.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.hyperstream.downloadmanager.a2ui.A2uiSurfaceRenderer
import com.hyperstream.downloadmanager.a2ui.HyperStreamA2uiCatalog
import com.hyperstream.downloadmanager.browser.LinkParser
import com.hyperstream.downloadmanager.core.Aria2DownloadUi
import com.hyperstream.downloadmanager.core.Aria2EngineManager
import com.hyperstream.downloadmanager.core.DownloadItemUi
import com.hyperstream.downloadmanager.core.MdmUiState
import com.hyperstream.downloadmanager.core.YtDlpDownloadUi
import com.hyperstream.downloadmanager.core.YtDlpEngineManager
import com.hyperstream.downloadmanager.ui.components.SegmentMapBar
import com.hyperstream.downloadmanager.util.FileOpener

@Composable
fun DownloadsScreen(
    state: MdmUiState,
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    onAddDownload: (url: String, connections: Int, category: String, checksum: String?) -> Unit,
    onTogglePauseResume: (Long) -> Unit,
    onRetryDownload: (Long) -> Unit = {},
    onRefreshLink: (Long, String) -> Unit = { _, _ -> },
    onCancelDownload: (Long, Boolean) -> Unit = { _, _ -> },
    onInspectDownload: (DownloadItemUi) -> Unit,
    showSearchBar: Boolean = false,
    searchQuery: String = "",
    onSearchQueryChange: (String) -> Unit = {},
    onOpenNewDownloadSheet: (() -> Unit)? = null,
    selectedDownloadEngine: String = "native",
    onSelectDownloadEngine: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ytDlpDownloads by YtDlpEngineManager.downloads.collectAsState()
    val aria2Downloads by Aria2EngineManager.downloads.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    var showFallbackAddSheet by remember { mutableStateOf(false) }
    var itemPendingDelete by remember { mutableStateOf<DownloadItemUi?>(null) }
    var ytDlpItemPendingDelete by remember { mutableStateOf<YtDlpDownloadUi?>(null) }
    var aria2ItemPendingDelete by remember { mutableStateOf<Aria2DownloadUi?>(null) }
    var alsoDeleteAria2File by remember { mutableStateOf(true) }
    var alsoDeleteYtDlpFile by remember { mutableStateOf(true) }
    var alsoDeleteFromStorage by remember { mutableStateOf(true) }
    var batteryUnrestricted by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }
    var batteryPromptDismissed by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryUnrestricted = isBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // A2UI Hero Surface interactive state
    var heroCollapsed by remember { mutableStateOf(false) }
    var showConnectionMap by remember { mutableStateOf(false) }
    var peakSpeedBps by remember { mutableLongStateOf(0L) }
    val speedHistory = remember { mutableStateListOf<Long>() }

    LaunchedEffect(state.totalDownSpeedBps) {
        if (state.totalDownSpeedBps > peakSpeedBps) {
            peakSpeedBps = state.totalDownSpeedBps
        }
        speedHistory.add(state.totalDownSpeedBps)
        if (speedHistory.size > 24) {
            speedHistory.removeAt(0)
        }
    }

    if (showFallbackAddSheet) {
        NewDownloadSheet(
            defaultConnections = state.settings.maxConnections,
            defaultCategory = selectedCategory,
            onDismiss = { showFallbackAddSheet = false },
            onStartDownload = onAddDownload
        )
    }

    // Permanent Deletion Confirmation Dialog
    itemPendingDelete?.let { targetItem ->
        AlertDialog(
            onDismissRequest = { itemPendingDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(localize("Delete Download?"), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = localize("Are you sure you want to remove") + " \"${targetItem.name}\"?",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { alsoDeleteFromStorage = !alsoDeleteFromStorage }
                            .padding(vertical = 4.dp)
                    ) {
                        Checkbox(
                            checked = alsoDeleteFromStorage,
                            onCheckedChange = { alsoDeleteFromStorage = it }
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = localize("Permanently delete file from storage"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (alsoDeleteFromStorage) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val del = alsoDeleteFromStorage
                        itemPendingDelete = null
                        if (del) {
                            FileOpener.deletePhysicalFiles(targetItem)
                        }
                        onCancelDownload(targetItem.id, del)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(localize("Delete Permanently"))
                }
            },
            dismissButton = {
                TextButton(onClick = { itemPendingDelete = null }) {
                    Text(localize("Cancel"))
                }
            }
        )
    }

    ytDlpItemPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { ytDlpItemPendingDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(localize("Delete Download?"), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(localize("Remove this yt-dlp item from the download list?"))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { alsoDeleteYtDlpFile = !alsoDeleteYtDlpFile }
                    ) {
                        Checkbox(checked = alsoDeleteYtDlpFile, onCheckedChange = { alsoDeleteYtDlpFile = it })
                        Text(localize("Also delete downloaded file from storage"))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    YtDlpEngineManager.remove(target.id, alsoDeleteYtDlpFile)
                    ytDlpItemPendingDelete = null
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(localize("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { ytDlpItemPendingDelete = null }) { Text(localize("Cancel")) }
            }
        )
    }

    aria2ItemPendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { aria2ItemPendingDelete = null },
            icon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text(localize("Delete Download?"), fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(localize("Remove this aria2 item from the download list?"))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable { alsoDeleteAria2File = !alsoDeleteAria2File }
                    ) {
                        Checkbox(checked = alsoDeleteAria2File, onCheckedChange = { alsoDeleteAria2File = it })
                        Text(localize("Also delete downloaded file from storage"))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    Aria2EngineManager.removeFromList(target.id, alsoDeleteAria2File)
                    aria2ItemPendingDelete = null
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(localize("Delete"))
                }
            },
            dismissButton = {
                TextButton(onClick = { aria2ItemPendingDelete = null }) { Text(localize("Cancel")) }
            }
        )
    }

    val activeDownloads = remember(state.downloads) {
        state.downloads.filter { it.status == "Downloading" || it.status == "Probing" }
    }
    val completedDownloads = remember(state.downloads) {
        state.downloads.filter { it.status == "Completed" }
    }
    val queuedOrPausedDownloads = remember(state.downloads) {
        state.downloads.filter { it.status == "Paused" || it.status == "Queued" || it.status == "Failed" }
    }

    val filteredDownloads = remember(state.downloads, selectedCategory, searchQuery) {
        val byCat = when (selectedCategory) {
            "All" -> state.downloads
            "Downloading" -> state.downloads.filter { it.status == "Downloading" || it.status == "Probing" }
            "Completed", "Finished" -> state.downloads.filter { it.status == "Completed" }
            "Queued", "Unfinished" -> state.downloads.filter { it.status != "Completed" }
            else -> state.downloads.filter { it.category.equals(selectedCategory, ignoreCase = true) }
        }
        val q = searchQuery.trim()
        if (q.isEmpty()) byCat
        else byCat.filter { it.name.contains(q, ignoreCase = true) || it.url.contains(q, ignoreCase = true) }
    }

    val heroSurface = remember(
        state.totalDownSpeedBps,
        peakSpeedBps,
        activeDownloads.size,
        queuedOrPausedDownloads.size,
        completedDownloads.size,
        state.activeThreadsTotal,
        heroCollapsed,
        showConnectionMap,
        speedHistory.size
    ) {
        HyperStreamA2uiCatalog.buildDownloadsHeroSurface(
            speedBps = state.totalDownSpeedBps,
            peakBps = peakSpeedBps,
            activeCount = activeDownloads.size,
            queuedCount = queuedOrPausedDownloads.size,
            doneCount = completedDownloads.size,
            activeThreads = state.activeThreadsTotal,
            collapsed = heroCollapsed,
            showConnectionMap = showConnectionMap,
            speedHistory = speedHistory.toList()
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Optional inline search bar (toggled from top bar search icon)
        AnimatedVisibility(visible = showSearchBar) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text(localize("Search downloads by name or URL...")) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }

        // Independent engine selector for the next download. The native engine remains available.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(
                text = when (state.settings.localeCode) {
                    "fa-AF", "fa" -> "موتور دانلود برای دانلود جدید"
                    "ps" -> "د نوي ډاونلوډ لپاره انجن"
                    "ar" -> "محرك التنزيل للتحميل الجديد"
                    else -> "Engine for new download"
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "native" to when (state.settings.localeCode) {
                        "fa-AF", "fa" -> "موتور اصلی HyperBH"
                        "ps" -> "اصلي HyperBH انجن"
                        "ar" -> "محرك HyperBH الأساسي"
                        else -> "HyperBH engine"
                    },
                    "ytdlp" to "yt-dlp",
                    "aria2" to "aria2"
                ).forEach { (engine, label) ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (selectedDownloadEngine == engine) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surface,
                        border = if (selectedDownloadEngine == engine) null
                            else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.clickable { onSelectDownloadEngine(engine) }
                    ) {
                        Text(
                            text = label,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                            color = if (selectedDownloadEngine == engine) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selectedDownloadEngine == engine) FontWeight.Bold
                                else FontWeight.Medium,
                            fontSize = 12.sp
                        )
                    }
                }
            }
            Text(
                text = when (state.settings.localeCode) {
                    "fa-AF", "fa" -> when (selectedDownloadEngine) {
                        "ytdlp" -> "دانلود بعدی با yt-dlp در صف جداگانه انجام می‌شود؛ موتور اصلی تغییر نمی‌کند."
                        "aria2" -> "دانلود بعدی با aria2 در صف مستقل انجام می‌شود؛ دو موتور دیگر تغییر نمی‌کنند."
                        else -> "دانلود بعدی با موتور اصلی HyperBH انجام می‌شود."
                    }
                    "ps" -> when (selectedDownloadEngine) {
                        "ytdlp" -> "راتلونکی ډاونلوډ د yt-dlp په جلا کتار کې کېږي؛ اصلي انجن نه بدلېږي."
                        "aria2" -> "راتلونکی ډاونلوډ د aria2 په خپلواک کتار کې کېږي؛ نور انجنونه نه بدلېږي."
                        else -> "راتلونکی ډاونلوډ د HyperBH له اصلي انجن سره کېږي."
                    }
                    "ar" -> when (selectedDownloadEngine) {
                        "ytdlp" -> "سيتم التنزيل التالي عبر yt-dlp في قائمة منفصلة؛ لن يتغير المحرك الأساسي."
                        "aria2" -> "سيتم التنزيل التالي عبر aria2 في قائمة مستقلة؛ لن تتغير المحركات الأخرى."
                        else -> "سيتم التنزيل التالي عبر محرك HyperBH الأساسي."
                    }
                    else -> when (selectedDownloadEngine) {
                        "ytdlp" -> "The next download uses the separate yt-dlp queue. The main engine is unchanged."
                        "aria2" -> "The next download uses the independent aria2 queue. The other engines remain unchanged."
                        else -> "The next download uses the original HyperBH engine."
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // PDM Speedometer Hero Card rendered via A2UI Surface Renderer
        A2uiSurfaceRenderer(
            surface = heroSurface,
            onAction = { action ->
                when (action.name) {
                    "toggle_collapse" -> heroCollapsed = !heroCollapsed
                    "toggle_dial_mode" -> showConnectionMap = !showConnectionMap
                    "pause_all" -> activeDownloads.forEach { onTogglePauseResume(it.id) }
                    "resume_all" -> state.downloads
                        .filter { it.status == "Paused" || it.status == "Queued" }
                        .forEach { onTogglePauseResume(it.id) }
                }
            }
        )

        // Issue #5: Prompt users to disable battery optimization for reliable background downloads
        AnimatedVisibility(visible = !batteryUnrestricted && !batteryPromptDismissed) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFF59E0B).copy(alpha = 0.16f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.55f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(20.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localize("Allow unrestricted background downloads"),
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = localize("Disable battery optimization so downloads don't pause when the screen turns off."),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { requestIgnoreBatteryOptimizations(context) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF59E0B)),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(localize("Disable"), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    IconButton(
                        onClick = { batteryPromptDismissed = true },
                        modifier = Modifier.size(24.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // PDM-style Filter Pills with live counts
        val filterPills = remember(state.downloads.size, activeDownloads.size, completedDownloads.size, queuedOrPausedDownloads.size) {
            listOf(
                "All" to state.downloads.size,
                "Downloading" to activeDownloads.size,
                "Completed" to completedDownloads.size,
                "Queued" to queuedOrPausedDownloads.size,
                "Video" to state.downloads.count { it.category.equals("Video", ignoreCase = true) },
                "Music" to state.downloads.count { it.category.equals("Music", ignoreCase = true) },
                "Compressed" to state.downloads.count { it.category.equals("Compressed", ignoreCase = true) },
                "Documents" to state.downloads.count { it.category.equals("Documents", ignoreCase = true) },
                "Programs" to state.downloads.count { it.category.equals("Programs", ignoreCase = true) }
            )
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filterPills) { (label, count) ->
                val selected = selectedCategory == label
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = if (selected) 2.dp else 0.dp,
                    modifier = Modifier.clickable { onSelectCategory(label) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = localize(label),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        if (count > 0 || label == "All") {
                            Text(
                                text = count.toString(),
                                color = if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Download List
        if (filteredDownloads.isEmpty() && ytDlpDownloads.isEmpty() && aria2Downloads.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = localize("No downloads yet"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = localize("Tap '+' at the top or share a link from YouTube, TikTok, or your browser."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { onOpenNewDownloadSheet?.invoke() ?: run { showFallbackAddSheet = true } },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(localize("New download"))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (aria2Downloads.isNotEmpty()) {
                    item {
                        Text(
                            text = "aria2 engine",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(aria2Downloads, key = { "aria2-${it.id}" }) { ariaItem ->
                        Aria2DownloadItemCard(
                            item = ariaItem,
                            onDelete = { aria2ItemPendingDelete = ariaItem }
                        )
                    }
                }

                if (ytDlpDownloads.isNotEmpty()) {
                    item {
                        Text(
                            text = "yt-dlp engine",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(ytDlpDownloads, key = { "yt-dlp-${it.id}" }) { ytItem ->
                        YtDlpDownloadItemCard(
                            item = ytItem,
                            onDelete = { ytDlpItemPendingDelete = ytItem }
                        )
                    }
                }

                items(filteredDownloads, key = { it.id }) { item ->
                    PdmDownloadItemCard(
                        item = item,
                        onTogglePauseResume = { onTogglePauseResume(item.id) },
                        onRetry = { onRetryDownload(item.id) },
                        onDelete = { itemPendingDelete = item },
                        onInspect = { onInspectDownload(item) },
                        onOpenFile = { FileOpener.openFile(context, item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun Aria2DownloadItemCard(item: Aria2DownloadUi, onDelete: () -> Unit) {
    val terminal = item.status in setOf("Completed", "Failed", "Cancelled")
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("aria2", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.status, style = MaterialTheme.typography.labelMedium)
                    if (terminal) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove aria2 download")
                        }
                    } else {
                        if (item.gid.isNotBlank()) {
                            IconButton(onClick = { Aria2EngineManager.togglePauseResume(item.id) }) {
                                Icon(
                                    imageVector = if (item.status == "Paused") Icons.Default.PlayArrow else Icons.Default.Pause,
                                    contentDescription = if (item.status == "Paused") "Resume aria2" else "Pause aria2"
                                )
                            }
                        }
                        IconButton(onClick = { Aria2EngineManager.cancel(item.id) }) {
                            Icon(Icons.Default.Close, contentDescription = "Stop aria2")
                        }
                    }
                }
            }
            Text(item.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { item.progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    "${(item.progress * 100).toInt()}% • ${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (item.status == "Downloading") {
                Text(formatSpeed(item.speedBytesPerSecond), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            item.errorMessage?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 3)
            }
        }
    }
}

@Composable
private fun YtDlpDownloadItemCard(item: YtDlpDownloadUi, onDelete: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("yt-dlp", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.status, style = MaterialTheme.typography.labelMedium)
                    if (item.status in setOf("Completed", "Failed", "Cancelled")) {
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove yt-dlp download")
                        }
                    }
                    if (item.status !in setOf("Completed", "Failed", "Cancelled", "Stopping")) {
                        IconButton(onClick = {
                            if (item.status == "Paused") YtDlpEngineManager.resume(item.id)
                            else YtDlpEngineManager.pause(item.id)
                        }) {
                            Icon(
                                imageVector = if (item.status == "Paused") Icons.Default.PlayArrow else Icons.Default.Pause,
                                contentDescription = if (item.status == "Paused") "Resume yt-dlp" else "Pause yt-dlp"
                            )
                        }
                        IconButton(onClick = { YtDlpEngineManager.cancel(item.id) }) {
                            Icon(Icons.Default.Close, contentDescription = "Stop yt-dlp")
                        }
                    }
                }
            }
            Text(
                item.url,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (item.status == "Downloading" || item.status == "Completed") {
                LinearProgressIndicator(
                    progress = { item.progress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "${item.progress.toInt()}%${if (item.speedBytesPerSecond > 0L) " • ${"%.2f".format(item.speedBytesPerSecond / 1_048_576.0)} MB/s" else " • Speed calculating"} • ETA ${item.etaSeconds ?: 0}s" + (if (item.totalFragments > 0) " • Fragment ${item.currentFragmentIndex}/${item.totalFragments} • Up to ${item.fragmentConcurrency} concurrent" else " • No HLS/DASH fragments reported"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            item.errorMessage?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Saved to: ${item.outputDirectory}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "Separate yt-dlp queue • pause takes effect at the next transfer checkpoint.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PdmDownloadItemCard(
    item: DownloadItemUi,
    onTogglePauseResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onInspect: () -> Unit,
    onOpenFile: () -> Unit
) {
    val ext = remember(item.name) {
        item.name.substringAfterLast('.', "").uppercase().take(4).ifBlank { "FILE" }
    }
    val badgeColor = when (ext) {
        "MP4", "MKV", "WEBM", "MOV" -> Color(0xFF8B5CF6)
        "MP3", "FLAC", "AAC", "WAV" -> Color(0xFFEC4899)
        "ISO", "ZIP", "RAR", "7Z", "GZ" -> Color(0xFF3355FF)
        "APK", "EXE", "DEB" -> Color(0xFF10B981)
        "PDF", "DOC", "EPUB" -> Color(0xFFF59E0B)
        else -> MaterialTheme.colorScheme.primary
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Left File-Type Squircle Badge (PDM style)
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(badgeColor.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = ext,
                            color = badgeColor,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 12.sp
                        )
                        val platform = LinkParser.detectPlatformName(item.url)
                        if (platform != "Direct") {
                            Text(
                                text = platform.take(4).uppercase(),
                                color = badgeColor.copy(alpha = 0.75f),
                                fontWeight = FontWeight.Bold,
                                fontSize = 8.sp
                            )
                        }
                    }
                }

                // Middle Filename + Speed Pill + Progress Info
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (item.status == "Downloading" && item.speedBps > 0) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Bolt,
                                        contentDescription = null,
                                        tint = Color(0xFFF59E0B),
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = formatSpeed(item.speedBps),
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = when (item.status) {
                                    "Completed" -> Color(0xFF10B981).copy(alpha = 0.14f)
                                    "Failed" -> MaterialTheme.colorScheme.errorContainer
                                    else -> MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Text(
                                    text = item.status,
                                    color = when (item.status) {
                                        "Completed" -> Color(0xFF10B981)
                                        "Failed" -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }

                        val pct = (item.progressFraction * 100).toInt()
                        val dlStr = formatBytes(item.downloadedBytes)
                        val totalStr = if (item.totalBytes > 0) formatBytes(item.totalBytes) else "—"
                        val threadStr = "${item.activeConnections}/${item.maxConnections}T"
                        val etaStr = item.etaSeconds?.takeIf { item.status == "Downloading" && it > 0 }?.let { " • ${formatEta(it)}" } ?: ""
                        Text(
                            text = if (item.status == "Completed") {
                                "$totalStr • ${item.maxConnections}T"
                            } else {
                                "$pct% ($dlStr / $totalStr) • $threadStr$etaStr"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Circular Progress Ring Action Button (PDM signature)
                if (item.status == "Completed") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(42.dp).clickable(onClick = onOpenFile)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open File",
                                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(onClick = onDelete) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove download",
                                tint = MaterialTheme.colorScheme.error)
                        }
                    }
                } else {
                    CircularProgressActionButton(
                        progress = item.progressFraction,
                        isActive = item.status == "Downloading" || item.status == "Probing",
                        isFailed = item.status == "Failed",
                        onClick = if (item.status == "Failed") onRetry else onTogglePauseResume
                    )
                }
            }

            if (item.status in setOf("Failed", "Cancelled", "Canceled")) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(localize("Remove from list"))
                    }
                }
            }

            // PC Download Manager style live thread segment map right on the card (no extra tap needed!)
            if (item.status != "Completed" && (item.status == "Downloading" || item.segments.isNotEmpty())) {
                SegmentMapBar(
                    segments = item.segments,
                    maxConnections = item.maxConnections,
                    activeConnections = item.activeConnections
                )
            }

            // Error display if failed (with tap-to-refresh hint)
            if (item.status == "Failed" && item.errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(14.dp))
                        Text(
                            text = "${item.errorMessage} • ${localize("Tap card to Refresh Link")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CircularProgressActionButton(
    progress: Float,
    isActive: Boolean,
    isFailed: Boolean,
    onClick: () -> Unit
) {
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val activeColor = if (isFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val stroke = 3.dp.toPx()
            drawArc(
                color = trackColor,
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = activeColor,
                startAngle = -90f,
                sweepAngle = 360f * progress.coerceIn(0f, 1f),
                useCenter = false,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
        Icon(
            imageVector = when {
                isFailed -> Icons.Default.Refresh
                isActive -> Icons.Default.Pause
                else -> Icons.Default.PlayArrow
            },
            contentDescription = null,
            tint = activeColor,
            modifier = Modifier.size(18.dp)
        )
    }
}

fun countryFlagEmoji(code: String?): String {
    if (code == null || code.length != 2) return "🌐"
    val first = Character.codePointAt(code.uppercase(), 0) - 0x41 + 0x1F1E6
    val second = Character.codePointAt(code.uppercase(), 1) - 0x41 + 0x1F1E6
    return String(Character.toChars(first)) + String(Character.toChars(second))
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format("%.2f GB", bytes / gb)
        bytes >= mb -> String.format("%.1f MB", bytes / mb)
        bytes >= kb -> String.format("%.1f KB", bytes / kb)
        else -> "$bytes B"
    }
}

fun formatSpeed(bps: Long): String {
    if (bps <= 0L) return "0 B/s"
    return "${formatBytes(bps)}/s"
}

fun formatEta(seconds: Long): String {
    if (seconds <= 0L) return "0s"
    val m = seconds / 60
    val s = seconds % 60
    return if (m > 0) "${m}m ${s}s" else "${s}s"
}
