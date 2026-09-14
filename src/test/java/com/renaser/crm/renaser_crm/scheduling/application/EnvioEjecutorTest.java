package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Qué pasa cuando falta un dato que sólo puede dar P2.
 *
 * <p>Desde aquí no se distingue «esa persona no existe» de «el servicio de P2 está caído ahora
 * mismo». Dar por perdido un {@code qr_acceso} por lo segundo es alguien que se queda en la
 * puerta — así que se reintenta un número acotado de veces antes de declararlo fallido.
 */
class EnvioEjecutorTest {

    private static final int MAX_INTENTOS = 3;

    private MessagingContextSource contextos;
    private EventConfigSource eventos;
    private TicketAssetSource tickets;
    private MensajeriaSaliente mensajeria;
    private EnvioEjecutor ejecutor;

    @BeforeEach
    void preparar() {
        contextos = mock(MessagingContextSource.class);
        eventos = mock(EventConfigSource.class);
        tickets = mock(TicketAssetSource.class);
        mensajeria = mock(MensajeriaSaliente.class);

        SchedulingProperties propiedades = new SchedulingProperties("America/Lima", 30, MAX_INTENTOS,
                new SchedulingProperties.Supresion(true, true));
        ejecutor = new EnvioEjecutor(contextos, eventos, tickets,
                new ReglasSupresion(propiedades), mensajeria, propiedades);
    }

    @Test
    @DisplayName("sin contexto de P2 y con intentos por delante: DIFERIDO, no se pierde el envio")
    void sinContextoSeDifiere() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.empty());

        EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila("qr_acceso", 0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).contains("sin contexto");
        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("agotados los intentos: FALLIDO con motivo, no un reintento infinito")
    void agotadosLosIntentosSeDaPorFallido() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.empty());

        EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila("qr_acceso", MAX_INTENTOS - 1));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.FALLIDO);
        assertThat(resultado.motivo()).contains("sin contexto");
    }

    @Test
    @DisplayName("sin PNG del ticket se difiere: nunca se manda qr_acceso sin imagen")
    void sinPngElQrNoSaleNiSeDescarta() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Optional.of(Fixtures.eventConfig()));
        given(tickets.pngDeTicket(any())).willReturn(Optional.empty());

        EnvioProgramadoEntity fila = fila("qr_acceso", 0);
        fila.setTicketId(UUID.randomUUID());

        EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila);

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).contains("PNG");
        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("con todo en su sitio el envio sale por MensajeriaSaliente, no por el gateway")
    void conTodoEnSuSitioSeEnvia() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Optional.of(Fixtures.eventConfig()));
        given(tickets.pngDeTicket(any()))
                .willReturn(Optional.of(MediaAdjunto.png(new byte[]{1, 2, 3}, "qr.png")));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.OK", null, UUID.randomUUID()));

        EnvioProgramadoEntity fila = fila("qr_acceso", 0);
        fila.setTicketId(UUID.randomUUID());

        assertThat(ejecutor.ejecutar(fila).estado()).isEqualTo(EstadoEnvio.ENVIADO);
    }

    private static EnvioProgramadoEntity fila(String plantilla, int intentosPrevios) {
        EnvioProgramadoEntity fila = new EnvioProgramadoEntity(UUID.randomUUID(), Fixtures.ASISTENTE,
                Fixtures.DIA, Fixtures.EVENTO, plantilla, -30, Instant.now(), false);
        for (int i = 0; i < intentosPrevios; i++) {
            fila.diferir("intento previo", Instant.now());
        }
        return fila;
    }
}
