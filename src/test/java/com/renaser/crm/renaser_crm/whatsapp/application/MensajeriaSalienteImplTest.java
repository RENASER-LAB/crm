package com.renaser.crm.renaser_crm.whatsapp.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;
import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.shared.ports.MotivoDecision;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaApiException;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.persistence.ConversacionEntity;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * La invariante del sistema: <b>nada sale sin pasar por el gate</b>. Si estos tests se caen,
 * es que apareció un segundo camino de salida.
 */
class MensajeriaSalienteImplTest {

    private PolicyGate gate;
    private WhatsAppGateway gateway;
    private OutboxRegistro outbox;
    private ConversacionService conversaciones;
    private MensajeriaSalienteImpl mensajeria;

    @BeforeEach
    void preparar() {
        gate = mock(PolicyGate.class);
        gateway = mock(WhatsAppGateway.class);
        outbox = mock(OutboxRegistro.class);
        conversaciones = mock(ConversacionService.class);

        given(conversaciones.obtenerOCrear(anyString()))
                .willReturn(new ConversacionEntity(UUID.randomUUID(), Fixtures.TELEFONO));
        given(outbox.registrarIntento(any(), any())).willReturn(UUID.randomUUID());
        given(outbox.registrarNoEnviado(any(), any(), any(), any())).willReturn(UUID.randomUUID());
        given(outbox.registrarUbicacion(any(), any())).willReturn(UUID.randomUUID());

        mensajeria = new MensajeriaSalienteImpl(gate,
                proveedorDe(gateway),
                conversaciones, outbox,
                new CanalMetricas(new SimpleMeterRegistry()),
                new tools.jackson.databind.ObjectMapper());
    }

