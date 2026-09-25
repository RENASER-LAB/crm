package com.renaser.crm.renaser_crm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.renaser.crm.renaser_crm.agentclient.config.AgenteProperties;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.attendee.RespuestasDelBot;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.shared.ports.AgentClient;
import com.renaser.crm.renaser_crm.shared.ports.AgentRequest;
import com.renaser.crm.renaser_crm.shared.ports.AgentResult;
import com.renaser.crm.renaser_crm.shared.ports.AsistenteEquipo;
import com.renaser.crm.renaser_crm.shared.ports.MensajeInteractivo;
import com.renaser.crm.renaser_crm.shared.ports.RespuestaConContexto;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Accion;
import com.renaser.crm.renaser_crm.shared.ports.RespuestasBotSource.Boton;
import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.application.InboundDespachador;
import com.renaser.crm.renaser_crm.whatsapp.domain.EntradaWebhook;
import com.renaser.crm.renaser_crm.whatsapp.fake.FakeWhatsAppGateway;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookParser;
import com.renaser.crm.renaser_crm.whatsapp.infrastructure.meta.MetaWebhookPayload;

/**
 * Flujos por evento de punta a punta sobre H2: la consola crea borradores, el evento los ofrece en
 * su tarjeta y en el menú, la IA de respaldo solo con el interruptor, y /kpis cuenta la conversión.
 *
 * <p>El agente es un doble: {@code /agent/invoke} siempre pasa al equipo (como el fake), y la
 * respuesta con contexto y los textos de los flujos los fija cada prueba.
 */
@Import(FlujosDelBotIT.ConfiguracionDePrueba.class)
@TestPropertySource(properties =
        "spring.autoconfigure.exclude=com.renaser.crm.renaser_crm.devsupport.P2StubAutoConfiguration")
class FlujosDelBotIT extends PruebaDeIntegracion {

    private static final String BASE = "/api/admin/bot";
    private static final String DESCONOCIDO = "+51987650201";
    private static final String CONOCIDO = "+51987650202";

    static final AtomicReference<Optional<RespuestaConContexto.Resultado>> IA = new AtomicReference<>(Optional.empty());
    static final AtomicReference<Optional<AsistenteEquipo.FlujosRedactados>> FLUJOS_IA = new AtomicReference<>(Optional.empty());
    static final List<RespuestaConContexto.Peticion> PREGUNTAS_IA = new java.util.concurrent.CopyOnWriteArrayList<>();

    @TestConfiguration
    static class ConfiguracionDePrueba {
        @Bean
        @Primary
        AgentClient agenteDePrueba() {
            return new AgentClient() {
                @Override
                public Optional<AgentResult> invoke(AgentRequest request) {
                    return Optional.of(new AgentResult("FUERA_DE_ALCANCE", "", List.of(), true, 1.0d));
                }

                @Override
                public Optional<RespuestaConContexto.Resultado> responderConContexto(RespuestaConContexto.Peticion p) {
                    PREGUNTAS_IA.add(p);
                    return IA.get();
                }

                @Override
                public Optional<AsistenteEquipo.FlujosRedactados> redactarFlujos(AsistenteEquipo.PeticionFlujos p) {
                    return FLUJOS_IA.get();
                }
            };
        }
    }

    @Autowired private WhatsAppGateway gateway;
    @Autowired private MetaWebhookParser parser;
    @Autowired private InboundDespachador despachador;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private IntakeService intake;
    @Autowired private AgenteProperties agente;
    @Autowired private RespuestasDelBot bot;
    @Autowired private RespuestasBotSource fuente;

    private Evento evento;

    @BeforeEach
    void preparar() {
        IA.set(Optional.empty());
        FLUJOS_IA.set(Optional.empty());
        PREGUNTAS_IA.clear();
        evento = crearEvento("flujos-" + UUID.randomUUID().toString().substring(0, 8), 15, 30);
        crearDiaFuturo(evento);
    }

