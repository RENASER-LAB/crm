package com.renaser.crm.renaser_crm.scheduling.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.scheduling.config.SchedulingProperties;
import com.renaser.crm.renaser_crm.scheduling.domain.EstadoEnvio;
import com.renaser.crm.renaser_crm.scheduling.infrastructure.persistence.EnvioProgramadoEntity;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.MensajeLibre;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;

/**
 * «IA libre cuando la ventana está abierta, plantilla cuando no»: la decisión, de punta a punta por
 * {@link EnvioEjecutor}, con el agente, la ventana y el canal como dobles. Nada sale a Meta ni a
 * DeepSeek.
 */
class MensajesLibresTest {

    private static final Instant AHORA = Instant.parse("2026-10-20T12:00:00Z");
    private static final String RECORDATORIO = Fixtures.eventConfig().plantillas().recordatorio();
    private static final String ENCUESTA = Fixtures.eventConfig().plantillas().encuesta();
    private static final String TEXTO_IA =
            "¡Hola, María! 🙌 Falta poco para Congreso IA Lima: martes 20 de octubre, de 09:00 a 18:00, "
                    + "en Centro de Convenciones. ¿Vienes con alguien?";

    private MessagingContextSource contextos;
    private EventConfigSource eventos;
    private MensajeriaSaliente mensajeria;
    private AgentClient agente;
    private ChannelPolicy canal;
    private LecturaConversacion lectura;

    @BeforeEach
    void preparar() {
        contextos = mock(MessagingContextSource.class);
        eventos = mock(EventConfigSource.class);
        mensajeria = mock(MensajeriaSaliente.class);
        agente = mock(AgentClient.class);
        canal = mock(ChannelPolicy.class);
        lectura = mock(LecturaConversacion.class);
        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(eventos.load(Fixtures.SLUG)).willReturn(Fixtures.eventConfig());
        given(canal.ventanaAbiertaPorTelefono(Fixtures.TELEFONO)).willReturn(true);
        given(lectura.ultimosMensajes(any(), anyInt())).willReturn(List.of(
                new MensajeLibre.MensajeReciente("ENTRANTE", "¿hay estacionamiento?")));
        given(lectura.campana(any())).willReturn(Optional.of("Campaña Octubre"));
        given(agente.redactarMensaje(any())).willReturn(Optional.of(new MensajeLibre.Resultado(true, TEXTO_IA, null)));
        given(mensajeria.enviar(any())).willReturn(enviado());
    }

    private EnvioEjecutor ejecutor(boolean habilitado) {
        SchedulingProperties propiedades = new SchedulingProperties(30, 3,
                new SchedulingProperties.Supresion(true, true));
        StaticListableBeanFactory fabrica = new StaticListableBeanFactory();
        fabrica.addBean("canal", canal);
        fabrica.addBean("info", mock(EventoInfoSource.class));
        MensajesLibres libres = new MensajesLibres(() -> agente, () -> canal, lectura,
                Clock.fixed(AHORA, ZoneOffset.UTC), habilitado, Duration.ofMinutes(15),
                List.of("RECORDATORIO", "ENCUESTA"));
        return new EnvioEjecutor(contextos, eventos, mock(TicketAssetSource.class), new ReglasSupresion(propiedades),
                mensajeria, propiedades, fabrica.getBeanProvider(ChannelPolicy.class),
                fabrica.getBeanProvider(EventoInfoSource.class), libres);
    }

    private void ventanaHasta(Instant hasta) {
        given(lectura.ventanaHasta(Fixtures.TELEFONO)).willReturn(Optional.ofNullable(hasta));
    }

