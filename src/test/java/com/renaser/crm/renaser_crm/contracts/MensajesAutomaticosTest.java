package com.renaser.crm.renaser_crm.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Spec 044, G9, FR-36, C-15: el inventario de mensajes automáticos ({@code contracts/mensajes-automaticos.json}) está al día. Falla si el código declara un
 * mensaje automático que no figura (una familia de la agenda con su {@code PREFIJO} o una plantilla de {@code meta/plantillas}) o si uno de texto libre no
 * tiene variantes ni la marca {@code variantes_no_aplica}. El lado Python lo verifica el carril del bot con el mismo archivo.
 */
class MensajesAutomaticosTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path RAIZ = Path.of("").toAbsolutePath();

    private static JsonNode inventario() throws IOException {
        return JSON.readTree(Files.readString(RAIZ.resolve("contracts/mensajes-automaticos.json")));
    }

    @Test
    @DisplayName("todo mensaje de texto libre tiene de 1 a 3 variantes o dice por qué no aplica; las plantillas no llevan variantes")
    void cadaMensajeDeclaraSusVariantes() throws IOException {
        for (JsonNode m : inventario().path("mensajes")) {
            String id = m.path("id").asString();
            boolean plantilla = "plantilla".equals(m.path("tipo").asString());
            boolean conVariantes = m.has("variantes");
            boolean noAplica = m.has("variantes_no_aplica") && !m.path("variantes_no_aplica").asString().isBlank();
            assertThat(conVariantes ^ noAplica).as("%s: variantes o variantes_no_aplica, una de las dos", id).isTrue();
            if (conVariantes) {
                assertThat(m.path("variantes").asInt()).as("%s: de 1 a 3 variantes", id).isBetween(1, 3);
            }
            if (plantilla) {
                assertThat(noAplica).as("%s: una plantilla aprobada por Meta no se varía", id).isTrue();
            }
        }
    }

    @Test
    @DisplayName("las familias de la agenda (Agenda*.PREFIJO) y las plantillas de meta/plantillas figuran en el inventario")
    void loDeclaradoEnElCodigoFigura() throws IOException {
        Set<String> prefijos = new HashSet<>();
        Set<String> plantillas = new HashSet<>();
        for (JsonNode m : inventario().path("mensajes")) {
            if (m.has("prefijo_agenda")) prefijos.add(m.path("prefijo_agenda").asString());
            if (m.has("plantilla")) plantillas.add(m.path("plantilla").asString());
        }
        List<String> faltan = new ArrayList<>();
        Pattern prefijo = Pattern.compile("static final String PREFIJO = \"([a-z_]+:)\"");
        try (Stream<Path> agenda = Files.list(RAIZ.resolve("src/main/java/com/renaser/crm/renaser_crm/scheduling/application"))) {
            for (Path p : agenda.filter(f -> f.getFileName().toString().startsWith("Agenda")).toList()) {
                Matcher m = prefijo.matcher(Files.readString(p));
                while (m.find()) {
                    if (!prefijos.contains(m.group(1))) faltan.add("agenda " + m.group(1) + " (" + p.getFileName() + ")");
                }
            }
        }
        try (Stream<Path> meta = Files.list(RAIZ.resolve("meta/plantillas"))) {
            for (Path p : meta.filter(f -> f.getFileName().toString().endsWith(".json")).toList()) {
                String nombre = p.getFileName().toString().replace(".json", "");
                if (!plantillas.contains(nombre)) faltan.add("plantilla " + nombre);
            }
        }
        assertThat(faltan).as("mensajes automáticos que el código declara y el inventario no tiene").isEmpty();
    }

    @Test
    @DisplayName("el inventario no repite ids")
    void sinRepetidos() throws IOException {
        Set<String> vistos = new HashSet<>();
        for (JsonNode m : inventario().path("mensajes")) {
            assertThat(vistos.add(m.path("id").asString())).as("id repetido: %s", m.path("id").asString()).isTrue();
        }
    }
}
