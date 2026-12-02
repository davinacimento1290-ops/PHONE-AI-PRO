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

    private val financialScreenPatterns = listOf(
        Regex("""(?i)\bpix\b"""),
        Regex("""(?i)\b(transfer(ência|ências|encias)?|transferir|transfira|ted|doc)\b"""),
        Regex("""(?i)\b(saldo|extrato|fatura|boleto|comprovante)\b"""),
        Regex("""(?i)\b(cartão|cartao|crédito|credito|débito|debito)\b"""),
        Regex("""(?i)\b(pagamento|pagar|pagando|receber|enviar dinheiro)\b"""),
        Regex("""(?i)\b(investimento|investir|ações|acoes|corretora|criptomoeda|cripto)\b"""),
        Regex("""(?i)\b(chave pix|código de barras|codigo de barras)\b"""),
        Regex("""(?i)\b(agência|agencia|número da conta|numero da conta)\b""")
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

        // Social feeds can contain incidental words such as "Pix", "cartão" or "saldo"
        // in posts, ads and bios. Do not classify the entire Instagram app as a bank.
        // Sensitive controls remain protected independently by AgentActionPolicy and
        // the accessibility service's blocked-action checks.
        if (packageName?.trim()?.equals("com.instagram.android", ignoreCase = true) == true) {
            return Decision(false)
        }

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
