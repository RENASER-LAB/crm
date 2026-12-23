package com.renaser.crm.renaser_crm.agente;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.conversationclient.BotFalsoHttp;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec 041, C-06, C-08 y C-09: los ajustes del agente en el número, las acciones del agente en el historial y el estado del servicio, contra un bot
 * falso en loopback y la base H2.
 */
class AgenteNumerosIT extends PruebaDeIntegracion {

    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000041a1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000041a2");
    static final UUID NUMERO = UUID.fromString("0199aabc-0000-7000-8000-0000000041a3");
    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    static final String ROSA = "+51999000111";
    static final BotFalsoHttp BOT = new BotFalsoHttp(CUENTA, CONSOLA);

    @DynamicPropertySource
    static void bot(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", BOT::url);
        r.add("renaser.conversacion.envios.token", () -> "credencial-ficticia-agente-it");
        // El servicio de modelos se simula en el mismo servidor falso.
        r.add("renaser.agente.base-url", BOT::url);
    }

    @Autowired ObjectMapper json;
    @Autowired ConfigurableEnvironment entorno;
    @Autowired ResolvedorDeContactos contactos;

    static String numero(String extra) {
        return """
                {"id":"%s","nombre":"Principal","numero_visible":"51999111222","proposito":"VENTAS","estado":"ACTIVO","principal":true,
                 "coexistencia":false,"revision":4%s}""".formatted(NUMERO, extra);
    }

