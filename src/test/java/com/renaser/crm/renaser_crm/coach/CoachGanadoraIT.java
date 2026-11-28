package com.renaser.crm.renaser_crm.coach;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.PruebaDeIntegracion;
import com.renaser.crm.renaser_crm.attendee.Evento;
import com.renaser.crm.renaser_crm.campanas.dominio.CodigosCampana;
import com.renaser.crm.renaser_crm.recorridos.LimpiaRecorridos;
import com.renaser.crm.renaser_crm.recorridos.PlantillasRecorrido;
import com.renaser.crm.renaser_crm.recorridos.RecorridosCampana;
import com.renaser.crm.renaser_crm.shared.Sha256;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Spec 043, C-06 (FR-21, FR-25) para «VARIANTE_GANADORA»: adoptar la ganadora de un A/B deja una sola redacción y publica una versión nueva de la
 * conversación; revertir vuelve a la anterior (las dos redacciones). Un experimento sin ganadora no se puede adoptar.
 */
class CoachGanadoraIT extends PruebaDeIntegracion {

    static final UUID MARCA = UUID.fromString("0192a000-0000-7000-8000-000000000001");
    @Autowired RecorridosCampana recorridos;
    @Autowired CodigosCampana codigos;
    @Autowired ObjectMapper json;

    @AfterEach
    void limpiar() {
        LimpiaRecorridos.todo(jdbc);
    }

    UUID campanaPublicada() {
        return campanaPublicada(false);
    }

    /** {@code legado}: el A/B está en el seguimiento si no responde (spec 036) y no en un flujo; el bot lo reporta como flujo «seguimiento». */
    UUID campanaPublicada(boolean legado) {
        Evento evento = crearEvento("coach-ab", 0, 3);
        crearDia(evento, LocalDate.now(zona).plusDays(10), LocalTime.of(9, 0), LocalTime.of(18, 0));
        UUID campana = Uuid7.nuevo();
        Timestamp t = Timestamp.from(reloj.instant());
        jdbc.sql("insert into crm.campana (id, evento_id, nombre, codigo, estado, creado_por, creado_en, actualizado_en) values (?, ?, 'AB', ?, 'ACTIVA', 'test', ?, ?)")
                .params(campana, evento.getId(), codigos.nuevo(), t, t).update();
        var vista = recorridos.crearDesdePlantilla(campana, PlantillasRecorrido.Tipo.GRATUITO, "k-" + UUID.randomUUID());
        ObjectNode definicion = (ObjectNode) vista.borrador().deepCopy();
        String variantes = "[\"Hola {nombre}, ¿sigues interesado?\",\"{nombre}, ¿te guardo tu cupo?\"]";
        if (legado) {
            definicion.set("seguimiento", json.readTree("{\"activo\":false,\"pasos\":[{\"tras_minutos\":60,\"tipo\":\"TEXTO\",\"ab\":true,\"variantes\":" + variantes + "}]}"));
        } else {
            definicion.set("flujos", json.readTree("[{\"id\":\"seguimiento\",\"nombre\":\"Seguimiento\",\"activo\":false,\"disparador\":{\"tipo\":\"FRASE_ENTRADA\"},"
                    + "\"pasos\":[{\"tipo\":\"ENVIAR_TEXTO\",\"ab\":true,\"variantes\":" + variantes + "}]}]"));
        }
        recorridos.guardarBorrador(campana, definicion, vista.borradorRevision(), "k-" + UUID.randomUUID());
        recorridos.publicar(campana, "base", "k-" + UUID.randomUUID());
        return campana;
    }

