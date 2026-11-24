package com.renaser.crm.renaser_crm.recorridos;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** T010: las dos plantillas (gratuito y pagado) son conversaciones válidas y completas, sin nada escrito a mano. */
class PlantillasRecorridoTest {
    final PlantillasRecorrido plantillas = new PlantillasRecorrido(JsonMapper.builder().build());
    final ValidadorRecorrido validador = new ValidadorRecorrido(nombre -> false);

    static final DatosDeCampana GRATIS = new DatosDeCampana("Congreso Arequipa", "GRATIS", null, null, null, null,
            "Ana Torres", null, true, null,
            List.of(new DatosDeCampana.Dia(LocalDate.of(2026, 11, 20), LocalTime.of(9, 0), LocalTime.of(18, 0))));
    static final DatosDeCampana DE_PAGO = new DatosDeCampana("Congreso Cusco", "PAGO", new BigDecimal("150.00"), "PEN",
            "https://pago.ficticio.pe/x", "Puerta lateral", "Ana Torres", 80, true, null,
            List.of(new DatosDeCampana.Dia(LocalDate.of(2026, 11, 21), LocalTime.of(9, 0), LocalTime.of(18, 0))));

    @Test
    @DisplayName("la plantilla gratuita cumple el esquema y todas las reglas con una campaña gratuita")
    void gratuita() {
        JsonNode d = plantillas.de(PlantillasRecorrido.Tipo.GRATUITO);
        assertThat(validador.forma(d, "GRATUITO")).isEmpty();
        assertThat(validador.completo(d, "GRATUITO", GRATIS)).isEmpty();
        assertThat(d.get("pasos").size()).isBetween(5, 12);
        // El seguimiento sugerido viene apagado.
        assertThat(d.path("seguimiento").path("activo").asBoolean(true)).isFalse();
        assertThat(d.path("seguimiento").path("pasos").size()).isEqualTo(5);
    }

    @Test
    @DisplayName("la plantilla de pago cumple el esquema y todas las reglas con una campaña de pago")
    void deDePago() {
        JsonNode d = plantillas.de(PlantillasRecorrido.Tipo.PAGADO);
        assertThat(validador.forma(d, "PAGADO")).isEmpty();
        assertThat(validador.completo(d, "PAGADO", DE_PAGO)).isEmpty();
        // Solo marcadores: ninguna cifra ni fecha escrita a mano en los textos de ejemplo.
        assertThat(d.toString()).doesNotContainPattern("\\d{2}:\\d{2}").doesNotContain("S/");
    }

    @Test
    @DisplayName("sugerida() elige la plantilla según el acceso de la campaña y cada llamada devuelve una copia")
    void sugeridaYCopia() {
        assertThat(PlantillasRecorrido.sugerido("PAGO")).isEqualTo(PlantillasRecorrido.Tipo.PAGADO);
        assertThat(PlantillasRecorrido.sugerido("GRATIS")).isEqualTo(PlantillasRecorrido.Tipo.GRATUITO);
        assertThat(PlantillasRecorrido.sugerido(null)).isEqualTo(PlantillasRecorrido.Tipo.GRATUITO);
        JsonNode a = plantillas.de(PlantillasRecorrido.Tipo.GRATUITO);
        ((tools.jackson.databind.node.ObjectNode) a).put("inicio", "otro");
        assertThat(plantillas.de(PlantillasRecorrido.Tipo.GRATUITO).get("inicio").asString()).isEqualTo("bienvenida");
    }
}
