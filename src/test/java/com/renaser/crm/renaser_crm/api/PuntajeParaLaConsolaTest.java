package com.renaser.crm.renaser_crm.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Spec 043, R24: el puntaje del bot (snake_case, criterios de 0 a 2) llega a la consola con la forma que ella lee (criterios de 10 puntos). */
class PuntajeParaLaConsolaTest {

    private final ObjectMapper json = new ObjectMapper();

    private JsonNode bot(String criterios, String vetos, String total) throws Exception {
        return json.readTree("{\"id\":\"i\",\"conversation_id\":\"c-1\",\"account_id\":\"a\",\"hasta_secuencia\":4,\"total\":" + total + ",\"evaluados\":3,"
                + "\"criterios\":" + criterios + ",\"vetos\":" + vetos + ",\"momento_clave\":\"Preguntó el precio\",\"mejoras\":[\"Ofrece el siguiente paso.\"],"
                + "\"proveedor\":\"FALSO\",\"ganadora\":false,\"calificada_en\":\"2026-11-26T10:00:00Z\"}");
    }

    @Test
    @DisplayName("traduce a la forma de la consola: camelCase, estado, criterios con etiqueta, puntos de 10 y los no evaluados fuera")
    void traduce() throws Exception {
        JsonNode c = PuntajeParaLaConsola.de(bot("{\"intencion\":2,\"memoria\":1,\"voz\":null,\"permisos\":0}", "[]", "50"), json);
        assertThat(c.path("conversacionId").asString()).isEqualTo("c-1");
        assertThat(c.path("estado").asString()).isEqualTo("CALIFICADA");
        assertThat(c.path("total").asInt()).isEqualTo(50);
        assertThat(c.path("veto").asBoolean()).isFalse();
        assertThat(c.path("ganadora").asBoolean()).isFalse();
        assertThat(c.path("evaluados").asInt()).isEqualTo(3);
        assertThat(c.path("momentoClave").asString()).isEqualTo("Preguntó el precio");
        assertThat(c.path("mejoras").get(0).asString()).isEqualTo("Ofrece el siguiente paso.");
        var criterios = c.path("criterios");
        assertThat(criterios).hasSize(3);   // la voz no se evaluó: no sale
        assertThat(criterios.get(0).path("clave").asString()).isEqualTo("intencion");
        assertThat(criterios.get(0).path("etiqueta").asString()).isNotBlank().isNotEqualTo("intencion");
        assertThat(criterios.get(0).path("puntos").asInt()).isEqualTo(10);
        assertThat(criterios.get(0).path("max").asInt()).isEqualTo(10);
        assertThat(criterios.get(1).path("puntos").asInt()).isEqualTo(5);
        assertThat(criterios.get(2).path("clave").asString()).isEqualTo("permisos");
        assertThat(criterios.get(2).path("puntos").asInt()).isZero();
        assertThat(json.writeValueAsString(c)).doesNotContain("account_id").doesNotContain("conversation_id");
    }

    @Test
    @DisplayName("con veto la consola lo marca; sin ningún criterio evaluado dice «sin calificar»")
    void vetoYSinCalificar() throws Exception {
        assertThat(PuntajeParaLaConsola.de(bot("{\"intencion\":2}", "[\"datos_ajenos\"]", "59"), json).path("veto").asBoolean()).isTrue();
        JsonNode vacia = PuntajeParaLaConsola.de(bot("{}", "[]", "null"), json);
        assertThat(vacia.path("estado").asString()).isEqualTo("SIN_CALIFICAR");
        assertThat(vacia.path("total").isNull()).isTrue();
        assertThat(vacia.path("criterios")).isEmpty();
    }
}
