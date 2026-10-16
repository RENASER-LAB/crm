package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.shared.Uuid7;

import tools.jackson.databind.JsonNode;

/**
 * Reglas y catálogo para el portero (specs/014, T032): nacen apagadas, se validan en llano, cada cambio sube la
 * revisión, lo apagado o borrado viaja como tombstone y el {@code ETag} evita releer lo que no cambió.
 */
class ReglasIT extends PruebaRedes {

    private static String regla(String cuenta, String campana, String extra) {
        return "{\"cuentaId\":" + (cuenta == null ? "null" : "\"" + cuenta + "\"") + ",\"alcance\":\"PUBLICACION\","
                + "\"publicacionExterna\":\"18000000000000001\",\"publicacionTitulo\":\"Reel del taller\","
                + "\"disparador\":\"PALABRA_EN_COMENTARIO\",\"palabras\":[\"CATALOGO\",\"catálogo\"],\"modo\":\"PALABRA_EXACTA\","
                + "\"acciones\":[{\"tipo\":\"RESPONDER_PUBLICO\"},{\"tipo\":\"ENVIAR_DM\",\"texto\":\"Aquí tienes el catálogo\"},"
                + "{\"tipo\":\"PASAR_A_WHATSAPP\"}],\"variaciones\":[\"Te lo mandé por mensaje\",\"Revisa tu bandeja\"],"
                + "\"campanaId\":" + (campana == null ? "null" : "\"" + campana + "\"") + ",\"etiqueta\":\"catalogo\"" + extra + "}";
    }

