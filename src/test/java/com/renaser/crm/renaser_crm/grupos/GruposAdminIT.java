package com.renaser.crm.renaser_crm.grupos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Grupos de WhatsApp (specs/013, T006-T008, T010): CRUD idempotente con revisión, enlace normalizado, unicidad
 * de ciudades, desactivar en vez de borrar si está en uso, asignación a campaña y evento y auditoría.
 */
class GruposAdminIT extends PruebaDeIntegracion {

    private static final String BASE = "/api/admin/grupos-whatsapp";
    private static final String AQP = "https://chat.whatsapp.com/EIYQTth5LraCatOrZhSaEX";
    private static final String CUSCO = "https://chat.whatsapp.com/JGbUI1OS6VHJ0NuelYLpx7";
    private static final String FUERA = "https://chat.whatsapp.com/JEhnl7LAOdJKi1LFw8Aewj";

    @Autowired
    ObjectMapper json;

    private ResultActions crear(String clave, String cuerpo) throws Exception {
        var peticion = post(BASE).contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (clave != null) peticion.header("Idempotency-Key", clave);
        return mvc.perform(peticion);
    }

    private JsonNode leer(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String nuevo(String nombre, String enlace, String ciudades, boolean fuera) throws Exception {
        String clave = Uuid7.nuevo().toString();
        crear(clave, "{\"nombre\":\"" + nombre + "\",\"enlace\":\"" + enlace + "\",\"ciudades\":[" + ciudades
                + "],\"fueraDelPeru\":" + fuera + "}").andExpect(status().isCreated());
        return clave;
    }

    private UUID campana(Evento e) {
        UUID id = Uuid7.nuevo();
        Timestamp ahora = Timestamp.from(Instant.now());
        jdbc.sql("""
                insert into crm.campana (id, evento_id, nombre, codigo, estado, ruta_activa, creado_por, creado_en, actualizado_en)
                values (?, ?, 'Campaña de prueba', ?, 'ACTIVA', false, 'prueba', ?, ?)
                """).params(id, e.getId(), "g" + id.toString().substring(24, 31), ahora, ahora).update();
        return id;
    }

    @Test
    @DisplayName("crear guarda el enlace sin parámetros, las ciudades sin repetir y lo deja en la auditoría")
    void crear() throws Exception {
        String clave = Uuid7.nuevo().toString();
        JsonNode g = leer(crear(clave, "{\"nombre\":\"  Tacna \",\"enlace\":\"" + AQP + "?mode=ems_copy_t\","
                + "\"ciudades\":[\"Tacna\",\" tacna \",\"Ilo\"],\"fueraDelPeru\":false}").andExpect(status().isCreated()));
        assertThat(g.path("id").asString()).isEqualTo(clave);
        assertThat(g.path("nombre").asString()).isEqualTo("Tacna");
        assertThat(g.path("enlace").asString()).isEqualTo(AQP);
        assertThat(g.path("ciudades").valueStream().map(JsonNode::asString).toList()).containsExactly("Tacna", "Ilo");
        assertThat(g.path("activo").asBoolean()).isTrue();
        assertThat(g.path("revision").asLong()).isEqualTo(1);
        assertThat(g.path("enUso").path("campanas").asLong()).isZero();
        assertThat(jdbc.sql("select ciudades from crm.grupo_whatsapp").query(String.class).single()).contains("tacna");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'GRUPO_CREADO' and entidad_id = ?")
                .param(UUID.fromString(clave)).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("repetir con la misma clave devuelve el mismo grupo; con otro cuerpo, 409 clave_reutilizada")
    void idempotente() throws Exception {
        String clave = Uuid7.nuevo().toString();
        String cuerpo = "{\"nombre\":\"Cusco\",\"enlace\":\"" + CUSCO + "\",\"ciudades\":[\"Cusco\"],\"fueraDelPeru\":false}";
        crear(clave, cuerpo).andExpect(status().isCreated());
        crear(clave, cuerpo).andExpect(status().isCreated());
        assertThat(jdbc.sql("select count(*) from crm.grupo_whatsapp").query(Long.class).single()).isEqualTo(1);
        JsonNode conflicto = leer(crear(clave, cuerpo.replace("Cusco\"", "Otro\"")).andExpect(status().isConflict()));
        assertThat(conflicto.path("code").asString()).isEqualTo("clave_reutilizada");
        crear(null, cuerpo).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("un enlace que no es de grupo, sin nombre o con ciudades largas: 422 con un mensaje por campo")
    void invalido() throws Exception {
        JsonNode e = leer(crear(Uuid7.nuevo().toString(), "{\"nombre\":\"\",\"enlace\":\"https://wa.me/51999\","
                + "\"ciudades\":[\"x\"],\"fueraDelPeru\":false}").andExpect(status().isUnprocessableContent()));
        assertThat(e.path("campos").path("nombre").asString()).contains("nombre");
        assertThat(e.path("campos").path("enlace").asString()).contains("https://chat.whatsapp.com/");
        assertThat(e.path("campos").path("ciudades").asString()).contains("muy corta");
        assertThat(jdbc.sql("select count(*) from crm.grupo_whatsapp").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("una ciudad (aunque cambie la tilde o la mayúscula) es de un solo grupo activo; fuera del Perú, uno solo")
    void unicidad() throws Exception {
        nuevo("Cusco", CUSCO, "\"Cusco\",\"Cuzco\"", false);
        JsonNode e = leer(crear(Uuid7.nuevo().toString(), "{\"nombre\":\"Otro\",\"enlace\":\"" + AQP
                + "\",\"ciudades\":[\"CUSCO \"],\"fueraDelPeru\":false}").andExpect(status().isUnprocessableContent()));
        assertThat(e.path("campos").path("ciudades").asString()).contains("«CUSCO»", "«Cusco»");
        nuevo("Fuera del Perú", FUERA, "", true);
        JsonNode f = leer(crear(Uuid7.nuevo().toString(), "{\"nombre\":\"Extranjero 2\",\"enlace\":\"" + AQP
                + "\",\"ciudades\":[],\"fueraDelPeru\":true}").andExpect(status().isUnprocessableContent()));
        assertThat(f.path("campos").path("fueraDelPeru").asString()).contains("Fuera del Perú");
        JsonNode g = leer(crear(Uuid7.nuevo().toString(), "{\"nombre\":\"Copia\",\"enlace\":\"" + CUSCO
                + "\",\"ciudades\":[],\"fueraDelPeru\":false}").andExpect(status().isUnprocessableContent()));
        assertThat(g.path("campos").path("enlace").asString()).contains("«Cusco»");
    }

    @Test
    @DisplayName("cambiar exige la revisión vista; repetir un cambio ya hecho no es conflicto; apagar libera sus ciudades")
    void cambiar() throws Exception {
        String clave = nuevo("Cusco", CUSCO, "\"Cusco\"", false);
        String cambio = "{\"nombre\":\"Cusco\",\"enlace\":\"" + CUSCO + "\",\"ciudades\":[\"Cusco\",\"Urubamba\"],"
                + "\"fueraDelPeru\":false,\"activo\":true,\"expectedRevision\":%d}";
        JsonNode nuevo = leer(mvc.perform(put(BASE + "/" + clave).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1))).andExpect(status().isOk()));
        assertThat(nuevo.path("revision").asLong()).isEqualTo(2);
        assertThat(nuevo.path("ciudades").size()).isEqualTo(2);
        // El mismo cambio con la revisión vieja: ya entró, se devuelve igual.
        mvc.perform(put(BASE + "/" + clave).contentType(MediaType.APPLICATION_JSON).content(cambio.formatted(1)))
                .andExpect(status().isOk());
        // Otro cambio con la revisión vieja: 409 con el grupo vigente.
        JsonNode conflicto = leer(mvc.perform(put(BASE + "/" + clave).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(1).replace("Urubamba", "Anta"))).andExpect(status().isConflict()));
        assertThat(conflicto.path("code").asString()).isEqualTo("revision_obsoleta");
        assertThat(conflicto.path("actual").path("revision").asLong()).isEqualTo(2);
        // Apagarlo libera «Cusco» para otro grupo; reactivarlo ya no puede.
        mvc.perform(put(BASE + "/" + clave).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(2).replace("\"activo\":true", "\"activo\":false"))).andExpect(status().isOk());
        nuevo("Cusco Norte", AQP, "\"Cusco\"", false);
        mvc.perform(put(BASE + "/" + clave).contentType(MediaType.APPLICATION_JSON)
                .content(cambio.formatted(3))).andExpect(status().isUnprocessableContent());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where entidad = 'GRUPO_WHATSAPP' and accion = 'GRUPO_DESACTIVADO'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("quitar borra el grupo sin uso; en uso solo lo desactiva y la campaña pierde su grupo efectivo")
    void quitar() throws Exception {
        Evento e = crearEvento("grupos-quitar", 0, 3);
        UUID camp = campana(e);
        String sinUso = nuevo("Sin uso", AQP, "\"Tacna\"", false);
        String enUso = nuevo("Cusco", CUSCO, "\"Cusco\"", false);
        mvc.perform(put("/api/admin/campanas/" + camp + "/grupo-whatsapp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":\"" + enUso + "\"}")).andExpect(status().isOk());

        assertThat(leer(mvc.perform(delete(BASE + "/" + sinUso)).andExpect(status().isOk())).path("resultado").asString())
                .isEqualTo("BORRADO");
        assertThat(leer(mvc.perform(delete(BASE + "/" + enUso)).andExpect(status().isOk())).path("resultado").asString())
                .isEqualTo("DESACTIVADO");
        // Repetir no cambia nada.
        assertThat(leer(mvc.perform(delete(BASE + "/" + enUso)).andExpect(status().isOk())).path("resultado").asString())
                .isEqualTo("DESACTIVADO");
        JsonNode lista = json.readTree(mvc.perform(get(BASE)).andReturn().getResponse().getContentAsString());
        assertThat(lista).hasSize(1);
        assertThat(lista.get(0).path("activo").asBoolean()).isFalse();
        assertThat(lista.get(0).path("enUso").path("campanas").asLong()).isEqualTo(1);
        JsonNode asignacion = json.readTree(mvc.perform(get("/api/admin/campanas/" + camp + "/grupo-whatsapp"))
                .andReturn().getResponse().getContentAsString());
        assertThat(asignacion.path("propioId").asString()).isEqualTo(enUso);
        assertThat(ausente(asignacion.path("efectivo"))).isTrue();
        // No se puede asignar un grupo apagado.
        mvc.perform(put("/api/admin/campanas/" + camp + "/grupo-whatsapp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":\"" + enUso + "\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(delete(BASE + "/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el de la campaña manda sobre el del evento; sin ninguno, ninguno; la «Lista para publicar» avisa")
    void asignaciones() throws Exception {
        Evento e = crearEvento("grupos-asignar", 0, 3);
        crearDiaFuturo(e);
        UUID camp = campana(e);
        String cusco = nuevo("Cusco", CUSCO, "\"Cusco\"", false);
        String aqp = nuevo("Arequipa", AQP, "\"Arequipa\"", false);
        String ruta = "/api/admin/campanas/" + camp + "/grupo-whatsapp";

        JsonNode sin = json.readTree(mvc.perform(get(ruta)).andReturn().getResponse().getContentAsString());
        assertThat(ausente(sin.path("propioId"))).isTrue();
        assertThat(ausente(sin.path("efectivo"))).isTrue();
        JsonNode aviso = pieza(camp);
        assertThat(aviso.path("estado").asString()).isEqualTo("PENDIENTE");
        assertThat(aviso.path("accion").asString()).isEqualTo("ELEGIR_GRUPO");
        assertThat(aviso.path("motivo").asString()).contains("no tiene grupo");

        mvc.perform(put("/api/admin/eventos/" + e.getId() + "/grupo-whatsapp").contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":\"" + cusco + "\"}")).andExpect(status().isOk());
        JsonNode delEvento = json.readTree(mvc.perform(get(ruta)).andReturn().getResponse().getContentAsString());
        assertThat(ausente(delEvento.path("propioId"))).isTrue();
        assertThat(delEvento.path("efectivo").path("origen").asString()).isEqualTo("EVENTO");
        assertThat(delEvento.path("efectivo").path("nombre").asString()).isEqualTo("Cusco");
        assertThat(pieza(camp).path("estado").asString()).isEqualTo("LISTO");

        JsonNode propio = json.readTree(mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":\"" + aqp + "\"}")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString());
        assertThat(propio.path("efectivo").path("origen").asString()).isEqualTo("CAMPANA");
        assertThat(propio.path("efectivo").path("nombre").asString()).isEqualTo("Arequipa");

        JsonNode quitado = json.readTree(mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":null}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(quitado.path("efectivo").path("nombre").asString()).isEqualTo("Cusco");
        mvc.perform(put(ruta).contentType(MediaType.APPLICATION_JSON)
                .content("{\"grupoWhatsappId\":\"" + UUID.randomUUID() + "\"}")).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/admin/campanas/" + UUID.randomUUID() + "/grupo-whatsapp")).andExpect(status().isNotFound());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'GRUPO_ASIGNADO'").query(Long.class).single())
                .isEqualTo(3);
    }

    /** La API omite lo que es nulo: ausente o null es lo mismo. */
    private static boolean ausente(JsonNode n) {
        return n.isNull() || n.isMissingNode();
    }

    /** La pieza «grupo» de la «Lista para publicar»: informa, nunca impide publicar. */
    private JsonNode pieza(UUID campana) throws Exception {
        JsonNode lista = json.readTree(mvc.perform(get("/api/admin/campanas/" + campana + "/preparacion"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode p : lista.path("piezas")) if ("grupo".equals(p.path("clave").asString())) return p;
        throw new AssertionError("Falta la pieza «grupo»: " + lista);
    }
}
