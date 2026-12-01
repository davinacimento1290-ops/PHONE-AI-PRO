package com.phoneaipro.agent

import com.phoneaipro.AgentAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AgentActionPolicyTest {
    @Test fun acceptsAllowedNavigationAndAppLaunch() {
        assertNull(AgentActionPolicy.validate(AgentAction("open_app", "Chrome", "Abrir navegador")))
        assertNull(AgentActionPolicy.validate(AgentAction("go_back", null, "Voltar")))
        assertNull(AgentActionPolicy.validate(AgentAction("go_home", null, "Início")))
    }

    @Test fun blocksSensitiveTapTargetsBeforeApproval() {
        val error = AgentActionPolicy.validate(
            AgentAction("tap", null, "Confirmar", target = "Enviar")
        )
        assertEquals("O alvo pode executar uma operação sensível; a ação foi bloqueada.", error)
    }

    @Test fun validatesSearchTextAndScrollDirection() {
        assertNull(
            AgentActionPolicy.validate(
                AgentAction("type_text", null, "Pesquisar", target = "Buscar", text = "clima")
            )
        )
        assertEquals(
            "Direção de rolagem inválida.",
            AgentActionPolicy.validate(AgentAction("scroll", null, "Rolar", direction = "left"))
        )
    }

    @Test fun rejectsUnknownActionsAndOversizedInput() {
        assertEquals(
            "Ação não permitida: delete.",
            AgentActionPolicy.validate(AgentAction("delete", null, "Excluir"))
        )
        assertEquals(
            "Texto de entrada inválido.",
            AgentActionPolicy.validate(
                AgentAction("type_text", null, "Pesquisar", target = "Buscar", text = "x".repeat(201))
            )
        )
    }
    @Test fun acceptsAValidatedNumberedScreenTarget() {
        assertNull(
            AgentActionPolicy.validate(
                AgentAction("tap", null, "Abrir item visível", elementIndex = 12)
            )
        )
    }

    @Test fun rejectsOutOfRangeNumberedScreenTarget() {
        assertEquals(
            "Número de elemento inválido.",
            AgentActionPolicy.validate(
                AgentAction("tap", null, "Tocar item", elementIndex = 181)
            )
        )
    }

}
