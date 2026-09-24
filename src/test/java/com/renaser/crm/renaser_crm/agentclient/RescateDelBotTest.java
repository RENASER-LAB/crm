package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.agentclient.application.RescateDelBot;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.Dia;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RecorridoBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaConContexto;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;

/**
 * Lo que intenta el bot antes del «le pasamos tu mensaje al equipo»: la IA con los datos del
 * evento (solo con el interruptor encendido) y, tras dos «no te entendí», los flujos del evento.
 */
class RescateDelBotTest {

    private static final String FALLBACK = "¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo.";
    private static final UUID PRECIO = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID LLEGAR = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");

    private AgentClient agente;
    private ProximosEventosSource proximos;
    private RespuestasBotSource fuente;
    private RecorridoBot recorrido;
    private RescateDelBot rescate;
    private int seguidas;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void preparar() {
        agente = mock(AgentClient.class);
        proximos = mock(ProximosEventosSource.class);
        fuente = mock(RespuestasBotSource.class);
        recorrido = mock(RecorridoBot.class);
        ObjectProvider<RespuestasBotSource> proveedor = mock(ObjectProvider.class);
        given(proveedor.getIfAvailable()).willReturn(fuente);
        given(recorrido.sinCoincidencia(any())).willAnswer(i -> ++seguidas);
        given(fuente.deEvento(Fixtures.EVENTO)).willReturn(List.of(
                new RespuestaBot(PRECIO, Fixtures.EVENTO, "💰 Precio y pago", List.of("precio"), "💰 Cuesta S/ 50.", List.of(), true),
                new RespuestaBot(UUID.randomUUID(), Fixtures.EVENTO, "Borrador", List.of("x"), "Cuesta [COMPLETAR precio]", List.of())));
        rescate = new RescateDelBot(proveedor, proximos, agente, recorrido,
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK));
    }

    @Test
    @DisplayName("interruptor apagado (por defecto): ni se llama a la IA; el primer «no te entendí» sigue igual")
    void conElInterruptorApagadoNoHayIa() {
        evento(false);
        entradas();

        assertThat(rescate.rescatar(Fixtures.contexto(), "¿hay estacionamiento?", null, true)).isEmpty();

        verify(agente, never()).responderConContexto(any());
    }

    @Test
    @DisplayName("interruptor encendido: la IA responde con los datos del evento y ofrece los flujos como botones")
    void iaRespondeConLosFlujos() {
        evento(true);
        entradas(entrada(PRECIO, "💰 Precio y pago"), entrada(LLEGAR, "📍 Cómo llegar"));
        given(agente.responderConContexto(any())).willReturn(Optional.of(
                new RespuestaConContexto.Resultado("🚗 Sí, hay estacionamiento en el sótano.", false, 0.9)));

        List<PeticionEnvio> envios = rescate.rescatar(Fixtures.contexto(), "¿hay estacionamiento?", null, true);
        assertThat(envios).hasSize(1);
        PeticionEnvio envio = envios.getFirst();

        assertThat(envio.origen()).isEqualTo(OrigenEnvio.AGENTE);
        assertThat(envio.telefono()).isEqualTo(Fixtures.TELEFONO);
        MensajeInteractivo m = envio.interactivo();
        assertThat(m.texto()).isEqualTo("🚗 Sí, hay estacionamiento en el sótano.\n\n¿Te ayudo con algo más? 👇");
        assertThat(m.botones()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:RESPUESTA:" + PRECIO, "bot:RESPUESTA:" + LLEGAR, "bot:INSCRIBIRME:" + Fixtures.EVENTO);
        verify(recorrido).anotar(Fixtures.TELEFONO, Fixtures.EVENTO, null, RecorridoBot.Paso.IA_RESPONDIO);
        verify(recorrido).coincidio(Fixtures.TELEFONO);

        // A la IA solo le llegan las respuestas completas del evento, nunca un borrador con marcador.
        ArgumentCaptor<RespuestaConContexto.Peticion> peticion = ArgumentCaptor.forClass(RespuestaConContexto.Peticion.class);
        verify(agente).responderConContexto(peticion.capture());
        assertThat(peticion.getValue().respuestas()).extracting(RespuestaConContexto.Configurada::titulo)
                .containsExactly("💰 Precio y pago");
        assertThat(peticion.getValue().contexto().evento().id()).isEqualTo(Fixtures.EVENTO);
        assertThat(peticion.getValue().mensaje()).isEqualTo("¿hay estacionamiento?");
    }

    @Test
    @DisplayName("sin flujos, tras la respuesta de la IA van «Inscribirme» y «Menú»")
    void iaSinFlujosVuelveAlMenu() {
        evento(true);
        entradas();
        given(agente.responderConContexto(any())).willReturn(Optional.of(
                new RespuestaConContexto.Resultado("Sí 🙂", false, 0.9)));

        MensajeInteractivo m = rescate.rescatar(Fixtures.contexto(), "¿hay wifi?", null, true).getFirst().interactivo();

        assertThat(m.botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:INSCRIBIRME:" + Fixtures.EVENTO, "bot:MENU");
    }

    @Test
    @DisplayName("la IA no sabe (o no responde): se anota y sigue lo de siempre")
    void iaNoSabe() {
        evento(true);
        entradas();
        given(agente.responderConContexto(any())).willReturn(Optional.of(new RespuestaConContexto.Resultado("", true, 0.2)));

        assertThat(rescate.rescatar(Fixtures.contexto(), "¿me hacen factura?", null, true)).isEmpty();
        verify(recorrido).anotar(Fixtures.TELEFONO, Fixtures.EVENTO, null, RecorridoBot.Paso.IA_NO_SUPO);

        given(agente.responderConContexto(any())).willReturn(Optional.empty());
        assertThat(rescate.rescatar(Fixtures.contexto(), "¿y boleta?", null, true)).isEmpty();
    }

    @Test
    @DisplayName("agente caído: la IA de respaldo tampoco se intenta")
    void agenteCaidoNoIntentaIa() {
        evento(true);
        entradas();

        rescate.rescatar(Fixtures.contexto(), "hola?", null, false);

        verify(agente, never()).responderConContexto(any());
    }

    @Test
    @DisplayName("dos mensajes seguidos sin coincidencia: el texto de respaldo exacto con la lista de flujos")
    void alSegundoSeOfrecenLosFlujos() {
        evento(false);
        entradas(entrada(PRECIO, "💰 Precio y pago"));

        assertThat(rescate.rescatar(Fixtures.contexto(), "asdf", null, true)).isEmpty();
        List<PeticionEnvio> envios = rescate.rescatar(Fixtures.contexto(), "qwer", null, true);

        assertThat(envios).hasSize(2);
        // Al final, el respaldo exacto como texto: la consola sigue viendo «Pasado al equipo».
        assertThat(envios.getLast().texto()).isEqualTo(FALLBACK);
        assertThat(envios.getLast().origen()).isEqualTo(OrigenEnvio.FALLBACK);
        assertThat(envios.getFirst().origen()).isEqualTo(OrigenEnvio.MENU);
        MensajeInteractivo m = envios.getFirst().interactivo();
        assertThat(m.texto()).contains("quizá encuentres aquí lo que buscas");
        assertThat(m.esLista()).isTrue();
        assertThat(m.filas()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:RESPUESTA:" + PRECIO, "bot:INSCRIBIRME:" + Fixtures.EVENTO, "bot:HABLAR_CON_PERSONA", "bot:MENU");
        verify(recorrido).anotar(Fixtures.TELEFONO, Fixtures.EVENTO, null, RecorridoBot.Paso.FLUJOS_OFRECIDOS);
    }

    @Test
    @DisplayName("sin flujos en el evento no se ofrece nada: el respaldo de siempre")
    void sinFlujosNoSeOfreceNada() {
        evento(false);
        entradas();

        rescate.rescatar(Fixtures.contexto(), "asdf", null, true);
        assertThat(rescate.rescatar(Fixtures.contexto(), "qwer", null, true)).isEmpty();
    }

    // ------------------------------------------------------------------ utilidades

    private void evento(boolean respuestaIa) {
        given(proximos.de(Fixtures.EVENTO)).willReturn(Optional.of(new EventoProximo(Fixtures.EVENTO, Fixtures.SLUG,
                "Congreso IA", "Centro de Convenciones", false,
                List.of(new Dia(LocalDate.of(2026, 10, 20), LocalTime.of(9, 0), LocalTime.of(18, 0))),
                LocalDate.of(2026, 10, 20), respuestaIa)));
    }

    private void entradas(RespuestaBot... entradas) {
        given(fuente.entradasDeEvento(Fixtures.EVENTO)).willReturn(List.of(entradas));
    }

    private static RespuestaBot entrada(UUID id, String titulo) {
        return new RespuestaBot(id, Fixtures.EVENTO, titulo, List.of(titulo), "Texto de " + titulo, List.of(), true);
    }
}
