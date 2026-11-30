package com.phoneaipro.security

/**
 * Local, fail-closed policy for financial surfaces.
 *
 * Call before reading/capturing a screen, sending screen context to an AI provider,
 * requesting an action plan, and immediately before every accessibility action.
 * A backend/model decision must never override this local block.
 */
object FinancialAppGuard {
    data class Decision(val blocked: Boolean, val reason: String? = null)

    private val financialPackageSegments = setOf(
        "bank", "banking", "banco", "bancos", "finance", "financial", "fintech",
        "wallet", "carteira", "pay", "payment", "payments", "pagamento", "pagamentos",
        "pix", "invest", "investment", "investimentos", "broker", "brokerage",
        "crypto", "exchange"
    )

    // High-signal terms; generic words such as "account" and "conta" are intentionally excluded.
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

    /**
     * A positive match means the AI must not inspect or interact with this screen.
     * Never include visible screen text in logs or telemetry.
     */
    fun inspect(packageName: String?, visibleTexts: Iterable<CharSequence?> = emptyList()): Decision {
        val packageId = packageName.orEmpty().lowercase()
        val segments = packageId.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        val knownFinancialPackage =
            packageId == "com.picpay" || packageId.startsWith("com.picpay.") ||
            packageId == "com.nu.production" ||
            packageId == "com.mercadopago.wallet" ||
            packageId == "com.google.android.apps.walletnfcrel"

        if (knownFinancialPackage || segments.any { it in financialPackageSegments }) {
            return Decision(true, "Aplicativos financeiros não podem ser controlados pelo PHONE AI PRO.")
        }

        val screenText = visibleTexts.filterNotNull().joinToString(" ").take(16000)
        if (financialScreenPatterns.any { it.containsMatchIn(screenText) }) {
            return Decision(true, "Tela financeira detectada. O PHONE AI PRO não vai ler nem controlar esta tela.")
        }
        return Decision(false)
    }
}
