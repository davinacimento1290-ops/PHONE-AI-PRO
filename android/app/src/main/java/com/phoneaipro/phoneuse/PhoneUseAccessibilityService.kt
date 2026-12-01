package com.phoneaipro.phoneuse

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.phoneaipro.security.FinancialAppGuard
import com.phoneaipro.phoneuse.engine.AccessibilityTreeReader
import com.phoneaipro.phoneuse.engine.ScreenSnapshot
import com.phoneaipro.phoneuse.engine.TreeCompressor
import com.phoneaipro.phoneuse.engine.UiNode
import java.lang.ref.WeakReference
import java.text.Normalizer
import java.util.ArrayDeque
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

data class SafeScreenSnapshot(
    val allowed: Boolean,
    val content: String = "",
    val reason: String? = null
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
        val root = rootInActiveWindow ?: return null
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
                        node.hintText?.toString().orEmpty()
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
            val candidates = inspection.nodes.filter {
                it.isVisibleToUser && !it.isPassword && matchesTarget(it, target) && hasClickableAncestor(it)
            }
            if (candidates.size != 1) {
                return if (candidates.isEmpty()) "ERRO: Não encontrei um controle clicável chamado '$target' nesta tela."
                else "ERRO: Encontrei mais de um controle chamado '$target'; não vou escolher no escuro."
            }
            val selected = candidates.single()
            if (labels(selected).any { BLOCKED_TAP_WORDS.containsMatchIn(it) }) {
                return "ERRO: O rótulo real do controle indica uma ação sensível; o toque foi bloqueado."
            }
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
        if (snapshot.truncated || snapshot.ownAppInFront || snapshot.activeIsSystem ||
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
        val decision = FinancialAppGuard.inspect(snapshot.packageName, visibleTexts, complete = true)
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
                liveLabels.none { normalize(it) == normalize(label) } ||
                liveLabels.any { BLOCKED_TAP_WORDS.containsMatchIn(it) } ||
                !hasClickableAncestor(live)
            ) return "ERRO: O controle atual mudou ou não corresponde ao elemento numerado."
            return if (clickNodeOrParent(live)) "OK: Toque realizado no elemento [$index]."
            else "ERRO: O Android recusou o toque no elemento [$index]."
        } finally {
            runCatching { live.recycle() }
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
                it.isVisibleToUser && it.isEditable && !it.isPassword && matchesTarget(it, target) &&
                    labels(it).any { label ->
                        SEARCH_FIELD_WORDS.containsMatchIn(label) && !BLOCKED_TAP_WORDS.containsMatchIn(label)
                    }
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
        private const val MAX_NODES = 350
        private const val SCREEN_READ_BUDGET_MS = 1800L
        private const val MAX_SCREEN_ELEMENTS = 180
        private const val MAX_TEXT_LENGTH = 12000
        private const val MAX_SCREEN_LINES = 100
        private const val MAX_PARENT_DEPTH = 4
        private const val MAX_TARGET_LENGTH = 120
        private const val MAX_TYPED_LENGTH = 200

        private val BLOCKED_TAP_WORDS = Regex(
            "(?i)\\b(send|enviar|share|compartilhar|submit|publicar|postar|pagar|pay|pix|comprar|buy|purchase|cart|carrinho|checkout|order|pedido|subscribe|assinar|finalizar|excluir|delete|apagar|remover|confirmar|confirm|aceitar|allow|permiss[aã]o|permission|senha|password|security|seguran[cç]a|privacy|privacidade|transferir|transfer[eê]ncia|login|logout|sair da conta)\\b"
        )
        private val SEARCH_FIELD_WORDS = Regex(
            "(?i)\\b(buscar|pesquisar|procurar|search|url|endere[cç]o|address|site)\\b"
        )
        private val RESTRICTED_SEARCH_WORDS = Regex(
            "(?i)\\b(casino|betting|gambling|poker|sportsbook|apostas?|cassino|vape|nicotine|porn|adult|xxx|firearm|weapon|gun|knife|sword|arma|pistola|rifle|fuzil|municao|munição|cocaine|cannabis|marijuana|maconha|thc)\\b"
        )

        private val screenRevision = AtomicLong(0L)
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

            if (snapshot.truncated) {
                return SafeScreenSnapshot(false, reason = "A tela é grande ou lenta demais para uma leitura completa; por segurança, a ação foi bloqueada.")
            }
            if (snapshot.ownAppInFront || snapshot.activeIsSystem || snapshot.packageName.isNullOrBlank()) {
                return SafeScreenSnapshot(false, reason = "Não há uma tela de aplicativo externo verificável.")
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

            val decision = FinancialAppGuard.inspect(
                snapshot.packageName,
                visibleTexts,
                complete = true
            )
            if (decision.blocked) {
                return SafeScreenSnapshot(false, reason = decision.reason)
            }

            val compressed = TreeCompressor.compress(snapshot, maxElements = MAX_SCREEN_ELEMENTS)
            if (compressed.elements.isEmpty()) {
                return SafeScreenSnapshot(false, reason = "A tela não contém controles visíveis que possam ser verificados.")
            }
            return SafeScreenSnapshot(true, compressed.text.take(MAX_TEXT_LENGTH))
        }

        fun performSafeTap(target: String): String =
            activeService?.get()?.safeTap(target) ?: "ERRO: Serviço de acessibilidade indisponível."

        fun performSafeTapByIndex(index: Int): String =
            activeService?.get()?.safeTapByIndex(index) ?: "ERRO: Serviço de acessibilidade indisponível."

        fun currentScreenRevision(): Long = screenRevision.get()

        fun performSafeText(target: String, value: String): String =
            activeService?.get()?.safeType(target, value) ?: "ERRO: Serviço de acessibilidade indisponível."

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
