package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.JsonNode;

/**
 * Landings por pasos (specs/Done/033-landings-por-pasos) de punta a punta contra la API: los seis pasos en orden, el
 * freno al aprobar sin medición o con un dominio que no inscribe, y «Publicada» solo con las tres comprobaciones.
 */
@TestPropertySource(properties = {
        "renaser.campanas.pasos-obligatorios=true",
        "renaser.cors.origenes=https://renaser.systeme.io"})
class PasosLandingIT extends PruebaDeCampanas {

    private static final String V16 = "Riqueza — Miércoles 16";
    private static final String PIXEL = "778440021931735";
    private static final String SYSTEME = "https://renaser.systeme.io/arequipa-ig";

    private UUID campana;

    private UUID varianteNueva() throws Exception {
        if (campana == null) {
            crearSemana("renaser-week");
            campana = crearCampana(semana.getId(), "Riqueza · Mié 16", dia(16).getId());
        }
        return crearVariante(campana, "Landing " + UUID.randomUUID().toString().substring(0, 6));
    }

    private JsonNode pasos(UUID variante) throws Exception {
        return leer("/api/admin/variantes/" + variante + "/pasos");
    }

    private List<String> estados(JsonNode p) {
        return p.get("pasos").findValues("estado").stream().map(JsonNode::asString).toList();
    }

    private void mapear(UUID variante) throws Exception {
        putJson("/api/admin/variantes/" + variante + "/mapeo", "{\"opciones\":[{\"etiqueta\":\"" + V16
                + "\",\"diaEventoId\":\"" + dia(16).getId() + "\"}]}").andExpect(status().isOk());
    }

