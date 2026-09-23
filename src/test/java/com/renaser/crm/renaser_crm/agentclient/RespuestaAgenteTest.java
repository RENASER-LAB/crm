package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.agentclient.application.RespuestaAgente;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;

/** La lista cerrada de intenciones tiene que ir a la par con contracts/openapi-agent.yaml. */
class RespuestaAgenteTest {

    @Test
    @DisplayName("un saludo del agente cumple el contrato: no cae al texto de respaldo")
    void elSaludoCumpleElContrato() {
        assertThat(RespuestaAgente.cumpleContrato(
                new AgentResult("SALUDO", "👋 ¡Hola!", List.of(), false, 0.95))).isTrue();
    }

    @Test
    @DisplayName("una intencion que no esta en el contrato no se acepta")
    void loQueNoEstaEnElContratoNoPasa() {
        assertThat(RespuestaAgente.cumpleContrato(
                new AgentResult("OTROS", "algo", List.of(), false, 0.9))).isFalse();
    }
}
