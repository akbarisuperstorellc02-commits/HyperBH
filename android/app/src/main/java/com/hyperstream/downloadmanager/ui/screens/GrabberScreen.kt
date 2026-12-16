package com.hyperstream.downloadmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hyperstream.downloadmanager.browser.LinkParser
import com.hyperstream.downloadmanager.browser.VideoGrabberWebView
import com.hyperstream.downloadmanager.core.MdmRepository
import kotlinx.coroutines.launch

@Composable
fun GrabberScreen(
    repository: MdmRepository,
    onOpenFormatPicker: (url: String) -> Unit,
    onQueueUrls: (List<String>) -> Unit,
    localeCode: String = "en",
    modifier: Modifier = Modifier
) {
    val language = localeCode.lowercase()
    fun tr(en: String, faAf: String, ps: String, fa: String, ar: String): String = when (language) {
        "fa-af" -> faAf
        "ps", "ps-af" -> ps
        "fa" -> fa
        "ar" -> ar
        else -> en
    }
    var videoPageUrl by remember { mutableStateOf("") }
    var batchLinksText by remember { mutableStateOf("") }
    var showBatchPanel by remember { mutableStateOf(false) }
    var batchStatus by remember { mutableStateOf<String?>(null) }
    var showEmbeddedBrowser by remember { mutableStateOf(false) }
    var isUpdatingExtractors by remember { mutableStateOf(false) }
    var extractorStatus by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = tr("Universal Media Grabber", "دریافت‌کننده رسانه", "د رسنیو ترلاسه کوونکی", "دریافت‌کننده رسانه", "أداة تنزيل الوسائط"),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(
                            onClick = {
                                if (!isUpdatingExtractors) {
                                    isUpdatingExtractors = true
                                    extractorStatus = null
                                    scope.launch {
                                        try {
                                            val ver = repository.updateExtractors()
                                            extractorStatus = tr("Extractors updated (v$ver)", "استخراج‌کننده‌ها به‌روز شدند (نسخه $ver)", "استخراجوونکي تازه شول (نسخه $ver)", "استخراج‌کننده‌ها به‌روز شدند (نسخه $ver)", "تم تحديث أدوات الاستخراج (الإصدار $ver)")
                                        } catch (e: Exception) {
                                            extractorStatus = tr("Update failed: ${e.message}", "به‌روزرسانی ناموفق بود: ${e.message}", "تازه کول ناکام شول: ${e.message}", "به‌روزرسانی ناموفق بود: ${e.message}", "فشل التحديث: ${e.message}")
                                        } finally {
                                            isUpdatingExtractors = false
                                        }
                                    }
                                }
                            },
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (isUpdatingExtractors) {
                                CircularProgressIndicator(modifier = Modifier.height(14.dp).width(14.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Update, contentDescription = null, modifier = Modifier.height(16.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text(tr("Update Extractors", "به‌روزرسانی استخراج‌کننده‌ها", "استخراجوونکي تازه کول", "به‌روزرسانی استخراج‌کننده‌ها", "تحديث أدوات الاستخراج"))
                        }
                    }

                    Text(
                        text = tr(
                            "Download from YouTube, TikTok (No Watermark), Instagram Reels, Facebook, X/Twitter, or any web video stream in full quality or as MP3.",
                            "از یوتیوب، تیک‌تاک (بدون واترمارک)، ریلز اینستاگرام، فیسبوک، ایکس/توییتر و سایر وب‌سایت‌ها با کیفیت اصلی یا به‌صورت MP3 دانلود کنید.",
                            "له یوټیوب، ټیک‌ټاک (بې واټرمارک)، انسټاګرام ریلز، فېسبوک، اېکس/ټویټر او نورو وېب‌پاڼو څخه په بشپړ کیفیت یا MP3 بڼه ډاونلوډ وکړئ.",
                            "از یوتیوب، تیک‌تاک (بدون علامت آبی)، ریلز اینستاگرام، فیسبوک، ایکس/توییتر و سایر وب‌سایت‌ها با کیفیت کامل یا MP3 دانلود کنید.",
                            "نزّل من YouTube وTikTok (دون علامة مائية) وInstagram Reels وFacebook وX/Twitter أو أي فيديو ويب بالجودة الكاملة أو بصيغة MP3."
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    extractorStatus?.let { msg ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = videoPageUrl,
                        onValueChange = { videoPageUrl = it },
                        label = { Text(tr("Paste Video or Social Media Link", "پیوند ویدیو یا شبکه اجتماعی را وارد کنید", "د ویډیو یا ټولنیزې رسنۍ لینک ولیکئ", "پیوند ویدیو یا شبکه اجتماعی را وارد کنید", "ألصق رابط الفيديو أو التواصل الاجتماعي")) },
                        placeholder = { Text("https://youtube.com/watch?v=... or tiktok.com/...") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val clean = LinkParser.extractFirstUrl(videoPageUrl) ?: videoPageUrl.trim()
                                if (clean.isNotBlank()) {
                                    onOpenFormatPicker(clean)
                                }
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Search, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Analyze & Choose Quality", "تحلیل و انتخاب کیفیت", "شننه او د کیفیت ټاکل", "تحلیل و انتخاب کیفیت", "تحليل واختيار الجودة"), fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = {
                                if (!showEmbeddedBrowser) {
                                    showBatchPanel = true
                                    batchStatus = if (videoPageUrl.isBlank()) {
                                        tr("Open a page to find downloadable links.", "برای یافتن پیوندها، نخست پیوند صفحه را وارد کنید.", "د لینکونو موندلو لپاره لومړی د پاڼې لینک ولیکئ.", "برای یافتن پیوندها، نخست پیوند صفحه را وارد کنید.", "افتح صفحة للعثور على روابط التنزيل.")
                                    } else {
                                        tr("Scanning this page for downloadable links…", "در حال جست‌وجوی پیوندهای دانلود در این صفحه…", "په دې پاڼه کې د ډاونلوډ لینکونه لټول کېږي…", "در حال جست‌وجوی پیوندهای دانلود در این صفحه…", "جارٍ البحث عن روابط التنزيل في هذه الصفحة…")
                                    }
                                }
                                showEmbeddedBrowser = !showEmbeddedBrowser
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Language, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                when {
                                    showEmbeddedBrowser -> tr("Hide Browser", "بستن مرورگر", "لټونګر پټول", "إخفاء المتصفح", "إخفاء المتصفح")
                                    videoPageUrl.isNotBlank() -> tr("Find links", "یافتن پیوندها", "لینکونه موندل", "یافتن پیوندها", "العثور على الروابط")
                                    else -> tr("Browser", "مرورگر", "لټونګر", "المتصفح", "المتصفح")
                                }
                            )
                        }
                    }

                    if (showEmbeddedBrowser) {
                        Text(
                            text = tr(
                                "Built-In Browser Sniffer (Scroll freely, tap Fullscreen ⛶, or tap 'Download Video' when media plays):",
                                "مرورگر داخلی: آزادانه پیمایش کنید؛ برای تمام‌صفحه روی ⛶ بزنید یا هنگام پخش رسانه «دانلود ویدیو» را انتخاب کنید.",
                                "داخلي لټونګر: په ازاد ډول سکرول وکړئ؛ د بشپړ سکرین لپاره ⛶ کېکاږئ، یا د رسنۍ د غږېدو پر مهال «ویډیو ډاونلوډ» وټاکئ.",
                                "مرورگر داخلی: آزادانه پیمایش کنید؛ برای تمام‌صفحه روی ⛶ بزنید یا هنگام پخش رسانه «دانلود ویدیو» را انتخاب کنید.",
                                "المتصفح المدمج: مرّر بحرية، واضغط ⛶ لملء الشاشة، أو اختر «تنزيل الفيديو» أثناء تشغيل الوسائط."
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        VideoGrabberWebView(
                            initialUrl = videoPageUrl.ifBlank { "https://m.youtube.com" },
                            onDownloadDetectedMedia = { url -> onOpenFormatPicker(url) },
                            onPageLinksDetected = { links ->
                                val merged = (batchLinksText.lines() + links)
                                    .map { it.trim() }
                                    .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
                                    .distinct()
                                    .take(200)
                                batchLinksText = merged.joinToString("\n")
                                showBatchPanel = true
                                batchStatus = if (merged.isEmpty()) {
                                    tr(
                                        "No downloadable links found on this page. Try another page or scroll to load its content.",
                                        "در این صفحه پیوند قابل دانلود پیدا نشد؛ صفحه دیگری را باز کنید یا برای بارگذاری محتوا پیمایش کنید.",
                                        "په دې پاڼه کې د ډاونلوډ وړ لینک ونه موندل شو؛ بله پاڼه پرانیزئ یا د منځپانګې د پورته کولو لپاره سکرول وکړئ.",
                                        "در این صفحه پیوند قابل دانلود پیدا نشد؛ صفحه دیگری را باز کنید یا برای بارگذاری محتوا پیمایش کنید.",
                                        "لم يتم العثور على روابط قابلة للتنزيل؛ جرّب صفحة أخرى أو مرّر لتحميل محتواها."
                                    )
                                } else {
                                    tr(
                                        "Found ${merged.size} unique links. Review them, then add to the queue.",
                                        "${merged.size} پیوند یکتا پیدا شد؛ آن‌ها را بررسی کنید و به صف دانلود بیفزایید.",
                                        "${merged.size} بېل لینکونه وموندل شول؛ وګورئ او بیا یې کتار ته زیات کړئ.",
                                        "${merged.size} پیوند یکتا پیدا شد؛ آن‌ها را بررسی کنید و به صف دانلود بیفزایید.",
                                        "تم العثور على ${merged.size} رابطاً فريداً؛ راجعها ثم أضفها إلى قائمة التنزيل."
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(500.dp)
                        )
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = tr("Batch download", "دانلود گروهی", "ډله‌ییز ډاونلوډ", "دانلود گروهی", "التنزيل الجماعي"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = tr("Add several links at once", "چند پیوند را یک‌جا اضافه کنید", "څو لینکونه یوځای اضافه کړئ", "چند پیوند را یک‌جا اضافه کنید", "أضف عدة روابط دفعة واحدة"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = { showBatchPanel = !showBatchPanel }) {
                            Text(if (showBatchPanel) tr("Close", "بستن", "تړل", "بستن", "إغلاق") else tr("Open", "باز کردن", "پرانیستل", "باز کردن", "فتح"))
                        }
                    }
                    if (showBatchPanel) {
                        OutlinedTextField(
                            value = batchLinksText,
                            onValueChange = { batchLinksText = it; batchStatus = null },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 5,
                            label = { Text(tr("One URL per line", "هر پیوند در یک خط", "په هره کرښه کې یو لینک", "هر پیوند در یک خط", "رابط واحد في كل سطر")) },
                            placeholder = { Text("https://example.com/file1.zip\nhttps://example.com/file2.zip") }
                        )
                        Button(
                            onClick = {
                                val entries = batchLinksText.lines()
                                    .map { it.trim() }
                                    .filter { it.isNotBlank() }
                                    .distinct()
                                val valid = entries.filter {
                                    it.startsWith("https://", true) || it.startsWith("http://", true) || it.startsWith("magnet:", true)
                                }
                                if (valid.isEmpty()) {
                                    batchStatus = tr("Enter at least one valid link.", "حداقل یک پیوند معتبر وارد کنید.", "لږ تر لږه یو سم لینک ولیکئ.", "حداقل یک پیوند معتبر وارد کنید.", "أدخل رابطاً صالحاً واحداً على الأقل.")
                                } else {
                                    onQueueUrls(valid)
                                    batchStatus = tr("${valid.size} links added to the download queue.", "${valid.size} پیوند به صف دانلود اضافه شد.", "${valid.size} لینکونه د ډاونلوډ کتار ته زیات شول.", "${valid.size} پیوند به صف دانلود اضافه شد.", "تمت إضافة ${valid.size} روابط إلى قائمة التنزيل.")
                                    batchLinksText = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("Add to download queue", "افزودن به صف دانلود", "ډاونلوډ کتار ته اضافه کول", "افزودن به صف دانلود", "أضف إلى قائمة التنزيل"))
                        }
                        batchStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}
