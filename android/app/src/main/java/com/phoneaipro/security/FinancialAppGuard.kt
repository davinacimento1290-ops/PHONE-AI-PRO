package com.phoneaipro.security

/**
 * Local, fail-closed policy for financial surfaces.
 * No model, backend response, or remote setting can override this policy.
 */
object FinancialAppGuard {
    data class Decision(val blocked: Boolean, val reason: String? = null)

    private val financialPackageSegments = setOf(
        "bank", "banking", "banco", "bancos", "finance", "financial", "fintech",
        "wallet", "carteira", "pay", "payment", "payments", "pagamento", "pagamentos",
        "pix", "invest", "investment", "investimentos", "broker", "brokerage",
        "crypto", "exchange", "itau", "bradesco", "santander", "nubank",
        "caixa", "sicredi", "sicoob", "inter", "bancointer", "c6",
        "pagbank", "stone", "willbank", "neon", "btg", "xp", "rico",
        "clear", "binance", "coinbase", "mercadopago"
    )

    // Screen-text heuristics require explicit transaction context. Generic words
    // (Pix, balance, card, payment) often appear in social posts, ads and news.
    private val financialScreenPatterns = listOf(
        Regex("""(?i)\\b(fazer|realizar|enviar|confirmar|concluir)\\s+(um\\s+)?pix\\b"""),
        Regex("""(?i)\\b(transferir|transferência|transferencia)\\s+(dinheiro|valor|para)\\b"""),
        Regex("""(?i)\\b(enviar|transferir)\\s+dinheiro\\b"""),
        Regex("""(?i)\\b(confirmar|concluir|autorizar)\\s+(o\\s+)?pagamento\\b"""),
        Regex("""(?i)\\b(pagar|quitar)\\s+(um\\s+)?(boleto|fatura)\\b"""),
        Regex("""(?i)\\b(digite|informe)\\s+(sua\\s+)?senha\\s+(do\\s+)?(banco|cartão|cartao|conta)\\b"""),
        Regex("""(?i)\\bchave\\s+pix\\s*[:：]"""),
        Regex("""(?i)\\bcódigo\\s+de\\s+barras\\s+(do\\s+)?boleto\\b"""),
        Regex("""(?i)\\b(número|numero)\\s+da\\s+conta\\s*[:：]""")
    )

    private val exactFinancialPackages = setOf(
        "com.picpay",
        "com.nu.production",
        "com.mercadopago.wallet",
        "com.google.android.apps.walletnfcrel"
    )

    /** Check package identifiers before traversing accessibility nodes. */
    fun inspectPackage(packageName: String?): Decision {
        val packageId = packageName?.trim()?.lowercase().orEmpty()
        if (packageId.isBlank()) {
            return Decision(true, "Não foi possível identificar o aplicativo. A automação foi bloqueada.")
        }
        val segments = packageId.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        val known = exactFinancialPackages.any { packageId == it || packageId.startsWith("$it.") }
        return if (known || segments.any { it in financialPackageSegments }) {
            Decision(true, "Aplicativos financeiros não podem ser controlados pelo PHONE AI PRO.")
        } else {
            Decision(false)
        }
    }

    /**
     * Text is evaluated only in local memory. Missing, blank, or incomplete
     * screen inspection is ambiguous and therefore blocked.
     */
    fun inspect(
        packageName: String?,
        visibleTexts: Iterable<CharSequence?>,
        inspectionComplete: Boolean
    ): Decision {
        val packageDecision = inspectPackage(packageName)
        if (packageDecision.blocked) return packageDecision
        if (!inspectionComplete) {
            return Decision(true, "Não foi possível verificar esta tela com segurança. A automação foi bloqueada.")
        }

        // Do not classify a whole non-financial app from incidental finance vocabulary.
        // Explicit transaction phrases remain blocked below; known financial packages
        // are denied above, and sensitive control labels are checked at action time.

        val screenText = visibleTexts.filterNotNull().joinToString(" ").take(16000)
        if (screenText.isBlank()) {
            return Decision(true, "Tela sem conteúdo verificável. A automação foi bloqueada por segurança.")
        }
        if (financialScreenPatterns.any { it.containsMatchIn(screenText) }) {
            return Decision(true, "Tela financeira detectada. O PHONE AI PRO não vai ler nem controlar esta tela.")
        }
        return Decision(false)
    }
}
