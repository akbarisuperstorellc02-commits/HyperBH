package com.hyperstream.downloadmanager.ui.components

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.DocumentsContract
import androidx.compose.material3.Checkbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import java.io.File

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hyperstream.downloadmanager.core.MdmRepository
import com.hyperstream.downloadmanager.core.DownloadItemUi
import com.hyperstream.downloadmanager.core.ProbeResultUi
import com.hyperstream.downloadmanager.core.ProbedStreamUi
import com.hyperstream.downloadmanager.browser.LinkParser
import com.hyperstream.downloadmanager.browser.LinkKind
import com.hyperstream.downloadmanager.ui.screens.formatBytes
import com.hyperstream.downloadmanager.ui.screens.localize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartFormatPickerSheet(
    url: String,
    repository: MdmRepository,
    onDismiss: () -> Unit,
    onDownloadSelected: (streamUrl: String, fileName: String, category: String, connections: Int, destinationDir: String?) -> Unit,
    existingDownloads: List<DownloadItemUi> = emptyList(),
    existingYtDlpUrls: List<String> = emptyList(),
    onShowExistingDownload: (() -> Unit)? = null,
    onStartYtDlpDownload: ((url: String, category: String, destinationDir: String?) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    var probeResult by remember { mutableStateOf<ProbeResultUi?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) } // 0: Video, 1: Audio / MP3
    var selectedStream by remember { mutableStateOf<ProbedStreamUi?>(null) }
    var selectedConnections by remember { mutableIntStateOf(32) }
    var userOverrodeConnections by remember { mutableStateOf(false) }
    var autoThreadReason by remember { mutableStateOf("Analyzing stream for optimal thread count...") }
    val context = LocalContext.current
    val folderPrefs = remember(context) { context.getSharedPreferences("hyperbh_download_preferences", android.content.Context.MODE_PRIVATE) }
    var rememberFolder by remember { mutableStateOf(folderPrefs.getBoolean("remember_custom_folder", false)) }
    var selectedDestination by remember(url) { mutableStateOf(if (rememberFolder) folderPrefs.getString("custom_folder_path", null) else null) }
    var duplicateDownload by remember { mutableStateOf<DownloadItemUi?>(null) }
    var duplicateDownloadName by remember { mutableStateOf<String?>(null) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) runCatching {
            val documentId = DocumentsContract.getTreeDocumentId(uri)
            val parts = documentId.split(":", limit = 2)
            require(parts.firstOrNull().equals("primary", ignoreCase = true)) { "Choose a folder in internal shared storage." }
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            val relative = parts.getOrNull(1).orEmpty().trim('/')
            selectedDestination = if (relative.isBlank()) "/storage/emulated/0" else "/storage/emulated/0/" + relative
            if (rememberFolder) folderPrefs.edit().putString("custom_folder_path", selectedDestination).apply()
        }.onFailure { Toast.makeText(context, it.message ?: "Could not use this folder", Toast.LENGTH_LONG).show() }
    }

    LaunchedEffect(selectedStream, probeResult?.platform) {
        val s = selectedStream ?: return@LaunchedEffect
        if (!userOverrodeConnections) {
            val (recommended, reason) = analyzeRecommendedThreads(
                stream = s,
                platform = probeResult?.platform ?: "Media"
            )
            selectedConnections = recommended
            autoThreadReason = reason
        }
    }

    fun runProbe() {
        isLoading = true
        errorMessage = null
        coroutineScope.launch {
            try {
                val res = repository.probeVideo(url)
                probeResult = res
                if (res.ok && res.streams.isNotEmpty()) {
                    selectedStream = res.streams.firstOrNull { it.formatKind == "video" }
                        ?: res.streams.first()
                } else {
                    errorMessage = res.error ?: "Failed to extract streams for this link"
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Failed to probe URL"
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(url) {
        runProbe()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header: Title & Close Button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val platformName = probeResult?.platform ?: "Media"
                    val platformColor = when (platformName.lowercase()) {
                        "youtube" -> Color(0xFFFF0000)
                        "tiktok" -> Color(0xFF00F2FE)
                        "instagram" -> Color(0xFFE1306C)
                        "facebook" -> Color(0xFF1877F2)
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(platformColor)
                    )
                    Text(
                        text = "$platformName ${localize("Grabber")}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val hasNoWatermark = probeResult?.watermarkFree == true || probeResult?.streams?.any { it.watermarkFree } == true
                    if (hasNoWatermark) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0xFF00E676).copy(alpha = 0.15f),
                            modifier = Modifier.padding(start = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    Icons.Default.Verified,
                                    contentDescription = null,
                                    tint = Color(0xFF00E676),
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = localize("No Watermark"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF00E676),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Close, contentDescription = localize("Close"))
                }
            }

            if (isLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(36.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = localize("Analyzing link and resolving available streams..."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (errorMessage != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = localize("Extraction Error"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = errorMessage ?: "Unknown error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { runProbe() },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(localize("Retry"))
                            }
                            if (onStartYtDlpDownload != null &&
                                LinkParser.extractDownloadableTarget(url)?.kind == LinkKind.VIDEO_STREAM_PAGE
                            ) {
                                Button(
                                    onClick = {
                                        onStartYtDlpDownload(url, "Video", selectedDestination)
                                        onDismiss()
                                    }
                                ) {
                                    Text("Download with yt-dlp")
                                }
                            }
                        }
                    }
                }
            } else {
                val res = probeResult
                if (res != null) {
                    // Video Title & Author
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = res.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = res.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Format Kind Tabs (Video vs Audio / MP3)
                    val videoStreams = res.streams.filter { it.formatKind == "video" }
                    val audioStreams = res.streams.filter { it.formatKind == "mp3" || it.category == "Music" }

                    TabRow(
                        selectedTabIndex = selectedTab,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp))
                    ) {
                        Tab(
                            selected = selectedTab == 0,
                            onClick = {
                                selectedTab = 0
                                userOverrodeConnections = false
                                selectedStream = videoStreams.firstOrNull() ?: res.streams.firstOrNull()
                            },
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(localize("Video") + " (${videoStreams.size})")
                                }
                            }
                        )
                        Tab(
                            selected = selectedTab == 1,
                            onClick = {
                                selectedTab = 1
                                userOverrodeConnections = false
                                selectedStream = audioStreams.firstOrNull() ?: res.streams.firstOrNull()
                            },
                            text = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Audiotrack, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Text(localize("Audio / MP3") + " (${audioStreams.size})")
                                }
                            }
                        )
                    }

                    // Stream List with clean borders, resolution, codec details, watermark pill & file size badge
                    val activeStreams = if (selectedTab == 0) videoStreams else audioStreams
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(activeStreams) { stream ->
                            val isSelected = selectedStream?.url == stream.url && selectedStream?.label == stream.label
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        userOverrodeConnections = false
                                        selectedStream = stream
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        val displayLabel = when {
                                            stream.label.contains("AV1", ignoreCase = true) || stream.label.contains("H.264", ignoreCase = true) || stream.label.contains("Fast", ignoreCase = true) -> stream.label
                                            stream.label.startsWith("2160p", ignoreCase = true) || stream.label.startsWith("1440p", ignoreCase = true) -> "${stream.label} (AV1 HDR)"
                                            stream.label.startsWith("1080p", ignoreCase = true) -> "${stream.label} (H.264)"
                                            stream.label.startsWith("360p", ignoreCase = true) -> "${stream.label} (Video + Audio - Fast)"
                                            else -> stream.label
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = displayLabel,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                            )
                                            if (stream.watermarkFree && stream.formatKind == "video") {
                                                Surface(
                                                    shape = RoundedCornerShape(4.dp),
                                                    color = Color(0xFF00E676).copy(alpha = 0.15f)
                                                ) {
                                                    Text(
                                                        text = "No Watermark",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color(0xFF00E676),
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                    )
                                                }
                                            }
                                        }
                                        val sizeStr = if (stream.sizeBytes > 0) formatBytes(stream.sizeBytes) else "Dynamic Stream"
                                        val detailText = if (stream.formatKind == "mp3" && stream.bitrateKbps > 0) {
                                            "${stream.ext.uppercase()} • ${stream.bitrateKbps} kbps • $sizeStr"
                                        } else {
                                            "${stream.ext.uppercase()} • $sizeStr"
                                        }
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(top = 2.dp)
                                        ) {
                                            Text(
                                                text = detailText,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Engine Acceleration selector row with auto-analyzed recommendation + connection pills: [16T], [32T], [64T], [128T]
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Text(localize("Engine Acceleration:"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(16, 32, 64, 128).forEach { conns ->
                                    val active = selectedConnections == conns
                                    FilterChip(
                                        selected = active,
                                        onClick = {
                                            selectedConnections = conns
                                            userOverrodeConnections = true
                                            autoThreadReason = "Manual selection (${conns}T)"
                                        },
                                        label = { Text("${conns}T", fontWeight = if (active) FontWeight.Bold else FontWeight.Normal) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                                        ),
                                        border = BorderStroke(
                                            width = if (active) 1.5.dp else 1.dp,
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                                        )
                                    )
                                }
                            }
                        }
                        Text(
                            text = autoThreadReason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth().clickable { folderPicker.launch(null) }) {
                        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Save to", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(selectedDestination ?: "Default download folder", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Choose folder", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = rememberFolder, onCheckedChange = { enabled ->
                            rememberFolder = enabled
                            folderPrefs.edit().putBoolean("remember_custom_folder", enabled).apply()
                            if (enabled && selectedDestination != null) folderPrefs.edit().putString("custom_folder_path", selectedDestination).apply()
                            if (!enabled) folderPrefs.edit().remove("custom_folder_path").apply()
                        })
                        Text("Remember this folder for future downloads", style = MaterialTheme.typography.bodySmall)
                    }
                    // Primary Action Button: Download icon + Start Download (<format> • <N> Threads)
                    Button(
                        onClick = {
                            val target = selectedStream ?: activeStreams.firstOrNull()
                            if (target != null) {
                                val duplicate = existingDownloads.firstOrNull { item ->
                                    item.url.trim().trimEnd('/').equals(target.url.trim().trimEnd('/'), ignoreCase = true) ||
                                        (item.name.equals(target.fileName, ignoreCase = true) && item.category.equals(target.category, ignoreCase = true))
                                }
                                val ytDuplicate = existingYtDlpUrls.any { it.trim().trimEnd('/').equals(target.url.trim().trimEnd('/'), ignoreCase = true) }
                                if (duplicate != null || ytDuplicate) {
                                    duplicateDownload = duplicate
                                    duplicateDownloadName = duplicate?.name ?: "yt-dlp queue item"
                                } else {
                                    onDownloadSelected(target.url, target.fileName, target.category, selectedConnections, selectedDestination)
                                    onDismiss()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        val optText = when {
                            !selectedStream?.quality.isNullOrBlank() -> selectedStream?.quality
                            selectedStream?.label?.contains("360p", ignoreCase = true) == true -> "360p"
                            selectedStream?.label?.contains("720p", ignoreCase = true) == true -> "720p"
                            selectedStream?.label?.contains("1080p", ignoreCase = true) == true -> "1080p"
                            selectedStream?.label?.contains("1440p", ignoreCase = true) == true -> "1440p"
                            selectedStream?.label?.contains("2160p", ignoreCase = true) == true -> "2160p"
                            selectedStream?.formatKind == "mp3" -> "MP3"
                            else -> selectedStream?.ext?.uppercase() ?: "MP4"
                        }
                        Text(localize("Start Download") + " ($optText • ${selectedConnections} ${localize("Threads")})", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        if (duplicateDownloadName != null) {
            AlertDialog(
                onDismissRequest = { duplicateDownload = null; duplicateDownloadName = null },
                title = { Text("Duplicate download detected") },
                text = { Text("This link is already in your download list as: " + duplicateDownloadName + ". Choose what to do next.") },
                confirmButton = { TextButton(onClick = {
                    val target = selectedStream
                    if (target != null) onDownloadSelected(target.url, target.fileName, target.category, selectedConnections, selectedDestination)
                    duplicateDownload = null
                    duplicateDownloadName = null
                    onDismiss()
                }) { Text("Download again") } },
                dismissButton = {
                    Column {
                        TextButton(onClick = {
                            val target = selectedStream
                            if (target != null) {
                                val original = target.fileName
                                val dot = original.lastIndexOf('.')
                                val renamed = if (dot > 0) original.substring(0, dot) + " (2)" + original.substring(dot) else original + " (2)"
                                onDownloadSelected(target.url, renamed, target.category, selectedConnections, selectedDestination)
                            }
                            duplicateDownload = null
                            duplicateDownloadName = null
                            onDismiss()
                        }) { Text("Save with a new name") }
                        TextButton(onClick = { duplicateDownload = null; duplicateDownloadName = null }) { Text("Cancel new download") }
                        TextButton(onClick = { duplicateDownload = null; duplicateDownloadName = null; onShowExistingDownload?.invoke(); onDismiss() }) { Text("Show existing") }
                    }
                }
            )
        }
    }
}

internal fun analyzeRecommendedThreads(
    stream: ProbedStreamUi,
    platform: String
): Pair<Int, String> {
    val mb = 1024L * 1024L
    val sz = stream.sizeBytes
    val q = (stream.quality + " " + stream.label).lowercase()
    val kind = stream.formatKind.lowercase()

    if (kind == "audio" || kind == "mp3" || (sz in 1..(15L * mb))) {
        return 16 to "Auto-analyzed: 16T selected (Compact stream / audio)"
    }
    if (sz >= 250L * mb || q.contains("2160p") || q.contains("4k") || q.contains("1440p")) {
        return 128 to "Auto-analyzed: 128T selected (4K / Large stream ≥ 250 MB)"
    }
    if (sz >= 60L * mb || q.contains("1080p")) {
        return 64 to "Auto-analyzed: 64T selected (1080p Full HD / 60–250 MB)"
    }
    if (sz >= 15L * mb || q.contains("720p") || q.contains("480p")) {
        return 32 to "Auto-analyzed: 32T selected (HD stream / 15–60 MB)"
    }
    return if (platform.equals("Direct", ignoreCase = true)) {
        64 to "Auto-analyzed: 64T selected (Direct multi-segment)"
    } else {
        32 to "Auto-analyzed: 32T selected (Balanced CDN acceleration)"
    }
}