    private List<PeticionEnvio> enviadas(int veces) {
        ArgumentCaptor<PeticionEnvio> captor = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(veces)).enviar(captor.capture());
        return captor.getAllValues();
    }

    @Test
    @DisplayName("ventana abierta: el recordatorio sale como texto libre del agente y cuenta para su paso")
    void ventanaAbiertaSaleLibre() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        PeticionEnvio unica = enviadas(1).getFirst();
        assertThat(unica.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(unica.texto()).isEqualTo(TEXTO_IA);
        assertThat(unica.origen()).isEqualTo(OrigenEnvio.AGENDA);
        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(resultado.motivo()).isEqualTo(MensajesLibres.VIA_LIBRE_IA);

        ArgumentCaptor<MensajeLibre.Peticion> pedido = ArgumentCaptor.forClass(MensajeLibre.Peticion.class);
        verify(agente).redactarMensaje(pedido.capture());
        MensajeLibre.Peticion p = pedido.getValue();
        assertThat(p.tipo()).isEqualTo(MensajeLibre.Tipo.RECORDATORIO);
        assertThat(p.fecha()).isEqualTo("martes 20 de octubre");
        assertThat(p.inicio()).isEqualTo("09:00");
        assertThat(p.fin()).isEqualTo("18:00");
        assertThat(p.sede()).isEqualTo("Centro de Convenciones");
        assertThat(p.minutosRestantes()).isEqualTo(30);
        assertThat(p.tiempoRestante()).isEqualTo("30 minutos");
        assertThat(p.campana()).isEqualTo("Campaña Octubre");
        assertThat(p.ultimosMensajes()).hasSize(1);
    }

    @Test
    @DisplayName("ventana cerrada: la plantilla de siempre, sin llamar al agente")
    void ventanaCerradaSalePlantilla() {
        ventanaHasta(AHORA.minus(Duration.ofMinutes(1)));

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        PeticionEnvio unica = enviadas(1).getFirst();
        assertThat(unica.tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
        assertThat(unica.plantilla()).isEqualTo(RECORDATORIO);
        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("ventana abierta pero con menos de 15 min por delante: plantilla")
    void sinMargenSalePlantilla() {
        ventanaHasta(AHORA.plus(Duration.ofMinutes(10)));

        ejecutor(true).ejecutar(fila(RECORDATORIO));

        assertThat(enviadas(1).getFirst().tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("el canal dice cerrada aunque la fila diga otra cosa: plantilla")
    void canalCerradoManda() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(canal.ventanaAbiertaPorTelefono(Fixtures.TELEFONO)).willReturn(false);

        ejecutor(true).ejecutar(fila(RECORDATORIO));

        assertThat(enviadas(1).getFirst().tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
    }

    @Test
    @DisplayName("el agente falla o se pasa del tiempo: texto de respaldo con los mismos datos")
    void agenteFallaSaleRespaldo() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(agente.redactarMensaje(any())).willReturn(Optional.empty());

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        PeticionEnvio unica = enviadas(1).getFirst();
        assertThat(unica.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(unica.texto())
                .startsWith("¡Hola, María!")
                .contains("Congreso IA Lima", "30 minutos", "martes 20 de octubre", "de 09:00 a 18:00",
                        "Centro de Convenciones")
                .endsWith("?");
        assertThat(resultado.motivo()).isEqualTo(MensajesLibres.VIA_LIBRE_RESPALDO);
    }

    @Test
    @DisplayName("el agente devuelve algo que no cumple (sin la hora, sin pregunta): respaldo")
    void textoDelAgenteInvalidoSaleRespaldo() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(agente.redactarMensaje(any())).willReturn(Optional.of(new MensajeLibre.Resultado(true,
                "¡Hola, María! Te esperamos el martes 20 de octubre. ¡Nos vemos!", null)));

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        assertThat(enviadas(1).getFirst().texto()).contains("09:00");
        assertThat(resultado.motivo()).isEqualTo(MensajesLibres.VIA_LIBRE_RESPALDO);
    }

    @Test
    @DisplayName("el gate rechaza el texto (la ventana se cerró justo): la plantilla en la misma ejecución")
    void textoRechazadoSalePlantilla() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.RECHAZADO, null, "VENTANA_CERRADA", UUID.randomUUID()),
                enviado());

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        List<PeticionEnvio> envios = enviadas(2);
        assertThat(envios.get(0).tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(envios.get(1).tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
        assertThat(envios.get(1).plantilla()).isEqualTo(RECORDATORIO);
        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.ENVIADO);
        assertThat(resultado.motivo()).startsWith(MensajesLibres.VIA_PLANTILLA_TRAS_LIBRE).contains("VENTANA_CERRADA");
    }

    @Test
    @DisplayName("suprimido (BAJA) no se reintenta con plantilla")
    void suprimidoNoReintenta() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.SUPRIMIDO, null, "SUPRIMIDO", UUID.randomUUID()));

        EnvioEjecutor.Resultado resultado = ejecutor(true).ejecutar(fila(RECORDATORIO));

        assertThat(enviadas(1).getFirst().tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(resultado.estado()).isEqualTo(EstadoEnvio.SUPRIMIDO);
    }

    @Test
    @DisplayName("interruptor apagado: siempre la plantilla, sin mirar la ventana ni llamar al agente")
    void interruptorApagadoSiemprePlantilla() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));

        ejecutor(false).ejecutar(fila(RECORDATORIO));
        ejecutor(false).ejecutar(fila(ENCUESTA));

        assertThat(enviadas(2)).allMatch(p -> p.tipo() == PeticionEnvio.Tipo.PLANTILLA);
        verifyNoInteractions(agente, lectura);
    }

    @Test
    @DisplayName("la encuesta también sale libre con la ventana abierta")
    void encuestaLibre() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));
        given(agente.redactarMensaje(any())).willReturn(Optional.empty());

        ejecutor(true).ejecutar(fila(ENCUESTA));

        PeticionEnvio unica = enviadas(1).getFirst();
        assertThat(unica.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(unica.texto()).contains("Congreso IA Lima").endsWith("?");
    }

    @Test
    @DisplayName("la ubicación y la confirmación no cambian: siguen siendo plantilla")
    void otrosPasosSiguenIgual() {
        ventanaHasta(AHORA.plus(Duration.ofHours(5)));

        ejecutor(true).ejecutar(fila(Fixtures.eventConfig().plantillas().ubicacion()));

        assertThat(enviadas(1).getFirst().tipo()).isEqualTo(PeticionEnvio.Tipo.PLANTILLA);
        verify(agente, never()).redactarMensaje(any());
    }

    @Test
    @DisplayName("validación del contrato: fecha y hora tal cual, ≤ 600 y terminando en pregunta")
    void validacionDelResultado() {
        MensajeLibre.Peticion p = new MensajeLibre.Peticion(MensajeLibre.Tipo.RECORDATORIO, "María", "Congreso",
                null, "martes 20 de octubre", "09:00", "18:00", "Sede", null, 30, "30 minutos", List.of());
        assertThat(new MensajeLibre.Resultado(true, "Martes 20 de octubre a las 09:00. ¿Vienes? 🙌", null).enviable(p)).isTrue();
        assertThat(new MensajeLibre.Resultado(true, "Martes 20 de octubre a las 9. ¿Vienes?", null).enviable(p)).isFalse();
        assertThat(new MensajeLibre.Resultado(false, "martes 20 de octubre 09:00 ¿Vienes?", "x").enviable(p)).isFalse();
        assertThat(new MensajeLibre.Resultado(true, "martes 20 de octubre 09:00 ¿Vienes?" + "a".repeat(600), null)
                .enviable(p)).isFalse();
    }

    private static ResultadoEnvio enviado() {
        return new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.OK", null, UUID.randomUUID());
    }

    private static EnvioProgramadoEntity fila(String plantilla) {
        return new EnvioProgramadoEntity(UUID.randomUUID(), Fixtures.ASISTENTE, Fixtures.DIA, Fixtures.EVENTO,
                plantilla, -30, AHORA, false);
    }
}
