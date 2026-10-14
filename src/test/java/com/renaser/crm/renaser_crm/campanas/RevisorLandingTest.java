package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.Hallazgo;
import com.renaser.crm.renaser_crm.campanas.dominio.HallazgoRepository;
import com.renaser.crm.renaser_crm.campanas.revision.HallazgoPropuesto;
import com.renaser.crm.renaser_crm.campanas.revision.RevisorIa;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;

/** US2: la revisión que bloquea, contra la API y con la IA bajo control del test. */
class RevisorLandingTest extends PruebaDeCampanas {

    @MockitoBean RevisorIa ia;
    @Autowired HallazgoRepository hallazgos;

    @BeforeEach
    void iaCaida() {
        when(ia.revisar(any(), any(), any())).thenReturn(RevisorIa.Resultado.noDisponible("agente caído"));
    }

    private UUID varianteCon(String html, Integer diaCampana) throws Exception {
        Evento week = semana == null || !eventos.existsById(semana.getId()) ? crearSemana("renaser-week") : semana;
        UUID dia = diaCampana == null ? null : dia(diaCampana).getId();
        UUID variante = crearVariante(crearCampana(week.getId(), "Campaña " + UUID.randomUUID(), dia), "A");
        subir(variante, "landing.html", html).andExpect(status().isCreated());
        return variante;
    }

    private JsonNode detalle(UUID variante) throws Exception {
        return leer("/api/admin/variantes/" + variante);
    }

    private static List<String> tipos(JsonNode detalle) {
        return detalle.get("revision").get("hallazgos").findValues("tipo").stream().map(JsonNode::asString).toList();
    }

    @Test
    @DisplayName("«Jueves 18» cuando el 18 es viernes bloquea la aprobacion y sugiere «Viernes 18»")
    void bloqueo() throws Exception {
        UUID variante = varianteCon(landing("Nos vemos el Jueves 18", "Viernes 18"), null);

        JsonNode d = detalle(variante);
        assertThat(d.get("etiqueta").asString()).isEqualTo("Con hallazgos");
        JsonNode h = d.get("revision").get("hallazgos").get(0);
        assertThat(h.get("tipo").asString()).isEqualTo("DIA_SEMANA_INCORRECTO");
        assertThat(h.get("fragmento").asString()).isEqualTo("Jueves 18");
        assertThat(h.get("sugerencia").asString()).isEqualTo("Viernes 18");

        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos[0]").value("HALLAZGOS_ABIERTOS"));
    }

    @Test
    @DisplayName("«Arreglar»: cambia el texto en el HTML, sube la v2, se revisa sola y queda en la auditoria")
    void arreglar() throws Exception {
        UUID variante = varianteCon(landing("Nos vemos el Jueves 18", "Viernes 18"), null);
        JsonNode h = detalle(variante).get("revision").get("hallazgos").get(0);
        assertThat(h.get("arreglable").asBoolean()).isTrue();
        assertThat(h.get("propuestas").get(0).get("texto").asString()).isEqualTo("Viernes 18");

        postJson("/api/admin/variantes/" + variante + "/arreglos",
                "{\"cambios\":[{\"hallazgoId\":\"" + h.get("id").asString() + "\",\"por\":\"Viernes 18\"}]}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resultado.version").value(2))
                .andExpect(jsonPath("$.resultado.aplicados.length()").value(1));

