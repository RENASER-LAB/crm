package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.ports.NumerosWhatsApp;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/**
 * Marcas en eventos, campañas y atribución (spec 029, fase 2), con un evento de pago y uno gratuito: la marca del evento, el
 * filtro por marca, los números propuestos, las variantes por cuenta de otra marca y el reporte de atribución.
 */
class MarcasEnEventosIT extends PruebaDeAltas {

    private static final UUID PARAISO = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    private static final UUID ESCUELA = UUID.fromString("0192a000-0000-7000-8000-000000000002");
    private static final UUID CONSULTING = UUID.fromString("0192a000-0000-7000-8000-000000000003");
    private static final UUID NUMERO_ESCUELA = UUID.fromString("0192b000-0000-7000-8000-0000000000e1");
    private static final String PAGO = ",\"acceso\":\"PAGO\",\"precio\":30,\"moneda\":\"PEN\","
            + "\"enlacePago\":\"https://pay.hotmart.com/abc\",\"cupos\":40";

    @MockitoBean
    com.renaser.crm.renaser_crm.conversationclient.NumerosConversacion numeros;

    @BeforeEach
    void bot() {
        when(numeros.disponibles()).thenReturn(List.of(new NumerosWhatsApp.Numero(NUMERO_ESCUELA, "Escuela", "51911111111")));
    }

    private String eventoNuevo(String nombre, String marca, String extraEvento) {
        return """
                {"evento":{"nombre":"%s","quienDirige":"Ana Torres"%s%s},
                 "campana":{"dias":[{"fecha":"%s","inicio":"18:00","fin":"21:00"}],"ciudad":"Lima",
                            "sede":"Hotel Libertador","direccion":"Calle Bolívar 105"%s},
                 "prepararConIA":false}"""
                .formatted(nombre, marca == null ? "" : ",\"marcaId\":\"" + marca + "\"", extraEvento, enDias(10),
                        nombre.contains("pago") ? PAGO : "");
    }

    private String marcaDe(UUID eventoId) {
        return jdbc.sql("select marca_id from crm.evento where id = ?").param(eventoId).query(String.class).single();
    }

    @Test
    @DisplayName("la columna es obligatoria y un evento que no dice marca queda en Paraíso Renaser")
    void migracionYPorDefecto() {
        UUID sin = crearEvento("evento-antiguo", 15, 4).getId();
        assertThat(marcaDe(sin)).isEqualTo(PARAISO.toString());
        assertThatThrownBy(() -> jdbc.sql("update crm.evento set marca_id = null where id = ?").param(sin).update())
                .isInstanceOf(Exception.class);
    }

