package com.hyperstream.downloadmanager.service

import android.app.Service
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.hyperstream.downloadmanager.ui.MainActivity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.hyperstream.downloadmanager.core.DownloadItemUi
import com.hyperstream.downloadmanager.core.MdmRepository
import com.hyperstream.downloadmanager.core.YtDlpDownloadUi
import com.hyperstream.downloadmanager.core.YtDlpEngineManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Small, permission-gated overlay for active HyperBH and yt-dlp transfers. */
class HyperBHFloatingOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var windowManager: WindowManager
    private var panel: LinearLayout? = null
    private var title: TextView? = null
    private var detail: TextView? = null
    private var progress: ProgressBar? = null
    private var controls: LinearLayout? = null
    private var collapsed = false
    private var activeNative: DownloadItemUi? = null
    private var activeYt: YtDlpDownloadUi? = null
    private var params: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !android.provider.Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        ensureForegroundNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        buildPanel()
        val repo = MdmRepository.forContext(this)
        scope.launch {
            repo.uiState.collectLatest { state ->
                activeNative = state.downloads.firstOrNull { it.status in setOf("Downloading", "Probing", "Paused", "Queued") }
                render()
            }
        }
        scope.launch {
            YtDlpEngineManager.downloads.collectLatest { list ->
                activeYt = list.firstOrNull { it.status !in setOf("Completed", "Failed", "Cancelled") }
                render()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun ensureForegroundNotification() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(OVERLAY_CHANNEL_ID, "HyperBH floating controls", NotificationManager.IMPORTANCE_LOW))
        }
        val pendingIntent = PendingIntent.getActivity(this, 7102, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0))
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, OVERLAY_CHANNEL_ID) else Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("HyperBH floating controls").setContentText("Floating download controls are active").setContentIntent(pendingIntent).setOngoing(true).setCategory(Notification.CATEGORY_SERVICE).build()
        startForeground(OVERLAY_NOTIFICATION_ID, notification)
    }

    private fun buildPanel() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(0xEE171923.toInt())
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        title = TextView(this).apply {
            text = "HyperBH downloads"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
        }
        val collapse = Button(this).apply {
            text = "—"
            setOnClickListener {
                collapsed = !collapsed
                controls?.visibility = if (collapsed) View.GONE else View.VISIBLE
                detail?.visibility = if (collapsed) View.GONE else View.VISIBLE
                progress?.visibility = if (collapsed) View.GONE else View.VISIBLE
            }
        }
        val close = Button(this).apply {
            text = "×"
            setOnClickListener {
                getSharedPreferences("hyperbh_download_preferences", MODE_PRIVATE)
                    .edit().putBoolean("floating_overlay_enabled", false).apply()
                stopSelf()
            }
        }
        header.addView(title, LinearLayout.LayoutParams(0, dp(36), 1f))
        header.addView(collapse)
        header.addView(close)
        root.addView(header)
        detail = TextView(this).apply {
            setTextColor(0xFFE2E8F0.toInt())
            textSize = 12f
        }
        root.addView(detail)
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(5)))
        controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val pause = Button(this).apply {
            text = "Pause / Resume"
            setOnClickListener {
                val native = activeNative
                if (native != null) {
                    MdmRepository.forContext(this@HyperBHFloatingOverlayService).togglePauseResume(native.id)
                } else {
                    activeYt?.let { item ->
                        if (item.status == "Paused") YtDlpEngineManager.resume(item.id) else YtDlpEngineManager.pause(item.id)
                    }
                }
            }
        }
        val stop = Button(this).apply {
            text = "Stop"
            setOnClickListener {
                val native = activeNative
                if (native != null) {
                    MdmRepository.forContext(this@HyperBHFloatingOverlayService).cancelDownload(native.id, deleteFile = false)
                } else {
                    activeYt?.let { YtDlpEngineManager.cancel(it.id) }
                }
            }
        }
        controls?.addView(pause, LinearLayout.LayoutParams(0, dp(42), 1f))
        controls?.addView(stop, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(controls)
        root.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var initialX = 0
            private var initialY = 0
            override fun onTouch(v: View, event: MotionEvent): Boolean {
                val lp = params ?: return false
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = event.rawX.toInt(); startY = event.rawY.toInt()
                        initialX = lp.x; initialY = lp.y
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = initialX + event.rawX.toInt() - startX
                        lp.y = initialY + event.rawY.toInt() - startY
                        runCatching { windowManager.updateViewLayout(root, lp) }
                        return true
                    }
                }
                return false
            }
        })
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(80)
            width = resources.displayMetrics.widthPixels - dp(28)
        }
        panel = root
        runCatching { windowManager.addView(root, params) }.onFailure { stopSelf() }
    }

    private fun render() {
        val native = activeNative
        val yt = activeYt
        if (native == null && yt == null) {
            panel?.visibility = View.GONE
            return
        }
        panel?.visibility = View.VISIBLE
        if (native != null) {
            val pct = (native.progressFraction * 100f).roundToInt()
            title?.text = "HyperBH • ${native.name}"
            detail?.text = "${native.status} • $pct% • ${formatSpeed(native.speedBps)}"
            progress?.progress = pct
        } else if (yt != null) {
            val pct = yt.progress.roundToInt().coerceIn(0, 100)
            title?.text = "yt-dlp • ${yt.url.substringAfterLast('/').take(32)}"
            detail?.text = "${yt.status} • $pct% • ${formatSpeed(yt.speedBytesPerSecond)}"
            progress?.progress = pct
        }
    }

    private fun formatSpeed(value: Long): String = String.format("%.2f MB/s", value / (1024.0 * 1024.0))
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

    override fun onDestroy() {
        scope.cancel()
        panel?.let { runCatching { windowManager.removeView(it) } }
        panel = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val OVERLAY_CHANNEL_ID = "hyperbh_floating_controls"
        private const val OVERLAY_NOTIFICATION_ID = 7102
        fun start(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || android.provider.Settings.canDrawOverlays(context)) {
                val serviceIntent = Intent(context, HyperBHFloatingOverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(serviceIntent) else context.startService(serviceIntent)
            }
        }
        fun stop(context: Context) {
            context.stopService(Intent(context, HyperBHFloatingOverlayService::class.java))
        }
    }
}
