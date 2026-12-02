package com.phoneaipro.phoneuse

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

/** User-visible foreground overlay for an explicitly approved task plan. */
class FloatingAssistantService : Service() {
    private var windowManager: WindowManager? = null
    private var overlay: android.view.View? = null
    private var statusHistory: List<String> = listOf("PHONE AI PRO • Pronto")
    private var markerView: TextView? = null
    private val markerHandler = Handler(Looper.getMainLooper())
    private var clearMarker: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, notification())
        if (Settings.canDrawOverlays(this)) showOverlay() else stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val progress = intent?.getStringExtra(EXTRA_STATUS)
        val task = intent?.getStringExtra(EXTRA_TASK)
        val status = (progress ?: task ?: "PHONE AI PRO ativo").take(180)
        statusHistory = if (progress != null) (statusHistory + status).takeLast(4) else listOf(status)
        overlay?.findViewById<TextView>(STATUS_ID)?.text = statusHistory.joinToString("\n") { "• $it" }
        val tx = intent?.getIntExtra(EXTRA_TARGET_X, -1) ?: -1
        val ty = intent?.getIntExtra(EXTRA_TARGET_Y, -1) ?: -1
        if (tx >= 0 && ty >= 0) showTargetMarker(tx, ty, intent?.getStringExtra(EXTRA_TARGET_LABEL).orEmpty())
        return START_NOT_STICKY
    }

    private fun showTargetMarker(centerX: Int, centerY: Int, label: String) {
        val manager = windowManager ?: return
        val size = (52 * resources.displayMetrics.density).toInt()
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(size, size, type, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (centerX - size / 2).coerceAtLeast(0)
            y = (centerY - size / 2).coerceAtLeast(0)
        }
        val marker = markerView ?: TextView(this).apply { text = "🔴"; textSize = 30f; gravity = Gravity.CENTER }.also {
            runCatching { manager.addView(it, params) }.onSuccess { markerView = it }
        }
        if (markerView === marker) runCatching { manager.updateViewLayout(marker, params) }
        if (label.isNotBlank()) {
            statusHistory = (statusHistory + "PONTO DE TOQUE: ${label.take(60)}").takeLast(4)
            overlay?.findViewById<TextView>(STATUS_ID)?.text = statusHistory.joinToString("\n") { "• $it" }
        }
        clearMarker?.let(markerHandler::removeCallbacks)
        val clear = Runnable { markerView?.let { runCatching { manager.removeView(it) } }; markerView = null; clearMarker = null }
        clearMarker = clear
        markerHandler.postDelayed(clear, 1000L)
    }

    private fun showOverlay() {
        if (overlay != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20, 12, 12, 12)
            setBackgroundColor(0xEE202632.toInt())
        }
        val status = TextView(this).apply {
            id = STATUS_ID
            text = "PHONE AI PRO • Pronto"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            maxLines = 4
        }
        val stop = Button(this).apply {
            text = "Parar"
            setOnClickListener {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_STOP, true).apply()
                stopSelf()
            }
        }
        panel.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        panel.addView(stop, LinearLayout.LayoutParams(-2, -2))
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            -2, -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 16
            y = 180
        }
        status.text = statusHistory.joinToString("\n") { "• $it" }
        runCatching { windowManager?.addView(panel, params) }
            .onSuccess { overlay = panel }
            .onFailure { stopSelf() }
    }

    private fun notification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("PHONE AI PRO ativo")
            .setContentText("Assistente de tarefas em execução.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Phone Use", NotificationManager.IMPORTANCE_LOW)
                )
        }
    }

    override fun onDestroy() {
        overlay?.let { view -> runCatching { windowManager?.removeView(view) } }
        overlay = null
        clearMarker?.let(markerHandler::removeCallbacks)
        markerView?.let { view -> runCatching { windowManager?.removeView(view) } }
        markerView = null
        windowManager = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "phone_use_tasks"
        private const val NOTIFICATION_ID = 4201
        private const val EXTRA_TASK = "task"
        private const val EXTRA_STATUS = "status"
        private const val EXTRA_TARGET_X = "target_x"
        private const val EXTRA_TARGET_Y = "target_y"
        private const val EXTRA_TARGET_LABEL = "target_label"
        private const val PREFS = "phone_ai_pro_agent"
        private const val KEY_STOP = "stop_requested"
        private const val STATUS_ID = 0x504149

        fun beginTask(context: Context, task: String): Boolean {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_STOP, false).apply()
            return start(context, task)
        }

        fun start(context: Context, task: String): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, FloatingAssistantService::class.java).putExtra(EXTRA_TASK, task)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
            return true
        }

        fun updateStatus(context: Context, status: String) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingAssistantService::class.java)
                .putExtra(EXTRA_STATUS, status.take(180))
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }

        fun showTarget(context: Context, x: Int, y: Int, label: String) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, FloatingAssistantService::class.java)
                .putExtra(EXTRA_TARGET_X, x).putExtra(EXTRA_TARGET_Y, y).putExtra(EXTRA_TARGET_LABEL, label.take(80))
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_STOP, true).apply()
            context.stopService(Intent(context, FloatingAssistantService::class.java))
        }

        fun isStopRequested(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_STOP, false)
    }
}
