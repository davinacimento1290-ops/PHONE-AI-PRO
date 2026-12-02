package com.phoneaipro.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinancialAppGuardTest {
    @Test
    fun knownBankPackageIsBlockedBeforeScreenInspection() {
        assertTrue(FinancialAppGuard.inspectPackage("com.nu.production").blocked)
    }

    @Test
    fun unknownPackageIsNotClassifiedAsFinancialByName() {
        assertFalse(FinancialAppGuard.inspectPackage("com.example.notes").blocked)
    }

    @Test
    fun pixScreenIsBlockedLocally() {
        val decision = FinancialAppGuard.inspect(
            "com.example.browser",
            listOf("Área de transferência", "Fazer um Pix"),
            inspectionComplete = true
        )
        assertTrue(decision.blocked)
    }

    @Test
    fun incompleteOrEmptyScreenIsBlocked() {
        assertTrue(
            FinancialAppGuard.inspect("com.example.app", emptyList(), inspectionComplete = false).blocked
        )
        assertTrue(
            FinancialAppGuard.inspect("com.example.app", emptyList(), inspectionComplete = true).blocked
        )
    }

    @Test
    fun incidentalFinancialWordsDoNotBlockOrdinaryApps() {
        val decision = FinancialAppGuard.inspect(
            "com.instagram.android",
            listOf("Pix", "saldo", "cartão", "publicação patrocinada"),
            inspectionComplete = true
        )
        assertFalse(decision.blocked)
    }

    @Test
    fun explicitPixTransactionPhraseRemainsBlockedInBrowser() {
        val decision = FinancialAppGuard.inspect(
            "com.android.chrome",
            listOf("Fazer um Pix", "Informe a chave Pix"),
            inspectionComplete = true
        )
        assertTrue(decision.blocked)
    }

    @Test
    fun instagramStillRequiresCompleteScreenInspection() {
        val decision = FinancialAppGuard.inspect(
            "com.instagram.android",
            emptyList(),
            inspectionComplete = false
        )
        assertTrue(decision.blocked)
    }

    @Test
    fun safeTextOnVerifiedScreenIsAllowed() {
        assertFalse(
            FinancialAppGuard.inspect(
                "com.example.notes",
                listOf("Minhas anotações", "Lista de tarefas"),
                inspectionComplete = true
            ).blocked
        )
    }
}