    private ResultActions crear(String clave, String cuerpo) throws Exception {
        return mvc.perform(post(BASE + "/reglas").header("Idempotency-Key", clave).contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    @DisplayName("crear: nace apagada, es idempotente y no sale en el catálogo hasta que se enciende")
    void crearYActivar() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        String clave = Uuid7.nuevo().toString();
        JsonNode r = leer(crear(clave, regla(cuenta, null, "")).andExpect(status().isCreated()));
        assertThat(r.path("id").asString()).isEqualTo(clave);
        assertThat(r.path("activa").asBoolean()).isFalse();
        assertThat(r.path("variaciones").size()).isEqualTo(2);
        assertThat(leer(crear(clave, regla(cuenta, null, ""))).path("id").asString()).isEqualTo(clave);
        crear(clave, regla(cuenta, null, "").replace("CATALOGO", "OTRA")).andExpect(status().isConflict());

        long revision = leer(catalogo(0)).path("revision").asLong();
        assertThat(leer(catalogo(0)).path("reglas").get(0).path("tombstone").asBoolean()).isTrue();

        JsonNode activa = leer(mvc.perform(post(BASE + "/reglas/" + clave + "/activar")).andExpect(status().isOk()));
        assertThat(activa.path("activa").asBoolean()).isTrue();
        JsonNode enCatalogo = leer(catalogo(revision)).path("reglas").get(0);
        assertThat(enCatalogo.path("source_id").asString()).isEqualTo("regla:" + clave);
        assertThat(enCatalogo.path("tombstone").isMissingNode()).isTrue();
        assertThat(enCatalogo.path("cuenta").asString()).isEqualTo("cuenta:instagram:17841400000000001");
        assertThat(enCatalogo.path("parametros").path("palabras").get(0).asString()).isEqualTo("CATALOGO");
        assertThat(enCatalogo.path("parametros").path("modo").asString()).isEqualTo("PALABRA_EXACTA");
        assertThat(enCatalogo.path("variaciones").size()).isEqualTo(2);
        assertThat(enCatalogo.path("revision").asLong()).isGreaterThan(revision);
    }

    @Test
    @DisplayName("la campaña viaja con su código; cambiar sube la versión; apagar y borrar viajan como tombstone")
    void cambiarApagarBorrar() throws Exception {
        Evento e = crearEvento("evento-redes", 30, 5);
        UUID camp = campana(e);
        String id = Uuid7.nuevo().toString();
        crear(id, regla(null, camp.toString(), "")).andExpect(status().isCreated());
        mvc.perform(post(BASE + "/reglas/" + id + "/activar")).andExpect(status().isOk());
        JsonNode viaja = leer(catalogo(0)).path("reglas").get(0);
        assertThat(viaja.path("campana").path("id").asString()).isEqualTo(camp.toString());
        assertThat(viaja.path("campana").path("codigo").asString()).startsWith("r");
        assertThat(viaja.path("cuenta").isNull()).isTrue();

        JsonNode cambiada = leer(mvc.perform(put(BASE + "/reglas/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(regla(null, camp.toString(), "").replace("Reel del taller", "Reel del taller 2"))).andExpect(status().isOk()));
        assertThat(cambiada.path("version").asLong()).isEqualTo(3);
        assertThat(cambiada.path("activa").asBoolean()).isTrue();

        long revision = leer(catalogo(0)).path("revision").asLong();
        mvc.perform(post(BASE + "/reglas/" + id + "/desactivar")).andExpect(status().isOk());
        assertThat(leer(catalogo(revision)).path("reglas").get(0).path("tombstone").asBoolean()).isTrue();

        revision = leer(catalogo(0)).path("revision").asLong();
        mvc.perform(delete(BASE + "/reglas/" + id)).andExpect(status().isNoContent());
        assertThat(leer(catalogo(revision)).path("reglas").get(0).path("tombstone").asBoolean()).isTrue();
        assertThat(leer(mvc.perform(get(BASE + "/reglas")).andExpect(status().isOk()))).isEmpty();
        mvc.perform(put(BASE + "/reglas/" + id).contentType(MediaType.APPLICATION_JSON).content(regla(null, null, "")))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("validaciones en llano por campo: palabras, modo, variaciones, campaña, acciones y publicación")
    void validaciones() throws Exception {
        String clave = Uuid7.nuevo().toString();
        JsonNode sinPalabras = leer(crear(clave, regla(null, null, "").replace("[\"CATALOGO\",\"catálogo\"]", "[]"))
                .andExpect(status().isUnprocessableContent()));
        assertThat(sinPalabras.path("campos").path("palabras").asString()).contains("al menos una palabra");

        assertThat(leer(crear(clave, regla(null, null, "").replace("\"modo\":\"PALABRA_EXACTA\"", "\"modo\":\"RARO\""))
                .andExpect(status().isUnprocessableContent())).path("campos").has("modo")).isTrue();

        StringBuilder once = new StringBuilder();
        for (int i = 0; i < 11; i++) once.append(i == 0 ? "" : ",").append("\"respuesta ").append(i).append('"');
        String conOnce = regla(null, null, "").replace("[\"Te lo mandé por mensaje\",\"Revisa tu bandeja\"]", "[" + once + "]");
        assertThat(leer(crear(clave, conOnce).andExpect(status().isUnprocessableContent())).path("campos").has("variaciones")).isTrue();

        assertThat(leer(crear(clave, regla(null, UUID.randomUUID().toString(), "")).andExpect(status().isUnprocessableContent()))
                .path("campos").has("campanaId")).isTrue();
        assertThat(leer(crear(clave, regla(UUID.randomUUID().toString(), null, "")).andExpect(status().isUnprocessableContent()))
                .path("campos").has("cuentaId")).isTrue();
        assertThat(leer(crear(clave, regla(null, null, "").replace("\"publicacionExterna\":\"18000000000000001\",", ""))
                .andExpect(status().isUnprocessableContent())).path("campos").has("publicacionExterna")).isTrue();
        assertThat(leer(crear(clave, regla(null, null, "").replace("{\"tipo\":\"ENVIAR_DM\",\"texto\":\"Aquí tienes el catálogo\"}",
                "{\"tipo\":\"ENVIAR_DM\"}")).andExpect(status().isUnprocessableContent())).path("campos").has("acciones")).isTrue();
        assertThat(jdbc.sql("select count(*) from crm.red_regla").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("el ETag evita releer: si nada cambió, 304; sin credencial de servicio, 401 o 403")
    void etagYCredencial() throws Exception {
        conectarInstagram();
        String etag = catalogo(0).andExpect(status().isOk()).andReturn().getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank();
        mvc.perform(get("/api/integraciones/redes/v1/catalogo").header("Authorization", "Bearer " + SERVICIO)
                .header("If-None-Match", etag)).andExpect(status().isNotModified());

        mvc.perform(get("/api/integraciones/redes/v1/catalogo")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/integraciones/redes/v1/catalogo").header("Authorization", "Bearer otra")).andExpect(status().isForbidden());
        mvc.perform(get("/api/integraciones/redes/v1/catalogo").header("Authorization", "Bearer otra")).andExpect(header().doesNotExist("ETag"));
    }

    @Test
    @DisplayName("el simulador decide sin enviar nada")
    void simular() throws Exception {
        String id = Uuid7.nuevo().toString();
        crear(id, regla(null, null, "")).andExpect(status().isCreated());
        JsonNode si = leer(mvc.perform(post(BASE + "/reglas/simular").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reglaId\":\"" + id + "\",\"evento\":{\"tipo\":\"COMENTARIO\",\"texto\":\"quiero el catalogo\"}}"))
                .andExpect(status().isOk()));
        assertThat(si.path("decisiones").get(0).path("resultado").asString()).isEqualTo("COINCIDIO");
        JsonNode no = leer(mvc.perform(post(BASE + "/reglas/simular").contentType(MediaType.APPLICATION_JSON)
                .content("{\"reglaId\":\"" + id + "\",\"evento\":{\"tipo\":\"COMENTARIO\",\"texto\":\"hola\"}}")).andExpect(status().isOk()));
        assertThat(no.path("decisiones").get(0).path("resultado").asString()).isEqualTo("NO_COINCIDIO");
    }

    @Test
    @DisplayName("la regla trae el nombre de su campaña para mostrarlo sin otra consulta")
    void campanaNombre() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        UUID camp = campana(crearEvento("evento-regla-nombre", 30, 5));
        JsonNode r = leer(crear(Uuid7.nuevo().toString(), regla(cuenta, camp.toString(), "")).andExpect(status().isCreated()));
        assertThat(r.path("campanaNombre").asString()).isEqualTo("Campaña de redes");
        JsonNode sin = leer(crear(Uuid7.nuevo().toString(), regla(cuenta, null, "")).andExpect(status().isCreated()));
        assertThat(sin.path("campanaNombre").asString("")).isEmpty();
    }

    @Test
    @DisplayName("las reglas de historias y de derivación a una persona se pueden crear y viajan al portero tal cual")
    void historiasYDerivacion() throws Exception {
        String cuenta = conectarInstagram().path("id").asString();
        String historia = regla(cuenta, null, "").replace("PALABRA_EN_COMENTARIO", "MENCION_EN_HISTORIA")
                .replace("\"alcance\":\"PUBLICACION\"", "\"alcance\":\"TODAS\"")
                .replace("{\"tipo\":\"RESPONDER_PUBLICO\"},", "").replace(",{\"tipo\":\"PASAR_A_WHATSAPP\"}", "");
        JsonNode r = leer(crear(Uuid7.nuevo().toString(), historia).andExpect(status().isCreated()));
        assertThat(r.path("disparador").asString()).isEqualTo("MENCION_EN_HISTORIA");
        String derivar = regla(cuenta, null, "").replace("PALABRA_EN_COMENTARIO", "PALABRA_DE_DERIVACION")
                .replace("\"alcance\":\"PUBLICACION\"", "\"alcance\":\"TODAS\"")
                .replaceAll("\"acciones\":\\[.*?\\],\"variaciones\"", "\"acciones\":[{\"tipo\":\"DERIVAR_HUMANO\"}],\"variaciones\"");
        JsonNode d = leer(crear(Uuid7.nuevo().toString(), derivar).andExpect(status().isCreated()));
        assertThat(d.path("acciones").get(0).path("tipo").asString()).isEqualTo("DERIVAR_HUMANO");
        mvc.perform(post(BASE + "/reglas/" + d.path("id").asString() + "/activar")).andExpect(status().isOk());
        assertThat(leer(catalogo(0)).path("reglas").toString()).contains("DERIVAR_HUMANO");
    }
}
