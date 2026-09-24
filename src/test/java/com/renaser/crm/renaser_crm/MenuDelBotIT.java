package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.InboundDespachador;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookParser;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookPayload;

/**
 * El menú del bot de punta a punta, sin PostgreSQL: el webhook de Meta se parsea y se despacha, el
 * {@code MensajeEntranteRecibido} llega a {@code PuenteAgente}, y la respuesta sale por gate, canal
 * fake, outbox e historial. Nada simulado entre medio.
 *
 * <p>Sin {@code P2StubAutoConfiguration}: la persona y los eventos se leen del dominio real. La
 * configuración del equipo ({@link RespuestasBotSource}) es un bean de prueba, {@code @Primary} para
 * que siga valiendo el día que {@code attendee} publique el suyo.
 */
@Import(MenuDelBotIT.ConfiguracionDePrueba.class)
@TestPropertySource(properties =
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration")
class MenuDelBotIT extends PruebaDeIntegracion {

    private static final String DESCONOCIDO = "+51987650101";
    private static final String CONOCIDO = "+51987650102";

    /** Lo que «configuró el equipo» en cada prueba. */
    static final List<RespuestasBotSource.RespuestaBot> RESPUESTAS = new CopyOnWriteArrayList<>();

    @TestConfiguration
    static class ConfiguracionDePrueba {
        @Bean
        @Primary
        RespuestasBotSource respuestasDePrueba() {
            return new RespuestasBotSource() {
                @Override
                public MenuBot menu() {
                    return com.renaser.crm.renaser_crm.agentclient.application.MenuDelBot.MENU_POR_DEFECTO;
                }

                @Override
                public List<RespuestaBot> deEvento(UUID eventoId) {
                    return RESPUESTAS.stream().filter(r -> eventoId.equals(r.eventoId())).toList();
                }

                @Override
                public List<RespuestaBot> generales() {
                    return RESPUESTAS.stream().filter(r -> r.eventoId() == null).toList();
                }

                @Override
                public Optional<RespuestaBot> porId(UUID respuestaId) {
                    return RESPUESTAS.stream().filter(r -> r.id().equals(respuestaId)).findFirst();
                }
            };
        }
    }

    @Autowired
    private WhatsAppGateway gateway;

    @Autowired
    private MetaWebhookParser parser;

    @Autowired
    private InboundDespachador despachador;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private IntakeService intake;

    @Autowired
    private AgenteProperties agente;

    private Evento evento;

    @BeforeEach
    void preparar() {
        RESPUESTAS.clear();
        evento = crearEvento("menu-bot-" + UUID.randomUUID().toString().substring(0, 8), 15, 8);
        crearDiaFuturo(evento);
    }

    @Test
    @DisplayName("un número desconocido dice hola: el menú con botones llega al canal, una sola vez")
    void desconocidoRecibeElMenu() throws Exception {
        escribe(DESCONOCIDO, "Hola 👋");

        MensajeInteractivo menu = ultimoInteractivo(DESCONOCIDO);
        assertThat(menu.texto()).isEqualTo("¡Hola! 👋 Soy el asistente de RENASER. ¿En qué te ayudo?");
        assertThat(menu.botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
        assertThat(salientes(DESCONOCIDO)).singleElement().satisfies(m -> {
            assertThat(m.get("tipo")).isEqualTo("INTERACTIVO");
            assertThat(m.get("estado")).isEqualTo("ACEPTADO");
        });
        assertThat(jdbc.sql("select origen from crm.whatsapp_outbox where telefono_normalizado = ?").param(DESCONOCIDO)
                .query(String.class).list()).containsExactly("MENU");

        // Sigue escribiendo algo que no calza: no se repite el menú, pero tampoco silencio: pasa al
        // equipo (producción, 24 sep: «desactiva» se quedó sin respuesta).
        escribe(DESCONOCIDO, "quiero info");
        assertThat(salientes(DESCONOCIDO)).hasSize(2).last()
                .satisfies(m -> assertThat(m.get("texto")).isEqualTo(agente.textoFallback()));

        // Y si insiste, ya no se le repite nada: el equipo lo tiene en «Pasado al equipo».
        escribe(DESCONOCIDO, "hola?? alguien");
        assertThat(salientes(DESCONOCIDO)).hasSize(2);
    }

    @Test
    @DisplayName("Próximos eventos con un solo evento -> directo a su tarjeta; tocar el evento -> la misma tarjeta")
    void proximosEventosYTarjeta() throws Exception {
        toca(DESCONOCIDO, "bot:PROXIMOS_EVENTOS", "📅 Próximos eventos");

        // Con uno solo no hay lista que abrir, elegir y «Enviar» (producción, 24 sep: se quedaban ahí).
        MensajeInteractivo directa = ultimoInteractivo(DESCONOCIDO);
        assertThat(directa.esLista()).isFalse();
        assertThat(directa.botones()).extracting(MensajeInteractivo.Opcion::id)
                .contains("bot:INSCRIBIRME:" + evento.getId());

        toca(DESCONOCIDO, "bot:EVENTO:" + evento.getId(), evento.getNombre());

        MensajeInteractivo tarjeta = ultimoInteractivo(DESCONOCIDO);
        assertThat(tarjeta.texto()).contains("*" + evento.getNombre() + "*");
        assertThat(tarjeta.botones()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:INSCRIBIRME:" + evento.getId(), "bot:UBICACION:" + evento.getId(), "bot:MENU");
    }

    @Test
    @DisplayName("Hablar con alguien: sale el texto de respaldo, el que la consola marca «Pasado al equipo»")
    void hablarConAlguien() throws Exception {
        toca(DESCONOCIDO, "bot:HABLAR_CON_PERSONA", "🙋 Hablar con alguien");

        assertThat(salientes(DESCONOCIDO)).last()
                .satisfies(m -> assertThat(m.get("texto")).isEqualTo(agente.textoFallback()));
    }

    @Test
    @DisplayName("un asistente pregunta algo que el equipo dejó respondido: sale esa respuesta, no el agente")
    void respuestaConfigurada() throws Exception {
        registrar();
        RESPUESTAS.add(new RespuestasBotSource.RespuestaBot(UUID.randomUUID(), evento.getId(), "Estacionamiento",
                List.of("estacionamiento"), "🚗 Sí{nombre}, hay estacionamiento gratis en el sótano.", List.of()));

        escribe(CONOCIDO, "¿Hay estacionamiento?");

        assertThat(salientes(CONOCIDO)).last().satisfies(m -> {
            assertThat(m.get("tipo")).isEqualTo("TEXTO");
            assertThat(m.get("texto")).isEqualTo("🚗 Sí Marge, hay estacionamiento gratis en el sótano.");
        });
    }

    // ------------------------------------------------------------------ utilidades

    private void registrar() {
        DiaEvento dia = dias.findByEventoIdOrderByFechaAsc(evento.getId()).getFirst();
        intake.registrar(new SolicitudIntake(evento.getSlug(), "Marge Simpson", CONOCIDO, null,
                List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo", "127.0.0.1",
                        CanalOrigen.LANDING),
                null, null));
    }

    private MensajeInteractivo ultimoInteractivo(String telefono) {
        return ((FakeWhatsAppGateway) gateway).interactivosEnviados().stream()
                .filter(e -> e.to().equals(telefono))
                .reduce((a, b) -> b)
                .orElseThrow()
                .mensaje();
    }

    private List<Map<String, Object>> salientes(String telefono) {
        return jdbc.sql("select m.tipo, m.texto, m.estado from crm.mensaje m"
                        + " join crm.conversacion c on c.id = m.conversacion_id"
                        + " where c.telefono_normalizado = ? and m.direccion = 'SALIENTE' order by m.creado_en")
                .param(telefono).query().listOfRows();
    }

    private void escribe(String telefono, String texto) throws Exception {
        despachar(telefono, """
                "type":"text","text":{"body":%s}""".formatted(objectMapper.writeValueAsString(texto)));
    }

    private void toca(String telefono, String id, String titulo) throws Exception {
        despachar(telefono, """
                "type":"interactive","interactive":{"type":"button_reply","button_reply":{"id":%s,"title":%s}}"""
                .formatted(objectMapper.writeValueAsString(id), objectMapper.writeValueAsString(titulo)));
    }

    /** Un webhook de Meta con un solo mensaje, con el {@code from} sin «+», como llega de verdad. */
    private void despachar(String telefono, String cuerpo) throws Exception {
        String json = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages","value":{"messaging_product":"whatsapp",
                  "messages":[{"from":"%s","id":"wamid.%s","timestamp":"%s",%s}]}}]}]}"""
                .formatted(telefono.substring(1), UUID.randomUUID(), java.time.Instant.now().getEpochSecond(), cuerpo);
        EntradaWebhook.Lote lote = parser.parsear(objectMapper.readValue(json, MetaWebhookPayload.class));
        assertThat(lote.entradas()).hasSize(1);
        lote.entradas().forEach(despachador::despachar);
    }
}
