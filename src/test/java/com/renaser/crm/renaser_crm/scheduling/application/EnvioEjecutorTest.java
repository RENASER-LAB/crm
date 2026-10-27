package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.MediaAdjunto;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * Qué pasa cuando falta un dato que sólo puede dar P2.
 *
 * <p>Desde aquí no se distingue «esa persona no existe» de «el servicio de P2 está caído ahora
 * mismo». Dar por perdido un {@code entrada_evento} por lo segundo es alguien que se queda en la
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

        SchedulingProperties propiedades = new SchedulingProperties(30, MAX_INTENTOS,
                new SchedulingProperties.Supresion(true, true));
        canal = mock(com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy.class);
        org.springframework.beans.factory.support.StaticListableBeanFactory fabrica =
                new org.springframework.beans.factory.support.StaticListableBeanFactory();
        fabrica.addBean("canal", canal);
        infoEventos = mock(EventoInfoSource.class);
        fabrica.addBean("infoEventos", infoEventos);
        ruta = mock(com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida.class);
        given(ruta.fase()).willReturn(com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida.Fase.NUEVO);
        fabrica.addBean("ruta", ruta);
        ejecutor = new EnvioEjecutor(contextos, eventos, tickets,
                new ReglasSupresion(propiedades), mensajeria, propiedades,
                fabrica.getBeanProvider(com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy.class),
                fabrica.getBeanProvider(EventoInfoSource.class), null, null,
                fabrica.getBeanProvider(com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida.class));
    }

    private com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy canal;
    private com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida ruta;
    private EventoInfoSource infoEventos;

    @Test
    @DisplayName("la confirmacion amable sale en cuanto Meta la aprueba; antes, la de siempre")
    void confirmacionAmableSoloAprobada() {
        given(canal.estadoDe(EnvioEjecutor.CONFIRMACION_AMABLE))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.PENDIENTE);
        assertThat(ejecutor.confirmacionAUsar("confirmacion_registro")).isEqualTo("confirmacion_registro");

        given(canal.estadoDe(EnvioEjecutor.CONFIRMACION_AMABLE))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.APROBADA);
        assertThat(ejecutor.confirmacionAUsar("confirmacion_registro")).isEqualTo("confirmacion_inscripcion");
        // Una que el evento eligió a propósito no se toca.
        assertThat(ejecutor.confirmacionAUsar("confirmacion_especial")).isEqualTo("confirmacion_especial");
    }

    @Test
    @DisplayName("sin contexto de P2 y con intentos por delante: DIFERIDO, no se pierde el envio")
    void sinContextoSeDifiere() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.empty());

        EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila("entrada_evento", 0));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.DIFERIDO);
        assertThat(resultado.motivo()).contains("sin contexto");
        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("agotados los intentos: FALLIDO con motivo, no un reintento infinito")
    void agotadosLosIntentosSeDaPorFallido() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.empty());

        EnvioEjecutor.Resultado resultado = ejecutor.ejecutar(fila("entrada_evento", MAX_INTENTOS - 1));

        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.FALLIDO);
        assertThat(resultado.motivo()).contains("sin contexto");
    }

    @Test
    @DisplayName("sin PNG del ticket se difiere: nunca se manda entrada_evento sin imagen")
    void sinPngElQrNoSaleNiSeDescarta() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        given(tickets.pngDeTicket(any())).willReturn(Optional.empty());

        EnvioProgramadoEntity fila = fila("entrada_evento", 0);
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
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        given(tickets.pngDeTicket(any()))
                .willReturn(Optional.of(MediaAdjunto.png(new byte[]{1, 2, 3}, "qr.png")));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.OK", null, UUID.randomUUID()));

        EnvioProgramadoEntity fila = fila("entrada_evento", 0);
        fila.setTicketId(UUID.randomUUID());

        assertThat(ejecutor.ejecutar(fila).estado()).isEqualTo(EstadoEnvio.ENVIADO);
    }

    @Test
    @DisplayName("la entrada que la persona pidio va seguida de la ubicacion: direccion, mapa y pin")
    void entradaAPedidoLlevaDetrasLaUbicacion() {
        prepararQrQueSale();
        given(infoEventos.de(Fixtures.EVENTO)).willReturn(Optional.of(new EventoInfoSource.InfoEvento(
                null, "Av. Javier Prado 2465", "https://maps.app.goo.gl/abc", List.of())));
        EnvioProgramadoEntity fila = filaDeQr();
        fila.marcarAPedido();

        assertThat(ejecutor.ejecutar(fila).estado()).isEqualTo(EstadoEnvio.ENVIADO);

        ArgumentCaptor<PeticionEnvio> enviadas = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(2)).enviar(enviadas.capture());
        assertThat(enviadas.getAllValues().get(0).tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA_CON_IMAGEN);
        PeticionEnvio ubicacion = enviadas.getAllValues().get(1);
        assertThat(ubicacion.origen()).isEqualTo(OrigenEnvio.A_PEDIDO);
        assertThat(ubicacion.texto())
                .contains("Centro de Convenciones, Av. Javier Prado 2465")
                .contains("https://maps.app.goo.gl/abc");
        assertThat(ubicacion.ubicacion()).isNotNull();
        assertThat(ubicacion.ubicacion().lat()).isEqualTo(-12.09);
    }

    @Test
    @DisplayName("entrada_dia aprobada: la entrada de la vispera sale con los botones «Confirmo» y «No podre» de ese dia")
    void entradaConPreguntaSaleConBotonesDelDia() {
        prepararQrQueSale();
        given(canal.estadoDe(EnvioEjecutor.ENTRADA_CON_PREGUNTA))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.APROBADA);

        ejecutor.ejecutar(filaDeQr());

        ArgumentCaptor<PeticionEnvio> enviada = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria).enviar(enviada.capture());
        assertThat(enviada.getValue().plantilla()).isEqualTo("entrada_dia");
        assertThat(enviada.getValue().tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA_CON_IMAGEN);
        assertThat(enviada.getValue().params())
                .containsExactly("María", "Congreso IA Lima", "Martes 20 de octubre, 9:00 a. m.");
        assertThat(enviada.getValue().botonesRapidos())
                .containsExactly("CONFIRMO_DIA:" + Fixtures.DIA, "NO_PODRE_DIA:" + Fixtures.DIA);
    }

    @Test
    @DisplayName("entrada_dia sin aprobar: sale la entrada de siempre, sin botones")
    void sinAprobarSaleLaEntradaDeSiempre() {
        prepararQrQueSale();
        given(canal.estadoDe(EnvioEjecutor.ENTRADA_CON_PREGUNTA))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.PENDIENTE);

        ejecutor.ejecutar(filaDeQr());

        ArgumentCaptor<PeticionEnvio> enviada = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria).enviar(enviada.capture());
        assertThat(enviada.getValue().plantilla()).isEqualTo("entrada_evento");
        assertThat(enviada.getValue().botonesRapidos()).isEmpty();
    }

    @Test
    @DisplayName("si Java envia por su cuenta (no el bot) la entrada sale sin botones: no puede poner el dia en ellos")
    void sinElBotNoSePreguntaPorDia() {
        prepararQrQueSale();
        given(canal.estadoDe(EnvioEjecutor.ENTRADA_CON_PREGUNTA))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.APROBADA);
        given(ruta.fase()).willReturn(com.renaser.crm.renaser_crm.whatsapp.RutaDeSalida.Fase.RETORNO);

        ejecutor.ejecutar(filaDeQr());

        ArgumentCaptor<PeticionEnvio> enviada = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria).enviar(enviada.capture());
        assertThat(enviada.getValue().plantilla()).isEqualTo("entrada_evento");
        assertThat(enviada.getValue().botonesRapidos()).isEmpty();
    }

    @Test
    @DisplayName("la entrada que la persona pidio no pregunta «¿vienes?»: ya dijo que viene")
    void laEntradaAPedidoNoLlevaPregunta() {
        prepararQrQueSale();
        given(canal.estadoDe(EnvioEjecutor.ENTRADA_CON_PREGUNTA))
                .willReturn(com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla.APROBADA);
        EnvioProgramadoEntity fila = filaDeQr();
        fila.marcarAPedido();

        ejecutor.ejecutar(fila);

        ArgumentCaptor<PeticionEnvio> enviadas = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(2)).enviar(enviadas.capture());
        assertThat(enviadas.getAllValues().get(0).plantilla()).isEqualTo("entrada_evento");
        assertThat(enviadas.getAllValues().get(0).botonesRapidos()).isEmpty();
    }

    @Test
    @DisplayName("la entrada que sale sola antes del evento no manda la ubicacion: esa va con su plantilla")
    void entradaProgramadaNoLlevaUbicacion() {
        prepararQrQueSale();

        ejecutor.ejecutar(filaDeQr());

        verify(mensajeria, times(1)).enviar(any());
    }

    @Test
    @DisplayName("si la entrada no salio, tampoco la ubicacion")
    void sinEntradaNoHayUbicacion() {
        prepararQrQueSale();
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.SUPRIMIDO, null, "baja", null));
        EnvioProgramadoEntity fila = filaDeQr();
        fila.marcarAPedido();

        ejecutor.ejecutar(fila);

        verify(mensajeria, times(1)).enviar(any());
    }

    @Test
    @DisplayName("si la ubicacion falla, la entrada sigue contando como enviada")
    void unFalloDeLaUbicacionNoTumbaLaEntrada() {
        prepararQrQueSale();
        given(infoEventos.de(any())).willThrow(new IllegalStateException("base caida"));
        EnvioProgramadoEntity fila = filaDeQr();
        fila.marcarAPedido();

        assertThat(ejecutor.ejecutar(fila).estado()).isEqualTo(EstadoEnvio.ENVIADO);
    }

    private void prepararQrQueSale() {
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        given(tickets.pngDeTicket(any()))
                .willReturn(Optional.of(MediaAdjunto.png(new byte[]{1, 2, 3}, "qr.png")));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.OK", null, UUID.randomUUID()));
    }

    private static EnvioProgramadoEntity filaDeQr() {
        EnvioProgramadoEntity fila = fila(Fixtures.eventConfig().plantillas().qr(), 0);
        fila.setTicketId(UUID.randomUUID());
        return fila;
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
