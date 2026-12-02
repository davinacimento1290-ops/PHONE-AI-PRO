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
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.content.Context.INPUT_METHOD_SERVICE
import com.phoneaipro.AssistantRepository
import com.phoneaipro.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.core.app.NotificationCompat

/** User-visible foreground overlay for an explicitly approved task plan. */
class FloatingAssistantService : Service() {
    private var windowManager: WindowManager? = null
    private var overlay: android.view.View? = null
    private var statusHistory: List<String> = listOf("PHONE AI PRO • Pronto")
    private var markerView: TextView? = null
    private var approveButton: Button? = null
    private var denyButton: Button? = null
    private var changeStepButton: Button? = null
    private var chatPanel: LinearLayout? = null
    private var chatInput: EditText? = null
    private var chatLog: TextView? = null
    private var chatSendButton: Button? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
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
        if (progress != null) {
            approveButton?.visibility = View.GONE
            denyButton?.visibility = View.GONE
        }
        val tx = intent?.getIntExtra(EXTRA_TARGET_X, -1) ?: -1
        val ty = intent?.getIntExtra(EXTRA_TARGET_Y, -1) ?: -1
        if (tx >= 0 && ty >= 0) showTargetMarker(tx, ty, intent?.getStringExtra(EXTRA_TARGET_LABEL).orEmpty())
        val approvalPrompt = intent?.getStringExtra(EXTRA_APPROVAL_PROMPT)
        if (!approvalPrompt.isNullOrBlank()) showApprovalPrompt(approvalPrompt)
        if (intent?.getBooleanExtra(EXTRA_OPEN_CHAT, false) == true) setChatExpanded(true)
        return START_NOT_STICKY
    }

    private fun showApprovalPrompt(prompt: String) {
        statusHistory = (statusHistory + prompt.take(150)).takeLast(4)
        overlay?.findViewById<TextView>(STATUS_ID)?.text = statusHistory.joinToString("\n") { "• $it" }
        approveButton?.visibility = View.VISIBLE
        denyButton?.visibility = View.VISIBLE
        changeStepButton?.visibility = View.VISIBLE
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
        val marker = markerView ?: TextView(this).apply { text = "🔴"; textSize = 30f; gravity = Gravity.CENTER }.also { view ->
            runCatching { manager.addView(view, params) }.onSuccess { markerView = view }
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
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 10, 12, 10)
            setBackgroundColor(0xEE202632.toInt())
        }
        val status = TextView(this).apply {
            id = STATUS_ID
            text = "PHONE AI PRO • Pronto"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            maxLines = 4
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val approvalControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val utilityControls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val approve = Button(this).apply {
            text = "Executar etapa"
            visibility = View.GONE
            setOnClickListener {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_STEP_APPROVAL, 1).apply()
                visibility = View.GONE
                denyButton?.visibility = View.GONE
                changeStepButton?.visibility = View.GONE
                status.text = "Etapa autorizada por você."
            }
        }
        val deny = Button(this).apply {
            text = "Pular"
            visibility = View.GONE
            setOnClickListener {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_STEP_APPROVAL, 2).apply()
                visibility = View.GONE
                approveButton?.visibility = View.GONE
                changeStepButton?.visibility = View.GONE
                status.text = "Etapa recusada por você."
            }
        }
        val changeStep = Button(this).apply {
            text = "Trocar etapa"
            visibility = View.GONE
            setOnClickListener {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_STEP_APPROVAL, 3).apply()
                visibility = View.GONE
                approveButton?.visibility = View.GONE
                denyButton?.visibility = View.GONE
                status.text = "Pedindo à IA para escolher outra etapa…"
            }
        }
        val chatToggle = Button(this).apply {
            text = "Chat"
            setOnClickListener { setChatExpanded(chatPanel?.visibility != View.VISIBLE) }
        }
        val stop = Button(this).apply {
            text = "Parar"
            setOnClickListener {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_STOP, true).putInt(KEY_STEP_APPROVAL, 2).apply()
                stopSelf()
            }
        }
        approveButton = approve
        denyButton = deny
        changeStepButton = changeStep
        panel.addView(status, LinearLayout.LayoutParams(-1, -2))
        approvalControls.addView(approve, LinearLayout.LayoutParams(0, -2, 1f))
        approvalControls.addView(deny, LinearLayout.LayoutParams(0, -2, 1f))
        utilityControls.addView(changeStep, LinearLayout.LayoutParams(0, -2, 1f))
        utilityControls.addView(chatToggle, LinearLayout.LayoutParams(0, -2, 1f))
        utilityControls.addView(stop, LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(approvalControls, LinearLayout.LayoutParams(-1, -2))
        controls.addView(utilityControls, LinearLayout.LayoutParams(-1, -2))
        panel.addView(controls, LinearLayout.LayoutParams(-1, -2))

        val chat = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 8, 0, 0)
        }
        val transcript = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 12f
            text = "Chat de conversa: envie mensagens para a IA sem executar ações no celular. Para controlar apps, inicie uma tarefa separada e aprove cada etapa."
            maxLines = 8
        }
        chatLog = transcript
        chat.addView(ScrollView(this).apply {
            addView(transcript)
        }, LinearLayout.LayoutParams(-1, 110))
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val messageInput = EditText(this).apply {
            hint = "Enviar mensagem para a IA…"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFFB8C0CC.toInt())
            textSize = 14f
            maxLines = 3
            setSingleLine(false)
        }
        chatInput = messageInput
        val send = Button(this).apply {
            text = "Enviar"
            setOnClickListener { sendChatMessage() }
        }
        chatSendButton = send
        composer.addView(messageInput, LinearLayout.LayoutParams(0, -2, 1f))
        composer.addView(send, LinearLayout.LayoutParams(-2, -2))
        chat.addView(composer, LinearLayout.LayoutParams(-1, -2))
        chatPanel = chat
        panel.addView(chat, LinearLayout.LayoutParams(-1, -2))
        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            (320 * resources.displayMetrics.density).toInt(), -2, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 16
            y = 180
        }
        status.text = statusHistory.joinToString("\n") { "• $it" }
        overlayParams = params
        runCatching { windowManager?.addView(panel, params) }
            .onSuccess { overlay = panel }
            .onFailure { stopSelf() }
    }

    private fun setChatExpanded(expanded: Boolean) {
        val panel = chatPanel ?: return
        panel.visibility = if (expanded) View.VISIBLE else View.GONE
        val params = overlayParams ?: return
        if (expanded) {
            params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
            chatInput?.requestFocus()
            chatInput?.postDelayed({
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                    ?.showSoftInput(chatInput, InputMethodManager.SHOW_IMPLICIT)
            }, 180L)
        } else {
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(chatInput?.windowToken, 0)
        }
        runCatching { windowManager?.updateViewLayout(overlay, params) }
    }

    private fun sendChatMessage() {
        val field = chatInput ?: return
        val prompt = field.text?.toString()?.trim().orEmpty()
        if (prompt.isBlank()) return
        field.setText("")
        chatSendButton?.isEnabled = false
        appendChat("Você: $prompt")
        serviceScope.launch {
            try {
                val prefs = getSharedPreferences("phone_ai_pro_settings", Context.MODE_PRIVATE)
                val provider = prefs.getString("provider", "openrouter") ?: "openrouter"
                val apiUrl = prefs.getString("api_base_url", BuildConfig.API_BASE_URL)
                    ?: BuildConfig.API_BASE_URL
                val reply = AssistantRepository().send(prompt, emptyList(), provider, apiUrl)
                appendChat("PHONE AI PRO: $reply")
            } catch (error: Exception) {
                appendChat("Falha no chat: ${error.message ?: "não foi possível responder."}")
            } finally {
                chatSendButton?.isEnabled = true
            }
        }
    }

    private fun appendChat(line: String) {
        val log = chatLog ?: return
        log.text = (log.text.toString() + "\n\n" + line).takeLast(5000)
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
        approveButton = null
        denyButton = null
        changeStepButton = null
        chatPanel = null
        chatInput = null
        chatLog = null
        chatSendButton = null
        overlayParams = null
        serviceScope.cancel()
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
        private const val EXTRA_APPROVAL_PROMPT = "approval_prompt"
        private const val EXTRA_OPEN_CHAT = "open_chat"
        private const val KEY_STEP_APPROVAL = "step_approval"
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

        fun openChat(context: Context): Boolean {
            if (!Settings.canDrawOverlays(context)) return false
            val intent = Intent(context, FloatingAssistantService::class.java)
                .putExtra(EXTRA_OPEN_CHAT, true)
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

        suspend fun requestStepApproval(context: Context, prompt: String): com.phoneaipro.agent.AgentApprovalDecision {
            if (!Settings.canDrawOverlays(context)) return com.phoneaipro.agent.AgentApprovalDecision.STOP
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putInt(KEY_STEP_APPROVAL, 0).apply()
            val intent = Intent(context, FloatingAssistantService::class.java)
                .putExtra(EXTRA_APPROVAL_PROMPT, prompt.take(150))
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            // Approval does not expire while the user is reading the proposed action.
            // The Parar control, refusal button and coroutine cancellation remain available.
            var decision = com.phoneaipro.agent.AgentApprovalDecision.STOP
            var decided = false
            while (!decided && !isStopRequested(context)) {
                when (prefs.getInt(KEY_STEP_APPROVAL, 0)) {
                    1 -> { decision = com.phoneaipro.agent.AgentApprovalDecision.APPROVE; decided = true }
                    2 -> { decision = com.phoneaipro.agent.AgentApprovalDecision.STOP; decided = true }
                    3 -> { decision = com.phoneaipro.agent.AgentApprovalDecision.REPLAN; decided = true }
                    else -> delay(120L)
                }
            }
            prefs.edit().putInt(KEY_STEP_APPROVAL, 0).apply()
            return if (isStopRequested(context)) com.phoneaipro.agent.AgentApprovalDecision.STOP else decision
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
