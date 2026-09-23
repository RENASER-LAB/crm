package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.agentclient.application.AccionesAgenteComoEventos;
import com.renaser.crm.renaser_crm.shared.audit.Acciones;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import com.renaser.crm.renaser_crm.shared.events.AsistenteCancelo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteConfirmo;
import com.renaser.crm.renaser_crm.shared.events.AsistenteEligioDias;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente.Tipo;

/**
 * Cada propuesta del agente se convierte en el mismo evento que produce el canal determinista,
 * y P2 la valida en su listener. La baja es la excepción: nunca por interpretación del modelo.
 */
class AccionesAgenteComoEventosTest {

    private ApplicationEventPublisher eventos;
    private AuditoriaService auditoria;
    private AccionesAgenteComoEventos sumidero;

    @BeforeEach
    void preparar() {
        eventos = mock(ApplicationEventPublisher.class);
        auditoria = mock(AuditoriaService.class);
        sumidero = new AccionesAgenteComoEventos(eventos, auditoria);
    }

    @Test
    @DisplayName("confirmar, cancelar, elegir dias y reenviar QR llegan a P2 como eventos de dominio")
    void cadaAccionEsSuEvento() {
        UUID dia = UUID.randomUUID();
        sumidero.proponer(Fixtures.ASISTENTE, List.of(
                new AccionAgente(Tipo.CONFIRMAR_ASISTENCIA, dia),
                new AccionAgente(Tipo.CANCELAR_ASISTENCIA, null),
                new AccionAgente(Tipo.ELEGIR_DIAS, null, List.of(dia)),
                new AccionAgente(Tipo.REENVIAR_QR, null)), "hilo-1");

        ArgumentCaptor<Object> publicados = ArgumentCaptor.forClass(Object.class);
        verify(eventos, org.mockito.Mockito.times(4)).publishEvent(publicados.capture());
        assertThat(publicados.getAllValues()).containsExactly(
                new AsistenteConfirmo(Fixtures.ASISTENTE, dia),
                new AsistenteCancelo(Fixtures.ASISTENTE),
                new AsistenteEligioDias(Fixtures.ASISTENTE, List.of(dia)),
                new AsistentePidioReenvioQr(Fixtures.ASISTENTE, null));
    }

    @Test
    @DisplayName("la baja no se ejecuta por interpretacion del modelo: se audita y nada mas")
    void laBajaNoSeEjecuta() {
        sumidero.proponer(Fixtures.ASISTENTE, List.of(new AccionAgente(Tipo.SOLICITAR_BAJA, null)), "hilo-2");

        verify(eventos, never()).publishEvent(any(Object.class));
        verify(auditoria).registrarSiempre(eq("agente"), eq(Acciones.ACCION_AGENTE_RECHAZADA),
                eq("ASISTENTE"), eq(Fixtures.ASISTENTE), eq("BAJA_SOLO_POR_PALABRA_CLAVE"), anyString());
    }
}
