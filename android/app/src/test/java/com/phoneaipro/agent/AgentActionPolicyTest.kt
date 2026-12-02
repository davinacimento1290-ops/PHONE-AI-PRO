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
        assertNull(AgentActionPolicy.validate(AgentAction("submit_search", null, "Pesquisar")))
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

    @Test fun acceptsBoundedAndroidGestures() {
        assertNull(AgentActionPolicy.validate(
            AgentAction("swipe", null, "Deslizar", x1 = 100, y1 = 200, x2 = 100, y2 = 900)
        ))
        assertNull(AgentActionPolicy.validate(
            AgentAction("pinch", null, "Ampliar", centerX = 540, centerY = 900, zoomIn = true)
        ))
        assertNull(AgentActionPolicy.validate(
            AgentAction("rotate", null, "Girar", centerX = 540, centerY = 900, degrees = 90)
        ))
        assertNull(AgentActionPolicy.validate(
            AgentAction("two_finger_swipe", null, "Mover com dois dedos", x1 = 100, y1 = 500, x2 = 800, y2 = 500)
        ))
    }

    @Test fun rejectsOutOfRangeGestureCoordinatesAndDurations() {
        assertEquals(
            "Coordenadas de gesto inválidas.",
            AgentActionPolicy.validate(
                AgentAction("swipe", null, "Deslizar", x1 = -1, y1 = 20, x2 = 30, y2 = 40)
            )
        )
        assertEquals(
            "Duração de gesto inválida.",
            AgentActionPolicy.validate(
                AgentAction("pinch", null, "Ampliar", centerX = 540, centerY = 900, zoomIn = true, durationMs = 9000)
            )
        )
    }

}