    private ResultActions aprobar(UUID variante) throws Exception {
        return postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}");
    }

    private void medir(UUID variante) throws Exception {
        putJson("/api/admin/variantes/" + variante + "/medicion", "{\"pixelId\":\"" + PIXEL + "\",\"prefijo\":\"Pasos\","
                + "\"etapas\":[{\"nombre\":\"Entró\",\"disparador\":\"entro\"},"
                + "{\"nombre\":\"Se registró\",\"disparador\":\"registro\"}]}").andExpect(status().isOk());
    }

    private ResultActions direccion(UUID variante, String direccion) throws Exception {
        return putJson("/api/admin/variantes/" + variante + "/direccion",
                direccion == null ? "{\"direccion\":null}" : "{\"direccion\":\"" + direccion + "\"}");
    }

    private ResultActions entro(String codigo, String visita, String dominio, boolean prueba) throws Exception {
        String cuerpo = "{\"v\":1,\"visita\":\"" + visita + "\",\"evento\":\"Etapa_Pasos_Entro\",\"nombre\":\"Entró\","
                + "\"orden\":1,\"disparador\":\"entro\",\"pagina\":{\"dominio\":\"" + dominio + "\",\"ruta\":\"/arequipa-ig\","
                + "\"pixeles\":[\"" + PIXEL + "\"]}" + (prueba ? ",\"prueba\":true" : "") + "}";
        return mvc.perform(post("/l/" + codigo + "/etapas").contentType("text/plain;charset=UTF-8").content(cuerpo));
    }

    private ResultActions inscribir(String codigo, String marca, String origen) throws Exception {
        var peticion = post("/api/intake").contentType(MediaType.APPLICATION_JSON).content("""
                {"eventoSlug":"renaser-week","nombre":"Prueba del equipo","telefono":"+51999111222",
                 "consentimiento":{"aceptado":true,"textoVersion":"v1",
                   "textoAceptado":"Acepto recibir mensajes por WhatsApp sobre este evento.","canalOrigen":"LANDING"},
                 "origen":{"utm_source":"landing","campana":"%s","campana_version":1}%s}"""
                .formatted(codigo, marca == null ? "" : ",\"prueba\":\"" + marca + "\""));
        return mvc.perform(origen == null ? peticion : peticion.header("Origin", origen));
    }

    private String marcaDe(String url) {
        return url.substring(url.indexOf("renaser_prueba=") + "renaser_prueba=".length());
    }

    private long asistentes() {
        return jdbc.sql("select count(*) from crm.asistente").query(Long.class).single();
    }

    /** Hasta el paso 5 aprobado, con la dirección de Systeme.io. Devuelve el código. */
    private String hastaAprobada(UUID variante) throws Exception {
        subir(variante, "landing.html", landing("RENASER WEEK · Miércoles 16", V16)).andExpect(status().isCreated());
        mapear(variante);
        medir(variante);
        direccion(variante, SYSTEME).andExpect(status().isOk());
        aprobar(variante).andExpect(status().isOk());
        return leer("/api/admin/variantes/" + variante).get("codigo").asString();
    }

    @Test
    @DisplayName("AC-01/02: una landing nueva está en el paso 1 y los demás esperan, en orden")
    void unaNuevaEmpiezaEnElPaso1() throws Exception {
        UUID variante = varianteNueva();
        JsonNode p = pasos(variante);
        assertThat(p.get("pasoActual").asInt()).isEqualTo(1);
        assertThat(p.get("etiqueta").asString()).isEqualTo("Paso 1 de 6");
        assertThat(estados(p)).containsExactly("ACTUAL", "BLOQUEADO", "BLOQUEADO", "BLOQUEADO", "BLOQUEADO", "BLOQUEADO");
        assertThat(p.get("pasos").get(2).get("nota").asString()).isEqualTo("Después del paso 2");

        subir(variante, "landing.html", landing("RENASER WEEK · Miércoles 16", V16)).andExpect(status().isCreated());
        p = pasos(variante);
        // Revisada (el agente falso deja NO_DISPONIBLE: se confirma a mano al aprobar): toca la medición.
        assertThat(p.get("pasoActual").asInt()).isEqualTo(3);
        assertThat(p.get("origen").asString()).isEqualTo("SUBIDA");
        assertThat(estados(p)).containsExactly("HECHO", "HECHO", "ACTUAL", "BLOQUEADO", "BLOQUEADO", "BLOQUEADO");
    }

    @Test
    @DisplayName("AC-03/04: no se aprueba sin medición ni con un dominio que no inscribe; habilitado, sí")
    void aprobarFrenaEnLosPasos3y4() throws Exception {
        UUID variante = varianteNueva();
        subir(variante, "landing.html", landing("RENASER WEEK · Miércoles 16", V16)).andExpect(status().isCreated());
        mapear(variante);
        aprobar(variante).andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos", hasItem("MEDICION_PENDIENTE")))
                .andExpect(jsonPath("$.motivos", hasItem("DIRECCION_PENDIENTE")));

        medir(variante);
        JsonNode p = json(direccion(variante, "https://otra.web.pe/landing").andExpect(status().isOk()));
        assertThat(p.get("pasoActual").asInt()).isEqualTo(4);
        assertThat(p.get("direccion").get("dominio").asString()).isEqualTo("otra.web.pe");
        assertThat(p.get("direccion").get("habilitado").asBoolean()).isFalse();
        assertThat(p.get("pasos").get(3).get("nota").asString()).contains("falta habilitarlo");
        aprobar(variante).andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos", hasItem("DOMINIO_NO_HABILITADO")));

        direccion(variante, "renaser.systeme.io sin https").andExpect(status().is(422));
        p = json(direccion(variante, SYSTEME).andExpect(status().isOk()));
        assertThat(p.get("direccion").get("habilitado").asBoolean()).isTrue();
        assertThat(p.get("pasoActual").asInt()).isEqualTo(5);

        aprobar(variante).andExpect(status().isOk());
        p = pasos(variante);
        assertThat(p.get("estado").asString()).isEqualTo("APROBADA");
        assertThat(p.get("etiqueta").asString()).isEqualTo("Aprobada · falta comprobar");
        assertThat(leer("/api/admin/variantes/" + variante).get("etiqueta").asString())
                .isEqualTo("Aprobada · falta comprobar");
    }

    @Test
    @DisplayName("AC-06/07/08/09: abre en su dominio, la prueba no crea a nadie y con Meta queda Publicada")
    void deAprobadaAPublicada() throws Exception {
        UUID variante = varianteNueva();
        String codigo = hastaAprobada(variante);

        JsonNode enlace = json(postJson("/api/admin/variantes/" + variante + "/pasos/enlace-prueba", "{}")
                .andExpect(status().isOk()));
        String url = enlace.get("url").asString();
        assertThat(url).startsWith(SYSTEME + "?renaser_prueba=");
        String marca = marcaDe(url);

        // Una visita desde otro dominio no cuenta, pero se dice.
        entro(codigo, UUID.randomUUID().toString(), "otra.web.pe", false).andExpect(status().isNoContent());
        JsonNode p = pasos(variante);
        assertThat(p.get("comprobaciones").get(0).get("ok").asBoolean()).isFalse();
        assertThat(p.get("comprobaciones").get(0).get("detalle").asString()).contains("otra.web.pe");

        // La de prueba desde su dominio marca la 1 y no entra en las cifras.
        String visita = UUID.randomUUID().toString();
        entro(codigo, visita, "renaser.systeme.io", true).andExpect(status().isNoContent());
        assertThat(jdbc.sql("select count(*) from crm.campana_etapa where visita = :v")
                .param("v", UUID.fromString(visita)).query(Long.class).single()).isZero();

        // La inscripción de prueba: 201 para la página, sin asistente ni mensajes.
        long antes = asistentes();
        inscribir(codigo, marca, "https://renaser.systeme.io").andExpect(status().isCreated())
                .andExpect(jsonPath("$.asistenteId").doesNotExist())
                .andExpect(jsonPath("$.tickets").isEmpty());
        assertThat(asistentes()).isEqualTo(antes);
        assertThat(jdbc.sql("select count(*) from crm.envio_programado").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select dominio from crm.campana_prueba_recibida").query(String.class).single())
                .isEqualTo("renaser.systeme.io");

        p = pasos(variante);
        assertThat(p.get("comprobaciones").findValues("ok")).extracting(JsonNode::asBoolean)
                .containsExactly(true, false, true);
        assertThat(p.get("estado").asString()).isEqualTo("APROBADA");

        p = json(postJson("/api/admin/variantes/" + variante + "/pasos/meta-visto", "{}").andExpect(status().isOk()));
        assertThat(p.get("estado").asString()).isEqualTo("PUBLICADA");
        assertThat(p.get("etiqueta").asString()).isEqualTo("Publicada");
        assertThat(estados(p)).containsOnly("HECHO");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'VARIANTE_PUBLICADA'")
                .query(Long.class).single()).isEqualTo(1);
        // Repetir no publica dos veces.
        postJson("/api/admin/variantes/" + variante + "/pasos/meta-visto", "{}").andExpect(status().isOk());
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'VARIANTE_PUBLICADA'")
                .query(Long.class).single()).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-10: si el CRM ya leyó «Entró» en el Pixel después de aprobar, la comprobación 2 se marca sola")
    void metaLeidoPorElCrm() throws Exception {
        UUID variante = varianteNueva();
        hastaAprobada(variante);
        jdbc.sql("insert into crm.meta_pixel_conteo (pixel_id, evento, hora, conteo, leido_en) values (:p, :e, :h, 3, :h)")
                .param("p", PIXEL).param("e", "Etapa_Pasos_Entro")
                .param("h", Timestamp.from(Instant.now().truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS)))
                .update();
        JsonNode meta = pasos(variante).get("comprobaciones").get(1);
        assertThat(meta.get("ok").asBoolean()).isTrue();
        assertThat(meta.get("detalle").asString()).isEqualTo("El CRM lo leyó en el Pixel");
    }

    @Test
    @DisplayName("AC-13: una marca vencida o de otra landing se procesa como un registro normal y queda auditada")
    void marcaVencidaNoEsPrueba() throws Exception {
        UUID variante = varianteNueva();
        String codigo = hastaAprobada(variante);
        String marca = marcaDe(json(postJson("/api/admin/variantes/" + variante + "/pasos/enlace-prueba", "{}"))
                .get("url").asString());
        jdbc.sql("update crm.campana_marca_prueba set vence_en = :t").param("t", Timestamp.from(Instant.now()
                .minus(1, ChronoUnit.MINUTES))).update();
        inscribir(codigo, marca, null);
        assertThat(jdbc.sql("select count(*) from crm.campana_prueba_recibida").query(Long.class).single()).isZero();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'VARIANTE_PRUEBA_NO_VALIDA'")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(pasos(variante).get("comprobaciones").get(2).get("ok").asBoolean()).isFalse();

        // Una marca desconocida tampoco frena nada: el registro sigue su camino de siempre.
        inscribir(codigo, "no-existe", null);
        assertThat(jdbc.sql("select count(*) from crm.campana_prueba_recibida").query(Long.class).single()).isZero();
    }

    @Test
    @DisplayName("AC-12 y archivar: una landing Publicada antes de los pasos no los muestra; archivada, tampoco")
    void publicadaAntesYArchivada() throws Exception {
        UUID variante = varianteNueva();
        hastaAprobada(variante);
        jdbc.sql("update crm.campana_paso set publicada_en = aprobada_en, publicada_por = 'antes de los pasos', "
                + "publicada_antes = true").update();
        JsonNode p = pasos(variante);
        assertThat(p.get("estado").asString()).isEqualTo("PUBLICADA");
        assertThat(p.get("publicadaAntes").asBoolean()).isTrue();
        assertThat(p.get("pasos").get(5).get("nota").asString()).isEqualTo("Publicada antes de los pasos");

        mvc.perform(post("/api/admin/variantes/" + variante + "/archivar")).andExpect(status().isOk());
        assertThat(pasos(variante).get("estado").asString()).isEqualTo("ARCHIVADA");
    }

    @Test
    @DisplayName("AC-11: una del generador usa su link; el CRM lo abre, y con la prueba y Meta queda Publicada")
    void delGenerador() throws Exception {
        UUID variante = varianteNueva();
        String medicion = "{\"pixelId\":\"" + PIXEL + "\",\"modo\":\"real\",\"prefijo\":\"Gen\",\"etapas\":["
                + "{\"nombre\":\"Entró\",\"disparador\":\"entro\",\"orden\":1,\"evento\":\"Etapa_Gen_Entro\"}]}";
        String cod = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        byte[] sitio = zip(Map.of(
                "index.html", "<!doctype html><html lang=\"es\"><head><title>Riqueza</title></head><body>"
                        + "<h1>Riqueza con Propósito</h1><p>Miércoles 16 de septiembre, 7:00 p. m.</p>"
                        + "<a href=\"/l/" + cod + "/v1/registro/\">Quiero asistir</a></body></html>",
                "registro/index.html", "<!doctype html><html lang=\"es\"><body><form>"
                        + "<label for=\"n\">Nombre completo</label><input id=\"n\" name=\"nombre\" type=\"text\">"
                        + "<label for=\"t\">WhatsApp</label><input id=\"t\" name=\"telefono\" type=\"tel\">"
                        + "<button type=\"submit\">Enviar</button></form></body></html>"));
        mvc.perform(multipart("/api/admin/variantes/" + variante + "/sitios")
                        .file(new MockMultipartFile("archivo", "sitio.zip", "application/zip", sitio))
                        .param("numero", "1").param("medicion", medicion))
                .andExpect(status().isCreated());
        JsonNode p = pasos(variante);
        assertThat(p.get("origen").asString()).isEqualTo("GENERADOR");
        // Sin dominio de landings en las pruebas, el sitio se abre en el propio CRM: el paso 4 ya está.
        assertThat(p.get("direccion").get("link").asString()).isEqualTo("https://crm.prueba/l/"
                + leer("/api/admin/variantes/" + variante).get("codigo").asString() + "/");
        assertThat(p.get("pasos").get(3).get("titulo").asString()).isEqualTo("Link");
        direccion(variante, SYSTEME).andExpect(status().isConflict());

        aprobar(variante).andExpect(status().isOk());
        p = json(postJson("/api/admin/variantes/" + variante + "/pasos/comprobar-link", "{}").andExpect(status().isOk()));
        assertThat(p.get("comprobaciones").get(0).get("ok").asBoolean()).isTrue();

        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();
        String marca = marcaDe(json(postJson("/api/admin/variantes/" + variante + "/pasos/enlace-prueba", "{}"))
                .get("url").asString());
        inscribir(codigo, marca, null).andExpect(status().isCreated());
        p = json(postJson("/api/admin/variantes/" + variante + "/pasos/meta-visto", "{}").andExpect(status().isOk()));
        assertThat(p.get("estado").asString()).isEqualTo("PUBLICADA");
    }
}
