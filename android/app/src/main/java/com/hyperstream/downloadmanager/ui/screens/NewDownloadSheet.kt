package com.hyperstream.downloadmanager.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hyperstream.downloadmanager.browser.LinkKind
import com.hyperstream.downloadmanager.browser.LinkParser
import com.hyperstream.downloadmanager.core.MdmRepository
import com.hyperstream.downloadmanager.core.YtDlpEngineManager
import com.hyperstream.downloadmanager.core.YtDlpFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

data class ProbedLinkMetadata(
    val resolvedUrl: String,
    val fileName: String,
    val extension: String,
    val category: String,
    val sizeBytes: Long,
    val supportsResume: Boolean,
    val isSocialVideo: Boolean = false,
    val socialQualityLabel: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewDownloadSheet(
    defaultConnections: Int,
    defaultCategory: String,
    defaultDownloadDir: String = "/storage/emulated/0/Download/HyperBH",
    useCategoryFolders: Boolean = true,
    initialRequest: com.hyperstream.downloadmanager.browser.ExternalDownloadRequest? = null,
    onDismiss: () -> Unit,
    onStartDownload: (url: String, connections: Int, category: String, checksum: String?) -> Unit,
    onStartDownloadWithFileName: ((url: String, fileName: String?, connections: Int, category: String, destinationDir: String?) -> Unit)? = null,
    onStartDownloadWithHeaders: ((url: String, fileName: String?, connections: Int, category: String, userAgent: String?, referer: String?, cookie: String?, destinationDir: String?) -> Unit)? = null,
    onOpenFormatPicker: ((url: String) -> Unit)? = null,
    onStartYtDlpDownload: ((url: String, category: String, formatId: String, fragmentConcurrency: Int, destinationDir: String?) -> Unit)? = null,
    onStartAria2Download: ((url: String, fileName: String?, category: String, connections: Int, destinationDir: String?) -> Unit)? = null,
    initialEngine: String = "native",
    onEngineSelected: ((String) -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val folderPrefs = remember(context) { context.getSharedPreferences("hyperbh_download_preferences", android.content.Context.MODE_PRIVATE) }
    var rememberFolder by remember { mutableStateOf(folderPrefs.getBoolean("remember_custom_folder", false)) }
    var rememberedFolder by remember { mutableStateOf(folderPrefs.getString("custom_folder_path", null)) }
    var selectedDestination by remember(initialRequest?.url) {
        mutableStateOf(if (rememberFolder) rememberedFolder else null)
    }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                val documentId = DocumentsContract.getTreeDocumentId(uri)
                val parts = documentId.split(":", limit = 2)
                val volume = parts.firstOrNull().orEmpty()
                val relative = parts.getOrNull(1).orEmpty().trim('/')
                if (!volume.equals("primary", ignoreCase = true)) {
                    throw IllegalArgumentException("This folder provider is not a direct filesystem folder. Please select a folder in internal shared storage.")
                }
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                val root = "/storage/emulated/0"
                val resolved = if (relative.isBlank()) root else "$root/$relative"
                selectedDestination = resolved
                if (rememberFolder) {
                    rememberedFolder = resolved
                    folderPrefs.edit().putString("custom_folder_path", resolved).apply()
                }
            }.onFailure {
                Toast.makeText(context, it.message ?: "Could not use this folder", Toast.LENGTH_LONG).show()
            }
        }
    }

    var urlInput by remember(initialRequest?.url) { mutableStateOf(initialRequest?.url.orEmpty()) }
    var autoFilledFromClipboard by remember { mutableStateOf(initialRequest != null) }
    var checksumInput by remember { mutableStateOf("") }
    var showChecksum by remember { mutableStateOf(false) }
    var selectedEngine by remember(initialEngine) { mutableStateOf(initialEngine) }
    var ytDlpFormats by remember { mutableStateOf<List<YtDlpFormat>>(emptyList()) }
    var selectedYtDlpFormat by remember { mutableStateOf("best") }
    var formatsLoading by remember { mutableStateOf(false) }
    var formatsError by remember { mutableStateOf<String?>(null) }
    var formatLookupAttempt by remember { mutableIntStateOf(0) }
    var formatMenuExpanded by remember { mutableStateOf(false) }
    val connectionChoices = if (selectedEngine == "aria2") listOf(1, 4, 8, 16) else listOf(16, 32, 64, 128)
    var selectedConnections by remember(selectedEngine) {
        mutableIntStateOf(connectionChoices.minByOrNull { kotlin.math.abs(it - defaultConnections) } ?: 16)
    }

    var isProbing by remember { mutableStateOf(false) }
    var probedMeta by remember { mutableStateOf<ProbedLinkMetadata?>(null) }

    // 1. Auto-detect valid URL in clipboard as soon as user taps '+'
    LaunchedEffect(Unit) {
        val clipText = clipboard.getText()?.text?.trim()
        val parsed = LinkParser.extractDownloadableTarget(clipText)
        if (parsed != null && urlInput.isBlank()) {
            urlInput = parsed.uri
            autoFilledFromClipboard = true
        }
    }

    val trimmedUrl = urlInput.trim()
    val validTarget = remember(trimmedUrl) {
        LinkParser.extractDownloadableTarget(trimmedUrl)
    }

    // Ask yt-dlp for formats using the ORIGINAL page URL, not a stream URL resolved by the native probe.
    // This also supports direct media URLs, where yt-dlp may return a single source format.
    LaunchedEffect(selectedEngine, trimmedUrl, validTarget?.uri, formatLookupAttempt) {
        ytDlpFormats = emptyList()
        selectedYtDlpFormat = "best"
        formatsError = null
        // Do not depend exclusively on LinkParser: yt-dlp supports many sites
        // that the native link classifier does not recognize.
        val ytDlpUrl = validTarget?.uri ?: trimmedUrl
        val isHttpUrl = ytDlpUrl.startsWith("https://", ignoreCase = true) ||
            ytDlpUrl.startsWith("http://", ignoreCase = true)
        if (selectedEngine == "ytdlp" && isHttpUrl) {
            formatsLoading = true
            try {
                ytDlpFormats = YtDlpEngineManager.listFormats(context.applicationContext, ytDlpUrl)
                if (ytDlpFormats.isEmpty()) {
                    formatsError = "yt-dlp found no selectable formats for this link. Tap to retry."
                }
            } catch (error: Exception) {
                formatsError = error.message ?: "Could not extract formats. Tap to retry."
            } finally {
                formatsLoading = false
            }
        }
    }

    // 2. Automatically probe the server (or social video extractor) when a valid URL is present
    LaunchedEffect(trimmedUrl) {
        probedMeta = null
        val target = validTarget ?: return@LaunchedEffect
        if (!target.uri.startsWith("http://", ignoreCase = true) &&
            !target.uri.startsWith("https://", ignoreCase = true)
        ) {
            return@LaunchedEffect
        }

        if (!autoFilledFromClipboard) {
            delay(250) // debounce while typing manually
        }
        autoFilledFromClipboard = false

        isProbing = true
        val meta = withContext(Dispatchers.IO) {
            probeRemoteUrl(target.uri, target.kind, defaultCategory)
        }
        probedMeta = meta
        if (meta != null) {
            val mb = 1024L * 1024L
            selectedConnections = when {
                !meta.supportsResume -> 16
                meta.sizeBytes >= 200L * mb -> 128
                meta.sizeBytes >= 40L * mb -> 64
                meta.sizeBytes in 1..(12L * mb) -> 16
                else -> 64
            }
        }
        isProbing = false
        // If the native extractor could not resolve a video page to a real media stream,
        // automatically hand the original page URL to the independent yt-dlp engine.
        if (target.kind == LinkKind.VIDEO_STREAM_PAGE && meta?.isSocialVideo != true &&
            onStartYtDlpDownload != null
        ) {
            selectedEngine = "ytdlp"
            onEngineSelected?.invoke("ytdlp")
        }
    }

    val fallbackName = remember(trimmedUrl, initialRequest?.fileName, initialRequest?.mimeType) {
        val raw = initialRequest?.fileName?.takeIf { it.isNotBlank() }
            ?: run {
                val clean = trimmedUrl.substringBefore('?').substringBefore('#')
                clean.substringAfterLast('/').takeIf { it.isNotBlank() } ?: "download_file"
            }
        ensureFileNameHasKnownExtension(raw, trimmedUrl, null, initialRequest?.mimeType)
    }
    val displayMeta = probedMeta
    // Never treat a failed social/video extraction as a downloadable HTML page.
    val requiresYtDlp = validTarget?.kind == LinkKind.VIDEO_STREAM_PAGE && displayMeta?.isSocialVideo != true
    val activeFileName = displayMeta?.fileName ?: fallbackName
    val activeExt = displayMeta?.extension ?: (knownExtensionOf(activeFileName)?.uppercase() ?: "FILE").take(4)
    val activeCategory = displayMeta?.category ?: remember(activeExt, defaultCategory) {
        categoryForExt(activeExt, defaultCategory)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = localize("New download"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = localize("Paste a link — HyperBH checks the file size and type"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .size(34.dp)
                        .clickable(onClick = onDismiss)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Close, contentDescription = "Close", modifier = Modifier.size(18.dp))
                    }
                }
            }

            // File link + Paste pill
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = localize("File link"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("https://example.com/file.zip") },
                    leadingIcon = { Icon(Icons.Default.Link, contentDescription = null) },
                    trailingIcon = {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .padding(end = 6.dp)
                                .clickable {
                                    clipboard.getText()?.text?.let { clip ->
                                        val extracted = LinkParser.extractFirstUrl(clip) ?: clip.trim()
                                        autoFilledFromClipboard = true
                                        urlInput = extracted
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    Icons.Default.ContentPaste,
                                    contentDescription = "Paste",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = localize("Paste"),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Engine selection is isolated: yt-dlp never replaces the native downloader.
            if (onStartYtDlpDownload != null || onStartAria2Download != null) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(localize("Download engine"), fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedEngine == "native",
                            onClick = { selectedEngine = "native"; onEngineSelected?.invoke("native") },
                            label = { Text(localize("HyperBH engine")) }
                        )
                        FilterChip(
                            selected = selectedEngine == "ytdlp",
                            onClick = { selectedEngine = "ytdlp"; onEngineSelected?.invoke("ytdlp") },
                            label = { Text("yt-dlp") }
                        )
                        if (onStartAria2Download != null) {
                            FilterChip(
                                selected = selectedEngine == "aria2",
                                onClick = { selectedEngine = "aria2"; onEngineSelected?.invoke("aria2") },
                                label = { Text("aria2") }
                            )
                        }
                    }
                    if (selectedEngine == "ytdlp") {
                        if (formatsLoading) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text("Loading available qualities…", style = MaterialTheme.typography.bodySmall)
                            }
                        } else if (ytDlpFormats.isNotEmpty()) {
                            Box {
                                Surface(
                                    modifier = Modifier.fillMaxWidth().clickable { formatMenuExpanded = true },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        "Quality: " + (ytDlpFormats.firstOrNull { it.formatId == selectedYtDlpFormat }?.label ?: "Best available"),
                                        modifier = Modifier.padding(14.dp),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                                DropdownMenu(
                                    expanded = formatMenuExpanded,
                                    onDismissRequest = { formatMenuExpanded = false }
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("Best available") },
                                        onClick = { selectedYtDlpFormat = "best"; formatMenuExpanded = false }
                                    )
                                    ytDlpFormats.forEach { format ->
                                        DropdownMenuItem(
                                            text = { Text(format.label) },
                                            onClick = { selectedYtDlpFormat = format.formatId; formatMenuExpanded = false }
                                        )
                                    }
                                }
                            }
                        }
                        formatsError?.let { message ->
                            Text(
                                text = "$message  •  Retry",
                                modifier = Modifier.clickable { formatLookupAttempt++ },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // Live file preview card (auto-fetched when valid URL is present)
            if (validTarget != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isProbing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                } else {
                                    Text(
                                        text = activeExt,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.ExtraBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isProbing) "Fetching file details..." else activeFileName,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val sizeStr = when {
                                    isProbing -> "Checking file size & server headers..."
                                    displayMeta != null && displayMeta.sizeBytes > 0 ->
                                        "${formatBytes(displayMeta.sizeBytes)} · $activeCategory"
                                    displayMeta?.socialQualityLabel != null ->
                                        "${displayMeta.socialQualityLabel} · $activeCategory"
                                    requiresYtDlp && selectedEngine != "ytdlp" ->
                                        "${LinkParser.detectPlatformName(trimmedUrl)} · Video page · select yt-dlp"
                                    requiresYtDlp && selectedEngine == "ytdlp" ->
                                        "${LinkParser.detectPlatformName(trimmedUrl)} · yt-dlp extractor"
                                    else ->
                                        "${LinkParser.detectPlatformName(trimmedUrl)} · $activeCategory"
                                }
                                Text(
                                    text = sizeStr,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (displayMeta?.isSocialVideo == true && onOpenFormatPicker != null) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.clickable {
                                        onDismiss()
                                        onOpenFormatPicker(trimmedUrl)
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Tune,
                                            contentDescription = "Formats",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = localize("Formats"),
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val resumable = displayMeta?.supportsResume ?: true
                            Icon(
                                imageVector = if (resumable) Icons.Default.Check else Icons.Default.Info,
                                contentDescription = null,
                                tint = if (resumable) Color(0xFF10B981) else Color(0xFFF59E0B),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = when {
                                    isProbing -> "Verifying server resume support..."
                                    resumable -> "Server supports resuming"
                                    else -> "Single-stream link (resume not advertised by server)"
                                },
                                color = if (resumable) Color(0xFF10B981) else Color(0xFFF59E0B),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Connections segmented selector
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = localize(when (selectedEngine) { "ytdlp" -> "Parallel fragments (yt-dlp)"; "aria2" -> "Connections (aria2)"; else -> "Connections" }),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (selectedEngine == "ytdlp") {
                    Text(
                        text = localize("Applies to supported HLS/DASH streams; direct HTTP files may use a different transfer method."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (selectedEngine == "aria2") {
                    Text(
                        text = localize("aria2 supports up to 16 connections per server."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        connectionChoices.forEach { count ->
                            val selected = selectedConnections == count
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { selectedConnections = count }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = count.toString(),
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Save to folder card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { folderPicker.launch(null) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = localize("Save to"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val selectedDir = selectedDestination
                        val shortBase = (selectedDir ?: defaultDownloadDir).removePrefix("/storage/emulated/0/").trimEnd('/')
                        val displayDir = if (selectedDir == null && useCategoryFolders) "$shortBase/$activeCategory" else shortBase
                        Text(
                            text = displayDir,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    Text(
                        text = "Change",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = rememberFolder,
                    onCheckedChange = { checked ->
                        rememberFolder = checked
                        folderPrefs.edit().putBoolean("remember_custom_folder", checked).apply()
                        if (checked && selectedDestination != null) {
                            rememberedFolder = selectedDestination
                            folderPrefs.edit().putString("custom_folder_path", selectedDestination).apply()
                        } else if (!checked) {
                            rememberedFolder = null
                            folderPrefs.edit().remove("custom_folder_path").apply()
                        }
                    }
                )
                Text("Remember this folder for future downloads", style = MaterialTheme.typography.bodySmall)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showChecksum = !showChecksum }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Text(
                    text = if (showChecksum) localize("Hide checksum verification") else localize("Add checksum verification"),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelMedium
                )
            }

            if (showChecksum) {
                OutlinedTextField(
                    value = checksumInput,
                    onValueChange = { checksumInput = it },
                    label = { Text(localize("Expected Checksum (sha256:..., md5:..., crc32:...)")) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Primary actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        // yt-dlp needs the original webpage URL to extract all available formats.
                        // The native probe may resolve it to one direct stream and hide other qualities.
                        val finalUrl = if (selectedEngine == "ytdlp") {
                            validTarget?.uri ?: trimmedUrl
                        } else {
                            displayMeta?.resolvedUrl ?: validTarget?.uri ?: trimmedUrl
                        }
                        val finalName = initialRequest?.fileName?.takeIf { it.isNotBlank() }
                            ?: displayMeta?.fileName?.takeIf { it.isNotBlank() }
                        if (finalUrl.isNotBlank()) {
                            if (selectedEngine == "aria2" && onStartAria2Download != null) {
                                onStartAria2Download(finalUrl, finalName, activeCategory, selectedConnections.coerceIn(1, 16), selectedDestination)
                            } else if (selectedEngine == "ytdlp" && onStartYtDlpDownload != null) {
                                onStartYtDlpDownload(finalUrl, activeCategory, selectedYtDlpFormat, selectedConnections.coerceIn(1, 128), selectedDestination)
                            } else if (onStartDownloadWithHeaders != null) {
                                onStartDownloadWithHeaders(
                                    finalUrl,
                                    finalName,
                                    selectedConnections,
                                    activeCategory,
                                    initialRequest?.userAgent,
                                    initialRequest?.referer,
                                    initialRequest?.cookie,
                                    selectedDestination
                                )
                            } else if (onStartDownloadWithFileName != null) {
                                onStartDownloadWithFileName(
                                    finalUrl,
                                    finalName,
                                    selectedConnections,
                                    activeCategory,
                                    selectedDestination
                                )
                            } else {
                                onStartDownload(
                                    finalUrl,
                                    selectedConnections,
                                    activeCategory,
                                    checksumInput.takeIf { it.isNotBlank() }
                                )
                            }
                            onDismiss()
                        }
                    },
                    enabled = validTarget != null && !isProbing &&
                        (!requiresYtDlp || (selectedEngine == "ytdlp" && onStartYtDlpDownload != null)) &&
                        (selectedEngine != "ytdlp" || onStartYtDlpDownload != null) &&
                        (selectedEngine != "aria2" || onStartAria2Download != null),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(localize("Download now"), fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onDismiss,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(52.dp)
                ) {
                    Text(localize("Cancel"), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private suspend fun probeRemoteUrl(
    url: String,
    kind: LinkKind,
    defaultCategory: String
): ProbedLinkMetadata? {
    // 1. If it's a social video link (YouTube, TikTok, Instagram, Facebook, etc.), use the media extractor probe
    if (kind == LinkKind.VIDEO_STREAM_PAGE) {
        val probe = runCatching { MdmRepository.shared.probeVideo(url) }.getOrNull()
        val best = probe?.streams?.firstOrNull()
        if (probe != null && probe.ok && best != null) {
            val safeTitle = probe.title.replace(Regex("""[\\/:*?"<>|]"""), "_").take(80).ifBlank { "video" }
            val ext = best.ext.lowercase().ifBlank { "mp4" }
            val fName = best.fileName.ifBlank {
                if (safeTitle.endsWith(".$ext", ignoreCase = true)) safeTitle else "$safeTitle.$ext"
            }
            return ProbedLinkMetadata(
                resolvedUrl = best.url.ifBlank { url },
                fileName = fName,
                extension = ext.uppercase().take(4),
                category = best.category.ifBlank { "Video" },
                sizeBytes = best.sizeBytes,
                supportsResume = true,
                isSocialVideo = true,
                socialQualityLabel = "${probe.platform} • ${best.label.ifBlank { best.quality }}"
            )
        }
    }

    // A video page is not a file. If its media extractor did not return a real stream,
    // do not fall through to HTTP probing and mislabel the page response as HTML.
    if (kind == LinkKind.VIDEO_STREAM_PAGE) return null

    // 2. Direct HTTP/HTTPS probe (Range GET bytes=0-0 checks both total size and byte-range resumability in 1 round-trip)
    return runCatching {
        var currentUrl = url
        var redirects = 0
        var conn: HttpURLConnection
        while (true) {
            conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Range", "bytes=0-0")
            }
            val code = conn.responseCode
            if (code in 300..399 && redirects < 6) {
                val loc = conn.getHeaderField("Location") ?: break
                conn.disconnect()
                currentUrl = URL(URL(currentUrl), loc).toString()
                redirects++
                continue
            }
            break
        }

        val code = conn.responseCode
        val contentDisp = conn.getHeaderField("Content-Disposition")
        val contentType = conn.getHeaderField("Content-Type")?.substringBefore(';')?.trim()?.lowercase() ?: ""
        val acceptRanges = conn.getHeaderField("Accept-Ranges")?.lowercase() ?: ""
        val contentRange = conn.getHeaderField("Content-Range") ?: ""

        // Parse total size from Content-Range: bytes 0-0/123456 or Content-Length
        val totalSize = when {
            contentRange.contains('/') -> contentRange.substringAfterLast('/').trim().toLongOrNull() ?: -1L
            else -> conn.contentLengthLong
        }.coerceAtLeast(0L)

        val supportsResume = code == 206 || acceptRanges.contains("bytes")
        conn.disconnect()

        val nameFromDisp = parseContentDispositionFileName(contentDisp)
        val nameFromPath = runCatching {
            URLDecoder.decode(
                currentUrl.substringBefore('?').substringBefore('#').substringAfterLast('/'),
                "UTF-8"
            )
        }.getOrDefault("")

        val mimeExt = extensionFromMime(contentType)
        val candidateBase = when {
            !nameFromDisp.isNullOrBlank() -> nameFromDisp
            nameFromPath.isNotBlank() -> nameFromPath
            mimeExt != null -> "download.$mimeExt"
            else -> "download_file"
        }
        val rawName = ensureFileNameHasKnownExtension(
            baseName = candidateBase,
            originalUrl = url,
            resolvedUrl = currentUrl,
            mimeType = contentType
        )

        val ext = (knownExtensionOf(rawName) ?: mimeExt ?: "FILE").uppercase().take(4)
        val cat = categoryForExt(ext, defaultCategory)

        ProbedLinkMetadata(
            resolvedUrl = currentUrl,
            fileName = rawName,
            extension = ext,
            category = cat,
            sizeBytes = totalSize,
            supportsResume = supportsResume
        )
    }.getOrNull()
}

private val KNOWN_EXTENSIONS = setOf(
    "apk", "xapk", "apks", "aab", "obb", "dex", "jar",
    "mkv", "mp4", "webm", "avi", "mov", "flv", "m4v", "3gp", "ts", "m2ts", "vob", "ogv", "m3u8", "mpd",
    "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "wma", "amr", "aiff",
    "zip", "rar", "7z", "tar", "gz", "tgz", "xz", "txz", "bz2", "tbz2", "zst", "lz4", "cab",
    "iso", "img", "dmg", "exe", "msi", "deb", "rpm", "appimage", "bin", "dat", "rom", "nsp", "xci",
    "pdf", "epub", "mobi", "azw3", "djvu", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "rtf",
    "txt", "csv", "tsv", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "log", "md", "html", "htm",
    "jpg", "jpeg", "png", "gif", "webp", "avif", "svg", "bmp", "ico", "tiff", "heic",
    "torrent", "srt", "ass", "vtt", "sub", "ttf", "otf", "woff", "woff2", "sql", "db", "sqlite"
)

internal fun knownExtensionOf(name: String?): String? {
    if (name.isNullOrBlank()) return null
    val trimmed = name.trim().trim('"', '\'', '/', '\\')
    if (!trimmed.contains('.')) return null
    val ext = trimmed.substringAfterLast('.').lowercase()
    return ext.takeIf { it in KNOWN_EXTENSIONS }
}

internal fun hasKnownFileExtension(name: String?): Boolean = knownExtensionOf(name) != null

private fun extractKnownExtensionFromUrl(rawUrl: String?): String? {
    if (rawUrl.isNullOrBlank()) return null
    val decoded = runCatching { URLDecoder.decode(rawUrl, "UTF-8") }.getOrDefault(rawUrl)
    val query = decoded.substringAfter('?', "").substringBefore('#')
    if (query.isNotEmpty()) {
        for (pair in query.split('&')) {
            val value = pair.substringAfter('=', "")
            val ext = knownExtensionOf(value)
            if (ext != null) return ext
        }
    }
    val pathSeg = decoded.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return knownExtensionOf(pathSeg)
}

internal fun ensureFileNameHasKnownExtension(
    baseName: String,
    originalUrl: String?,
    resolvedUrl: String?,
    mimeType: String?
): String {
    val cleanBase = baseName.trim().ifEmpty { "download_file" }
    if (hasKnownFileExtension(cleanBase)) return cleanBase
    val ext = extractKnownExtensionFromUrl(resolvedUrl)
        ?: extractKnownExtensionFromUrl(originalUrl)
        ?: mimeType?.substringBefore(';')?.trim()?.lowercase()?.let { extensionFromMime(it) }
    return if (ext != null) {
        "${cleanBase.trimEnd('.')}.$ext"
    } else {
        cleanBase
    }
}

private fun parseContentDispositionFileName(header: String?): String? {
    if (header.isNullOrBlank()) return null
    val utf8Match = Regex("""filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(header)
    if (utf8Match != null) {
        return runCatching { URLDecoder.decode(utf8Match.groupValues[1].trim('"', ' '), "UTF-8") }.getOrNull()
    }
    val stdMatch = Regex("""filename=["']?([^"';]+)["']?""", RegexOption.IGNORE_CASE).find(header)
    return stdMatch?.groupValues?.getOrNull(1)?.trim()
}

private fun extensionFromMime(mime: String): String? = when (mime.substringBefore(';').trim().lowercase()) {
    "application/vnd.android.package-archive" -> "apk"
    "application/vnd.android.xapk", "application/xapk-package-archive" -> "xapk"
    "application/x-apks" -> "apks"
    "application/zip", "application/x-zip-compressed" -> "zip"
    "application/x-rar-compressed", "application/vnd.rar" -> "rar"
    "application/x-7z-compressed" -> "7z"
    "application/x-tar" -> "tar"
    "application/gzip", "application/x-gzip" -> "gz"
    "application/x-xz" -> "xz"
    "application/x-bzip2" -> "bz2"
    "application/zstd" -> "zst"
    "application/x-iso9660-image", "application/octet-stream-iso" -> "iso"
    "application/x-apple-diskimage" -> "dmg"
    "application/x-msdownload", "application/x-dosexec" -> "exe"
    "application/vnd.debian.binary-package", "application/x-deb" -> "deb"
    "application/x-rpm" -> "rpm"
    "application/pdf" -> "pdf"
    "application/epub+zip" -> "epub"
    "application/msword" -> "doc"
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
    "application/vnd.ms-excel" -> "xls"
    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
    "application/vnd.ms-powerpoint" -> "ppt"
    "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
    "text/plain" -> "txt"
    "text/csv" -> "csv"
    "application/json" -> "json"
    "application/xml", "text/xml" -> "xml"
    "text/html" -> "html"
    "application/x-bittorrent" -> "torrent"
    "video/mp4", "application/mp4" -> "mp4"
    "video/x-matroska", "application/x-matroska" -> "mkv"
    "video/webm" -> "webm"
    "video/x-msvideo", "video/avi" -> "avi"
    "video/quicktime" -> "mov"
    "video/x-flv" -> "flv"
    "video/x-m4v" -> "m4v"
    "video/3gpp" -> "3gp"
    "video/mp2t" -> "ts"
    "application/vnd.apple.mpegurl", "application/x-mpegurl" -> "m3u8"
    "audio/mpeg", "audio/mp3" -> "mp3"
    "audio/flac", "audio/x-flac" -> "flac"
    "audio/mp4", "audio/x-m4a", "audio/m4a" -> "m4a"
    "audio/aac" -> "aac"
    "audio/wav", "audio/x-wav" -> "wav"
    "audio/ogg", "application/ogg" -> "ogg"
    "audio/opus" -> "opus"
    "image/jpeg" -> "jpg"
    "image/png" -> "png"
    "image/gif" -> "gif"
    "image/webp" -> "webp"
    else -> null
}

private fun categoryForExt(ext: String, defaultCategory: String): String = when {
    ext in listOf("MP4", "MKV", "WEBM", "MOV", "AVI", "FLV", "M4V", "3GP", "TS", "M3U8") -> "Video"
    ext in listOf("MP3", "FLAC", "AAC", "WAV", "OGG", "OPUS", "M4A") -> "Music"
    ext in listOf("ZIP", "RAR", "7Z", "TAR", "GZ", "TGZ", "ISO", "XZ", "BZ2", "ZST") -> "Compressed"
    ext in listOf("PDF", "DOC", "DOCX", "XLS", "XLSX", "PPT", "PPTX", "EPUB", "TXT", "CSV") -> "Documents"
    ext in listOf("APK", "XAPK", "APKS", "AAB", "OBB", "EXE", "DEB", "RPM", "MSI", "DMG") -> "Programs"
    defaultCategory !in listOf("All", "Unfinished", "Finished", "Downloading", "Completed", "Queued") -> defaultCategory
    else -> "General"
}
