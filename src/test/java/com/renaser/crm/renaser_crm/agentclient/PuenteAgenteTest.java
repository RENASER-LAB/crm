package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.agentclient.application.MenuDelBot;
import com.renaser.crm.renaser_crm.agentclient.application.PuenteAgente;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AccionAgente;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.observabilidad.CanalMetricas;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

/**
 * Comprueba el reparto de autoridad: el modelo propone, Spring decide, y <b>todo</b> lo que
 * sale —incluido el texto fijo del fallback— pasa por el camino único de salida.
 */
class PuenteAgenteTest {

    private static final String FALLBACK =
            "Recibimos tu consulta. Nuestro equipo la revisara y te respondera pronto.";

    private AgentClient agente;
    private MensajeriaSaliente mensajeria;
    private AgentActionSink acciones;
    private PuenteAgente puente;
    private Optional<InscripcionPorChat.Respuesta> inscripcion = Optional.empty();
    private MenuDelBot menu;

    @BeforeEach
    void preparar() {
        agente = mock(AgentClient.class);
        mensajeria = mock(MensajeriaSaliente.class);
        acciones = mock(AgentActionSink.class);
        menu = mock(MenuDelBot.class);
        MessagingContextSource contextos = mock(MessagingContextSource.class);

        given(contextos.loadForMessaging(any())).willReturn(Optional.of(Fixtures.contexto()));
        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.X", null, UUID.randomUUID()));

        puente = new PuenteAgente(agente, contextos, mensajeria, acciones,
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK),
                new CanalMetricas(new SimpleMeterRegistry()),
                eventoId -> Optional.empty(),
                (telefono, texto) -> inscripcion,
                menu);
    }

    @Test
    @DisplayName("respuesta normal del agente: se envia su texto, con origen AGENTE")
    void respuestaNormalSeEnvia() {
        given(agente.invoke(any())).willReturn(Optional.of(new AgentResult(
                "CONSULTAR_HORARIO", "Empieza a las 9:00.", List.of(), false, 0.9d)));

        puente.alRecibirMensaje(texto("¿a que hora empieza?"));

        PeticionEnvio enviado = capturarEnvio();
        assertThat(enviado.texto()).isEqualTo("Empieza a las 9:00.");
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.AGENTE);
    }

    @Test
    @DisplayName("handoff: no se envia lo que diga el modelo, responde el fallback")
    void handoffActivaElFallback() {
        given(agente.invoke(any())).willReturn(Optional.of(new AgentResult(
                "FUERA_DE_ALCANCE", "", List.of(), true, 1.0d)));

        puente.alRecibirMensaje(texto("¿me recomiendas un restaurante?"));

        PeticionEnvio enviado = capturarEnvio();
        assertThat(enviado.texto()).isEqualTo(FALLBACK);
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.FALLBACK);
    }

    @Test
    @DisplayName("agente apagado: el sistema responde igual, con el fallback")
    void agenteCaidoActivaElFallback() {
        given(agente.invoke(any())).willReturn(Optional.empty());

        puente.alRecibirMensaje(texto("hola"));

        assertThat(capturarEnvio().origen()).isEqualTo(OrigenEnvio.FALLBACK);
    }

    /**
     * El fallback es texto fijo, pero sigue siendo un mensaje saliente: no puede saltarse
     * consentimiento, supresión, tope ni ventana. Por eso va por {@code MensajeriaSaliente},
     * que es lo que llama al gate.
     */
    @Test
    @DisplayName("el fallback tambien pasa por el camino unico de salida")
    void elFallbackNoSeSaltaElGate() {
        given(agente.invoke(any())).willReturn(Optional.empty());

        puente.alRecibirMensaje(texto("hola"));

        verify(mensajeria).enviar(any(PeticionEnvio.class));
    }

    @Test
    @DisplayName("las acciones se entregan a P2, nunca se ejecutan aqui")
    void lasAccionesSeProponenNoSeEjecutan() {
        given(agente.invoke(any())).willReturn(Optional.of(new AgentResult(
                "CANCELAR_ASISTENCIA", "Entiendo.",
                List.of(new AccionAgente(AccionAgente.Tipo.CANCELAR_ASISTENCIA, null)), false, 0.9d)));

        puente.alRecibirMensaje(texto("ya no voy a poder ir"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AccionAgente>> captor = ArgumentCaptor.forClass(List.class);
        verify(acciones).proponer(org.mockito.ArgumentMatchers.eq(Fixtures.ASISTENTE),
                captor.capture(), org.mockito.ArgumentMatchers.anyString());
        assertThat(captor.getValue()).extracting(AccionAgente::tipo)
                .containsExactly(AccionAgente.Tipo.CANCELAR_ASISTENCIA);
    }

    @Test
    @DisplayName("un boton no llega al agente: ya tiene su camino determinista")
    void losBotonesNoVanAlAgente() {
        puente.alRecibirMensaje(new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO,
                Fixtures.ASISTENTE, TipoMensaje.BOTON, null, "CONFIRMO", null, "wamid.B"));

        verifyNoInteractions(agente);
        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("una baja no llega al agente: es determinista por ley, no interpretable")
    void laBajaNoVaAlAgente() {
        puente.alRecibirMensaje(texto("BAJA"));

        verifyNoInteractions(agente);
        verify(mensajeria, never()).enviar(any());
    }

    @Test
    @DisplayName("sin asistente resuelto no se invoca al agente ni se responde")
    void sinAsistenteNoSeInvoca() {
        puente.alRecibirMensaje(new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO,
                null, TipoMensaje.TEXTO, "hola", null, null, "wamid.T"));

        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("un número nuevo que escribe con el enlace del evento: responde la inscripción, no el agente")
    void inscripcionVaAntesQueElAgente() {
        inscripcion = Optional.of(new InscripcionPorChat.Respuesta(null, "¿me dices tu nombre y apellido?"));

        puente.alRecibirMensaje(new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO,
                null, TipoMensaje.TEXTO, "Hola, quiero mi entrada (renaser-26)", null, null, "wamid.T"));

        PeticionEnvio enviado = capturarEnvio();
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.INSCRIPCION);
        assertThat(enviado.asistenteId()).isNull();
        assertThat(enviado.telefono()).isEqualTo(Fixtures.TELEFONO);
        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("si el menú contesta, el agente no se invoca")
    void elMenuVaAntesQueElAgente() {
        given(menu.atender(any())).willReturn(true);

        puente.alRecibirMensaje(texto("hola"));

        verify(menu).atender(any());
        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("orden: inscripción, después menú, después agente")
    void ordenInscripcionMenuAgente() {
        given(agente.invoke(any())).willReturn(Optional.empty());

        puente.alRecibirMensaje(texto("¿hay estacionamiento?"));

        InOrder orden = inOrder(menu, agente);
        orden.verify(menu).atender(any());
        orden.verify(agente).invoke(any());
    }

    @Test
    @DisplayName("una inscripción en curso no llega ni al menú")
    void laInscripcionNoPasaPorElMenu() {
        inscripcion = Optional.of(new InscripcionPorChat.Respuesta(null, "¿me dices tu nombre y apellido?"));

        puente.alRecibirMensaje(texto("hola"));

        verifyNoInteractions(menu);
        assertThat(capturarEnvio().origen()).isEqualTo(OrigenEnvio.INSCRIPCION);
    }

    @Test
    @DisplayName("los botones bot: van al menú y nunca al agente")
    void losBotonesDelMenuVanAlMenu() {
        given(menu.atender(any())).willReturn(true);

        puente.alRecibirMensaje(new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO,
                null, TipoMensaje.BOTON, "Próximos eventos", "bot:PROXIMOS_EVENTOS", null, "wamid.M"));

        verify(menu).atender(any());
        verifyNoInteractions(agente);
    }

    @Test
    @DisplayName("a «¿dónde es?» el bot manda el texto y detrás el pin, que WhatsApp dibuja como mapa")
    void ubicacionLlevaPin() {
        var info = new com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource.InfoEvento(null, "Calle 1",
                "https://maps.app.goo.gl/x", List.of(), -16.38, -71.53);
        var respuesta = new AgentResult("CONSULTAR_UBICACION", "📍 Calle 1\nhttps://maps.app.goo.gl/x", List.of(), false, 0.9d);

        PeticionEnvio.Ubicacion pin = PuenteAgente.pinDelLugar(respuesta, Fixtures.contexto(), info);

        assertThat(pin).isNotNull();
        assertThat(pin.lat()).isEqualTo(-16.38);
        assertThat(pin.lng()).isEqualTo(-71.53);
    }

    @Test
    @DisplayName("sin pin si el evento ya pasó (la respuesta no da el lugar), si no hay coordenadas o si pregunta otra cosa")
    void sinPinCuandoNoToca() {
        var conPunto = new com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource.InfoEvento(null, "Calle 1",
                "https://maps.app.goo.gl/x", List.of(), -16.38, -71.53);
        var sinPunto = new com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource.InfoEvento(null, "Calle 1",
                "https://maps.app.goo.gl/x", List.of());

        assertThat(PuenteAgente.pinDelLugar(new AgentResult("CONSULTAR_UBICACION",
                "Ese evento ya pasó 🙏", List.of(), false, 0.9d), Fixtures.contexto(), conPunto)).isNull();
        assertThat(PuenteAgente.pinDelLugar(new AgentResult("CONSULTAR_UBICACION",
                "📍 Calle 1", List.of(), false, 0.9d), Fixtures.contexto(), sinPunto)).isNull();
        assertThat(PuenteAgente.pinDelLugar(new AgentResult("CONSULTAR_HORARIO",
                "Empieza 17:00 en Calle 1", List.of(), false, 0.9d), Fixtures.contexto(), conPunto)).isNull();
    }

    private PeticionEnvio capturarEnvio() {
        ArgumentCaptor<PeticionEnvio> captor = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria).enviar(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("bot en pausa: ni inscripcion, ni menu, ni agente, ni ningun envio")
    void enPausaNoContestaNada() {
        PuenteAgente enPausa = new PuenteAgente(agente, mock(MessagingContextSource.class), mensajeria, acciones,
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK),
                new CanalMetricas(new SimpleMeterRegistry()),
                eventoId -> Optional.empty(),
                (telefono, texto) -> {
                    throw new AssertionError("en pausa no se intenta inscribir");
                },
                menu, null, () -> true);

        enPausa.alRecibirMensaje(texto("hola"));
        enPausa.alRecibirMensaje(texto("Hola, quiero mi entrada (congreso-ia-2026)"));

        verifyNoInteractions(menu);
        verifyNoInteractions(agente);
        verifyNoInteractions(mensajeria);
    }

    private static MensajeEntranteRecibido texto(String cuerpo) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO, Fixtures.ASISTENTE,
                TipoMensaje.TEXTO, cuerpo, null, null, "wamid." + cuerpo.hashCode());
    }
}
