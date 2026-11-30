package com.phoneaipro.security

/**
 * Local, fail-closed policy for financial surfaces.
 *
 * This class must run on-device before screen content is shared with any model
 * and immediately before every accessibility action. A backend response can
 * never override a blocked decision.
 */
object FinancialAppGuard {
    data class Decision(val blocked: Boolean, val reason: String? = null)

    private val financialPackageSegments = setOf(
        "bank", "banking", "banco", "bancos", "finance", "financial", "fintech",
        "wallet", "carteira", "pay", "payment", "payments", "pagamento", "pagamentos",
        "pix", "invest", "investment", "investimentos", "broker", "brokerage",
        "crypto", "exchange"
    )

    private val financialScreenPatterns = listOf(
        Regex("""(?i)\bpix\b"""),
        Regex("""(?i)\b(transfer(ência|encias)?|transferir|transfira|ted|doc)\b"""),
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

    /** Check package identifiers before traversing any accessibility nodes. */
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
     * visibleTexts are inspected only in local memory. If inspection is incomplete,
     * the screen is treated as ambiguous and blocked.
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

        val screenText = visibleTexts.filterNotNull().joinToString(" ").take(16000)
        if (financialScreenPatterns.any { it.containsMatchIn(screenText) }) {
            return Decision(true, "Tela financeira detectada. O PHONE AI PRO não vai ler nem controlar esta tela.")
        }
        return Decision(false)
    }
}
