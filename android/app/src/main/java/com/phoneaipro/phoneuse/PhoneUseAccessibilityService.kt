package com.phoneaipro.phoneuse

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.os.Build
import android.graphics.Path
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.phoneaipro.security.FinancialAppGuard
import com.phoneaipro.phoneuse.engine.AccessibilityTreeReader
import com.phoneaipro.phoneuse.engine.ScreenSnapshot
import com.phoneaipro.phoneuse.engine.ScreenBusy
import com.phoneaipro.phoneuse.engine.TreeCompressor
import com.phoneaipro.phoneuse.engine.UiNode
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.text.Normalizer
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

data class SafeScreenSnapshot(
    val allowed: Boolean,
    val content: String = "",
    val reason: String? = null,
    val busy: Boolean = false,
    val blank: Boolean = false
)

/**
 * Screen reader and restricted action bridge.
 * Password values are never read. Financial or incomplete screens fail closed.
 * Text entry is limited to visible search/address fields; submit is never performed.
 */
class PhoneUseAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        activeService = WeakReference(this)
    }

    override fun onDestroy() {
        if (activeService?.get() === this) activeService = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        screenRevision.incrementAndGet()
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED
        ) return

        val inspection = inspectActiveScreen()
        if (inspection == null) {
            val packageName = event.packageName?.toString().orEmpty()
            announceOnce(packageName, "Tela não verificável. A automação foi bloqueada.")
            return
        }
        try {
            val decision = FinancialAppGuard.inspect(
                inspection.packageName,
                inspection.visibleTexts,
                inspection.complete
            )
            if (decision.blocked) announceOnce(inspection.packageName, decision.reason)
            else resetAnnouncement(inspection.packageName)
        } finally {
            inspection.recycle()
        }
    }

    override fun onInterrupt() = Unit

    private fun announceOnce(packageName: String, reason: String?) {
        val message = reason ?: "Tela não verificável. A navegação foi bloqueada."
        val key = "$packageName|$message"
        if (key == lastAnnouncement) return
        lastAnnouncement = key
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
    }

    private fun resetAnnouncement(packageName: String) {
        if (lastAnnouncement?.startsWith("$packageName|") == true) lastAnnouncement = null
    }

    private data class Inspection(
        val packageName: String,
        val nodes: List<AccessibilityNodeInfo>,
        val visibleTexts: List<CharSequence?>,
        val lines: List<String>,
        val complete: Boolean
    ) {
        fun recycle() {
            nodes.forEach { runCatching { it.recycle() } }
        }
    }

    /**
     * Keeps the live nodes only for the duration of one local operation. Editable field values
     * are deliberately omitted from the screen context; only their hint/label is exposed.
     */
    private fun inspectActiveScreen(): Inspection? {
        // Prefer the real application window over the PHONE AI PRO floating overlay.
        // rootInActiveWindow can point at the overlay and falsely hide the app underneath.
        val appWindow = windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION && it.isActive
        } ?: windows.firstOrNull {
            it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
        }
        val root = appWindow?.root ?: rootInActiveWindow ?: return null
        val packageName = root.packageName?.toString().orEmpty()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        val nodes = ArrayList<AccessibilityNodeInfo>()
        val visibleTexts = ArrayList<CharSequence?>()
        val lines = ArrayList<String>()
        var chars = 0
        var index = 0
        var truncatedLines = false
        var complete = false
        queue.add(root)

        try {
            while (queue.isNotEmpty() && nodes.size < MAX_NODES && chars < MAX_TEXT_LENGTH) {
                val node = queue.removeFirst()
                nodes.add(node)
                if (node.isVisibleToUser && !node.isPassword) {
                    val editable = node.isEditable
                    val label = if (editable) {
                        val fieldLabels = listOfNotNull(
                            node.hintText?.toString(),
                            node.contentDescription?.toString()
                        ).filter { it.isNotBlank() }
                        fieldLabels.firstOrNull { SEARCH_FIELD_WORDS.containsMatchIn(it) }
                            ?: if (isSearchField(node)) "Campo de pesquisa"
                            else fieldLabels.firstOrNull().orEmpty()
                    } else {
                        listOfNotNull(
                            node.text?.toString(),
                            node.contentDescription?.toString(),
                            node.hintText?.toString()
                        ).joinToString(" ").trim()
                    }

                    if (!editable) {
                        node.text?.toString()?.let {
                            visibleTexts.add(it)
                            chars += it.length
                        }
                    }
                    node.contentDescription?.toString()?.let {
                        visibleTexts.add(it)
                        chars += it.length
                    }
                    node.hintText?.toString()?.let {
                        visibleTexts.add(it)
                        chars += it.length
                    }

                    if (label.isNotBlank()) {
                        if (lines.size < MAX_SCREEN_LINES) {
                            index++
                            val flags = buildList {
                                if (node.isClickable) add("clickable")
                                if (editable) add("editable")
                                if (node.isScrollable) add("scrollable")
                            }.joinToString(" ")
                            lines.add("[$index] " + label.take(180) + if (flags.isBlank()) "" else " ($flags)")
                            chars += label.length
                        } else {
                            truncatedLines = true
                        }
                    }
                }
                for (childIndex in 0 until node.childCount) {
                    node.getChild(childIndex)?.let(queue::addLast)
                }
            }
            complete = queue.isEmpty() && nodes.isNotEmpty() && chars < MAX_TEXT_LENGTH && !truncatedLines
            while (queue.isNotEmpty()) nodes.add(queue.removeFirst())
            return Inspection(packageName, nodes, visibleTexts, lines, complete)
        } catch (_: Exception) {
            while (queue.isNotEmpty()) nodes.add(queue.removeFirst())
            nodes.forEach { runCatching { it.recycle() } }
            return null
        }
    }

    private fun normalize(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun labels(node: AccessibilityNodeInfo): List<String> = listOfNotNull(
        node.text?.toString(),
        node.contentDescription?.toString(),
        node.hintText?.toString()
    ).filter { it.isNotBlank() }

    private fun matchesTarget(node: AccessibilityNodeInfo, target: String): Boolean {
        val wanted = normalize(target)
        return wanted.isNotBlank() && labels(node).any { label ->
            val actual = normalize(label)
            actual == wanted || actual.contains(wanted)
        }
    }

    private fun isSearchField(node: AccessibilityNodeInfo): Boolean {
        val identity = (labels(node) + listOfNotNull(
            node.viewIdResourceName,
            node.className?.toString()
        )).joinToString(" ")
        return SEARCH_FIELD_WORDS.containsMatchIn(identity)
    }

    private fun matchesSearchFieldTarget(node: AccessibilityNodeInfo, target: String): Boolean {
        if (matchesTarget(node, target)) return true
        val genericSearchLabels = setOf("campo de pesquisa", "campo de busca", "pesquisar", "pesquisa", "buscar", "search")
        return normalize(target) in genericSearchLabels && isSearchField(node)
    }

    private fun hasClickableAncestor(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable) return true
        var parent = node.parent ?: return false
        repeat(MAX_PARENT_DEPTH) {
            if (parent.isVisibleToUser && parent.isClickable) {
                parent.recycle()
                return true
            }
            val next = parent.parent
            parent.recycle()
            parent = next ?: return false
        }
        parent.recycle()
        return false
    }

    /** A compressed button label can come from its child TextView, not the clickable parent. */
    private fun hasMatchingDescendantLabel(
        node: AccessibilityNodeInfo,
        expected: String,
        depth: Int = 0
    ): Boolean {
        val wanted = normalize(expected)
        if (wanted.isBlank() || depth > MAX_PARENT_DEPTH) return false
        if (labels(node).any { actual ->
            val normalized = normalize(actual)
            normalized == wanted || (normalized.isNotBlank() && wanted.contains(normalized))
        }) return true
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            val found = try {
                child.isVisibleToUser && !child.isPassword &&
                    hasMatchingDescendantLabel(child, expected, depth + 1)
            } finally {
                runCatching { child.recycle() }
            }
            if (found) return true
        }
        return false
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        var parent = node.parent ?: return false
        repeat(MAX_PARENT_DEPTH) {
            if (parent.isClickable) {
                val success = parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                parent.recycle()
                return success
            }
            val next = parent.parent
            parent.recycle()
            parent = next ?: return false
        }
        parent.recycle()
        return false
    }

    private fun safeTap(target: String): String {
        if (target.isBlank() || target.length > MAX_TARGET_LENGTH) return "ERRO: Controle inválido."
        if (BLOCKED_TAP_WORDS.containsMatchIn(target)) {
            return "ERRO: Esse controle pode enviar, comprar, excluir, confirmar ou alterar algo sensível. A ação foi bloqueada."
        }
        val inspection = inspectActiveScreen() ?: return "ERRO: Não foi possível ler a tela atual."
        try {
            val decision = FinancialAppGuard.inspect(
                inspection.packageName, inspection.visibleTexts, inspection.complete
            )
            if (decision.blocked) return "ERRO: " + (decision.reason ?: "Tela bloqueada por segurança.")
            val matchingNodes = inspection.nodes.filter {
                it.isVisibleToUser && !it.isPassword && matchesTarget(it, target) && hasClickableAncestor(it)
            }
            // Prefer an exact visible label. Substring matches are a fallback only when they
            // identify exactly one candidate; ambiguous labels must never trigger a tap.
            val normalizedTarget = normalize(target)
            val exactCandidates = matchingNodes.filter { node ->
                labels(node).any { normalize(it) == normalizedTarget }
            }
            val candidates = exactCandidates.ifEmpty { matchingNodes }
            if (candidates.size != 1) {
                return if (candidates.isEmpty()) "ERRO: Não encontrei um controle clicável chamado '$target' nesta tela."
                else "ERRO: O rótulo '$target' corresponde a mais de um controle; toque cancelado para evitar clicar no botão errado."
            }
            val selected = candidates.single()
            if (labels(selected).any { BLOCKED_TAP_WORDS.containsMatchIn(it) }) {
                return "ERRO: O rótulo real do controle indica uma ação sensível; o toque foi bloqueado."
            }
            val targetBounds = android.graphics.Rect()
            selected.getBoundsInScreen(targetBounds)
            FloatingAssistantService.showTarget(
                this, targetBounds.centerX(), targetBounds.centerY(), target
            )
            return if (clickNodeOrParent(selected)) "OK: Toque realizado em '$target'."
            else "ERRO: O Android recusou o toque em '$target'."
        } finally {
            inspection.recycle()
        }
    }

    /** Resolve the numbered element from a fresh tree; indices are never reused across screens. */
    private fun safeTapByIndex(index: Int): String {
        if (index !in 1..MAX_SCREEN_ELEMENTS) return "ERRO: Número de elemento inválido."
        val metrics = resources.displayMetrics
        val snapshot = runCatching {
            AccessibilityTreeReader(this).snapshot(
                metrics.widthPixels, metrics.heightPixels, metrics.density,
                SystemClock.uptimeMillis() + SCREEN_READ_BUDGET_MS,
                AccessibilityTreeReader.MAX_NODES
            )
        }.getOrNull() ?: return "ERRO: Não foi possível reconstruir a tela."
        if (snapshot.truncated || snapshot.activeIsSystem ||
            snapshot.packageName.isNullOrBlank()
        ) return "ERRO: A tela mudou ou está incompleta; atualize os elementos antes de tocar."
        val visibleTexts = ArrayList<CharSequence?>()
        fun collect(node: UiNode) {
            if (!node.visibleToUser || node.covered || node.password) return
            if (!node.editable) node.text?.let(visibleTexts::add)
            node.contentDescription?.let(visibleTexts::add)
            node.hint?.let(visibleTexts::add)
            node.children.forEach(::collect)
        }
        snapshot.roots.forEach(::collect)
        val decision = FinancialAppGuard.inspect(snapshot.packageName, visibleTexts, inspectionComplete = true)
        if (decision.blocked) return "ERRO: " + (decision.reason ?: "Tela bloqueada por segurança.")
        val compressed = TreeCompressor.compress(snapshot, maxElements = MAX_SCREEN_ELEMENTS)
        val modelNode = compressed.elements[index]
            ?: return "ERRO: O elemento [$index] não existe mais. Leia a tela novamente."
        val label = compressed.fullLabels[index].orEmpty()
        if (label.isBlank() || BLOCKED_TAP_WORDS.containsMatchIn(label) ||
            !modelNode.isActionable || modelNode.password || modelNode.covered
        ) return "ERRO: O elemento [$index] não é uma ação segura."
        val live = AccessibilityTreeReader(this).resolve(modelNode)
            ?: return "ERRO: O elemento [$index] mudou de posição; toque cancelado."
        try {
            val liveLabels = labels(live)
            if (!live.isVisibleToUser || live.isPassword ||
                !hasMatchingDescendantLabel(live, label) ||
                liveLabels.any { BLOCKED_TAP_WORDS.containsMatchIn(it) } ||
                !hasClickableAncestor(live)
            ) return "ERRO: O controle atual mudou ou não corresponde ao elemento numerado."
            val targetBounds = android.graphics.Rect()
            live.getBoundsInScreen(targetBounds)
            FloatingAssistantService.showTarget(
                this, targetBounds.centerX(), targetBounds.centerY(), "Elemento [$index]: $label"
            )
            return if (clickNodeOrParent(live)) "OK: Toque realizado no elemento [$index]."
            else "ERRO: O Android recusou o toque no elemento [$index]."
        } finally {
            runCatching { live.recycle() }
        }
    }

    /**
     * Captures a user-visible display screenshot and overlays the numbered accessibility targets.
     * Android secure-window capture failures are returned as null; no alternate capture path is attempted.
     */
    @Suppress("NewApi")
    private suspend fun captureMarkedScreenshot(): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val inspection = inspectActiveScreen() ?: return null
        try {
            // Screenshot eligibility is based on the verified foreground package, not on
            // whether the game publishes accessibility labels. Preserve text-based financial
            // detection when text exists; never capture known financial packages.
            val packageDecision = FinancialAppGuard.inspectPackage(inspection.packageName)
            if (packageDecision.blocked) return null
            if (inspection.visibleTexts.any { !it.isNullOrBlank() }) {
                val textDecision = FinancialAppGuard.inspect(
                    inspection.packageName, inspection.visibleTexts, inspectionComplete = inspection.complete
                )
                if (textDecision.blocked) return null
            }
        } finally {
            inspection.recycle()
        }

        val metrics = resources.displayMetrics
        val snapshot = runCatching {
            AccessibilityTreeReader(this).snapshot(
                metrics.widthPixels, metrics.heightPixels, metrics.density,
                SystemClock.uptimeMillis() + SCREEN_READ_BUDGET_MS,
                AccessibilityTreeReader.MAX_NODES
            )
        }.getOrNull() ?: return null
        if (snapshot.activeIsSystem || snapshot.packageName.isNullOrBlank() ||
            FinancialAppGuard.inspectPackage(snapshot.packageName).blocked
        ) return null

        val safeTexts = ArrayList<CharSequence?>()
        fun collect(node: UiNode) {
            if (!node.visibleToUser || node.covered || node.password) return
            if (!node.editable) node.text?.let(safeTexts::add)
            node.contentDescription?.let(safeTexts::add)
            node.hint?.let(safeTexts::add)
            node.children.forEach(::collect)
        }
        snapshot.roots.forEach(::collect)
        if (safeTexts.any { !it.isNullOrBlank() } &&
            FinancialAppGuard.inspect(snapshot.packageName, safeTexts, inspectionComplete = true).blocked
        ) return null

        val compressed = TreeCompressor.compress(snapshot, maxElements = MAX_SCREEN_ELEMENTS)
        val marks = compressed.elements.entries.take(MAX_SCREEN_MARKS).map { (index, node) ->
            ScreenMark(index, node.uncovered ?: node.bounds)
        }
        return suspendCancellableCoroutine { continuation ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    screenshotExecutor,
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                            val buffer = screenshot.hardwareBuffer
                            var bitmap: Bitmap? = null
                            try {
                                val hardware = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                                val copy = hardware?.copy(Bitmap.Config.ARGB_8888, true)
                                hardware?.recycle()
                                bitmap = copy
                            } catch (_: Throwable) {
                                bitmap = null
                            } finally {
                                buffer.close()
                            }
                            val bytes = bitmap?.let { source ->
                                try {
                                    val longest = maxOf(source.width, source.height)
                                    val scaled = if (longest > MAX_SCREENSHOT_EDGE) {
                                        val factor = MAX_SCREENSHOT_EDGE.toFloat() / longest
                                        Bitmap.createScaledBitmap(
                                            source,
                                            (source.width * factor).toInt().coerceAtLeast(1),
                                            (source.height * factor).toInt().coerceAtLeast(1),
                                            true
                                        )
                                    } else source
                                    MarkPainter.paint(
                                        scaled, marks,
                                        scaled.width.toFloat() / source.width
                                    )
                                    ByteArrayOutputStream().use { output ->
                                        scaled.compress(Bitmap.CompressFormat.JPEG, SCREENSHOT_JPEG_QUALITY, output)
                                        output.toByteArray()
                                    }.also {
                                        if (scaled !== source) scaled.recycle()
                                        source.recycle()
                                    }
                                } catch (_: Throwable) {
                                    source.recycle()
                                    null
                                }
                            }
                            if (continuation.isActive) continuation.resume(bytes)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (continuation.isActive) continuation.resume(null)
                        }
                    }
                )
            } catch (_: Throwable) {
                if (continuation.isActive) continuation.resume(null)
            }
        }
    }

    private suspend fun safeGesture(block: () -> GestureDescription?): String {
        val inspection = inspectActiveScreen()
            ?: return "ERRO: Não foi possível verificar a tela antes do gesto."
        try {
            if (!inspection.complete) return "ERRO: A identificação do aplicativo está incompleta; gesto cancelado."
            val packageDecision = FinancialAppGuard.inspectPackage(inspection.packageName)
            if (packageDecision.blocked) {
                return "ERRO: " + (packageDecision.reason ?: "Gesto bloqueado pela proteção.")
            }
            // Canvas-based games may have no accessible labels. Permit only user-approved
            // visual gestures in a verified non-financial app; retain transaction-text checks.
            if (inspection.visibleTexts.any { !it.isNullOrBlank() }) {
                val textDecision = FinancialAppGuard.inspect(
                    inspection.packageName, inspection.visibleTexts, inspectionComplete = true
                )
                if (textDecision.blocked) {
                    return "ERRO: " + (textDecision.reason ?: "Gesto bloqueado pela proteção.")
                }
            }
            val gesture = block() ?: return "ERRO: Coordenadas ou limites do gesto inválidos."
            return suspendCancellableCoroutine { continuation ->
                val accepted = dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) continuation.resume("OK: Gesto concluído pelo Android.")
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) continuation.resume("ERRO: O Android cancelou o gesto antes da conclusão.")
                        }
                    },
                    null
                )
                if (!accepted && continuation.isActive) {
                    continuation.resume("ERRO: O Android recusou o gesto.")
                }
            }
        } catch (_: Exception) {
            return "ERRO: Não foi possível executar o gesto."
        } finally {
            inspection.recycle()
        }
    }

    private fun gestureEdges(): EdgeGuard.Edges {
        val metrics = resources.displayMetrics
        fun dp(value: Int) = (value * metrics.density).toInt().coerceAtLeast(1)
        return EdgeGuard.Edges(
            metrics.widthPixels, metrics.heightPixels,
            side = dp(24), top = dp(24), bottom = dp(32)
        )
    }

    private fun gesturePath(stroke: EdgeGuard.Stroke): Path = Path().apply {
        moveTo(stroke.x1.toFloat(), stroke.y1.toFloat())
        lineTo(stroke.x2.toFloat(), stroke.y2.toFloat())
    }

    private fun normalizedX(value: Int): Int {
        val width = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        return ((value.coerceIn(0, 10000) / 10000.0) * (width - 1)).toInt()
    }

    private fun normalizedY(value: Int): Int {
        val height = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return ((value.coerceIn(0, 10000) / 10000.0) * (height - 1)).toInt()
    }

    private suspend fun safeSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): String {
        if (durationMs !in MIN_GESTURE_MS..MAX_GESTURE_MS) return "ERRO: Duração do gesto inválida."
        return safeGesture {
            val e = gestureEdges()
            val stroke = EdgeGuard.keepOff(
                EdgeGuard.Stroke(normalizedX(x1), normalizedY(y1), normalizedX(x2), normalizedY(y2)),
                e.width, e.height, e.side, e.top, e.bottom
            )
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(gesturePath(stroke), 0, durationMs))
                .build()
        }
    }

    private suspend fun safePinch(x: Int, y: Int, zoomIn: Boolean, durationMs: Long): String {
        if (durationMs !in MIN_GESTURE_MS..MAX_GESTURE_MS) return "ERRO: Duração do gesto inválida."
        return safeGesture {
            val e = gestureEdges()
            val (a, b) = EdgeGuard.pinch(
                normalizedX(x), normalizedY(y), zoomIn, e.width, e.height, e.side, e.top, e.bottom
            )
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(gesturePath(a), 0, durationMs))
                .addStroke(GestureDescription.StrokeDescription(gesturePath(b), 0, durationMs))
                .build()
        }
    }

    private suspend fun safeRotate(x: Int, y: Int, degrees: Int, durationMs: Long): String {
        if (durationMs !in MIN_GESTURE_MS..MAX_GESTURE_MS) return "ERRO: Duração do gesto inválida."
        return safeGesture {
            val e = gestureEdges()
            val plan = e.rotate(normalizedX(x), normalizedY(y), degrees) ?: return@safeGesture null
            fun arc(startAngle: Float) = Path().apply {
                addArc(
                    (plan.cx - plan.radius).toFloat(), (plan.cy - plan.radius).toFloat(),
                    (plan.cx + plan.radius).toFloat(), (plan.cy + plan.radius).toFloat(),
                    startAngle, plan.degrees.toFloat()
                )
            }
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(arc(180f), 0, durationMs))
                .addStroke(GestureDescription.StrokeDescription(arc(0f), 0, durationMs))
                .build()
        }
    }

    private suspend fun safeTwoFingerSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): String {
        if (durationMs !in MIN_GESTURE_MS..MAX_GESTURE_MS) return "ERRO: Duração do gesto inválida."
        return safeGesture {
            val e = gestureEdges()
            val plan = e.twoFingerSwipe(
                normalizedX(x1), normalizedY(y1), normalizedX(x2), normalizedY(y2)
            ) ?: return@safeGesture null
            fun path(offset: Int) = gesturePath(
                EdgeGuard.keepOff(
                    EdgeGuard.Stroke(
                        plan.x1 + offset, plan.y1, plan.x2 + offset, plan.y2
                    ), e.width, e.height, e.side, e.top, e.bottom
                )
            )
            GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path(-plan.halfSpacing), 0, durationMs))
                .addStroke(GestureDescription.StrokeDescription(path(plan.halfSpacing), 0, durationMs))
                .build()
        }
    }

    private fun safeType(target: String, value: String): String {
        if (target.isBlank() || target.length > MAX_TARGET_LENGTH || value.isBlank() ||
            value.length > MAX_TYPED_LENGTH || value.contains('\n') || value.contains('\r')
        ) return "ERRO: Campo ou texto inválido."
        if (RESTRICTED_SEARCH_WORDS.containsMatchIn(value)) {
            return "ERRO: Esse tipo de pesquisa não pode ser automatizado pelo PHONE AI PRO."
        }
        if (BLOCKED_TAP_WORDS.containsMatchIn(target) || !SEARCH_FIELD_WORDS.containsMatchIn(target)) {
            return "ERRO: Só é permitido preencher campos identificados como busca ou endereço."
        }
        val inspection = inspectActiveScreen() ?: return "ERRO: Não foi possível ler a tela atual."
        try {
            val decision = FinancialAppGuard.inspect(
                inspection.packageName, inspection.visibleTexts, inspection.complete
            )
            if (decision.blocked) return "ERRO: " + (decision.reason ?: "Tela bloqueada por segurança.")
            val candidates = inspection.nodes.filter {
                it.isVisibleToUser && it.isEditable && !it.isPassword &&
                    matchesSearchFieldTarget(it, target) && isSearchField(it) &&
                    labels(it).none { label -> BLOCKED_TAP_WORDS.containsMatchIn(label) }
            }
            if (candidates.size != 1) {
                return if (candidates.isEmpty()) "ERRO: Não encontrei um campo de busca editável chamado '$target'."
                else "ERRO: O campo '$target' não é único; o texto não foi inserido."
            }
            val node = candidates.single()
            val args = Bundle().apply {
                putCharSequence(
                    AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                    value
                )
            }
            return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                "OK: Texto inserido no campo de busca '$target'. Nada foi enviado."
            } else {
                "ERRO: O Android recusou o preenchimento do campo."
            }
        } finally {
            inspection.recycle()
        }
    }

    private fun safeSubmitSearch(): String {
        val inspection = inspectActiveScreen() ?: return "ERRO: Não foi possível verificar o campo de pesquisa."
        try {
            val decision = FinancialAppGuard.inspect(
                inspection.packageName, inspection.visibleTexts, inspection.complete
            )
            if (decision.blocked) return "ERRO: " + (decision.reason ?: "Tela bloqueada por segurança.")
            val candidates = inspection.nodes.filter { node ->
                node.isVisibleToUser && node.isEditable && !node.isPassword && node.isFocused &&
                    isSearchField(node) &&
                    node.actionList.contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER)
            }
            if (candidates.size != 1) {
                return if (candidates.isEmpty()) {
                    "ERRO: Não encontrei um campo de pesquisa focado com ação de busca disponível."
                } else {
                    "ERRO: Há mais de um campo de pesquisa focado; a busca foi cancelada."
                }
            }
            val field = candidates.single()
            return if (field.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) {
                "OK: Pesquisa enviada pelo comando de busca do próprio campo."
            } else {
                "ERRO: O Android recusou a ação de pesquisa."
            }
        } finally {
            inspection.recycle()
        }
    }

    private fun safeScroll(direction: String, target: String?): String {
        if (direction != "up" && direction != "down") return "ERRO: Direção de rolagem inválida."
        val inspection = inspectActiveScreen() ?: return "ERRO: Não foi possível ler a tela atual."
        try {
            val decision = FinancialAppGuard.inspect(
                inspection.packageName, inspection.visibleTexts, inspection.complete
            )
            if (decision.blocked) return "ERRO: " + (decision.reason ?: "Tela bloqueada por segurança.")
            val candidates = inspection.nodes.filter { node ->
                node.isVisibleToUser && node.isScrollable && !node.isPassword &&
                    (target.isNullOrBlank() || matchesTarget(node, target))
            }
            if (candidates.isEmpty()) return "ERRO: Não encontrei uma lista rolável nesta tela."
            if (candidates.size != 1) {
                return "ERRO: A lista rolável não foi identificada de forma única; a rolagem foi cancelada."
            }
            val action = if (direction == "down") {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            } else {
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            }
            return if (candidates.first().performAction(action)) {
                "OK: Lista rolada para " + if (direction == "down") "baixo." else "cima."
            } else {
                "ERRO: O Android não permitiu rolar esta lista."
            }
        } finally {
            inspection.recycle()
        }
    }

    companion object {
        private const val MAX_NODES = 1600
        private const val SCREEN_READ_BUDGET_MS = 3500L
        private const val MAX_SCREEN_ELEMENTS = 220
        private const val MAX_TEXT_LENGTH = 24000
        private const val MAX_SCREEN_LINES = 180
        private const val MAX_PARENT_DEPTH = 4
        private const val MAX_TARGET_LENGTH = 120
        private const val MAX_TYPED_LENGTH = 200
        private const val MAX_SCREEN_MARKS = 120
        private const val MAX_SCREENSHOT_EDGE = 1600
        private const val SCREENSHOT_JPEG_QUALITY = 72
        private const val MIN_GESTURE_MS = 120L
        private const val MAX_GESTURE_MS = 1800L

        private val BLOCKED_TAP_WORDS = Regex(
            "(?i)\\b(send|enviar|share|compartilhar|submit|publicar|postar|pagar|pay|pix|comprar|buy|purchase|cart|carrinho|checkout|order|pedido|subscribe|assinar|finalizar|excluir|delete|apagar|remover|confirmar|confirm|aceitar|allow|permiss[aã]o|permission|senha|password|security|seguran[cç]a|privacy|privacidade|transferir|transfer[eê]ncia|login|logout|sair da conta)\\b"
        )
        private val SEARCH_FIELD_WORDS = Regex(
            "(?i)\\b(buscar|pesquisar|pesquisa|procurar|search|url|endere[cç]o|address|site)\\b"
        )
        private val RESTRICTED_SEARCH_WORDS = Regex(
            "(?i)\\b(casino|betting|gambling|poker|sportsbook|apostas?|cassino|vape|nicotine|porn|adult|xxx|firearm|weapon|gun|knife|sword|arma|pistola|rifle|fuzil|municao|munição|cocaine|cannabis|marijuana|maconha|thc)\\b"
        )

        private val screenRevision = AtomicLong(0L)
        private val screenshotExecutor = Executors.newSingleThreadExecutor()
        @Volatile private var lastAnnouncement: String? = null
        @Volatile private var activeService: WeakReference<PhoneUseAccessibilityService>? = null

        fun readSafeScreen(): SafeScreenSnapshot {
            val service = activeService?.get()
                ?: return SafeScreenSnapshot(false, reason = "Ative o serviço de acessibilidade do PHONE AI PRO.")
            val metrics = service.resources.displayMetrics
            val snapshot = try {
                AccessibilityTreeReader(service).snapshot(
                    metrics.widthPixels,
                    metrics.heightPixels,
                    metrics.density,
                    SystemClock.uptimeMillis() + SCREEN_READ_BUDGET_MS,
                    AccessibilityTreeReader.MAX_NODES
                )
            } catch (_: Exception) {
                return SafeScreenSnapshot(false, reason = "A árvore de acessibilidade não pôde ser lida.")
            }

            if (snapshot.activeIsSystem) {
                return SafeScreenSnapshot(
                    false,
                    reason = "O Android está exibindo uma janela do sistema; nenhuma ação foi executada."
                )
            }
            if (snapshot.packageName.isNullOrBlank()) {
                return SafeScreenSnapshot(
                    false,
                    reason = "Não foi possível identificar o aplicativo em primeiro plano; nenhuma ação foi executada."
                )
            }

            val visibleTexts = ArrayList<CharSequence?>()
            fun collectSafeText(node: UiNode) {
                if (!node.visibleToUser || node.covered || node.password) return
                if (!node.editable) node.text?.let(visibleTexts::add)
                node.contentDescription?.let(visibleTexts::add)
                node.hint?.let(visibleTexts::add)
                node.children.forEach(::collectSafeText)
            }
            snapshot.roots.forEach(::collectSafeText)

            val packageDecision = FinancialAppGuard.inspectPackage(snapshot.packageName)
            if (packageDecision.blocked) {
                return SafeScreenSnapshot(false, reason = packageDecision.reason)
            }
            // Games often render their entire interface in OpenGL/Vulkan and expose no
            // accessibility text. A verified non-financial package is still eligible for
            // visual observation; keep text-based financial checks whenever text exists.
            if (visibleTexts.any { !it.isNullOrBlank() }) {
                val textDecision = FinancialAppGuard.inspect(
                    snapshot.packageName,
                    visibleTexts,
                    inspectionComplete = true
                )
                if (textDecision.blocked) {
                    return SafeScreenSnapshot(false, reason = textDecision.reason)
                }
            }

            val compressed = TreeCompressor.compress(snapshot, maxElements = MAX_SCREEN_ELEMENTS)
            val appIdentity = "Aplicativo em primeiro plano (pacote Android): ${snapshot.packageName}\n"
            val screenContext = (appIdentity + compressed.text).take(MAX_TEXT_LENGTH)
            if (compressed.elements.isEmpty() || snapshot.truncated) {
                // Canvas/OpenGL/Vulkan apps and large accessibility trees may not expose
                // every control. Permit visual observation for a verified non-financial
                // package, but never fabricate accessibility targets or coordinate taps.
                val observation = if (snapshot.truncated) {
                    "Árvore de acessibilidade parcial; usar captura visual atual."
                } else {
                    "Interface visual sem elementos de acessibilidade; analisar captura de tela."
                }
                return SafeScreenSnapshot(
                    allowed = true,
                    content = screenContext + observation,
                    busy = false,
                    blank = false
                )
            }
            return SafeScreenSnapshot(
                allowed = true,
                content = screenContext,
                busy = false,
                blank = false
            )
        }

        fun performSafeTap(target: String): String =
            activeService?.get()?.safeTap(target) ?: "ERRO: Serviço de acessibilidade indisponível."

        fun performSafeTapByIndex(index: Int): String =
            activeService?.get()?.safeTapByIndex(index) ?: "ERRO: Serviço de acessibilidade indisponível."

        fun currentScreenRevision(): Long = screenRevision.get()

        @Suppress("NewApi")
        suspend fun captureSafeScreenshot(): ByteArray? =
            activeService?.get()?.captureMarkedScreenshot()

        suspend fun performSafeSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): String =
            activeService?.get()?.safeSwipe(x1, y1, x2, y2, durationMs)
                ?: "ERRO: Serviço de acessibilidade indisponível."

        suspend fun performSafePinch(x: Int, y: Int, zoomIn: Boolean, durationMs: Long): String =
            activeService?.get()?.safePinch(x, y, zoomIn, durationMs)
                ?: "ERRO: Serviço de acessibilidade indisponível."

        suspend fun performSafeRotate(x: Int, y: Int, degrees: Int, durationMs: Long): String =
            activeService?.get()?.safeRotate(x, y, degrees, durationMs)
                ?: "ERRO: Serviço de acessibilidade indisponível."

        suspend fun performSafeTwoFingerSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long): String =
            activeService?.get()?.safeTwoFingerSwipe(x1, y1, x2, y2, durationMs)
                ?: "ERRO: Serviço de acessibilidade indisponível."

        fun performSafeText(target: String, value: String): String =
            activeService?.get()?.safeType(target, value) ?: "ERRO: Serviço de acessibilidade indisponível."

        fun performSafeSearchSubmit(): String =
            activeService?.get()?.safeSubmitSearch() ?: "ERRO: Serviço de acessibilidade indisponível."

        fun performSafeScroll(direction: String, target: String?): String =
            activeService?.get()?.safeScroll(direction, target) ?: "ERRO: Serviço de acessibilidade indisponível."

        /** Back/Home are permitted only after a complete, local, fail-closed screen inspection. */
        fun performGuardedNavigation(action: String): Boolean {
            val service = activeService?.get() ?: return false
            if (action != "go_back" && action != "go_home") return false
            val inspection = service.inspectActiveScreen() ?: return false
            try {
                val decision = FinancialAppGuard.inspect(
                    inspection.packageName, inspection.visibleTexts, inspection.complete
                )
                if (decision.blocked) return false
                return when (action) {
                    "go_back" -> service.performGlobalAction(GLOBAL_ACTION_BACK)
                    "go_home" -> service.performGlobalAction(GLOBAL_ACTION_HOME)
                    else -> false
                }
            } finally {
                inspection.recycle()
            }
        }
    }
}