    @Test
    @DisplayName("AUTORIZADO: el gate se consulta y despues se llama al proveedor")
    void autorizadoLlamaAlProveedor() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendTemplate(anyString(), anyString(), anyList())).willReturn("wamid.OK");

        ResultadoEnvio resultado = mensajeria.enviar(plantilla());

        verify(gate).evaluar(any(SolicitudEnvio.class));
        verify(gateway).sendTemplate(Fixtures.TELEFONO, "confirmacion_registro",
                List.of("María", "Congreso IA Lima", "20 de octubre"));
        assertThat(resultado.salio()).isTrue();
        assertThat(resultado.providerMessageId()).isEqualTo("wamid.OK");
    }

    @ParameterizedTest
    @EnumSource(value = Decision.Resultado.class, names = {"RECHAZADO", "SUPRIMIDO", "DIFERIDO"})
    @DisplayName("si el gate no autoriza, el proveedor NO se toca")
    void sinAutorizacionNoSeLlamaAlProveedor(Decision.Resultado veredicto) {
        given(gate.evaluar(any())).willReturn(new Decision(veredicto, MotivoDecision.SIN_CONSENTIMIENTO, "motivo de prueba"));

        ResultadoEnvio resultado = mensajeria.enviar(plantilla());

        verifyNoInteractions(gateway);
        assertThat(resultado.salio()).isFalse();
        assertThat(resultado.motivo()).contains("motivo de prueba");
        verify(outbox).registrarNoEnviado(any(), any(), any(), any());
    }

    @Test
    @DisplayName("un rechazo tambien deja fila de outbox: hay que poder explicar por que no salio")
    void elRechazoQuedaRegistrado() {
        given(gate.evaluar(any())).willReturn(Decision.rechazado(MotivoDecision.SIN_CONSENTIMIENTO, "sin consentimiento"));

        mensajeria.enviar(plantilla());

        verify(outbox).registrarNoEnviado(any(), any(),
                org.mockito.ArgumentMatchers.eq(
                        com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox.RECHAZADO),
                org.mockito.ArgumentMatchers.contains("sin consentimiento"));
        verify(outbox, never()).registrarIntento(any(), any());
    }

    @Test
    @DisplayName("el texto libre tambien pasa por el gate, no solo las plantillas")
    void elTextoLibreTambienPasaPorElGate() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendText(anyString(), anyString())).willReturn("wamid.TXT");

        mensajeria.enviar(PeticionEnvio.texto(Fixtures.ASISTENTE, Fixtures.TELEFONO,
                "Recibimos tu consulta.", OrigenEnvio.FALLBACK));

        var captor = org.mockito.ArgumentCaptor.forClass(SolicitudEnvio.class);
        verify(gate).evaluar(captor.capture());
        assertThat(captor.getValue().esPlantilla()).isFalse();
        assertThat(captor.getValue().origen()).isEqualTo(OrigenEnvio.FALLBACK);
    }

    @Test
    @DisplayName("ubicacion_evento: plantilla y despues el pin, bajo una sola decision del gate")
    void ubicacionMandaPlantillaYPin() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendTemplate(anyString(), anyString(), anyList())).willReturn("wamid.PLANTILLA");
        given(gateway.sendLocation(anyString(), org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(), anyString())).willReturn("wamid.PIN");

        mensajeria.enviar(PeticionEnvio.plantillaConUbicacion(
                Fixtures.ASISTENTE, Fixtures.TELEFONO, "ubicacion_evento",
                List.of("María", "Congreso IA Lima"),
                new PeticionEnvio.Ubicacion(-12.09, -77.03, "Centro de Convenciones"),
                OrigenEnvio.AGENDA));

        verify(gate, org.mockito.Mockito.times(1)).evaluar(any());
        verify(gateway).sendTemplate(anyString(), anyString(), anyList());
        verify(gateway).sendLocation(Fixtures.TELEFONO, -12.09, -77.03, "Centro de Convenciones");
    }

    @Test
    @DisplayName("un error del proveedor se convierte en FALLIDO, no en excepcion hacia arriba")
    void errorDelProveedorNoSePropaga() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendTemplate(anyString(), anyString(), anyList()))
                .willThrow(new MetaApiException("Graph API HTTP 400 plantilla no aprobada", 400, false));

        ResultadoEnvio resultado = mensajeria.enviar(plantilla());

        assertThat(resultado.estado()).isEqualTo(ResultadoEnvio.Estado.FALLIDO);
        assertThat(resultado.motivo()).contains("400");
        verify(outbox).marcarFallido(any(), anyString());
    }

    @Test
    @DisplayName("interactivo: pasa por el gate como texto libre (necesita la ventana) y sale por sendInteractive")
    void interactivoEsTextoLibreParaElGate() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendInteractive(anyString(), any())).willReturn("wamid.MENU");

        ResultadoEnvio resultado = mensajeria.enviar(menu());

        var captor = org.mockito.ArgumentCaptor.forClass(SolicitudEnvio.class);
        verify(gate).evaluar(captor.capture());
        assertThat(captor.getValue().esPlantilla()).isFalse();
        verify(gateway).sendInteractive(org.mockito.ArgumentMatchers.eq(Fixtures.TELEFONO), any());
        assertThat(resultado.providerMessageId()).isEqualTo("wamid.MENU");
        verify(conversaciones).registrarSaliente(any(),
                org.mockito.ArgumentMatchers.eq(TipoMensajeCanal.INTERACTIVO),
                org.mockito.ArgumentMatchers.eq("wamid.MENU"),
                org.mockito.ArgumentMatchers.eq("¿En qué te ayudo?\n[Próximos eventos] [Ubicación]"),
                org.mockito.ArgumentMatchers.isNull(), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    @DisplayName("interactivo rechazado por el gate: queda en el historial con sus opciones")
    void interactivoRechazadoQuedaLegible() {
        given(gate.evaluar(any())).willReturn(Decision.rechazado(MotivoDecision.VENTANA_CERRADA, "ventana cerrada"));

        mensajeria.enviar(menu());

        verifyNoInteractions(gateway);
        verify(conversaciones).registrarSalienteNoEnviado(any(),
                org.mockito.ArgumentMatchers.eq(TipoMensajeCanal.INTERACTIVO),
                org.mockito.ArgumentMatchers.eq("¿En qué te ayudo?\n[Próximos eventos] [Ubicación]"),
                any(), any(), org.mockito.ArgumentMatchers.eq(
                        com.renaser.crm.renaser_crm.whatsapp.domain.EstadoOutbox.RECHAZADO),
                anyString());
    }

    @Test
    @DisplayName("un menu que el canal no puede armar cierra el intento como FALLIDO, no revienta")
    void interactivoInvalidoEsFallido() {
        given(gate.evaluar(any())).willReturn(Decision.autorizado());
        given(gateway.sendInteractive(anyString(), any()))
                .willThrow(new IllegalArgumentException("opción de mensaje interactivo sin id"));

        ResultadoEnvio resultado = mensajeria.enviar(menu());

        assertThat(resultado.estado()).isEqualTo(ResultadoEnvio.Estado.FALLIDO);
        verify(outbox).marcarFallido(any(), org.mockito.ArgumentMatchers.contains("sin id"));
    }

    @Test
    @DisplayName("la fabrica exige botones o filas, exactamente uno de los dos")
    void fabricaExigeBotonesOFilas() {
        var ambos = new MensajeInteractivo("x", List.of(MensajeInteractivo.Opcion.de("a", "A")), "Ver",
                List.of(MensajeInteractivo.Opcion.de("b", "B")));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> PeticionEnvio.interactivo(
                        Fixtures.ASISTENTE, Fixtures.TELEFONO, ambos, OrigenEnvio.AGENTE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    /** {@code ObjectProvider} minimo sobre un mock: el canal puede no estar configurado. */
    private static org.springframework.beans.factory.ObjectProvider<WhatsAppGateway> proveedorDe(
            WhatsAppGateway instancia) {
        return new org.springframework.beans.factory.ObjectProvider<>() {
            @Override
            public WhatsAppGateway getObject() {
                return instancia;
            }

            @Override
            public WhatsAppGateway getIfAvailable() {
                return instancia;
            }
        };
    }

    private static PeticionEnvio menu() {
        return PeticionEnvio.interactivo(Fixtures.ASISTENTE, Fixtures.TELEFONO,
                MensajeInteractivo.conBotones("¿En qué te ayudo?", List.of(
                        MensajeInteractivo.Opcion.de("menu.eventos", "Próximos eventos"),
                        MensajeInteractivo.Opcion.de("menu.ubicacion", "Ubicación"))),
                OrigenEnvio.AGENTE);
    }

    private static PeticionEnvio plantilla() {
        return PeticionEnvio.plantilla(Fixtures.ASISTENTE, Fixtures.TELEFONO, "confirmacion_registro",
                List.of("María", "Congreso IA Lima", "20 de octubre"), OrigenEnvio.AGENDA);
    }
}
