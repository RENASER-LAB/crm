package com.renaser.crm.renaser_crm.agentclient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;

import com.renaser.crm.renaser_crm.Fixtures;
import com.renaser.crm.renaser_crm.agentclient.application.MenuDelBot;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.shared.dto.TipoMensaje;
import com.renaser.crm.renaser_crm.shared.events.AsistentePidioReenvioQr;
import com.renaser.crm.renaser_crm.shared.events.MensajeEntranteRecibido;
import com.renaser.crm.renaser_crm.shared.ports.EventoInfoSource;
import com.renaser.crm.renaser_crm.shared.ports.InscripcionPorChat;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.OrigenEnvio;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.Dia;
import com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.MenuBot;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.RespuestaBot;
import com.renaser.crm.renaser_crm.whatsapp.HistorialSaliente;
import com.renaser.crm.renaser_crm.whatsapp.MensajeriaSaliente;
import com.renaser.crm.renaser_crm.whatsapp.PeticionEnvio;
import com.renaser.crm.renaser_crm.whatsapp.ResultadoEnvio;
import com.renaser.crm.renaser_crm.whatsapp.domain.TipoMensajeCanal;

/**
 * La capa determinista del bot, acción por acción. Todo lo que sale va por
 * {@code MensajeriaSaliente} (aquí un mock) y con origen {@code MENU}, salvo la inscripción, que
 * conserva el suyo.
 */
class MenuDelBotTest {

    private static final String FALLBACK = "¡Gracias por escribirnos! 🙌 Le pasamos tu mensaje a nuestro equipo.";
    private static final String DESCONOCIDO = "+51900000001";
    private static final Instant AHORA = Instant.parse("2026-09-24T15:00:00Z");
    private static final UUID EVENTO = UUID.fromString("55555555-5555-5555-5555-555555555555");

    private MensajeriaSaliente mensajeria;
    private MessagingContextSource contextos;
    private ProximosEventosSource proximos;
    private HistorialSaliente historial;
    private ApplicationEventPublisher publicador;
    private RespuestasBotSource fuente;
    private ObjectProvider<RespuestasBotSource> proveedor;
    private EventoInfoSource.InfoEvento info;
    private final List<String> textosInscripcion = new ArrayList<>();
    private Optional<InscripcionPorChat.Respuesta> inscripcion = Optional.empty();
    private MenuDelBot bot;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void preparar() {
        mensajeria = mock(MensajeriaSaliente.class);
        contextos = mock(MessagingContextSource.class);
        proximos = mock(ProximosEventosSource.class);
        historial = mock(HistorialSaliente.class);
        publicador = mock(ApplicationEventPublisher.class);
        fuente = mock(RespuestasBotSource.class);
        proveedor = mock(ObjectProvider.class);

        given(mensajeria.enviar(any())).willReturn(
                new ResultadoEnvio(ResultadoEnvio.Estado.ENVIADO, "wamid.X", null, UUID.randomUUID()));
        given(contextos.loadForMessaging(Fixtures.ASISTENTE)).willReturn(Optional.of(Fixtures.contexto()));
        given(contextos.porTelefono(any())).willReturn(Optional.empty());
        given(historial.ultimo(any())).willReturn(Optional.empty());
        given(proveedor.getIfAvailable()).willReturn(null);

        bot = new MenuDelBot(proveedor, contextos, proximos, id -> Optional.ofNullable(info),
                (telefono, texto) -> {
                    textosInscripcion.add(texto);
                    return inscripcion;
                },
                mensajeria, historial, publicador,
                new AgenteProperties("fake", "http://localhost:8000", 5000, FALLBACK),
                Clock.fixed(AHORA, ZoneOffset.UTC), "https://renaser.pe/", interesados);
    }

    private final com.renaser.crm.renaser_crm.shared.ports.InteresadosSink interesados =
            mock(com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.class);