    UUID experimento(UUID campana, Integer ganadora) {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.experimento (id, marca_id, campana_id, clave, flujo, paso, variante_a, variante_b, estado, ganadora, creado_en)"
                + " values (?, ?, ?, ?, 'seguimiento', '0', 'Hola {nombre}, ¿sigues interesado?', '{nombre}, ¿te guardo tu cupo?', ?, ?, ?)")
                .params(id, MARCA, campana, "exp-" + id, ganadora == null ? "EN_CURSO" : "GANADORA", ganadora, Timestamp.from(Instant.now())).update();
        return id;
    }

    UUID cambio(UUID experimento, int base) {
        UUID informe = UUID.randomUUID();
        Timestamp t = Timestamp.from(Instant.now());
        jdbc.sql("insert into crm.coach_informe (id, marca_id, desde, hasta, estado, contexto, huella, creado_en, actualizado_en)"
                + " values (?, ?, '2026-11-16', '2026-11-22', 'LISTO', '{}', ?, ?, ?)").params(informe, MARCA, Sha256.sha256("g" + informe), t, t).update();
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into crm.coach_cambio (id, informe_id, orden, tipo, objetivo, titulo, antes, despues, dato_cifra, dato_valor, resultado_esperado,"
                + " validacion, regla, estado, version_base) values (?, ?, 1, 'VARIANTE_GANADORA', ?, 'Adoptar', 'A y B', 'ganadora', 'leads', 5, 'Mejor',"
                + " 'AUTOMATICO', 'OK', 'PENDIENTE', ?)").params(id, informe, experimento.toString(), base).update();
        return id;
    }

    JsonNode accion(UUID cambio, String accion, int estado) throws Exception {
        return json.readTree(mvc.perform(post("/api/admin/coach/cambios/" + cambio + "/" + accion)).andExpect(status().is(estado)).andReturn().getResponse()
                .getContentAsString());
    }

    @Test
    @DisplayName("aprobar deja una sola redacción (la ganadora) en una versión nueva; revertir vuelve a la anterior con las dos redacciones")
    void adoptaYRevierte() throws Exception {
        UUID campana = campanaPublicada();
        int vigente = recorridos.ver(campana).versionVigente();
        UUID c = cambio(experimento(campana, 1), vigente);

        accion(c, "aprobar", 200);
        var tras = recorridos.ver(campana);
        assertThat(tras.versionVigente()).isEqualTo(vigente + 1);
        JsonNode paso = tras.versiones().stream().filter(v -> v.vigente()).findFirst().orElseThrow().definicion().path("flujos").get(0).path("pasos").get(0);
        assertThat(paso.path("variantes")).hasSize(1);
        assertThat(paso.path("variantes").get(0).asString()).isEqualTo("{nombre}, ¿te guardo tu cupo?");
        assertThat(paso.has("ab")).isFalse();

        accion(c, "revertir", 200);
        var vuelta = recorridos.ver(campana);
        assertThat(vuelta.versionVigente()).isEqualTo(vigente);
        JsonNode antes = vuelta.versiones().stream().filter(v -> v.vigente()).findFirst().orElseThrow().definicion().path("flujos").get(0).path("pasos").get(0);
        assertThat(antes.path("variantes")).hasSize(2);
        assertThat(vuelta.borrador().path("flujos").get(0).path("pasos").get(0).path("variantes")).hasSize(2);
        accion(c, "revertir", 200);
        assertThat(recorridos.ver(campana).versionVigente()).isEqualTo(vigente);
    }

    @Test
    @DisplayName("el A/B del seguimiento si no responde (flujo «seguimiento» del bot) también se adopta y se revierte")
    void adoptaLaDelSeguimientoLegado() throws Exception {
        UUID campana = campanaPublicada(true);
        int vigente = recorridos.ver(campana).versionVigente();
        UUID c = cambio(experimento(campana, 0), vigente);
        accion(c, "aprobar", 200);
        JsonNode paso = recorridos.ver(campana).versiones().stream().filter(v -> v.vigente()).findFirst().orElseThrow().definicion().path("seguimiento").path("pasos").get(0);
        assertThat(paso.path("variantes")).hasSize(1);
        assertThat(paso.has("ab")).isFalse();
        accion(c, "revertir", 200);
        assertThat(recorridos.ver(campana).versionVigente()).isEqualTo(vigente);
    }

    @Test
    @DisplayName("un experimento sin ganadora no se adopta (409 sin_ganadora) y la conversación cambiada da 409 version_desactualizada")
    void sinGanadoraYVersionVencida() throws Exception {
        UUID campana = campanaPublicada();
        int vigente = recorridos.ver(campana).versionVigente();
        assertThat(accion(cambio(experimento(campana, null), vigente), "aprobar", 409).path("code").asString()).isEqualTo("sin_ganadora");
        assertThat(accion(cambio(experimento(campana, 0), vigente + 5), "aprobar", 409).path("code").asString()).isEqualTo("version_desactualizada");
        assertThat(recorridos.ver(campana).versionVigente()).isEqualTo(vigente);
    }
}