    @Test
    @DisplayName("alta con marca y sin ella, de pago y gratuito; marca inexistente o archivada se rechaza con código")
    void altaConYSinMarca() throws Exception {
        UUID gratis = UUID.fromString(json(alta(UUID.randomUUID(), eventoNuevo("Taller gratis", ESCUELA.toString(), "")).andExpect(status().isCreated()))
                .get("eventoId").asString());
        UUID pago = UUID.fromString(json(alta(UUID.randomUUID(), eventoNuevo("Taller de pago", CONSULTING.toString(), "")).andExpect(status().isCreated()))
                .get("eventoId").asString());
        UUID sin = UUID.fromString(json(alta(UUID.randomUUID(), eventoNuevo("Otro taller", null, "")).andExpect(status().isCreated()))
                .get("eventoId").asString());
        assertThat(marcaDe(gratis)).isEqualTo(ESCUELA.toString());
        assertThat(marcaDe(pago)).isEqualTo(CONSULTING.toString());
        assertThat(marcaDe(sin)).isEqualTo(PARAISO.toString());

        JsonNode desconocida = json(alta(UUID.randomUUID(), eventoNuevo("Taller x", UUID.randomUUID().toString(), ""))
                .andExpect(status().isUnprocessableContent()));
        assertThat(desconocida.get("code").asString()).isEqualTo("marca_desconocida");

        mvc.perform(post("/api/admin/marcas/" + CONSULTING + "/archivar")).andExpect(status().isOk());
        JsonNode archivada = json(alta(UUID.randomUUID(), eventoNuevo("Taller y", CONSULTING.toString(), ""))
                .andExpect(status().isConflict()));
        assertThat(archivada.get("code").asString()).isEqualTo("marca_archivada");
        // Una marca con eventos no se elimina: no hay DELETE y se archiva sin perder nada.
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete("/api/admin/marcas/" + ESCUELA))
                .andExpect(status().is4xxClientError());
        assertThat(leer("/api/admin/marcas/" + ESCUELA).get("eventos").asInt()).isEqualTo(1);
    }

    @Test
    @DisplayName("POST /api/admin/eventos exige o propone la marca, la devuelve y la lista se filtra por marcaId")
    void eventosConMarcaYFiltro() throws Exception {
        String cuerpo = "{\"nombre\":\"%s\",\"marcaId\":%s}";
        JsonNode a = json(postJson("/api/admin/eventos", cuerpo.formatted("Con marca", "\"" + ESCUELA + "\"")).andExpect(status().isCreated()));
        JsonNode b = json(postJson("/api/admin/eventos", "{\"nombre\":\"Sin marca\"}").andExpect(status().isCreated()));
        assertThat(a.get("marcaId").asString()).isEqualTo(ESCUELA.toString());
        assertThat(a.get("marcaNombre").asString()).isEqualTo("Escuela Renaser");
        assertThat(b.get("marcaId").asString()).isEqualTo(PARAISO.toString());

        JsonNode deEscuela = leer("/api/admin/eventos?marcaId=" + ESCUELA);
        assertThat(deEscuela).hasSize(1);
        assertThat(deEscuela.get(0).get("slug").asString()).isEqualTo("con-marca");
        assertThat(deEscuela.get(0).get("marcaNombre").asString()).isEqualTo("Escuela Renaser");
        assertThat(leer("/api/admin/eventos")).hasSize(2);
        postJson("/api/admin/eventos", "{\"nombre\":\"Mala\",\"marcaId\":\"" + UUID.randomUUID() + "\"}")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    @DisplayName("al crear un evento se proponen los números de su marca; sin ellos, el principal")
    void numerosPorMarca() throws Exception {
        jdbc.sql("insert into crm.cuenta_marca (cuenta_id, marca_id, asignada_en) values (?, ?, ?)")
                .params(NUMERO_ESCUELA, ESCUELA, Timestamp.from(Instant.now())).update();

        assertThat(leer("/api/admin/eventos/numeros-propuestos?marcaId=" + ESCUELA)).hasSize(1);
        assertThat(leer("/api/admin/eventos/numeros-propuestos?marcaId=" + PARAISO)).isEmpty();

        JsonNode deEscuela = json(postJson("/api/admin/eventos", "{\"nombre\":\"Numeros escuela\",\"marcaId\":\"" + ESCUELA + "\"}")
                .andExpect(status().isCreated()));
        assertThat(deEscuela.get("numeros")).hasSize(1);
        assertThat(deEscuela.get("numeros").get(0).get("numeroVisible").asString()).isEqualTo("51911111111");

        JsonNode deParaiso = json(postJson("/api/admin/eventos", "{\"nombre\":\"Numeros paraiso\"}").andExpect(status().isCreated()));
        assertThat(deParaiso.get("numeros")).isEmpty();

        // Por el alta combinada también (evento de pago).
        UUID pago = UUID.fromString(json(alta(UUID.randomUUID(), eventoNuevo("Alta de pago", ESCUELA.toString(), "")).andExpect(status().isCreated()))
                .get("eventoId").asString());
        assertThat(leer("/api/admin/eventos/" + pago).get("numeros")).hasSize(1);
    }

    @Test
    @DisplayName("variantes para cuentas de otra marca, registros por cada una y atribución por marca y cuenta (pago y gratuito)")
    void atribucionPorMarcaYCuenta() throws Exception {
        for (String tipo : List.of("gratis", "de pago")) {
            String nombre = "Evento " + tipo;
            JsonNode r = json(alta(UUID.randomUUID(), eventoNuevo(nombre, PARAISO.toString(), "")).andExpect(status().isCreated()));
            UUID eventoId = UUID.fromString(r.get("eventoId").asString());
            UUID campanaId = UUID.fromString(r.get("campanaId").asString());
            String slug = leer("/api/admin/eventos/" + eventoId).get("slug").asString();
            jdbc.sql("update crm.evento set publicado = true where id = ?").param(eventoId).update();

            UUID cuentaParaiso = cuenta("paraiso_" + tipo.charAt(0), PARAISO);
            UUID cuentaEscuela = cuenta("escuela_" + tipo.charAt(0), ESCUELA);

            JsonNode v1 = variante(campanaId, "Desde Paraíso", cuentaParaiso);
            JsonNode v2 = variante(campanaId, "Desde Escuela", cuentaEscuela);
            assertThat(v2.get("cuenta").get("marca").asString()).isEqualTo("Escuela Renaser");
            assertThat(v1.get("codigo").asString()).isNotEqualTo(v2.get("codigo").asString());
            // La campaña devuelve la cuenta de cada variante.
            JsonNode campana = leer("/api/admin/campanas/" + campanaId);
            assertThat(campana.get("variantes")).hasSize(3);

            registrar(slug, "+5199911" + (tipo.equals("gratis") ? "1001" : "2001"), v1.get("codigo").asString());
            registrar(slug, "+5199911" + (tipo.equals("gratis") ? "1002" : "2002"), v2.get("codigo").asString());
            registrar(slug, "+5199911" + (tipo.equals("gratis") ? "1003" : "2003"), v2.get("codigo").asString());

            JsonNode rep = leer("/api/admin/marcas/" + PARAISO + "/atribucion");
            long delEvento = filasDeEste(rep, cuentaParaiso, cuentaEscuela);
            assertThat(delEvento).isEqualTo(3);
            assertThat(registros(rep, cuentaParaiso)).isEqualTo(1);
            assertThat(registros(rep, cuentaEscuela)).isEqualTo(2);
            assertThat(cuentaDe(rep, cuentaEscuela).get("deOtraMarca").asBoolean()).isTrue();
            assertThat(cuentaDe(rep, cuentaParaiso).get("deOtraMarca").asBoolean()).isFalse();
            // La conversación sale por el número del evento: la marca del evento no cambia por la cuenta que anunció.
            assertThat(marcaDe(eventoId)).isEqualTo(PARAISO.toString());
        }
        JsonNode rep = leer("/api/admin/marcas/" + PARAISO + "/atribucion?desde=2000-01-01&hasta=2999-12-31");
        assertThat(rep.get("totalRegistros").asInt()).isEqualTo(6);
        long escuela = 0;
        for (JsonNode m : rep.get("porMarca")) {
            if (ESCUELA.toString().equals(m.get("marcaId").asString())) {
                escuela = m.get("registros").asLong();
                assertThat(m.get("esLaOrganizadora").asBoolean()).isFalse();
            }
        }
        assertThat(escuela).isEqualTo(4);
        // Fuera del rango no hay nada, y otra marca no ve estos registros.
        assertThat(leer("/api/admin/marcas/" + PARAISO + "/atribucion?desde=2000-01-01&hasta=2000-01-02").get("totalRegistros").asInt())
                .isZero();
        assertThat(leer("/api/admin/marcas/" + ESCUELA + "/atribucion").get("totalRegistros").asInt()).isZero();
        mvc.perform(get("/api/admin/marcas/" + UUID.randomUUID() + "/atribucion")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("una variante para una cuenta que no existe se rechaza con código")
    void cuentaDesconocida() throws Exception {
        JsonNode r = json(alta(UUID.randomUUID(), eventoNuevo("Evento cuenta", PARAISO.toString(), "")).andExpect(status().isCreated()));
        JsonNode e = json(mvc.perform(post("/api/admin/campanas/" + r.get("campanaId").asString() + "/variantes")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"X\",\"prepararConIA\":false,\"redCuentaId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isUnprocessableContent()));
        assertThat(e.get("code").asString()).isEqualTo("cuenta_desconocida");
    }

    // ------------------------------------------------------------------ atajos

    private UUID cuenta(String usuario, UUID marca) {
        UUID id = UUID.randomUUID();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.red_cuenta (id, red, id_externo, usuario, created_at, updated_at, marca_id)"
                + " values (?, 'INSTAGRAM', ?, ?, ?, ?, ?)").params(id, "ext-" + id, usuario, ahora, ahora, marca).update();
        return id;
    }

    private JsonNode variante(UUID campanaId, String nombre, UUID cuenta) throws Exception {
        return json(mvc.perform(post("/api/admin/campanas/" + campanaId + "/variantes")
                .header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"" + nombre + "\",\"prepararConIA\":false,\"redCuentaId\":\"" + cuenta + "\"}"))
                .andExpect(status().isCreated()));
    }

    private void registrar(String slug, String telefono, String codigo) throws Exception {
        mvc.perform(post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventoSlug":"%s","nombre":"Ana Quispe","telefono":"%s",
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"},
                 "origen":{"utm_source":"meta","campana":"%s","campana_version":1}}""".formatted(slug, telefono, codigo)))
                .andExpect(status().isCreated());
    }

    private static JsonNode cuentaDe(JsonNode reporte, UUID cuenta) {
        for (JsonNode c : reporte.get("porCuenta")) {
            if (cuenta.toString().equals(c.get("cuentaId").asString())) {
                return c;
            }
        }
        throw new AssertionError("No está la cuenta " + cuenta + " en " + reporte);
    }

    private static long registros(JsonNode reporte, UUID cuenta) {
        return cuentaDe(reporte, cuenta).get("registros").asLong();
    }

    private static long filasDeEste(JsonNode reporte, UUID... cuentas) {
        long suma = 0;
        for (UUID c : cuentas) {
            suma += registros(reporte, c);
        }
        return suma;
    }
}
