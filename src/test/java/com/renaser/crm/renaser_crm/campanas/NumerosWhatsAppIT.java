package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.conversationclient.BotFalsoHttp;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Varios números de WhatsApp en un solo bot (spec 025, fases 5 a 8 del lado del CRM) contra un bot falso en loopback y
 * la base H2: los números de cada evento, lo que se publica al bot, los envíos y los enlaces por número, y la API de
 * la consola.
 */
class NumerosWhatsAppIT extends PruebaDeAltas {
    static final UUID CUENTA = UUID.fromString("0199aabc-0000-7000-8000-0000000025a1");
    static final UUID CONSOLA = UUID.fromString("0199aabc-0000-7000-8000-0000000025a2");
    static final UUID RENASER = CUENTA;
    static final UUID KELIN = UUID.fromString("0199aabc-0000-7000-8000-0000000025a3");
    static final String TOKEN = "credencial-ficticia-numeros-it";
    static final BotFalsoHttp BOT = new BotFalsoHttp(CUENTA, CONSOLA);

    @DynamicPropertySource
    static void bot(DynamicPropertyRegistry r) {
        r.add("renaser.conversacion.bandeja.timeout-ms", () -> "700");
        r.add("renaser.conversacion.envios.base-url", BOT::url);
        r.add("renaser.conversacion.envios.token", () -> TOKEN);
        // El registro integrado de Meta (spec 025): solo datos públicos para abrir la ventana.
        r.add("renaser.meta.registro.app-id", () -> "1234567890");
        r.add("renaser.meta.registro.config-id", () -> "9876543210");
    }

    static String numero(UUID id, String nombre, String visible, boolean principal) {
        return """
                {"id":"%s","phone_number_id":"1%s","nombre":"%s","numero_visible":%s,"proposito":"EVENTOS","bienvenida":null,
                 "guia":null,"estado":"ACTIVO","principal":%s,"coexistencia":%s,"ultimo_aviso":null,"revision":3}"""
                .formatted(id, visible == null ? "000" : visible, nombre, visible == null ? "null" : "\"" + visible + "\"",
                        principal, !principal);
    }