        JsonNode d = detalle(variante);
        assertThat(d.get("versionVigente").asInt()).isEqualTo(2);
        assertThat(tipos(d)).doesNotContain("DIA_SEMANA_INCORRECTO");
        assertThat(jdbc.sql("select motivo from crm.auditoria where accion = 'VARIANTE_ARREGLADA'")
                .query(String.class).single()).isEqualTo("v1 → v2");
    }

    @Test
    @DisplayName("un formulario sin conectar no se descarta ni se «arregla»: se corrige el HTML")
    void formularioNoSeDescarta() throws Exception {
        UUID variante = varianteCon("<html><body><h1>Nos vemos el Viernes 18</h1></body></html>", null);
        JsonNode h = detalle(variante).get("revision").get("hallazgos").findParents("tipo").stream()
                .filter(x -> x.get("tipo").asString().equals("FORMULARIO_INCOMPLETO")).findFirst().orElseThrow();
        assertThat(h.get("arreglable").asBoolean()).isFalse();

        postJson("/api/admin/hallazgos/" + h.get("id").asString() + "/descartar",
                "{\"motivo\":\"Lo conectamos en Systeme\"}").andExpect(status().isConflict());
        postJson("/api/admin/variantes/" + variante + "/arreglos",
                "{\"cambios\":[{\"hallazgoId\":\"" + h.get("id").asString() + "\",\"por\":\"x\"}]}")
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("descartar exige motivo de 5 a 500 caracteres y queda en la auditoria con quien y por que")
    void descarte() throws Exception {
        UUID variante = varianteCon(landing("Nos vemos el Jueves 18", "Viernes 18"), null);
        String id = detalle(variante).get("revision").get("hallazgos").get(0).get("id").asString();
        String url = "/api/admin/hallazgos/" + id + "/descartar";

        postJson(url, "{}").andExpect(status().isBadRequest());
        postJson(url, "{\"motivo\":\"no\"}").andExpect(status().isBadRequest());
        postJson(url, "{\"motivo\":\"Es el jueves de la semana anterior, a propósito\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("DESCARTADO"));
        postJson(url, "{\"motivo\":\"otra vez lo mismo\"}").andExpect(status().isConflict());

        assertThat(jdbc.sql("select actor, motivo from crm.auditoria where accion = 'HALLAZGO_DESCARTADO'")
                .query((rs, n) -> rs.getString(1) + "|" + rs.getString(2)).list())
                .containsExactly("consola|Es el jueves de la semana anterior, a propósito");
        assertThat(detalle(variante).get("etiqueta").asString()).isNotEqualTo("Con hallazgos");
    }

    @Test
    @DisplayName("con la IA caida la revision queda NO_DISPONIBLE, solo con lo determinista")
    void iaCaidaNoDisponible() throws Exception {
        UUID variante = varianteCon(landing("Riqueza — Miércoles 16", "Miércoles 16"), null);

        JsonNode revision = detalle(variante).get("revision");
        assertThat(revision.get("estado").asString()).isEqualTo("NO_DISPONIBLE");
        assertThat(revision.get("motor").asString()).isEqualTo("DETERMINISTA");
        assertThat(revision.get("error").asString()).isEqualTo("agente caído");
    }

    @Test
    @DisplayName("si el evento cambia despues de revisar, la revision aparece DESACTUALIZADA hasta relanzarla")
    void desactualizada() throws Exception {
        UUID variante = varianteCon(landing("Riqueza — Miércoles 16", "Miércoles 16"), null);

        DiaEvento d16 = dia(16);
        d16.ajustarHorario(LocalTime.of(18, 0), LocalTime.of(21, 0));
        dias.save(d16);

        JsonNode d = detalle(variante);
        assertThat(d.get("revision").get("estado").asString()).isEqualTo("DESACTUALIZADA");
        assertThat(d.get("etiqueta").asString()).isEqualTo("Revisión desactualizada");
        postJson("/api/admin/variantes/" + variante + "/aprobar", "{\"confirmoRevisionManual\":true}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.motivos").value(org.hamcrest.Matchers.hasItem("REVISION_DESACTUALIZADA")));

        mvc.perform(post("/api/admin/variantes/" + variante + "/revisiones")).andExpect(status().isAccepted());
        assertThat(detalle(variante).get("revision").get("estado").asString()).isEqualTo("NO_DISPONIBLE");
    }

    @Test
    @DisplayName("de la IA solo entra lo que cita un fragmento real; lo inventado se queda fuera")
    void iaInventa() throws Exception {
        when(ia.revisar(any(), any(), any())).thenReturn(new RevisorIa.Resultado(true, List.of(
                new HallazgoPropuesto(Hallazgo.Tipo.HORA_DISTINTA, Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA,
                        "a las 6 p. m.", "El evento empieza a las 19:00", "a las 7 p. m."),
                new HallazgoPropuesto(Hallazgo.Tipo.SEDE_DISTINTA, Hallazgo.Severidad.BLOQUEANTE, Hallazgo.Origen.IA,
                        "Hotel Libertador Cusco", "La sede es Arequipa", "Arequipa")),
                List.of(), null));

        UUID variante = varianteCon(landing("Miércoles 16 a las 6 p. m.", "Miércoles 16"), null);

        JsonNode revision = detalle(variante).get("revision");
        assertThat(revision.get("estado").asString()).isEqualTo("CON_HALLAZGOS");
        assertThat(revision.get("motor").asString()).isEqualTo("DETERMINISTA+IA");
        assertThat(revision.get("hallazgos").findValues("fragmento").stream().map(JsonNode::asString))
                .containsExactly("a las 6 p. m.");
    }

    @Test
    @DisplayName("v8-hero en la campaña del 16: aviso OFRECE_OTROS_DIAS que no bloquea y mapeo propuesto al 100 %")
    void avisoNoBloquea() throws Exception {
        UUID variante = varianteCon(Fixtures.landing("v8-hero.html"), 16);

        JsonNode d = detalle(variante);
        assertThat(tipos(d)).containsExactly("OFRECE_OTROS_DIAS");
        assertThat(d.get("etiqueta").asString()).isEqualTo("Faltan las fechas del formulario");
        assertThat(d.get("mapeo")).hasSize(4);
        assertThat(d.get("mapeo").get(0).get("diaEventoId").asString()).isEqualTo(dia(16).getId().toString());
        assertThat(d.get("mapeo").get(3).get("diaEventoId").asString()).isEqualTo(dia(19).getId().toString());
        assertThat(d.get("mapeo").findValues("confianza")).allMatch(c -> c.asDouble() == 1.0);
        assertThat(d.get("mapeo").findValues("confirmado")).noneMatch(JsonNode::asBoolean);
    }

    @Test
    @DisplayName("una version nueva se revisa desde cero y lo abierto de la anterior queda RESUELTO")
    void versionNuevaResuelve() throws Exception {
        UUID variante = varianteCon(landing("Nos vemos el Jueves 18", "Viernes 18"), null);
        UUID anterior = UUID.fromString(detalle(variante).get("revision").get("hallazgos").get(0).get("id").asString());

        subir(variante, "v2.html", landing("Nos vemos el Viernes 18", "Viernes 18")).andExpect(status().isCreated());

        assertThat(hallazgos.findById(anterior).orElseThrow().getEstado()).isEqualTo(Hallazgo.Estado.RESUELTO);
        assertThat(tipos(detalle(variante))).isEmpty();
    }
}
