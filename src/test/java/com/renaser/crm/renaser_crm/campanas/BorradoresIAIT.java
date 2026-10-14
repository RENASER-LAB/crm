package com.renaser.crm.renaser_crm.campanas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Los borradores de la IA (specs/011, historia 4, T047) con el generador de landings y el redactor del flyer de
 * prueba: preparan a la vez, avisan en palabras y no publican nada solos.
 */
class BorradoresIAIT extends PruebaDeAltas {

    private UUID borrador(Object campanaId, Object varianteId, String estado, int intentos) {
        UUID id = Uuid7.nuevo();
        jdbc.sql("insert into crm.borrador_ia (id, campana_id, variante_id, tipo, estado, motivo, intentos, en_marcha,"
                        + " creado_en, actualizado_en) values (:id, :c, :v, 'LANDING', :e, :m, :i, :marcha, :t, :t)")
                .param("id", id).param("c", UUID.fromString(campanaId.toString()))
                .param("v", UUID.fromString(varianteId.toString())).param("e", estado)
                .param("m", "FALLIDO".equals(estado) ? "El diseñador de landings no está encendido." : null)
                .param("i", intentos)
                .param("marcha", "EN_COLA".equals(estado) || "PREPARANDO".equals(estado)
                        ? campanaId + ":" + varianteId + ":LANDING" : null)
                .param("t", java.sql.Timestamp.from(reloj.instant())).update();
        return id;
    }

    private org.springframework.test.web.servlet.ResultActions reintentar(Object campanaId, UUID borradorId)
            throws Exception {
        return mvc.perform(post("/api/admin/campanas/" + campanaId + "/borradores/" + borradorId + "/reintentar"));
    }

    @Test
    @DisplayName("al crear con IA, landing y flyer quedan listos para revisar; nada queda aprobado ni publicado")
    void preparaLandingYFlyer() throws Exception {
        JsonNode alta = altaSimple("Amor propio", enDias(10), "", true);
        String campana = alta.get("campanaId").asString();

        JsonNode lista = preparacion(campana);
        JsonNode landing = pieza(lista, "landing:" + alta.get("varianteId").asString());
        assertThat(landing.get("borrador").get("estado").asString()).isEqualTo("LISTO");
        assertThat(landing.get("borrador").get("etapa").asString()).isEqualTo("Lista para revisar");
        assertThat(landing.get("estado").asString()).isEqualTo("PENDIENTE");
        JsonNode flyer = pieza(lista, "flyer");
        assertThat(flyer.get("borrador").get("estado").asString()).isEqualTo("LISTO");
        // El flyer deja en uso una de sus versiones; la persona la revisa o elige otra antes de publicar.
        assertThat(flyer.get("motivo").asString()).contains("elige otra");
        assertThat(lista.get("lista").asBoolean()).isFalse();
        assertThat(jdbc.sql("select count(*) from crm.auditoria where accion = 'BORRADOR_IA_LANZADO'").query(Long.class)
                .single()).isEqualTo(2L);
    }

    @Test
    @DisplayName("uno fallido se reintenta y queda listo; en marcha o agotado, 409 con su código")
    void reintentar() throws Exception {
        JsonNode alta = altaSimple("Familia en paz", enDias(12), "", false);
        String campana = alta.get("campanaId").asString();
        String variante = alta.get("varianteId").asString();

        UUID fallido = borrador(campana, variante, "FALLIDO", 0);
        JsonNode falla = pieza(preparacion(campana), "landing:" + variante);
        assertThat(falla.get("estado").asString()).isEqualTo("FALLIDO");
        assertThat(falla.get("accion").asString()).isEqualTo("REINTENTAR");
        assertThat(falla.get("motivo").asString()).contains("no está encendido");

        JsonNode r = json(reintentar(campana, fallido).andExpect(status().isAccepted()));
        assertThat(r.get("estado").asString()).isEqualTo("LISTO");
        assertThat(leer("/api/admin/variantes/" + variante).get("versionVigente").asInt()).isEqualTo(1);

        assertThat(json(reintentar(campana, fallido).andExpect(status().isConflict())).get("codigo").asString())
                .isEqualTo("en_curso");
        UUID agotado = borrador(campana, variante, "FALLIDO", 3);
        assertThat(json(reintentar(campana, agotado).andExpect(status().isConflict())).get("codigo").asString())
                .isEqualTo("sin_reintentos");
        reintentar(campana, UUID.randomUUID()).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("sin «Preparar con IA» no se genera nada")
    void sinIa() throws Exception {
        JsonNode alta = altaSimple("Sin ayuda", enDias(13), "", false);
        assertThat(jdbc.sql("select count(*) from crm.borrador_ia").query(Long.class).single()).isZero();
        assertThat(sinValor(pieza(preparacion(alta.get("campanaId").asString()), "flyer"), "borrador")).isTrue();
    }
}