    @Test
    @DisplayName("tocar un evento de «Próximos eventos» lo anota como interesado tibio en ese evento")
    void tocarUnEventoAnotaInteres() {
        UUID eventoId = UUID.randomUUID();
        given(proximos.proximos(org.mockito.ArgumentMatchers.anyInt())).willReturn(List.of());

        bot.atender(boton("bot:EVENTO:" + eventoId));

        org.mockito.Mockito.verify(interesados).registrar(Fixtures.TELEFONO, eventoId,
                com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.ORIGEN_MENU,
                com.renaser.crm.renaser_crm.shared.ports.InteresadosSink.Temperatura.TIBIO);
    }

    // ------------------------------------------------------------------ qué atiende

    @Test
    @DisplayName("un desconocido dice hola: el menú por defecto con tres botones, sin nombre")
    void desconocidoSaluda() {
        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "¡Hola! 👋"))).isTrue();

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.MENU);
        assertThat(enviado.asistenteId()).isNull();
        assertThat(enviado.telefono()).isEqualTo(DESCONOCIDO);
        assertThat(enviado.tipo()).isEqualTo(PeticionEnvio.Tipo.INTERACTIVO);
        assertThat(enviado.interactivo().texto()).isEqualTo("¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?");
        assertThat(enviado.interactivo().botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
    }

    @Test
    @DisplayName("un asistente dice buenas: el menú le habla por su primer nombre")
    void conocidoSaluda() {
        assertThat(bot.atender(texto("Buenas"))).isTrue();

        assertThat(unEnvio().interactivo().texto()).startsWith("¡Hola María! 👋");
    }

    @Test
    @DisplayName("CONFIRMO, NO_PODRE, BAJA y botones ajenos no son asunto del menú")
    void loQueNoEsDelMenu() {
        assertThat(bot.atender(boton("CONFIRMO"))).isFalse();
        assertThat(bot.atender(boton("NOPODRE"))).isFalse();
        assertThat(bot.atender(boton("otro.menu"))).isFalse();
        assertThat(bot.atender(boton(null))).isFalse();
        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "BAJA"))).isFalse();
        assertThat(bot.atender(new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO,
                Fixtures.ASISTENTE, TipoMensaje.FLOW, null, null, null, "wamid.F"))).isFalse();

        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("un id bot: ilegible responde con el menú, no con silencio")
    void idIlegible() {
        assertThat(bot.atender(boton("bot:BAILAR"))).isTrue();

        assertThat(unEnvio().interactivo().botones()).hasSize(3);
    }

    @Test
    @DisplayName("un asistente que pregunta algo que no está configurado: sigue el agente")
    void conocidoSinCoincidencia() {
        assertThat(bot.atender(texto("¿hay estacionamiento?"))).isFalse();

        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("un desconocido que escribe cualquier cosa recibe el menú")
    void desconocidoCualquierCosa() {
        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "info del evento porfa"))).isTrue();

        assertThat(unEnvio().interactivo()).isNotNull();
    }

    @Test
    @DisplayName("ya vio el menú y escribe otra cosa: no se repite el menú, pasa al equipo (nunca silencio)")
    void noRepiteElMenu() {
        given(historial.ultimo(DESCONOCIDO)).willReturn(Optional.of(new HistorialSaliente.SalienteReciente(
                TipoMensajeCanal.INTERACTIVO,
                "¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?\n[📅 Próximos eventos]",
                true, AHORA.minusSeconds(300))));

        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "desactivame esto porfa"))).isTrue();
        assertThat(unEnvio().texto()).isEqualTo(FALLBACK);

        // Pero a un «hola» explícito sí se le contesta con el menú.
        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "hola"))).isTrue();
    }

    @Test
    @DisplayName("si ya se le pasó al equipo hace poco, no se le repite el texto de respaldo")
    void noRepiteElRespaldo() {
        given(historial.ultimo(DESCONOCIDO)).willReturn(Optional.of(new HistorialSaliente.SalienteReciente(
                TipoMensajeCanal.TEXTO, FALLBACK, true, AHORA.minusSeconds(60))));

        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "???"))).isFalse();
        verifyNoInteractions(mensajeria);
    }

    @Test
    @DisplayName("«desactiva» o «para ya»: le dice cómo darse de baja y le ofrece una persona, sin aplicar la baja")
    void pedirQueElBotPare() {
        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "Desactiva"))).isTrue();

        MensajeInteractivo m = unEnvio().interactivo();
        assertThat(m.texto()).contains("BAJA");
        assertThat(m.botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:HABLAR_CON_PERSONA", "bot:MENU");
    }

    @Test
    @DisplayName("saludos estirados o dobles también abren el menú; una pregunta no")
    void saludosTolerantes() {
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.TextoBot.esSaludo("Holaaa!!")).isTrue();
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.TextoBot.esSaludo("buenaaas tardes")).isTrue();
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.TextoBot.esSaludo("hola, ¿dónde es?")).isFalse();
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.TextoBot.pideParar("¿para cuándo es?")).isFalse();
        assertThat(com.renaser.crm.renaser_crm.agentclient.application.TextoBot.pideParar("PARA YA")).isTrue();
    }

    @Test
    @DisplayName("pasados los 10 min, o si lo último no fue el menú, se vuelve a ofrecer")
    void menuViejoSeRepite() {
        given(historial.ultimo(DESCONOCIDO)).willReturn(Optional.of(new HistorialSaliente.SalienteReciente(
                TipoMensajeCanal.INTERACTIVO, "¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?",
                true, AHORA.minusSeconds(700))));

        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "???"))).isTrue();
    }

    // ------------------------------------------------------------------ configuración del equipo

    @Test
    @DisplayName("con más de 3 opciones el menú sale como lista «Ver opciones»")
    void menuConfiguradoComoLista() {
        conFuente();
        UUID respuesta = UUID.randomUUID();
        given(fuente.menu()).willReturn(new MenuBot("Hola{nombre}, elige:", List.of(
                new Boton("Eventos", Accion.PROXIMOS_EVENTOS, null),
                new Boton("Precios", Accion.RESPUESTA, respuesta),
                new Boton("Horario", Accion.HORARIO, null),
                new Boton("Mi entrada", Accion.MI_ENTRADA, null))));

        bot.atender(texto("menu"));

        MensajeInteractivo menu = unEnvio().interactivo();
        assertThat(menu.texto()).startsWith("Hola María, elige:").contains("pulsa *Enviar*");
        assertThat(menu.esLista()).isTrue();
        assertThat(menu.textoLista()).isEqualTo("Ver opciones");
        assertThat(menu.filas()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:PROXIMOS_EVENTOS", "bot:RESPUESTA:" + respuesta, "bot:HORARIO", "bot:MI_ENTRADA");
    }

    @Test
    @DisplayName("si la configuración falla, sale el menú por defecto")
    void fuenteRota() {
        conFuente();
        given(fuente.menu()).willThrow(new IllegalStateException("tabla no existe"));

        assertThat(bot.atender(texto("hola"))).isTrue();

        assertThat(unEnvio().interactivo().texto()).startsWith("¡Hola María! 👋");
    }

    @Test
    @DisplayName("las respuestas del evento de la persona van antes que las generales")
    void respuestaDelEventoPrimero() {
        conFuente();
        RespuestaBot general = new RespuestaBot(UUID.randomUUID(), null, "Precio", List.of("precio"),
                "Es gratis 🙌", List.of());
        RespuestaBot delEvento = new RespuestaBot(UUID.randomUUID(), Fixtures.EVENTO, "Precio",
                List.of("precio", "cuanto cuesta"), "Para{nombre} cuesta S/ 20",
                List.of(new Boton("✍️ Inscribirme", Accion.INSCRIBIRME, null),
                        new Boton("Sin destino", Accion.RESPUESTA, null)));
        given(fuente.deEvento(Fixtures.EVENTO)).willReturn(List.of(delEvento));
        given(fuente.generales()).willReturn(List.of(general));

        assertThat(bot.atender(texto("¿Cuál es el PRECIO?"))).isTrue();

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.MENU);
        assertThat(enviado.interactivo().texto()).isEqualTo("Para María cuesta S/ 20");
        assertThat(enviado.interactivo().botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:INSCRIBIRME:" + Fixtures.EVENTO);
    }

    @Test
    @DisplayName("una respuesta sin botones sale como texto; un desconocido solo ve las generales")
    void respuestaGeneralEnTexto() {
        conFuente();
        given(fuente.generales()).willReturn(List.of(new RespuestaBot(UUID.randomUUID(), null, "Pago",
                List.of("yape"), "Aceptamos Yape y Plin 💜", List.of())));

        assertThat(bot.atender(textoDe(DESCONOCIDO, null, "puedo pagar con yape?"))).isTrue();

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.tipo()).isEqualTo(PeticionEnvio.Tipo.TEXTO);
        assertThat(enviado.texto()).isEqualTo("Aceptamos Yape y Plin 💜");
        verify(fuente, never()).deEvento(any());
    }

    @Test
    @DisplayName("bot:RESPUESTA muestra esa respuesta; si ya no existe, el menú")
    void respuestaPorId() {
        conFuente();
        UUID id = UUID.randomUUID();
        given(fuente.porId(id)).willReturn(Optional.of(new RespuestaBot(id, null, "t", List.of(), "Así es 👍",
                List.of())));
        given(fuente.porId(EVENTO)).willReturn(Optional.empty());

        bot.atender(boton("bot:RESPUESTA:" + id));
        bot.atender(boton("bot:RESPUESTA:" + EVENTO));

        List<PeticionEnvio> envios = envios(2);
        assertThat(envios.get(0).texto()).isEqualTo("Así es 👍");
        assertThat(envios.get(1).interactivo().botones()).hasSize(3);
    }

    // ------------------------------------------------------------------ eventos

    @Test
    @DisplayName("Próximos eventos con uno solo: directo a su ficha, sin lista que abrir y enviar")
    void unSoloEventoVaDirectoALaFicha() {
        given(proximos.proximos(org.mockito.ArgumentMatchers.anyInt())).willReturn(List.of(evento(true)));

        bot.atender(boton("bot:PROXIMOS_EVENTOS"));

        MensajeInteractivo ficha = unEnvio().interactivo();
        assertThat(ficha.esLista()).isFalse();
        assertThat(ficha.botones()).extracting(MensajeInteractivo.Opcion::id).contains("bot:INSCRIBIRME:" + EVENTO);
    }

    @Test
    @DisplayName("Próximos eventos con varios: una lista con una fila por evento, su fecha y cómo elegir")
    void proximosEventos() {
        var base = evento(true);
        var otro = new com.renaser.crm.renaser_crm.shared.ports.ProximosEventosSource.EventoProximo(
                UUID.randomUUID(), "otro", "Otro evento", base.sede(), false, base.dias(), base.ultimoDia());
        given(proximos.proximos(10)).willReturn(List.of(evento(true), otro));

        bot.atender(boton("bot:PROXIMOS_EVENTOS"));

        MensajeInteractivo lista = unEnvio().interactivo();
        assertThat(lista.esLista()).isTrue();
        assertThat(lista.texto()).contains("pulsa *Enviar*");
        assertThat(lista.filas()).hasSize(2).first().satisfies(f -> {
            assertThat(f.id()).isEqualTo("bot:EVENTO:" + EVENTO);
            assertThat(f.titulo()).isEqualTo("RENASER Week");
            assertThat(f.descripcion()).isEqualTo("sábado 3 de octubre · 9:00");
        });
    }

    @Test
    @DisplayName("sin próximos eventos: un texto amable")
    void sinProximosEventos() {
        given(proximos.proximos(10)).willReturn(List.of());

        bot.atender(boton("bot:PROXIMOS_EVENTOS"));

        assertThat(unEnvio().texto()).contains("no tenemos eventos próximos");
    }

    @Test
    @DisplayName("elegir un evento: su tarjeta con Inscribirme, Ubicación y Menú")
    void tarjetaDelEvento() {
        given(proximos.de(EVENTO)).willReturn(Optional.of(evento(true)));

        bot.atender(boton("bot:EVENTO:" + EVENTO));

        MensajeInteractivo tarjeta = unEnvio().interactivo();
        assertThat(tarjeta.texto()).contains("*RENASER Week*", "sábado 3 de octubre de 9:00 a 18:00",
                "Auditorio UNSA");
        assertThat(tarjeta.botones()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:INSCRIBIRME:" + EVENTO, "bot:UBICACION:" + EVENTO, "bot:MENU");
    }

    @Test
    @DisplayName("Inscribirme con inscripción por WhatsApp: arranca la conversación de P2, con su origen")
    void inscribirmePorWhatsapp() {
        given(proximos.de(EVENTO)).willReturn(Optional.of(evento(true)));
        inscripcion = Optional.of(new InscripcionPorChat.Respuesta(null, "¿Me dices tu nombre y apellido?"));

        bot.atender(textoBoton(DESCONOCIDO, "bot:INSCRIBIRME:" + EVENTO));

        assertThat(textosInscripcion).containsExactly("Quiero mi entrada (renaser-26)");
        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.INSCRIPCION);
        assertThat(enviado.texto()).isEqualTo("¿Me dices tu nombre y apellido?");
    }

    @Test
    @DisplayName("Inscribirme sin inscripción por WhatsApp: el enlace de la página")
    void inscribirmePorEnlace() {
        given(proximos.de(EVENTO)).willReturn(Optional.of(evento(false)));

        bot.atender(textoBoton(DESCONOCIDO, "bot:INSCRIBIRME:" + EVENTO));

        assertThat(textosInscripcion).isEmpty();
        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.MENU);
        assertThat(enviado.texto()).contains("https://renaser.pe/pase?evento=renaser-26");
    }

    @Test
    @DisplayName("Ubicación del evento de la persona: dirección, enlace y el pin detrás")
    void ubicacionConPin() {
        given(proximos.de(Fixtures.EVENTO)).willReturn(Optional.of(new EventoProximo(Fixtures.EVENTO, "c",
                "Congreso IA Lima", "Centro de Convenciones", false,
                List.of(new Dia(LocalDate.of(2026, 10, 20), LocalTime.of(9, 0), LocalTime.of(18, 0))),
                LocalDate.of(2026, 10, 20))));
        info = new EventoInfoSource.InfoEvento(null, "Av. Arequipa 123", "https://maps.app.goo.gl/x",
                List.of(new EventoInfoSource.Nota("UBICACION", "Entrada por la puerta 2")), -12.1, -77.0);

        bot.atender(boton("bot:UBICACION"));

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.texto()).contains("María", "*Congreso IA Lima* es en Centro de Convenciones, Av. Arequipa 123",
                "https://maps.app.goo.gl/x", "puerta 2");
        assertThat(enviado.ubicacion()).isNotNull();
        assertThat(enviado.ubicacion().lat()).isEqualTo(-12.1);
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.MENU);
    }

    @Test
    @DisplayName("Ubicación de un evento que ya pasó: se dice, sin dirección")
    void ubicacionDeEventoPasado() {
        given(proximos.de(EVENTO)).willReturn(Optional.of(new EventoProximo(EVENTO, "viejo", "Evento Viejo",
                "Auditorio", false, List.of(), LocalDate.of(2026, 8, 1))));
        info = new EventoInfoSource.InfoEvento(null, "Calle 1", "https://maps.app.goo.gl/x", List.of(), 1.0, 2.0);

        bot.atender(boton("bot:UBICACION:" + EVENTO));

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.texto()).contains("ya pasó", "1 de agosto").doesNotContain("Calle 1");
        assertThat(enviado.ubicacion()).isNull();
    }

    @Test
    @DisplayName("Ubicación sin saber de qué evento: el menú, diciendo qué falta")
    void ubicacionSinEvento() {
        bot.atender(textoBoton(DESCONOCIDO, "bot:UBICACION"));

        MensajeInteractivo menu = unEnvio().interactivo();
        assertThat(menu.texto()).contains("de qué evento");
        assertThat(menu.botones()).hasSize(3);
    }

    @Test
    @DisplayName("Horario: los días que quedan, con sus horas")
    void horario() {
        given(proximos.de(EVENTO)).willReturn(Optional.of(new EventoProximo(EVENTO, "s", "Semana", null, false,
                List.of(new Dia(LocalDate.of(2026, 10, 3), LocalTime.of(9, 0), LocalTime.of(13, 0)),
                        new Dia(LocalDate.of(2026, 10, 4), LocalTime.of(15, 30), LocalTime.of(19, 0))),
                LocalDate.of(2026, 10, 4))));

        bot.atender(boton("bot:HORARIO:" + EVENTO));

        assertThat(unEnvio().texto()).contains("*Semana* tiene estos días",
                "• sábado 3 de octubre de 9:00 a 13:00", "• domingo 4 de octubre de 15:30 a 19:00");
    }

    @Test
    @DisplayName("Mi entrada: se pide el reenvío como lo haría el agente, y se avisa")
    void miEntrada() {
        bot.atender(boton("bot:MI_ENTRADA"));

        verify(publicador).publishEvent(new AsistentePidioReenvioQr(Fixtures.ASISTENTE, null));
        assertThat(unEnvio().texto()).contains("Te mando tu entrada 🎟️");
    }

    @Test
    @DisplayName("Mi entrada de alguien que no está inscrito: se lo decimos y le ofrecemos los eventos")
    void miEntradaSinInscripcion() {
        bot.atender(textoBoton(DESCONOCIDO, "bot:MI_ENTRADA"));

        verify(publicador, never()).publishEvent(any(Object.class));
        MensajeInteractivo m = unEnvio().interactivo();
        assertThat(m.texto()).contains("No te encuentro inscrito todavía");
        assertThat(m.botones()).extracting(MensajeInteractivo.Opcion::id).containsExactly("bot:PROXIMOS_EVENTOS");
    }

    @Test
    @DisplayName("Hablar con alguien: exactamente el texto de respaldo, para que la consola lo marque")
    void hablarConPersona() {
        bot.atender(boton("bot:HABLAR_CON_PERSONA"));

        PeticionEnvio enviado = unEnvio();
        assertThat(enviado.texto()).isEqualTo(FALLBACK);
        assertThat(enviado.origen()).isEqualTo(OrigenEnvio.MENU);
    }

    // ------------------------------------------------------------------ utilidades

    private void conFuente() {
        given(proveedor.getIfAvailable()).willReturn(fuente);
        given(fuente.menu()).willReturn(MenuDelBot.MENU_POR_DEFECTO);
    }

    private static EventoProximo evento(boolean porWhatsapp) {
        return new EventoProximo(EVENTO, "renaser-26", "RENASER Week", "Auditorio UNSA", porWhatsapp,
                List.of(new Dia(LocalDate.of(2026, 10, 3), LocalTime.of(9, 0), LocalTime.of(18, 0))),
                LocalDate.of(2026, 10, 3));
    }

    private PeticionEnvio unEnvio() {
        return envios(1).get(0);
    }

    private List<PeticionEnvio> envios(int cuantos) {
        ArgumentCaptor<PeticionEnvio> captor = ArgumentCaptor.forClass(PeticionEnvio.class);
        verify(mensajeria, times(cuantos)).enviar(captor.capture());
        return captor.getAllValues();
    }

    private static MensajeEntranteRecibido texto(String cuerpo) {
        return textoDe(Fixtures.TELEFONO, Fixtures.ASISTENTE, cuerpo);
    }

    private static MensajeEntranteRecibido textoDe(String telefono, UUID asistenteId, String cuerpo) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), telefono, asistenteId, TipoMensaje.TEXTO, cuerpo,
                null, null, "wamid.T");
    }

    private static MensajeEntranteRecibido boton(String id) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), Fixtures.TELEFONO, Fixtures.ASISTENTE,
                TipoMensaje.BOTON, "título", id, null, "wamid.B");
    }

    private static MensajeEntranteRecibido textoBoton(String telefono, String id) {
        return new MensajeEntranteRecibido(UUID.randomUUID(), telefono, null, TipoMensaje.BOTON, "título", id,
                null, "wamid.B");
    }
}
