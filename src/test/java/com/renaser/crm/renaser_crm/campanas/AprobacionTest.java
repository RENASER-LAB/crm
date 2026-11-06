package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.Evento;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** US3: mapeo, aprobación (con el agente en modo fake: NO_DISPONIBLE) y HTML final. */
class AprobacionTest extends PruebaDeCampanas {

    private static final String V16 = "Riqueza — Miércoles 16";
    private static final String V19 = "Poder — Sábado 19";

    private String aprobar(UUID variante, boolean confirmo) {
        return "/api/admin/variantes/" + variante + "/aprobar";
    }

    private void confirmarMapeo(UUID variante) throws Exception {
        putJson("/api/admin/variantes/" + variante + "/mapeo", "{\"opciones\":["
                + "{\"etiqueta\":\"" + V16 + "\",\"diaEventoId\":\"" + dia(16).getId() + "\"},"
                + "{\"etiqueta\":\"" + V19 + "\",\"diaEventoId\":\"" + dia(19).getId() + "\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].confirmado").value(true));
    }

    private UUID varianteRevisada() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "Riqueza · Mié 16", dia(16).getId());
        // La campaña es del 16, el 18 y el 19: su landing solo ofrece esas fechas (FR-012).
        for (int d : new int[] {18, 19}) {
            jdbc.sql("insert into crm.campana_dia (campana_id, dia_evento_id) values (:c, :d)")
                    .param("c", campana).param("d", dia(d).getId()).update();
        }
        UUID variante = crearVariante(campana, "Hero negro");
        subir(variante, "hero.html", landing("RENASER WEEK · Miércoles 16", V16, V19)).andExpect(status().isCreated());
        return variante;
    }

    private byte[] descargar(UUID variante) throws Exception {
        return mvc.perform(get("/api/admin/variantes/" + variante + "/html-final"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
    }

    @Test
    @DisplayName("sin version, archivada, mapeo incompleto y sin confirmacion manual: cada motivo sale en el 409")
    void motivos() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID campana = crearCampana(week.getId(), "Vacía", null);
        UUID vacia = crearVariante(campana, "A");
        postJson(aprobar(vacia, false), "{}").andExpect(status().isConflict())
                .andExpect(header().string("Content-Type", "application/problem+json"))
                .andExpect(jsonPath("$.motivos[0]").value("SIN_VERSION"));

        UUID variante = crearVariante(crearCampana(week.getId(), "Riqueza", dia(16).getId()), "B");
        subir(variante, "b.html", landing("Miércoles 16", V16, V19)).andExpect(status().isCreated());
        postJson(aprobar(variante, false), "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos", containsInAnyOrder("MAPEO_INCOMPLETO", "FALTA_CONFIRMACION_MANUAL")));

        jdbc.sql("update crm.campana_revision set estado = 'EN_CURSO'").update();
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos", hasItem("REVISION_EN_CURSO")));

        mvc.perform(post("/api/admin/variantes/" + variante + "/archivar")).andExpect(status().isOk());
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("ARCHIVADA"));
    }

    @Test
    @DisplayName("el mapeo rechaza con 422 un dia de otro evento o una opcion que no esta en el HTML")
    void mapeoInvalido() throws Exception {
        UUID variante = varianteRevisada();
        Evento otro = crearEvento("otro", 0, 3);
        UUID ajeno = crearDiaFuturo(otro).getId();

        putJson("/api/admin/variantes/" + variante + "/mapeo",
                "{\"opciones\":[{\"etiqueta\":\"" + V16 + "\",\"diaEventoId\":\"" + ajeno + "\"}]}")
                .andExpect(status().is(422));
        putJson("/api/admin/variantes/" + variante + "/mapeo",
                "{\"opciones\":[{\"etiqueta\":\"Domingo 20\",\"diaEventoId\":\"" + dia(16).getId() + "\"}]}")
                .andExpect(status().is(422));
        // FR-012 (specs/011): un día del evento que no es de la campaña tampoco; y la consola solo ofrece los suyos.
        putJson("/api/admin/variantes/" + variante + "/mapeo",
                "{\"opciones\":[{\"etiqueta\":\"" + V16 + "\",\"diaEventoId\":\"" + dia(17).getId() + "\"}]}")
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("no es de esta campaña")));
        assertThat(leer("/api/admin/variantes/" + variante).get("diasEvento").findValues("id"))
                .extracting(JsonNode::asString)
                .containsExactlyInAnyOrder(dia(16).getId().toString(), dia(18).getId().toString(),
                        dia(19).getId().toString());
    }

    @Test
    @DisplayName("con el agente caido, aprobar exige «revisé las fechas a mano» y queda auditado como sin IA")
    void aprobarSinIa() throws Exception {
        UUID variante = varianteRevisada();
        confirmarMapeo(variante);
        assertThat(leer("/api/admin/variantes/" + variante).get("etiqueta").asString()).isEqualTo("Lista para aprobar");

        postJson(aprobar(variante, false), "{\"confirmoRevisionManual\":false}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("FALTA_CONFIRMACION_MANUAL"));

        JsonNode aprobada = json(postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isOk()));
        assertThat(aprobada.get("version").asInt()).isEqualTo(1);
        assertThat(aprobada.get("endpointRegistro").asString()).isEqualTo("https://crm.prueba/api/intake");
        assertThat(aprobada.get("descarga").asString()).isEqualTo("/api/admin/variantes/" + variante + "/html-final");
        assertThat(aprobada.get("corsRecordatorio").asString()).contains("habilite el sitio");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'VARIANTE_APROBADA_SIN_IA'")
                .query(Long.class).single()).isEqualTo(1);
        assertThat(leer("/api/admin/variantes/" + variante).get("etiqueta").asString()).isEqualTo("Aprobada v1");
    }

    @Test
    @DisplayName("dos descargas del HTML final son iguales byte a byte y llevan codigo, version y sesiones del CRM")
    void descargaReproducible() throws Exception {
        UUID variante = varianteRevisada();
        confirmarMapeo(variante);
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());
        String codigo = leer("/api/admin/variantes/" + variante).get("codigo").asString();

        mvc.perform(get("/api/admin/variantes/" + variante + "/html-final"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"riqueza-mie-16-hero-negro-v1.html\""));
        byte[] a = descargar(variante);
        byte[] b = descargar(variante);

        assertThat(a).isEqualTo(b);
        String html = new String(a, StandardCharsets.UTF_8);
        assertThat(html).contains("\"campana\":{\"codigo\":\"" + codigo + "\",\"version\":1},\"modo\":\"final\"")
                .contains("\"" + V19 + "\":{\"fecha\":\"2026-09-19\",\"eventoSlug\":\"renaser-week\"}")
                .contains("\"apiBase\":\"https://crm.prueba\"");
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'VARIANTE_HTML_DESCARGADO'")
                .query(Long.class).single()).isEqualTo(3);
    }

    @Test
    @DisplayName("con formato=fragmento la página final sale lista para Systeme.io: sin doctype, html, head ni body")
    void descargaParaPegar() throws Exception {
        UUID variante = varianteRevisada();
        confirmarMapeo(variante);
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());

        String completo = new String(descargar(variante), StandardCharsets.UTF_8);
        String fragmento = mvc.perform(get("/api/admin/variantes/" + variante + "/html-final?formato=fragmento"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"riqueza-mie-16-hero-negro-v1.html\""))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(completo).containsIgnoringCase("<html").containsIgnoringCase("<body");
        assertThat(fragmento.toLowerCase(java.util.Locale.ROOT))
                .doesNotContain("<!doctype").doesNotContain("<html").doesNotContain("<head")
                .doesNotContain("<body").doesNotContain("</body>").doesNotContain("</html>");
        assertThat(fragmento).contains("RenaserRegistro.iniciarRegistro(").contains("\"modo\":\"final\"");
        mvc.perform(get("/api/admin/variantes/" + variante + "/html-final?formato=otro"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    @DisplayName("una v2 subida sin aprobar no cambia la descarga: sigue siendo la v1 aprobada")
    void vigenteSinAprobar() throws Exception {
        UUID variante = varianteRevisada();
        confirmarMapeo(variante);
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());
        byte[] antes = descargar(variante);

        subir(variante, "hero-v2.html", landing("RENASER WEEK · Miércoles 16 · ¡últimos cupos!", V16, V19))
                .andExpect(status().isCreated());

        JsonNode d = leer("/api/admin/variantes/" + variante);
        assertThat(d.get("etiqueta").asString()).isEqualTo("Aprobada v1 · v2 sin aprobar");
        assertThat(d.get("mapeo").findValues("confirmado")).allMatch(JsonNode::asBoolean);
        assertThat(descargar(variante)).isEqualTo(antes);
    }

    @Test
    @DisplayName("reconfirmar el mapeo para una v2 sin aprobar no cambia el HTML final de la v1 aprobada")
    void mapeoAprobadoCongelado() throws Exception {
        UUID variante = varianteRevisada();
        confirmarMapeo(variante);
        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());
        byte[] antes = descargar(variante);

        subir(variante, "hero-v2.html", landing("RENASER WEEK · Miércoles 16 · v2", V16, V19))
                .andExpect(status().isCreated());
        putJson("/api/admin/variantes/" + variante + "/mapeo", "{\"opciones\":["
                + "{\"etiqueta\":\"" + V16 + "\",\"diaEventoId\":\"" + dia(16).getId() + "\"},"
                + "{\"etiqueta\":\"" + V19 + "\",\"diaEventoId\":\"" + dia(18).getId() + "\"}]}")
                .andExpect(status().isOk());

        assertThat(descargar(variante)).isEqualTo(antes);
    }

    @Test
    @DisplayName("sin version aprobada no hay HTML final (409); sin selector, el registro va al dia de la campaña")
    void sinSelector() throws Exception {
        Evento week = crearSemana("renaser-week");
        UUID variante = crearVariante(crearCampana(week.getId(), "Riqueza", dia(16).getId()), "Sin selector");
        subir(variante, "a.html", landing("Solo el Miércoles 16")).andExpect(status().isCreated());
        mvc.perform(get("/api/admin/variantes/" + variante + "/html-final")).andExpect(status().isConflict());

        postJson(aprobar(variante, true), "{\"confirmoRevisionManual\":true}").andExpect(status().isOk());

        assertThat(new String(descargar(variante), StandardCharsets.UTF_8))
                .contains("\"sesiones\":{\"2026-09-16\":{\"fecha\":\"2026-09-16\",\"eventoSlug\":\"renaser-week\"}}");
    }
}
