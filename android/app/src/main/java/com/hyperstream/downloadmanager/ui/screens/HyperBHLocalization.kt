package com.hyperstream.downloadmanager.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf

val LocalHyperBHLocale = compositionLocalOf { "en-us" }

private val translations = mapOf(
    "New download" to arrayOf("دانلود جدید", "نوی ډاونلوډ", "دانلود جدید", "تنزيل جديد"),
    "Delete Download?" to arrayOf("حذف دانلود؟", "ډاونلوډ ړنګول؟", "حذف دانلود؟", "حذف التنزيل؟"),
    "Are you sure you want to remove" to arrayOf("آیا مطمئن هستید که می‌خواهید حذف کنید؟", "ایا ډاډه یاست چې ړنګول غواړئ؟", "آیا مطمئن هستید که می‌خواهید حذف کنید؟", "هل أنت متأكد أنك تريد الحذف؟"),
    "Permanently delete file from storage" to arrayOf("حذف همیشگی فایل از حافظه", "فایل له زېرمتون څخه د تل لپاره ړنګول", "حذف دائمی فایل از حافظه", "حذف الملف نهائياً من التخزين"),
    "Delete Permanently" to arrayOf("حذف دائمی", "د تل لپاره ړنګول", "حذف دائمی", "حذف نهائي"),
    "Cancel" to arrayOf("لغو", "لغوه", "لغو", "إلغاء"),
    "Search downloads by name or URL..." to arrayOf("جستجوی دانلود بر اساس نام یا پیوند...", "د نوم یا لینک له مخې ډاونلوډونه ولټوئ...", "جستجوی دانلود بر اساس نام یا پیوند...", "ابحث عن التنزيلات بالاسم أو الرابط..."),
    "Allow unrestricted background downloads" to arrayOf("اجازه دانلود بدون محدودیت در پس‌زمینه", "په شالید کې د بې‌محدودیته ډاونلوډ اجازه", "اجازه دانلود بدون محدودیت در پس‌زمینه", "السماح بالتنزيل في الخلفية دون قيود"),
    "Disable battery optimization so downloads don't pause when the screen turns off." to arrayOf("بهینه‌سازی باتری را غیرفعال کنید تا با خاموش شدن صفحه دانلود متوقف نشود.", "د بیټرۍ اصلاحات بند کړئ، څو د سکرین په بندېدو ډاونلوډ ونه درېږي.", "بهینه‌سازی باتری را غیرفعال کنید تا با خاموش شدن صفحه دانلود متوقف نشود.", "عطّل تحسين البطارية حتى لا يتوقف التنزيل عند إطفاء الشاشة."),
    "Disable" to arrayOf("غیرفعال‌سازی", "غیرفعالول", "غیرفعال‌سازی", "تعطيل"),
    "No downloads yet" to arrayOf("هنوز دانلودی وجود ندارد", "تر اوسه ډاونلوډ نشته", "هنوز دانلودی وجود ندارد", "لا توجد تنزيلات بعد"),
    "Tap '+' at the top or share a link from YouTube, TikTok, or your browser." to arrayOf("روی «+» در بالا بزنید یا پیوندی را از یوتیوب، تیک‌تاک یا مرورگر شریک کنید.", "پورته «+» کېکاږئ یا له یوټیوب، ټیک‌ټاک یا لټونګر څخه لینک شریک کړئ.", "روی «+» در بالا بزنید یا پیوندی را از یوتیوب، تیک‌تاک یا مرورگر شریک کنید.", "اضغط على «+» بالأعلى أو شارك رابطاً من YouTube أو TikTok أو المتصفح."),
    "Paste a link — HyperBH checks the file size and type" to arrayOf("پیوند را وارد کنید — HyperBH اندازه و نوع فایل را بررسی می‌کند", "لینک کېږدئ — HyperBH د فایل اندازه او ډول ګوري", "پیوند را وارد کنید — HyperBH اندازه و نوع فایل را بررسی می‌کند", "ألصق رابطاً — يتحقق HyperBH من حجم الملف ونوعه"),
    "File link" to arrayOf("پیوند فایل", "د فایل لینک", "پیوند فایل", "رابط الملف"),
    "Paste" to arrayOf("چسپاندن", "نښلول", "چسباندن", "لصق"),
    "Formats" to arrayOf("قالب‌ها", "بڼې", "قالب‌ها", "الصيغ"),
    "Connections" to arrayOf("اتصال‌ها", "اړیکې", "اتصال‌ها", "الاتصالات"),
    "Save to" to arrayOf("ذخیره در", "دلته خوندي کول", "ذخیره در", "حفظ في"),
    "Download now" to arrayOf("اکنون دانلود کن", "اوس ډاونلوډ", "اکنون دانلود کن", "تنزيل الآن"),
    "Download Queues & Overnight Scheduler" to arrayOf("صف‌های دانلود و زمان‌بندی شبانه", "د ډاونلوډ کتارونه او د شپې مهالویش", "صف‌های دانلود و زمان‌بندی شبانه", "قوائم التنزيل والجدولة الليلية"),
    "Notification Center" to arrayOf("مرکز اعلان‌ها", "د خبرتیاوو مرکز", "مرکز اعلان‌ها", "مركز الإشعارات"),
    "Live download progress cards & system shade sync" to arrayOf("نمایش زنده پیشرفت دانلود و همگام‌سازی اعلان‌های سیستم", "د ډاونلوډ ژوندی پرمختګ او د سیسټم خبرتیاوو همغږي", "نمایش زنده پیشرفت دانلود و همگام‌سازی اعلان‌های سیستم", "بطاقات تقدم التنزيل المباشر ومزامنة إشعارات النظام"),
    "Show progress in Android Notification Bar" to arrayOf("نمایش پیشرفت در نوار اعلان اندروید", "د Android خبرتیاوو پټه کې پرمختګ ښودل", "نمایش پیشرفت در نوار اعلان اندروید", "عرض التقدم في شريط إشعارات Android"),
    "Enable" to arrayOf("فعال‌سازی", "فعالول", "فعال‌سازی", "تفعيل"),
    "No active or recent download notifications" to arrayOf("هیچ اعلان دانلود فعال یا تازه‌ای وجود ندارد", "د ډاونلوډ فعاله یا وروستۍ خبرتیا نشته", "هیچ اعلان دانلود فعال یا تازه‌ای وجود ندارد", "لا توجد إشعارات تنزيل نشطة أو حديثة"),
    "Magnet URI or .torrent URL" to arrayOf("پیوند Magnet یا آدرس فایل تورنت", "Magnet URI یا د .torrent لینک", "پیوند Magnet یا آدرس فایل تورنت", "رابط Magnet أو عنوان ملف .torrent"),
    "Download in sequential order (streamable)" to arrayOf("دانلود به ترتیب (قابل پخش هنگام دانلود)", "په پرله‌پسې ډول ډاونلوډ (د خپرېدو وړ)", "دانلود به ترتیب (قابل پخش هنگام دانلود)", "التنزيل بالترتيب (قابل للبث)"),
    "Add Torrent" to arrayOf("افزودن تورنت", "تورنت زیاتول", "افزودن تورنت", "إضافة تورنت"),
    "Engine Concurrency (Unlocked 1..128 Threads)" to arrayOf("هم‌زمانی موتور (۱ تا ۱۲۸ اتصال)", "د انجن هممهالي (۱ تر ۱۲۸ تارونه)", "هم‌زمانی موتور (۱ تا ۱۲۸ اتصال)", "تزامن المحرك (من 1 إلى 128 خيطاً)"),
    "Storage & Category Folders" to arrayOf("حافظه و پوشه‌های دسته‌بندی", "زېرمتون او د کټګورۍ پوښۍ", "حافظه و پوشه‌های دسته‌بندی", "التخزين ومجلدات الفئات"),
    "Default Download Folder" to arrayOf("پوشه پیش‌فرض دانلود", "د ډاونلوډ اصلي پوښۍ", "پوشه پیش‌فرض دانلود", "مجلد التنزيل الافتراضي"),
    "Choose Folder" to arrayOf("انتخاب پوشه", "پوښۍ وټاکئ", "انتخاب پوشه", "اختر مجلداً"),
    "Save Path" to arrayOf("ذخیره مسیر", "لار خوندي کول", "ذخیره مسیر", "حفظ المسار"),
    "Reset" to arrayOf("بازنشانی", "بیا تنظیمول", "بازنشانی", "إعادة ضبط"),
    "Use Category By Default" to arrayOf("استفاده پیش‌فرض از دسته‌بندی", "کټګوري په اصلي ډول کارول", "استفاده پیش‌فرض از دسته‌بندی", "استخدام الفئة افتراضياً"),
    "Background Downloads & Battery Optimization" to arrayOf("دانلود پس‌زمینه و بهینه‌سازی باتری", "شالید ډاونلوډ او د بیټرۍ اصلاح", "دانلود پس‌زمینه و بهینه‌سازی باتری", "التنزيل في الخلفية وتحسين البطارية"),
    "App Updates & Upstream Sync" to arrayOf("به‌روزرسانی برنامه و همگام‌سازی منبع", "د اپ تازه کول او له اصلي سرچینې سره همغږي", "به‌روزرسانی برنامه و همگام‌سازی منبع", "تحديث التطبيق ومزامنة المصدر"),
    "Stable Channel" to arrayOf("نسخه پایدار", "ثابت چینل", "نسخه پایدار", "القناة المستقرة"),
    "Nightly / Bug-Fix" to arrayOf("نسخه آزمایشی شبانه / رفع خطا", "شپنۍ نسخه / د تېروتنو سمون", "نسخه آزمایشی شبانه / رفع خطا", "نسخة ليلية / إصلاح الأخطاء"),
    "Check for Updates" to arrayOf("بررسی به‌روزرسانی", "د تازه‌کولو کتنه", "بررسی به‌روزرسانی", "التحقق من التحديثات"),
    "Update now" to arrayOf("اکنون به‌روزرسانی کن", "اوس تازه کول", "اکنون به‌روزرسانی کن", "حدّث الآن"),
    "Themes, Network & Security" to arrayOf("قالب‌ها، شبکه و امنیت", "بڼې، شبکه او امنیت", "قالب‌ها، شبکه و امنیت", "السمات والشبكة والأمان"),
    "Browser External Download Manager" to arrayOf("مدیر دانلود خارجی مرورگر", "د لټونګر بهرنی ډاونلوډ مدیر", "مدیر دانلود خارجی مرورگر", "مدير التنزيل الخارجي للمتصفح"),
    "Open Android Default Apps Settings" to arrayOf("باز کردن تنظیمات برنامه‌های پیش‌فرض اندروید", "د Android د اصلي اپونو امستنې پرانیستل", "باز کردن تنظیمات برنامه‌های پیش‌فرض اندروید", "فتح إعدادات التطبيقات الافتراضية في Android"),
    "HyperBH Support" to arrayOf("پشتیبانی HyperBH", "د HyperBH ملاتړ", "پشتیبانی HyperBH", "دعم HyperBH"),
    "Contact HyperBH Support on WhatsApp" to arrayOf("تماس با پشتیبانی HyperBH در واتساپ", "په WhatsApp کې د HyperBH ملاتړ سره اړیکه", "تماس با پشتیبانی HyperBH در واتساپ", "تواصل مع دعم HyperBH عبر WhatsApp"),
    "Open Full Credits Page" to arrayOf("مشاهده صفحه کامل درباره برنامه", "د اپ بشپړ معلومات پرانیستل", "مشاهده صفحه کامل درباره برنامه", "فتح صفحة معلومات التطبيق"),
    "HyperBH Download Manager" to arrayOf("مدیر دانلود HyperBH", "د HyperBH ډاونلوډ مدیر", "مدیر دانلود HyperBH", "مدير تنزيل HyperBH"),
    "Email Developer" to arrayOf("ایمیل به توسعه‌دهنده", "پراختیاکوونکي ته برېښنالیک", "ایمیل به توسعه‌دهنده", "مراسلة المطوّر"),
    "GitHub Repo" to arrayOf("مخزن GitHub", "د GitHub زېرمتون", "مخزن GitHub", "مستودع GitHub")
)

@Composable
fun localize(text: String): String {
    val locale = LocalHyperBHLocale.current.lowercase()
    val index = when (locale) {
        "fa-af" -> 0
        "ps", "ps-af" -> 1
        "fa" -> 2
        "ar" -> 3
        else -> -1
    }
    return if (index < 0) text else translations[text]?.get(index) ?: text
}
