package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.attendee.Asistente;
import com.renaser.crm.renaser_crm.attendee.AsistenteRepository;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.consent.Consentimiento;
import com.renaser.crm.renaser_crm.consent.ConsentimientoRepository;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Sin el {@code ChannelPolicy} de P1 y fuera del perfil {@code dev}, el gate <b>difiere</b>:
 * no se autoriza a ciegas lo que no se pudo comprobar.
 */
@org.springframework.test.context.TestPropertySource(
        // Sin proveedor de canal no se registra ChannelPolicy: es el escenario que prueba esto.
        properties = "renaser.canal.proveedor=ninguno")
class PolicyGateSinCanalIT extends PruebaDeIntegracion {

    private static final String TELEFONO = "+51999888777";

    @Autowired
    private PolicyGate gate;

    @Autowired
    private AsistenteRepository asistentes;

    @Autowired
    private ConsentimientoRepository consentimientos;

    @Test
    void difiereCuandoNoHayChannelPolicy() {
        Evento evento = crearEvento("congreso", 15, 4);
        Asistente ana = asistentes.save(Asistente.registrar(evento.getId(), "Ana", TELEFONO, null,
                reloj.instant()));
        consentimientos.save(new Consentimiento(ana.getId(), true, "v1", "Acepto", null,
                CanalOrigen.LANDING, reloj.instant()));

        Decision decision = gate.evaluar(
                SolicitudEnvio.plantilla(TELEFONO, "confirmacion_registro", OrigenEnvio.AGENDA, null));

        assertThat(decision.resultado()).isEqualTo(Decision.Resultado.DIFERIDO);
        assertThat(decision.motivo()).isEqualTo(MotivoDecision.SIN_CHANNEL_POLICY);
    }
}
