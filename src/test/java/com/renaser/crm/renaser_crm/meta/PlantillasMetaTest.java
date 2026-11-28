package com.renaser.crm.renaser_crm.meta;

import static org.assertj.core.api.Assertions.assertThat;

import com.renaser.crm.renaser_crm.citas.aplicacion.PlantillasDeAgenda;
import com.renaser.crm.renaser_crm.citas.dominio.TipoDeAviso;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec 042, C-07 (FR-33): las siete plantillas nuevas (dos de alerta y cinco de la cita) cumplen las reglas de {@code meta/plantillas/README.md},
 * que Meta aplica al crearlas: idioma {@code es}, categoría UTILITY, una variable no abre ni cierra el cuerpo, el pie no lleva variables y
 * tiene hasta 60 caracteres, y nada de {@code código}, {@code acceso}, {@code verificación} ni {@code PIN}.
 */
class PlantillasMetaTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{(\\d+)}}");
    private static final Pattern PROHIBIDAS = Pattern.compile("(?iu)c[oó]digo|acceso|verificaci[oó]n|\\bpin\\b");

    private static JsonNode leer(String nombre) throws Exception {
        return JSON.readTree(Files.readString(Path.of("meta/plantillas", nombre + ".json")));
    }

    private static JsonNode componente(JsonNode plantilla, String tipo) {
        for (JsonNode c : plantilla.path("components")) if (tipo.equals(c.path("type").asString())) return c;
        return null;
    }

    @ParameterizedTest
    @ValueSource(strings = {"alerta_pase_humano", "alerta_pase_sin_atender", "cita_confirmacion", "cita_preparacion",
            "cita_recordatorio_largo", "cita_recordatorio_corto", "cita_reagendar"})
    @DisplayName("cumple las reglas de Meta: idioma, categoría, variables, pie y palabras prohibidas")
    void reglasDeMeta(String nombre) throws Exception {
        JsonNode p = leer(nombre);
        assertThat(p.path("name").asString()).isEqualTo(nombre);
        assertThat(p.path("language").asString()).isEqualTo("es");
        assertThat(p.path("category").asString()).isEqualTo("UTILITY");

        String cuerpo = componente(p, "BODY").path("text").asString();
        // Ni abre ni cierra con una variable: aunque haya puntuación detrás, tiene que haber palabras.
        assertThat(cuerpo.strip()).doesNotStartWith("{{");
        assertThat(cuerpo.replaceAll("[\\p{Punct}\\s]+$", "")).doesNotEndWith("}}");
        // Las variables son 1..n sin saltos y el ejemplo trae un valor por cada una.
        Matcher m = VARIABLE.matcher(cuerpo);
        int n = 0;
        while (m.find()) n = Math.max(n, Integer.parseInt(m.group(1)));
        for (int i = 1; i <= n; i++) assertThat(cuerpo).contains("{{" + i + "}}");
        assertThat(componente(p, "BODY").path("example").path("body_text").get(0).size()).isEqualTo(n);

        JsonNode pie = componente(p, "FOOTER");
        assertThat(pie).isNotNull();
        assertThat(pie.path("text").asString().length()).isLessThanOrEqualTo(60);
        assertThat(pie.path("text").asString()).doesNotContain("{{");
        assertThat(PROHIBIDAS.matcher(cuerpo + " " + pie.path("text").asString()).find()).isFalse();
    }

    @Test
    @DisplayName("las cinco de la cita llevan el texto sugerido de la agenda, sin copiarlo a mano: si uno cambia, la prueba avisa")
    void citasIgualAlSugerido() throws Exception {
        for (TipoDeAviso tipo : TipoDeAviso.values()) {
            String archivo = "cita_" + tipo.name().toLowerCase();
            assertThat(componente(leer(archivo), "BODY").path("text").asString()).as(archivo)
                    .isEqualTo(PlantillasDeAgenda.sugerido(tipo));
        }
    }

    @Test
    @DisplayName("las alertas llevan el botón Abrir al panel; la de preparación no lleva botones")
    void botones() throws Exception {
        assertThat(componente(leer("alerta_pase_humano"), "BUTTONS").path("buttons").get(0).path("text").asString()).isEqualTo("Abrir");
        assertThat(componente(leer("alerta_pase_sin_atender"), "BUTTONS")).isNotNull();
        assertThat(componente(leer("cita_preparacion"), "BUTTONS")).isNull();
        assertThat(List.of("cita_confirmacion", "cita_recordatorio_largo", "cita_recordatorio_corto", "cita_reagendar")).allSatisfy(n -> {
            assertThat(componente(leer(n), "BUTTONS").path("buttons").get(0).path("text").asString()).isEqualTo("Reagendar");
        });
    }
}