    @BeforeEach
    void preparar() {
        BOT.limpiar();
        TestPropertyValues.of("renaser.agente.encender-permitido=false").applyTo(entorno);
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero("") + "]}");
        jdbc.sql("delete from crm.cuenta_marca").update();
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, current_timestamp)").params(NUMERO, MARCA).update();
    }

    private org.springframework.test.web.servlet.ResultActions cambiar(String cuerpo) throws Exception {
        return mvc.perform(patch("/api/admin/numeros-whatsapp/" + NUMERO).header("If-Match", "3").contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    // ------------------------------------------------------------------ C-06

    @Test
    @DisplayName("sin el permiso agente:encender: encender o ajustar da 403 sin llamar al bot; apagar sí se puede")
    void sinPermiso() throws Exception {
        for (String c : new String[] {"{\"agenteIa\":true}", "{\"agenteEsperaS\":8}", "{\"agenteIa\":false,\"agenteTopeDia\":10}"}) {
            cambiar(c).andExpect(status().isForbidden());
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"agente_ia\":false"));
        cambiar("{\"agenteIa\":false}").andExpect(status().isOk());
        assertThat(BOT.de("PATCH", "/v1/numeros/")).hasSize(1);
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'AGENTE_NUMERO_APAGADO'").query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("con el permiso: el bot recibe los campos del agente, la consola ve lo mismo y la auditoría dice quién lo encendió, sin el texto")
    void conPermiso() throws Exception {
        TestPropertyValues.of("renaser.agente.encender-permitido=true").applyTo(entorno);
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"agente_ia\":true,\"agente_espera_s\":8,\"agente_tope_dia\":30,"
                + "\"agente_instrucciones\":\"Habla corto\",\"agente_estado\":\"RESPALDO\",\"agente_motivo_respaldo\":\"saturado\","
                + "\"agente_ultima_respuesta\":{\"via\":\"modelo\",\"motivo\":null}"));
        JsonNode n = json.readTree(cambiar("{\"agenteIa\":true,\"agenteEsperaS\":8,\"agenteTopeDia\":30,\"agenteInstrucciones\":\" Habla corto \"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode alBot = json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).getFirst().cuerpo());
        assertThat(alBot.get("agente_ia").asBoolean()).isTrue();
        assertThat(alBot.get("agente_espera_s").asInt()).isEqualTo(8);
        assertThat(alBot.get("agente_tope_dia").asInt()).isEqualTo(30);
        assertThat(alBot.get("agente_instrucciones").asText()).isEqualTo("Habla corto");
        assertThat(n.get("agenteIa").asBoolean()).isTrue();
        assertThat(n.get("agenteEsperaS").asInt()).isEqualTo(8);
        assertThat(n.get("agenteInstrucciones").asText()).isEqualTo("Habla corto");
        assertThat(n.get("agenteUltimaRespuesta").get("via").asText()).isEqualTo("modelo");
        assertThat(n.get("agenteEstado").asText()).isEqualTo("RESPALDO");
        assertThat(n.get("agenteMotivoRespaldo").asText()).isEqualTo("saturado");
        assertThat(n.get("agentePuedeEncender").asBoolean()).isTrue();
        var detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'AGENTE_NUMERO_ENCENDIDO'").query(String.class).single();
        assertThat(detalle).contains("agenteIa").doesNotContain("Habla corto");
    }

    @Test
    @DisplayName("422 agente_invalido: espera fuera de 3 a 15, tope fuera de 1 a 100, complemento de más de 3000 o un interruptor que no es sí o no")
    void rangos() throws Exception {
        TestPropertyValues.of("renaser.agente.encender-permitido=true").applyTo(entorno);
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(""));
        for (String c : new String[] {"{\"agenteEsperaS\":2}", "{\"agenteEsperaS\":16}", "{\"agenteTopeDia\":0}", "{\"agenteTopeDia\":101}",
                "{\"agenteInstrucciones\":\"" + "x".repeat(3001) + "\"}", "{\"agenteIa\":\"si\"}", "{\"agenteEsperaS\":\"8\"}"}) {
            cambiar(c).andExpect(status().isUnprocessableContent());
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();
        cambiar("{\"agenteEsperaS\":3,\"agenteTopeDia\":100}").andExpect(status().isOk());
        cambiar("{\"agenteEsperaS\":15,\"agenteTopeDia\":1,\"agenteInstrucciones\":\"" + "x".repeat(3000) + "\"}").andExpect(status().isOk());
    }

    @Test
    @DisplayName("incidente I-008: la espera de la primera respuesta (0 a 600 s) y el cierre (hasta 300) pasan al bot sin el permiso del agente")
    void primeraRespuesta() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"primera_espera_s\":180,\"cierre\":\"Estamos aquí para ayudarte 🤗\""));
        JsonNode n = json.readTree(cambiar("{\"primeraEsperaS\":180,\"cierre\":\" Estamos aquí para ayudarte 🤗 \"}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode alBot = json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).getFirst().cuerpo());
        assertThat(alBot.get("primera_espera_s").asInt()).isEqualTo(180);
        assertThat(alBot.get("cierre").asText()).isEqualTo("Estamos aquí para ayudarte 🤗");
        assertThat(n.get("primeraEsperaS").asInt()).isEqualTo(180);
        assertThat(n.get("cierre").asText()).isEqualTo("Estamos aquí para ayudarte 🤗");
        for (String c : new String[] {"{\"primeraEsperaS\":-1}", "{\"primeraEsperaS\":601}", "{\"primeraEsperaS\":\"180\"}",
                "{\"cierre\":\"" + "x".repeat(301) + "\"}"}) {
            cambiar(c).andExpect(status().isUnprocessableContent());
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).hasSize(1);
    }

    @Test
    @DisplayName("solo eventos: las palabras de activación pasan al bot limpias; vacía o null es responder todo; más de 50 o muy cortas dan 422")
    void palabrasActivacion() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"palabras_activacion\":[\"riqueza con proposito\",\"vip\"]"));
        JsonNode n = json.readTree(cambiar("{\"palabrasActivacion\":[\" riqueza con proposito \",\"vip\"]}")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        JsonNode alBot = json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).getFirst().cuerpo());
        assertThat(alBot.get("palabras_activacion").get(0).asText()).isEqualTo("riqueza con proposito");
        assertThat(n.get("palabrasActivacion")).hasSize(2);
        cambiar("{\"palabrasActivacion\":null}").andExpect(status().isOk());
        assertThat(json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).get(1).cuerpo()).get("palabras_activacion")).isEmpty();
        String muchas = "[" + String.join(",", java.util.Collections.nCopies(51, "\"evento\"")) + "]";
        for (String c : new String[] {"{\"palabrasActivacion\":" + muchas + "}", "{\"palabrasActivacion\":[\"x\"]}",
                "{\"palabrasActivacion\":\"vip\"}"}) {
            cambiar(c).andExpect(status().isUnprocessableContent());
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).hasSize(2);
    }

    @Test
    @DisplayName("23 dic: la pausa cuando el dueño contesta desde el celular (1 a 10080 min, null = 12 h) pasa al bot")
    void pausaCelular() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"pausa_celular_min\":120"));
        JsonNode n = json.readTree(cambiar("{\"pausaCelularMin\":120}").andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).getFirst().cuerpo()).get("pausa_celular_min").asInt()).isEqualTo(120);
        assertThat(n.get("pausaCelularMin").asInt()).isEqualTo(120);
        for (String c : new String[] {"{\"pausaCelularMin\":0}", "{\"pausaCelularMin\":10081}", "{\"pausaCelularMin\":\"120\"}"}) {
            cambiar(c).andExpect(status().isUnprocessableContent());
        }
        cambiar("{\"pausaCelularMin\":null}").andExpect(status().isOk());
        assertThat(BOT.de("PATCH", "/v1/numeros/")).hasSize(2);
    }

    @Test
    @DisplayName("23 dic: el bot de respaldo (espera para la persona 0 a 7200 s y de seguimiento 0 a 3600 s) pasa al bot")
    void botDeRespaldo() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(",\"espera_humano_s\":3600,\"espera_seguimiento_s\":300"));
        JsonNode n = json.readTree(cambiar("{\"esperaHumanoS\":3600,\"esperaSeguimientoS\":300}").andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode alBot = json.readTree(BOT.de("PATCH", "/v1/numeros/" + NUMERO).getFirst().cuerpo());
        assertThat(alBot.get("espera_humano_s").asInt()).isEqualTo(3600);
        assertThat(alBot.get("espera_seguimiento_s").asInt()).isEqualTo(300);
        assertThat(n.get("esperaHumanoS").asInt()).isEqualTo(3600);
        assertThat(n.get("esperaSeguimientoS").asInt()).isEqualTo(300);
        for (String c : new String[] {"{\"esperaHumanoS\":-1}", "{\"esperaHumanoS\":7201}", "{\"esperaSeguimientoS\":3601}", "{\"esperaHumanoS\":\"60\"}"}) {
            cambiar(c).andExpect(status().isUnprocessableContent());
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).hasSize(1);
    }

    // ------------------------------------------------------------------ C-08

    private UUID rosa() {
        var e = crearEvento("ev-" + UUID.randomUUID().toString().substring(0, 8), 15, 6);
        jdbc.sql("insert into crm.asistente (id, evento_id, nombre, telefono_normalizado, email, estado, creado_en, actualizado_en)"
                + " values (?, ?, 'Rosa', ?, 'rosa@x.pe', 'REGISTRADO', ?, ?)").params(UUID.randomUUID(), e.getId(), ROSA,
                Timestamp.from(Instant.now()), Timestamp.from(Instant.now())).update();
        return contactos.idDe(ROSA);
    }

    private static final String MENSAJES = """
            {"items":[{"message_id":"m2","account_id":"%1$s","conversation_id":"c1","direction":"SALIENTE","type":"text","text":"Claro","template":null,
                       "occurred_at":"2026-11-20T15:05:00Z"},
                      {"message_id":"m1","account_id":"%1$s","conversation_id":"c1","direction":"ENTRANTE","type":"text","text":"Hola","template":null,
                       "occurred_at":"2026-11-20T15:00:00Z"}],"next_cursor":null}""".formatted(NUMERO);

    @Test
    @DisplayName("las acciones del agente se mezclan por hora entre los mensajes, rotuladas con su número; sin ellas o con el bot sin la ruta, nada cambia")
    void historialConAcciones() throws Exception {
        UUID rosa = rosa();
        BOT.responder("GET /v1/historial", 200, MENSAJES);
        JsonNode sin = json.readTree(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + MARCA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(sin.get("items")).hasSize(2);
        BOT.responder("GET /v1/agente/acciones", 200, """
                {"items":[{"accion_id":"a1","account_id":"%s","herramienta":"calificar","estado":"EJECUTADA","motivo":null,
                           "resumen":"Guardó el negocio","occurred_at":"2026-11-20T15:03:00Z"},
                          {"accion_id":"a2","account_id":"%s","herramienta":"ofrecer_vip","estado":"RECHAZADA","motivo":"sin_entrada_de_pago",
                           "resumen":null,"occurred_at":"2026-11-20T15:04:00Z"}]}""".formatted(NUMERO, NUMERO));
        JsonNode con = json.readTree(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + MARCA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode items = con.get("items");
        assertThat(items).hasSize(4);
        // Mismo orden que los mensajes del bot (el más nuevo primero), con las acciones por su hora.
        assertThat(items.valueStream().map(i -> i.get("id").asText()).toList()).containsExactly("m2", "a2", "a1", "m1");
        JsonNode accion = items.get(1);
        assertThat(accion.get("tipo").asText()).isEqualTo("ACCION_AGENTE");
        assertThat(accion.get("herramienta").asText()).isEqualTo("ofrecer_vip");
        assertThat(accion.get("estado").asText()).isEqualTo("RECHAZADA");
        assertThat(accion.get("motivo").asText()).isEqualTo("sin_entrada_de_pago");
        assertThat(accion.get("numero").asText()).isEqualTo("Principal ···222");
        var pedida = BOT.de("GET", "/v1/agente/acciones").getFirst();
        assertThat(pedida.query().get("interlocutor")).isEqualTo("51999000111");
        // El bot sin la ruta (404) o caído: el historial sigue igual.
        BOT.responder("GET /v1/agente/acciones", 404, "{\"code\":\"no_existe\"}");
        assertThat(json.readTree(mvc.perform(get("/api/admin/contactos/" + rosa + "/historial?marca=" + MARCA)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).get("items")).hasSize(2);
    }

    // ------------------------------------------------------------------ C-09

    @Test
    @DisplayName("estado: el servicio y las mediciones del bot sin ningún campo secreto; con el servicio caído, listo false y sin error")
    void estado() throws Exception {
        // Forma real de /health.agente_chat del servicio de modelos: textos «sí»/«no», cola y pausa en segundos.
        BOT.responder("GET /health", 200, "{\"status\":\"ok\",\"agente_chat\":{\"modo\":\"chatgpt\",\"listo\":\"sí\",\"sesion_chatgpt\":\"sí\","
                + "\"respaldo_clave\":\"no\",\"esfuerzo\":\"low\",\"api_key\":\"sk-secreto\",\"cola\":2,\"cola_max\":2,\"en_curso\":1,"
                + "\"s_promedio_ms\":4000,\"pausado_por_limite\":true,\"pausa_limite_segundos\":600}}");
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(",\"agente_ia\":true") + "]}");
        BOT.responder("GET /v1/agente/mediciones", 200, "{\"turns\":10,\"p50_ms\":900,\"p95_ms\":2400,\"fallback_pct\":3.5,\"saturated_pct\":0,\"access_token\":\"zzz\"}");
        JsonNode e = json.readTree(mvc.perform(get("/api/admin/agente/estado")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(e.get("listo").asBoolean()).isTrue();
        assertThat(e.get("modo").asText()).isEqualTo("chatgpt");
        assertThat(e.get("sesionChatgpt").asBoolean()).isTrue();
        assertThat(e.get("respaldoClave").asBoolean()).isFalse();
        assertThat(e.get("cola").asInt()).isEqualTo(2);
        assertThat(e.get("colaMax").asInt()).isEqualTo(2);
        assertThat(e.get("saturado").asBoolean()).isTrue();
        assertThat(e.get("pausaLimiteHasta").isString()).isTrue();
        assertThat(e.get("mediciones").get("p95Ms").asInt()).isEqualTo(2400);
        assertThat(e.get("mediciones").get("pctRespaldo").asDouble()).isEqualTo(3.5);
        assertThat(e.toString()).doesNotContain("sk-secreto").doesNotContain("zzz").doesNotContain("api_key").doesNotContain("token");

        BOT.responder("GET /health", 503, "{}");
        BOT.responder("GET /v1/agente/mediciones", 404, "{}");
        JsonNode caido = json.readTree(mvc.perform(get("/api/admin/agente/estado")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(caido.get("listo").asBoolean()).isFalse();
        assertThat(caido.get("modo").isNull()).isTrue();
        assertThat(caido.get("mediciones").isNull()).isTrue();
        BOT.responder("GET /health", 200, "{\"status\":\"ok\",\"agente_chat\":{\"listo\":\"no: falta iniciar sesión con ChatGPT\"}}");
        assertThat(json.readTree(mvc.perform(get("/api/admin/agente/estado")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("listo").asBoolean()).isFalse();
    }
}