    // ------------------------------------------------------------------ consola

    @Test
    @DisplayName("la respuesta con IA nace apagada y se enciende por evento desde la consola")
    void interruptorApagadoPorDefecto() throws Exception {
        assertThat(eventos.findById(evento.getId()).orElseThrow().isRespuestaIa()).isFalse();
        mvc.perform(get(BASE + "/eventos/" + evento.getId() + "/respuesta-ia"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(false));

        mvc.perform(put(BASE + "/eventos/" + evento.getId() + "/respuesta-ia")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.activo").value(true));
        assertThat(eventos.findById(evento.getId()).orElseThrow().isRespuestaIa()).isTrue();
    }

    @Test
    @DisplayName("crear flujos sugeridos: 6 flujos como borradores apagados, con los datos del evento y [COMPLETAR] donde falta")
    void flujosSugeridosComoBorradores() throws Exception {
        JsonNode r = json(mvc.perform(post(BASE + "/eventos/" + evento.getId() + "/flujos-sugeridos"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());

        assertThat(r.get("origen").asString()).isEqualTo("PLANTILLA"); // la IA no contestó
        List<JsonNode> creadas = lista(r.get("creadas"));
        List<JsonNode> entradas = creadas.stream().filter(c -> c.get("inicio").asBoolean()).toList();
        assertThat(entradas).extracting(c -> c.get("titulo").asString()).containsExactly(
                "🎯 ¿De qué trata?", "💰 Precio y pago", "📍 Cómo llegar", "🗓️ Horario y qué llevar", "✅ Beneficios",
                "🙌 Quiero ir");
        assertThat(creadas).allSatisfy(c -> {
            assertThat(c.get("activo").asBoolean()).isFalse();
            assertThat(c.get("borrador").asBoolean()).isTrue();
        });
        // Cada flujo termina en una llamada clara.
        assertThat(creadas).allSatisfy(c -> assertThat(lista(c.get("botones"))).extracting(b -> b.get("accion").asString())
                .containsAnyOf("INSCRIBIRME", "HABLAR_CON_PERSONA", "MENU"));
        // Encadenadas: el precio lleva a «Cómo pagar».
        JsonNode precio = entradas.get(1);
        String pagar = creadas.stream().filter(c -> c.get("titulo").asString().equals("💳 Cómo pagar")).findFirst()
                .orElseThrow().get("id").asString();
        assertThat(lista(precio.get("botones")).getFirst().get("destino").asString()).isEqualTo(pagar);
        assertThat(precio.get("texto").asString()).contains("[COMPLETAR precio]");
        // Datos reales del evento donde el CRM los tiene.
        assertThat(entradas.get(2).get("texto").asString()).contains("*" + evento.getNombre() + "*", "Sede");
        assertThat(entradas.get(3).get("texto").asString()).contains("a las 9:00").doesNotContain("18:00");

        // Mientras son borradores, el bot no los usa.
        assertThat(fuente.entradasDeEvento(evento.getId())).isEmpty();

        // Con [COMPLETAR …] no se activa, ni una por una ni todas.
        mvc.perform(put(BASE + "/respuestas/" + precio.get("id").asString() + "/activa")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"activo\":true}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("[COMPLETAR precio]")));
        JsonNode activadas = json(mvc.perform(post(BASE + "/eventos/" + evento.getId() + "/borradores/activar"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(lista(activadas.get("activadas"))).extracting(c -> c.get("titulo").asString())
                .contains("📍 Cómo llegar", "🙌 Quiero ir").doesNotContain("💰 Precio y pago");
        assertThat(lista(activadas.get("pendientes"))).extracting(p -> p.get("titulo").asString()).contains("💰 Precio y pago");
        assertThat(fuente.entradasDeEvento(evento.getId())).extracting(RespuestasBotSource.RespuestaBot::titulo)
                .contains("📍 Cómo llegar", "🙌 Quiero ir");

        // Pedirlos otra vez no duplica nada.
        JsonNode otra = json(mvc.perform(post(BASE + "/eventos/" + evento.getId() + "/flujos-sugeridos?ia=false"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertThat(lista(otra.get("creadas"))).isEmpty();
        assertThat(lista(otra.get("omitidos"))).hasSize(6);
    }

    @Test
    @DisplayName("con IA, sus textos van sobre la estructura de la plantilla (mismos botones y enlaces)")
    void flujosSugeridosConIa() throws Exception {
        FLUJOS_IA.set(Optional.of(new AsistenteEquipo.FlujosRedactados(List.of(new AsistenteEquipo.FlujoRedactado(
                "PRECIO", List.of("cuanto vale"), List.of("💰 Texto de la IA: [COMPLETAR precio]", "💳 Paga con [COMPLETAR medios]."))))));

        JsonNode r = json(mvc.perform(post(BASE + "/eventos/" + evento.getId() + "/flujos-sugeridos"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());

        assertThat(r.get("origen").asString()).isEqualTo("IA");
        JsonNode precio = lista(r.get("creadas")).stream()
                .filter(c -> c.get("titulo").asString().equals("💰 Precio y pago")).findFirst().orElseThrow();
        assertThat(precio.get("texto").asString()).isEqualTo("💰 Texto de la IA: [COMPLETAR precio]");
        assertThat(lista(precio.get("disparadores"))).extracting(JsonNode::asString).contains("precio", "cuanto vale");
        assertThat(lista(precio.get("botones")).getFirst().get("accion").asString()).isEqualTo("RESPUESTA");
    }

    // ------------------------------------------------------------------ WhatsApp

    @Test
    @DisplayName("la tarjeta de un evento con flujos los ofrece como lista; abrir uno e inscribirse se anota y sale en /kpis")
    void tarjetaConFlujosYConversion() throws Exception {
        UUID precio = entrada("💰 Precio y pago", "precio", "💰 La entrada es libre 🙌");
        UUID llegar = entrada("📍 Cómo llegar", "como llego", "📍 Es en la sede.");

        toca(DESCONOCIDO, "bot:EVENTO:" + evento.getId(), evento.getNombre());

        MensajeInteractivo tarjeta = ultimoInteractivo(DESCONOCIDO);
        assertThat(tarjeta.esLista()).isTrue();
        assertThat(tarjeta.texto()).contains("*" + evento.getNombre() + "*", "¿Qué quieres saber?");
        assertThat(tarjeta.filas()).extracting(MensajeInteractivo.Opcion::id).containsExactly(
                "bot:RESPUESTA:" + precio, "bot:RESPUESTA:" + llegar, "bot:INSCRIBIRME:" + evento.getId(),
                "bot:HABLAR_CON_PERSONA", "bot:MENU");

        toca(DESCONOCIDO, "bot:RESPUESTA:" + precio, "💰 Precio y pago");
        assertThat(salientes(DESCONOCIDO)).last().satisfies(m -> assertThat((String) m.get("texto")).startsWith("💰 La entrada es libre 🙌"));
        toca(DESCONOCIDO, "bot:INSCRIBIRME:" + evento.getId(), "✍️ Inscribirme");

        assertThat(jdbc.sql("select paso from crm.bot_recorrido where telefono_normalizado = ? order by creado_en")
                .param(DESCONOCIDO).query(String.class).list()).containsExactlyInAnyOrder("FLUJO", "INSCRIBIRME");

        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        mvc.perform(get("/api/admin/kpis").param("eventoId", evento.getId().toString())
                        .param("desde", hoy.minusDays(1).toString()).param("hasta", hoy.plusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.flujos.porFlujo[0].titulo").value("💰 Precio y pago"))
                .andExpect(jsonPath("$.flujos.porFlujo[0].personas").value(1))
                .andExpect(jsonPath("$.flujos.porFlujo[0].inscribirme").value(1));
    }

    @Test
    @DisplayName("el evento próximo con flujos sale destacado con ⭐ al principio del menú")
    void menuConEventoDestacado() throws Exception {
        entrada("💰 Precio y pago", "precio", "💰 La entrada es libre.");

        escribe(DESCONOCIDO, "hola");

        MensajeInteractivo menu = ultimoInteractivo(DESCONOCIDO);
        assertThat(menu.esLista()).isTrue();
        assertThat(menu.filas().getFirst().id()).isEqualTo("bot:EVENTO:" + evento.getId());
        assertThat(menu.filas().getFirst().titulo()).startsWith("⭐ ");
        assertThat(menu.filas()).extracting(MensajeInteractivo.Opcion::id)
                .endsWith("bot:PROXIMOS_EVENTOS", "bot:UBICACION", "bot:HABLAR_CON_PERSONA");
    }

    @Test
    @DisplayName("sin el interruptor, un mensaje que nada atiende recibe el respaldo de siempre y la IA ni se llama")
    void sinInterruptorNoHayIa() throws Exception {
        registrar();
        IA.set(Optional.of(new RespuestaConContexto.Resultado("🚗 Hay estacionamiento.", false, 0.9)));

        escribe(CONOCIDO, "¿hay estacionamiento?");

        assertThat(salientes(CONOCIDO)).last().satisfies(m -> {
            assertThat(m.get("tipo")).isEqualTo("TEXTO");
            assertThat(m.get("texto")).isEqualTo(agente.textoFallback());
        });
        assertThat(PREGUNTAS_IA).isEmpty();
    }

    @Test
    @DisplayName("con el interruptor, la IA responde con los datos del evento y devuelve a la persona a los flujos")
    void conInterruptorRespondeLaIa() throws Exception {
        registrar();
        UUID precio = entrada("💰 Precio y pago", "precio", "💰 La entrada es libre.");
        bot.cambiarRespuestaIa(evento.getId(), true);
        IA.set(Optional.of(new RespuestaConContexto.Resultado("🚗 Sí, hay estacionamiento en la sede.", false, 0.9)));

        escribe(CONOCIDO, "¿hay estacionamiento?");

        MensajeInteractivo m = ultimoInteractivo(CONOCIDO);
        assertThat(m.texto()).isEqualTo("🚗 Sí, hay estacionamiento en la sede.\n\n¿Te ayudo con algo más? 👇");
        assertThat(m.botones()).extracting(MensajeInteractivo.Opcion::id)
                .containsExactly("bot:RESPUESTA:" + precio, "bot:INSCRIBIRME:" + evento.getId(), "bot:MENU");
        assertThat(origenes(CONOCIDO)).last().isEqualTo("AGENTE");
        assertThat(PREGUNTAS_IA).singleElement().satisfies(p -> {
            assertThat(p.contexto().evento().nombre()).isEqualTo(evento.getNombre());
            assertThat(p.respuestas()).extracting(RespuestaConContexto.Configurada::titulo).containsExactly("💰 Precio y pago");
        });
    }

    @Test
    @DisplayName("con el interruptor, si la IA no sabe: el respaldo de siempre (texto y «Pasado al equipo»)")
    void iaNoSabeCaeAlRespaldo() throws Exception {
        registrar();
        bot.cambiarRespuestaIa(evento.getId(), true);
        IA.set(Optional.of(new RespuestaConContexto.Resultado("", true, 0.1)));

        escribe(CONOCIDO, "¿me dan factura?");

        assertThat(salientes(CONOCIDO)).last().satisfies(m -> assertThat(m.get("texto")).isEqualTo(agente.textoFallback()));
        assertThat(origenes(CONOCIDO)).last().isEqualTo("FALLBACK");
        assertThat(jdbc.sql("select paso from crm.bot_recorrido where telefono_normalizado = ?").param(CONOCIDO)
                .query(String.class).list()).containsExactly("IA_NO_SUPO");
    }

    @Test
    @DisplayName("dos mensajes seguidos sin coincidencia: al segundo, la lista de flujos y el respaldo de siempre al final")
    void alSegundoSinCoincidenciaSeOfrecenFlujos() throws Exception {
        registrar();
        UUID precio = entrada("💰 Precio y pago", "precio", "💰 La entrada es libre.");

        escribe(CONOCIDO, "asdf qwer");
        assertThat(salientes(CONOCIDO)).last().satisfies(m -> assertThat(m.get("tipo")).isEqualTo("TEXTO"));

        escribe(CONOCIDO, "zxcv poiu");
        MensajeInteractivo m = ultimoInteractivo(CONOCIDO);
        assertThat(m.esLista()).isTrue();
        assertThat(m.filas().getFirst().id()).isEqualTo("bot:RESPUESTA:" + precio);
        // El último mensaje sigue siendo el respaldo exacto: la consola la marca «Pasado al equipo».
        assertThat(salientes(CONOCIDO)).last().satisfies(s -> {
            assertThat(s.get("tipo")).isEqualTo("TEXTO");
            assertThat(s.get("texto")).isEqualTo(agente.textoFallback());
        });
        assertThat(origenes(CONOCIDO)).endsWith("MENU", "FALLBACK");

        // Algo que sí coincide reinicia la cuenta: el siguiente «no te entendí» es el primero otra vez.
        escribe(CONOCIDO, "precio");
        int antes = salientes(CONOCIDO).size();
        escribe(CONOCIDO, "asdf otra vez");
        assertThat(salientes(CONOCIDO)).hasSize(antes + 1);
    }

    // ------------------------------------------------------------------ utilidades

    /** Una respuesta de entrada activa del evento. */
    private UUID entrada(String titulo, String disparador, String texto) {
        return bot.crear(new RespuestasDelBot.Datos(evento.getId(), titulo, List.of(disparador), texto,
                List.of(new Boton("🏠 Menú", Accion.MENU, null)), true, true)).respuesta().id();
    }

    private void registrar() {
        DiaEvento dia = dias.findByEventoIdOrderByFechaAsc(evento.getId()).getFirst();
        intake.registrar(new SolicitudIntake(evento.getSlug(), "Marge Simpson", CONOCIDO, null,
                List.of(dia.getFecha()),
                new SolicitudIntake.DatosConsentimiento(true, "2026-09-v1", "Autorizo", "127.0.0.1",
                        CanalOrigen.LANDING),
                null, null));
    }

    private JsonNode json(String cuerpo) {
        return objectMapper.readTree(cuerpo);
    }

    private static List<JsonNode> lista(JsonNode arreglo) {
        List<JsonNode> r = new java.util.ArrayList<>();
        arreglo.forEach(r::add);
        return r;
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

    private List<String> origenes(String telefono) {
        return jdbc.sql("select origen from crm.whatsapp_outbox where telefono_normalizado = ? order by creado_en")
                .param(telefono).query(String.class).list();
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

    private void despachar(String telefono, String cuerpo) throws Exception {
        String json = """
                {"object":"whatsapp_business_account","entry":[{"id":"WABA","changes":[{
                  "field":"messages","value":{"messaging_product":"whatsapp",
                  "messages":[{"from":"%s","id":"wamid.%s","timestamp":"%s",%s}]}}]}]}"""
                .formatted(telefono.substring(1), UUID.randomUUID(), Instant.now().getEpochSecond(), cuerpo);
        EntradaWebhook.Lote lote = parser.parsear(objectMapper.readValue(json, MetaWebhookPayload.class));
        assertThat(lote.entradas()).hasSize(1);
        lote.entradas().forEach(despachador::despachar);
    }
}