    static void numerosDelBot() {
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(RENASER, "Renaser", "51928439930", true) + ","
                + numero(KELIN, "Kelin Merma", "51969485100", false) + "]}");
    }

    @BeforeEach
    void bot() {
        BOT.limpiar();
        numerosDelBot();
    }

    private String eventoJson(String slug, String numeros) {
        return """
                {"slug":"%s","nombre":"Evento de %s","publicado":false%s}""".formatted(slug, slug,
                numeros == null ? "" : ",\"numeros\":" + numeros);
    }

    private JsonNode crearEventoApi(String slug, String numeros) throws Exception {
        return json(postJson("/api/admin/eventos", eventoJson(slug, numeros)).andExpect(status().isCreated()));
    }

    // ------------------------------------------------------------------ fase 5: números del evento

    @Test
    @DisplayName("un evento guarda sus números en orden, con la copia del nombre y del número, y lo audita")
    void eventoGuardaSusNumeros() throws Exception {
        JsonNode e = crearEventoApi("con-kelin", "[\"%s\",\"%s\"]".formatted(KELIN, RENASER));

        assertThat(e.path("numeros")).hasSize(2);
        assertThat(e.path("numeros").get(0).path("cuentaId").asString()).isEqualTo(KELIN.toString());
        assertThat(e.path("numeros").get(0).path("nombre").asString()).isEqualTo("Kelin Merma");
        assertThat(e.path("numeros").get(0).path("numeroVisible").asString()).isEqualTo("51969485100");
        assertThat(e.path("numeros").get(1).path("nombre").asString()).isEqualTo("Renaser");

        var filas = jdbc.sql("select cuenta_id, orden from crm.evento_numero where evento_id = ? order by orden")
                .param(UUID.fromString(e.path("id").asString())).query((rs, i) -> rs.getObject(1, UUID.class) + ":" + rs.getInt(2)).list();
        assertThat(filas).containsExactly(KELIN + ":0", RENASER + ":1");
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS' and entidad_id = ?")
                .param(UUID.fromString(e.path("id").asString())).query(String.class).single();
        assertThat(detalle).contains("\"antes\":[]").contains("\"despues\":[\"" + KELIN + "\",\"" + RENASER + "\"]");
    }

    @Test
    @DisplayName("sin el campo numeros no hay filas (es del principal) y editar sin él no los toca")
    void ausenteDejaTodoComoEstaba() throws Exception {
        JsonNode e = crearEventoApi("sin-numeros", null);
        assertThat(e.path("numeros")).isEmpty();
        String id = e.path("id").asString();

        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(KELIN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Kelin Merma"));
        // Una consola vieja que no conoce el campo guarda sin borrarlos.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Kelin Merma"));
        // Repetir la misma lista no deja otra auditoría.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(KELIN))).andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS'").query(Long.class).single())
                .isEqualTo(1);
        // Cambiarlos deja antes y después.
        putJson("/api/admin/eventos/" + id, eventoJson("sin-numeros", "[\"%s\"]".formatted(RENASER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.numeros[0].nombre").value("Renaser")).andExpect(jsonPath("$.numeros.length()").value(1));
        List<String> detalles = jdbc.sql("select detalle from crm.auditoria where accion = 'EVENTO_NUMEROS_CAMBIADOS' order by ocurrido_en")
                .query(String.class).list();
        assertThat(detalles.getLast()).contains("\"antes\":[\"" + KELIN + "\"]").contains("\"despues\":[\"" + RENASER + "\"]");
    }

    @Test
    @DisplayName("lista vacía es 400 evento_sin_numeros; un número que el bot no conoce, 422 numero_desconocido")
    void rechazos() throws Exception {
        postJson("/api/admin/eventos", eventoJson("vacio", "[]")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("evento_sin_numeros"));
        postJson("/api/admin/eventos", eventoJson("ajeno", "[\"%s\"]".formatted(UUID.randomUUID())))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        // Un número que aún no tiene número visible tampoco sirve para un enlace.
        UUID porConectar = UUID.randomUUID();
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(porConectar, "Nuevo", null, false) + "]}");
        postJson("/api/admin/eventos", eventoJson("porconectar", "[\"%s\"]".formatted(porConectar)))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        // Ningún rechazo deja un evento a medias.
        assertThat(jdbc.sql("select count(*) from crm.evento where slug in ('vacio','ajeno','porconectar')").query(Long.class).single())
                .isZero();
    }

    @Test
    @DisplayName("sin respuesta del bot, 503 bot_no_disponible y no se crea nada")
    void botCaido() throws Exception {
        BOT.responder("GET /v1/numeros", 503, "{}");
        postJson("/api/admin/eventos", eventoJson("caido", "[\"%s\"]".formatted(RENASER))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
        assertThat(jdbc.sql("select count(*) from crm.evento where slug = 'caido'").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("el alta combinada también lleva los números del evento")
    void altaConNumeros() throws Exception {
        String cuerpo = """
                {"evento":{"nombre":"Alta con Kelin","quienDirige":"Ana Torres","numeros":["%s"]},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"},
                 "prepararConIA":false}""".formatted(KELIN, enDias(10));
        JsonNode r = json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isCreated()));
        assertThat(leer("/api/admin/eventos/" + r.get("eventoId").asString()).path("numeros").get(0).path("cuentaId").asString())
                .isEqualTo(KELIN.toString());

        // Un número desconocido rechaza el alta entera: no queda evento ni campaña.
        long antes = jdbc.sql("select count(*) from crm.evento").query(Long.class).single();
        alta(UUID.randomUUID(), cuerpo.replace("Alta con Kelin", "Alta rechazada").replace(KELIN.toString(), UUID.randomUUID().toString()))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("numero_desconocido"));
        assertThat(jdbc.sql("select count(*) from crm.evento").query(Long.class).single()).isEqualTo(antes);
    }

    // ------------------------------------------------------------------ fase 7: enlaces por evento

    private JsonNode altaConNumeros(String nombre, String numeros) throws Exception {
        String cuerpo = """
                {"evento":{"nombre":"%s","quienDirige":"Ana Torres"%s},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Arequipa",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"},
                 "prepararConIA":false}""".formatted(nombre, numeros == null ? "" : ",\"numeros\":" + numeros, enDias(10));
        return json(alta(UUID.randomUUID(), cuerpo).andExpect(status().isCreated()));
    }

    @Test
    @DisplayName("la landing, la lista de verificación y el botón de redes llevan al primer número del evento")
    void losEnlacesLlevanAlPrimerNumeroDelEvento() throws Exception {
        JsonNode deKelin = altaConNumeros("Enlaces de Kelin", "[\"%s\",\"%s\"]".formatted(KELIN, RENASER));
        JsonNode delPrincipal = altaConNumeros("Enlaces de Renaser", null);

        // Landing (vista previa): el botón de WhatsApp lleva al 969 485 100 y, sin números, al de siempre.
        for (var par : List.of(java.util.Map.entry(deKelin, "51969485100"), java.util.Map.entry(delPrincipal, "51928439930"))) {
            UUID variante = UUID.fromString(par.getKey().get("varianteId").asString());
            subir(variante, "landing.html", landing("Hola")).andExpect(status().is2xxSuccessful());
            String html = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                            .get("/api/admin/variantes/" + variante + "/versiones/1/vista-previa"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
            assertThat(html).contains("\"whatsapp\":{\"numero\":\"" + par.getValue() + "\"");
        }

        // Lista de verificación: la pieza del enlace sale lista con el número del evento.
        JsonNode prep = preparacion(deKelin.get("campanaId").asString());
        assertThat(pieza(prep, "enlace").get("estado").asString()).isEqualTo("LISTO");

        // Botón de Instagram y Facebook hacia WhatsApp: wa.me con el número del evento y el código de la campaña.
        String enlace = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/admin/redes/automatizaciones/puente").param("campana", deKelin.get("campanaId").asString()))
                .andExpect(status().isOk())).path("enlace").asString();
        assertThat(enlace).startsWith("https://wa.me/51969485100?text=");
        String delOtro = json(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/admin/redes/automatizaciones/puente").param("campana", delPrincipal.get("campanaId").asString()))
                .andExpect(status().isOk())).path("enlace").asString();
        assertThat(delOtro).startsWith("https://wa.me/51928439930?text=");
    }

    // ------------------------------------------------------------------ fase 8: API de la consola

    @Test
    @DisplayName("la lista sale en la forma del contrato y nunca deja pasar un token ni lo que no es del contrato")
    void listaDeNumeros() throws Exception {
        BOT.responder("GET /v1/numeros", 200, """
                {"items":[{"id":"%s","phone_number_id":"1111","nombre":"Renaser","numero_visible":"51928439930","proposito":"EVENTOS",
                           "bienvenida":null,"guia":null,"estado":"ACTIVO","principal":true,"coexistencia":false,
                           "ultimo_aviso":"2026-10-30T15:00:00Z","revision":3,"access_token":"EAAG-SECRETO","token":"otro-secreto"}]}
                """.formatted(RENASER));
        String cuerpo = mvc.perform(get("/api/admin/numeros-whatsapp")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(RENASER.toString())).andExpect(jsonPath("$[0].numeroVisible").value("51928439930"))
                .andExpect(jsonPath("$[0].principal").value(true)).andExpect(jsonPath("$[0].ultimoAviso").value("2026-10-30T15:00:00Z"))
                .andExpect(jsonPath("$[0].revision").value(3)).andExpect(jsonPath("$[0].bienvenida").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("SECRETO").doesNotContain("secreto").doesNotContain("phone_number_id");
        assertThat(BOT.de("GET", "/v1/numeros").getFirst().cabeceras().get("authorization")).isEqualTo("Bearer " + TOKEN);

        BOT.responder("GET /v1/numeros", 503, "{}");
        mvc.perform(get("/api/admin/numeros-whatsapp")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("bot_no_disponible"));
    }

    @Test
    @DisplayName("registro integrado: datos públicos para abrir la ventana de Meta, sin secretos")
    void registroIntegrado() throws Exception {
        mvc.perform(get("/api/admin/numeros-whatsapp/registro-integrado")).andExpect(status().isOk())
                .andExpect(jsonPath("$.habilitado").value(true)).andExpect(jsonPath("$.appId").value("1234567890"))
                .andExpect(jsonPath("$.configId").value("9876543210")).andExpect(jsonPath("$.graphVersion").value("v23.0"))
                .andExpect(jsonPath("$.falso").doesNotExist());
    }

    @Test
    @DisplayName("conectar pasa el code al bot con la clave de idempotencia, audita sin el code y deja pasar los errores del bot")
    void conectar() throws Exception {
        BOT.responder("POST /v1/numeros/conectar", 201, numero(KELIN, "Kelin Merma", "51969485100", false)
                .replace("\"revision\":3", "\"revision\":1,\"access_token\":\"EAAG-SECRETO\""));
        String cuerpo = """
                {"code":"AQB-codigo-de-meta-muy-secreto","wabaId":"123456789012","phoneNumberId":"987654321"}""";
        // Sin clave de idempotencia no se llama al bot.
        mvc.perform(post("/api/admin/numeros-whatsapp/conectar").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("clave_requerida"));
        assertThat(BOT.de("POST", "/v1/numeros/conectar")).isEmpty();

        String respuesta = mvc.perform(post("/api/admin/numeros-whatsapp/conectar").header("Idempotency-Key", "clave-conectar-1")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").value(KELIN.toString()))
                .andExpect(jsonPath("$.nombre").value("Kelin Merma")).andExpect(jsonPath("$.coexistencia").value(true))
                .andReturn().getResponse().getContentAsString();
        assertThat(respuesta).doesNotContain("SECRETO");
        var alBot = BOT.de("POST", "/v1/numeros/conectar").getFirst();
        assertThat(alBot.cabeceras()).containsEntry("idempotency-key", "clave-conectar-1");
        var enviado = JSON.readTree(alBot.cuerpo());
        assertThat(enviado.path("code").asString()).isEqualTo("AQB-codigo-de-meta-muy-secreto");
        assertThat(enviado.path("waba_id").asString()).isEqualTo("123456789012");
        assertThat(enviado.path("phone_number_id").asString()).isEqualTo("987654321");

        var auditoria = jdbc.sql("select actor, entidad, entidad_id, detalle from crm.auditoria where accion = 'NUMERO_WHATSAPP_CONECTADO'")
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getString(2), rs.getObject(3, UUID.class), rs.getString(4)}).single();
        assertThat(auditoria).containsExactly("consola", "NUMERO_WHATSAPP", KELIN,
                "{\"cuenta_id\":\"" + KELIN + "\",\"numero_visible\":\"51969485100\"}");

        // Los errores del bot pasan con su código y su estado.
        for (var caso : List.of(java.util.Map.entry(409, "varios_numeros_en_la_cuenta"), java.util.Map.entry(409, "numero_de_otro_ambito"),
                java.util.Map.entry(422, "code_invalido"), java.util.Map.entry(422, "sin_numeros"), java.util.Map.entry(422, "meta_rechazo"),
                java.util.Map.entry(503, "meta_no_disponible"))) {
            BOT.responder("POST /v1/numeros/conectar", caso.getKey(), "{\"code\":\"%s\",\"message\":\"Motivo en llano\"}".formatted(caso.getValue()));
            mvc.perform(post("/api/admin/numeros-whatsapp/conectar").header("Idempotency-Key", "clave-" + caso.getValue())
                            .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                    .andExpect(status().is(caso.getKey())).andExpect(jsonPath("$.code").value(caso.getValue()))
                    .andExpect(jsonPath("$.message").value("Motivo en llano"));
        }
        // Un error del bot nunca deja una auditoría de conectado.
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'NUMERO_WHATSAPP_CONECTADO'").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("actualizar lleva la revisión (If-Match), solo cambia lo editable y audita los campos")
    void actualizar() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(KELIN, "Kelin M.", "51969485100", false).replace("\"revision\":3", "\"revision\":4"));
        String cuerpo = """
                {"nombre":"Kelin M.","numeroVisible":"51969485100","proposito":"EVENTOS","estado":"PAUSADO","principal":true,"revision":99}""";
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("if_match_invalido"));
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"principal\":true}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("sin_cambios"));
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();

        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(4)).andExpect(jsonPath("$.nombre").value("Kelin M."));
        var alBot = BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst();
        assertThat(alBot.cabeceras()).containsEntry("if-match", "3");
        // Al bot solo van los campos editables y con su nombre: nunca principal ni revisión.
        assertThat(JSON.readTree(alBot.cuerpo()).propertyNames()).containsExactlyInAnyOrder("nombre", "numero_visible", "proposito", "estado");
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'NUMERO_WHATSAPP_ACTUALIZADO' and entidad_id = ?")
                .param(KELIN).query(String.class).single();
        assertThat(detalle).isEqualTo("{\"cuenta_id\":\"" + KELIN + "\",\"campos\":[\"nombre\",\"numeroVisible\",\"proposito\",\"estado\"],\"estado\":\"ACTIVO\"}");

        for (var caso : List.of(java.util.Map.entry(409, "revision_desactualizada"), java.util.Map.entry(422, "marca_sin_guia"),
                java.util.Map.entry(422, "no_se_puede_activar"))) {
            BOT.responder("PATCH /v1/numeros/{id}", caso.getKey(), "{\"code\":\"%s\",\"message\":\"Motivo\"}".formatted(caso.getValue()));
            mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"estado\":\"ACTIVO\"}"))
                    .andExpect(status().is(caso.getKey())).andExpect(jsonPath("$.code").value(caso.getValue()));
        }
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'NUMERO_WHATSAPP_ACTUALIZADO'").query(Long.class).single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("C3: cuatro propósitos; MARCA entra como sinónimo y sale VENTAS; propósito inventado es 422")
    void cuatroPropositos() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(KELIN, "Kelin Merma", "51969485100", false)
                .replace("\"proposito\":\"EVENTOS\"", "\"proposito\":\"VENTAS\"").replace("\"revision\":3", "\"revision\":4"));
        for (String p : List.of("VENTAS", "SEGUIMIENTO", "SOPORTE", "EVENTOS")) {
            mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                    .contentType(MediaType.APPLICATION_JSON).content("{\"proposito\":\"" + p + "\"}")).andExpect(status().isOk());
        }
        // MARCA se manda al bot como VENTAS y, si el bot aún lo devolviera, la consola lo ve como VENTAS.
        BOT.limpiar();
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(KELIN, "Kelin Merma", "51969485100", false)
                .replace("\"proposito\":\"EVENTOS\"", "\"proposito\":\"MARCA\""));
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                .contentType(MediaType.APPLICATION_JSON).content("{\"proposito\":\"marca\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.proposito").value("VENTAS"));
        assertThat(JSON.readTree(BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst().cuerpo()).path("proposito").asString())
                .isEqualTo("VENTAS");

        BOT.limpiar();
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                .contentType(MediaType.APPLICATION_JSON).content("{\"proposito\":\"OTRO\"}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("proposito_invalido"));
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();

        // La guía obligatoria la decide el bot y su código pasa tal cual.
        BOT.responder("PATCH /v1/numeros/{id}", 422, "{\"code\":\"proposito_sin_guia\",\"message\":\"Falta la guía\"}");
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                .contentType(MediaType.APPLICATION_JSON).content("{\"proposito\":\"SOPORTE\"}"))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("proposito_sin_guia"));
    }

    @Test
    @DisplayName("C3: nombre y tono del asistente viajan en snake_case, con su largo, y la auditoría dice los campos sin sus valores")
    void asistenteDelNumero() throws Exception {
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(KELIN, "Kelin Merma", "51969485100", false).replace("\"revision\":3",
                "\"revision\":4, \"asistente_nombre\":\"Mía\",\"asistente_tono\":\"cercano\",\"access_token\":\"SECRETO\""));
        String cuerpo = mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"asistenteNombre\":\"  Mía \",\"asistenteTono\":\"cercano\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.asistenteNombre").value("Mía"))
                .andExpect(jsonPath("$.asistenteTono").value("cercano")).andExpect(jsonPath("$.asistenteFoto").doesNotExist())
                .andExpect(jsonPath("$.asistenteNotasVoz.length()").value(0)).andReturn().getResponse().getContentAsString();
        assertThat(cuerpo).doesNotContain("SECRETO");
        var alBot = JSON.readTree(BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst().cuerpo());
        assertThat(alBot.path("asistente_nombre").asString()).isEqualTo("Mía");
        assertThat(alBot.path("asistente_tono").asString()).isEqualTo("cercano");
        String detalle = jdbc.sql("select detalle from crm.auditoria where accion = 'NUMERO_WHATSAPP_ACTUALIZADO' and entidad_id = ?")
                .param(KELIN).query(String.class).single();
        assertThat(detalle).contains("\"asistenteNombre\"", "\"asistenteTono\"").doesNotContain("Mía").doesNotContain("cercano");

        // Más de 40 y más de 60 se rechazan antes de llamar al bot; en blanco quita el valor.
        BOT.limpiar();
        for (String malo : List.of("{\"asistenteNombre\":\"" + "n".repeat(41) + "\"}", "{\"asistenteTono\":\"" + "t".repeat(61) + "\"}")) {
            mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                    .contentType(MediaType.APPLICATION_JSON).content(malo))
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("asistente_invalido"));
        }
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();
        BOT.responder("PATCH /v1/numeros/{id}", 200, numero(KELIN, "Kelin Merma", "51969485100", false));
        mvc.perform(patch("/api/admin/numeros-whatsapp/" + KELIN).header("If-Match", "3")
                .contentType(MediaType.APPLICATION_JSON).content("{\"asistenteNombre\":\"   \"}")).andExpect(status().isOk());
        assertThat(JSON.readTree(BOT.de("PATCH", "/v1/numeros/").getFirst().cuerpo()).path("asistente_nombre").isNull()).isTrue();
    }

    // ------------------------------------------------------------------ C3: foto y notas de voz del asistente

    @org.springframework.beans.factory.annotation.Autowired
    com.renaser.crm.renaser_crm.shared.ports.AlmacenDeArchivos almacen;

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

    private static String nota(String id, String clave) {
        return "{\"id\":\"%s\",\"etiqueta\":\"Saludo\",\"clave\":\"%s\",\"nombre\":\"saludo.ogg\",\"mime\":\"audio/ogg\",\"bytes\":4}"
                .formatted(id, clave);
    }

    private void numeroConAsistente(String foto, List<String> notas) {
        String n = numero(KELIN, "Kelin Merma", "51969485100", false).replace("\"guia\":null,", "\"guia\":null,\"asistente_nombre\":null,"
                + "\"asistente_tono\":null,\"asistente_foto\":" + foto + ",\"asistente_notas_voz\":[" + String.join(",", notas) + "],");
        BOT.responder("GET /v1/numeros", 200, "{\"items\":[" + numero(RENASER, "Renaser", "51928439930", true) + "," + n + "]}");
        BOT.responder("PATCH /v1/numeros/{id}", 200, n.replace("\"revision\":3", "\"revision\":4"));
    }

    private org.springframework.test.web.servlet.ResultActions subir(String ruta, String tipo, byte[] bytes, String... extra)
            throws Exception {
        var peticion = multipart("/api/admin/numeros-whatsapp/" + KELIN + ruta)
                .file(new org.springframework.mock.web.MockMultipartFile("archivo", "archivo.bin", tipo, bytes));
        for (int i = 0; i + 1 < extra.length; i += 2) peticion.param(extra[i], extra[i + 1]);
        return mvc.perform(peticion);
    }

    @Test
    @DisplayName("C3: la foto se sube, el bot recibe solo la referencia con If-Match, se ve con su tipo y se quita")
    void fotoDelAsistente() throws Exception {
        numeroConAsistente("null", List.of());
        subir("/asistente/foto", "image/png", PNG).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(KELIN.toString()));
        var alBot = BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst();
        assertThat(alBot.cabeceras()).containsEntry("if-match", "3");
        JsonNode cuerpo = JSON.readTree(alBot.cuerpo());
        assertThat(cuerpo.propertyNames()).containsExactly("asistente_foto");
        assertThat(cuerpo.path("asistente_foto").path("mime").asString()).isEqualTo("image/png");
        assertThat(cuerpo.path("asistente_foto").path("bytes").asLong()).isEqualTo(PNG.length);
        String clave = cuerpo.path("asistente_foto").path("clave").asString();
        assertThat(clave).startsWith("asistentes/" + KELIN + "/foto/");
        assertThat(almacen.leer(clave)).isEqualTo(PNG);

        // Tipo no permitido y más de 5 MB: 400 archivo_invalido y el bot no se entera.
        BOT.recibidas.clear();
        subir("/asistente/foto", "text/html", "<b>x</b>".getBytes()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("archivo_invalido"));
        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy(PNG, 0, grande, 0, PNG.length);
        subir("/asistente/foto", "image/png", grande).andExpect(status().isBadRequest());
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();

        // Ver la foto: el archivo con su tipo, y la lista no deja pasar la clave del almacén.
        numeroConAsistente("{\"clave\":\"" + clave + "\",\"nombre\":\"foto.png\",\"mime\":\"image/png\",\"bytes\":" + PNG.length + "}", List.of());
        var r = mvc.perform(get("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/foto")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(r.getContentType()).isEqualTo("image/png");
        assertThat(r.getContentAsByteArray()).isEqualTo(PNG);
        String lista = mvc.perform(get("/api/admin/numeros-whatsapp")).andExpect(status().isOk())
                .andExpect(jsonPath("$[1].asistenteFoto.nombre").value("foto.png")).andReturn().getResponse().getContentAsString();
        assertThat(lista).doesNotContain("asistentes/").doesNotContain("clave");

        BOT.recibidas.clear();
        mvc.perform(delete("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/foto")).andExpect(status().isNoContent());
        assertThat(JSON.readTree(BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst().cuerpo()).path("asistente_foto").isNull()).isTrue();
        // Sin foto, no hay qué ver.
        numeroConAsistente("null", List.of());
        mvc.perform(get("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/foto")).andExpect(status().isNotFound());
        mvc.perform(multipart("/api/admin/numeros-whatsapp/" + UUID.randomUUID() + "/asistente/foto")
                .file(new org.springframework.mock.web.MockMultipartFile("archivo", "f.png", "image/png", PNG)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("C3: hasta 5 notas de voz (la sexta es 409 demasiadas_notas); audio de más de 16 MB o de otro tipo es 400; escuchar y quitar")
    void notasDeVoz() throws Exception {
        numeroConAsistente("null", List.of());
        byte[] audio = {'O', 'g', 'g', 'S'};
        subir("/asistente/notas-de-voz", "audio/ogg", audio, "etiqueta", "Saludo").andExpect(status().isOk());
        JsonNode cuerpo = JSON.readTree(BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst().cuerpo());
        JsonNode agregada = cuerpo.path("asistente_notas_voz").get(0);
        assertThat(cuerpo.path("asistente_notas_voz")).hasSize(1);
        assertThat(agregada.path("etiqueta").asString()).isEqualTo("Saludo");
        assertThat(agregada.path("id").asString()).isNotBlank();
        assertThat(almacen.leer(agregada.path("clave").asString())).isEqualTo(audio);

        // Con cinco ya guardadas, la sexta se rechaza sin tocar el bot.
        String clave = "asistentes/" + KELIN + "/notas/prueba-" + UUID.randomUUID();
        almacen.guardar(clave, audio, "audio/ogg");
        List<String> cinco = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) cinco.add(nota(UUID.randomUUID().toString(), clave));
        numeroConAsistente("null", cinco);
        BOT.recibidas.clear();
        subir("/asistente/notas-de-voz", "audio/ogg", audio).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("demasiadas_notas"));
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();

        // Otro tipo y más de 16 MB.
        numeroConAsistente("null", List.of());
        subir("/asistente/notas-de-voz", "video/mp4", audio).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("archivo_invalido"));
        subir("/asistente/notas-de-voz", "audio/ogg", new byte[16 * 1024 * 1024 + 1]).andExpect(status().isBadRequest());
        assertThat(BOT.de("PATCH", "/v1/numeros/")).isEmpty();

        // Escuchar solo con el id de la nota; quitar deja la lista sin ella.
        numeroConAsistente("null", cinco);
        String id = cinco.get(0).replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        var r = mvc.perform(get("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/notas-de-voz/" + id)).andExpect(status().isOk())
                .andReturn().getResponse();
        assertThat(r.getContentType()).isEqualTo("audio/ogg");
        assertThat(r.getContentAsByteArray()).isEqualTo(audio);
        mvc.perform(get("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/notas-de-voz/no-existe")).andExpect(status().isNotFound());
        numeroConAsistente("null", cinco);
        BOT.recibidas.clear();
        mvc.perform(delete("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/notas-de-voz/" + id)).andExpect(status().isNoContent());
        assertThat(JSON.readTree(BOT.de("PATCH", "/v1/numeros/" + KELIN).getFirst().cuerpo()).path("asistente_notas_voz")).hasSize(4);
        mvc.perform(delete("/api/admin/numeros-whatsapp/" + KELIN + "/asistente/notas-de-voz/no-existe")).andExpect(status().isNotFound());

        // La auditoría dice el campo, no el archivo.
        assertThat(jdbc.sql("select detalle from crm.auditoria where accion = 'NUMERO_WHATSAPP_ACTUALIZADO'").query(String.class).list())
                .isNotEmpty().allSatisfy(d -> assertThat(d).contains("asistenteNotasVoz").doesNotContain("asistentes/"));
    }

    @Test
    @DisplayName("comprobar devuelve cada punto con su detalle, solo lo del contrato")
    void comprobar() throws Exception {
        BOT.responder("POST /v1/numeros/{id}/comprobar", 200, """
                {"listo":false,"puntos":[{"clave":"token","ok":true,"detalle":"El token alcanza el número.","secreto":"x"},
                                         {"clave":"app_suscrita","ok":false,"detalle":"Falta suscribir la app a la cuenta de WhatsApp."}]}""");
        mvc.perform(post("/api/admin/numeros-whatsapp/" + KELIN + "/comprobar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.listo").value(false)).andExpect(jsonPath("$.puntos.length()").value(2))
                .andExpect(jsonPath("$.puntos[1].clave").value("app_suscrita")).andExpect(jsonPath("$.puntos[1].ok").value(false))
                .andExpect(jsonPath("$.puntos[0].secreto").doesNotExist());
    }
}
