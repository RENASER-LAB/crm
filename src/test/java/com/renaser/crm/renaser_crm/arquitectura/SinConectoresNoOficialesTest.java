package com.renaser.crm.renaser_crm.arquitectura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Spec 044, G3 (FR-13, FR-14), C-16: ningún número se conecta a herramientas no oficiales de WhatsApp. La lista de nombres prohibidos y las
 * únicas vías permitidas (Meta y YCloud) son un dato; la regla es una función pura que se prueba con un {@code pom.xml} de ensayo
 * y después se aplica al repositorio de verdad ({@code pom.xml}, código, configuración y despliegue). El bot tiene la suya en
 * {@code conversation-service/tests/arquitectura}.
 */
class SinConectoresNoOficialesTest {

    static final Set<String> VIAS_PERMITIDAS = Set.of("meta", "ycloud");
    static final List<String> PROHIBIDOS = List.of("baileys", "whatsapp-web.js", "whatsapp-web", "evolution-api", "evolution_api",
            "venom-bot", "wppconnect", "pywhatkit", "whatsmeow", "yowsup", "open-wa", "mudslide", "go-whatsapp");
    private static final Pattern VIA = Pattern.compile(
            "(?im)(?:\\bvia\\b\\s*[:=]\\s*[\"']([A-Za-z0-9_-]+)[\"']|^\\s*via\\s*:\\s*([A-Za-z0-9_-]+)\\s*$)");

    /** Lo que no cumple en un texto: nombres prohibidos y vías fuera de la lista. Vacío si todo está bien. */
    static List<String> infracciones(String origen, String texto) {
        List<String> encontradas = new ArrayList<>();
        String minusculas = texto.toLowerCase(Locale.ROOT);
        for (String nombre : PROHIBIDOS) {
            if (minusculas.contains(nombre)) {
                encontradas.add(origen + ": usa «" + nombre + "», una herramienta no oficial");
            }
        }
        Matcher m = VIA.matcher(texto);
        while (m.find()) {
            String via = m.group(1) != null ? m.group(1) : m.group(2);
            if (!VIAS_PERMITIDAS.contains(via.toLowerCase(Locale.ROOT))) {
                encontradas.add(origen + ": la vía «" + via + "» no es oficial (solo meta o ycloud)");
            }
        }
        return encontradas;
    }

    @Test
    @DisplayName("un pom de ensayo con una librería no oficial hace fallar la regla")
    void unPomConBaileysFalla() {
        String pom = "<dependency><groupId>x</groupId><artifactId>baileys-java</artifactId></dependency>";
        assertThat(infracciones("pom.xml", pom)).hasSize(1).first().asString().contains("baileys");
    }

    @Test
    @DisplayName("una vía que no es meta ni ycloud hace fallar la regla; meta y ycloud pasan")
    void unaViaNoOficialFalla() {
        assertThat(infracciones("Canal.java", "String via = \"evolucion\";")).hasSize(1);
        assertThat(infracciones("cuenta.yaml", "via: waweb")).hasSize(1);
        assertThat(infracciones("cuenta.yaml", "via: meta")).isEmpty();
        assertThat(infracciones("Canal.java", "String via = \"YCloud\";")).isEmpty();
    }

    @Test
    @DisplayName("el pom, el código, la configuración y el despliegue del repositorio no usan herramientas no oficiales")
    void elRepositorioCumple() throws IOException {
        Path raiz = Path.of("").toAbsolutePath();
        List<Path> archivos = new ArrayList<>(List.of(raiz.resolve("pom.xml"), raiz.resolve("docker-compose.yml"), raiz.resolve("Dockerfile")));
        archivos.addAll(listar(raiz.resolve("src/main/java"), ".java"));
        archivos.addAll(listar(raiz.resolve("src/main/resources"), ".yaml", ".yml", ".properties", ".xml"));
        archivos.addAll(listar(raiz.resolve("deploy"), ".yaml", ".yml", ".sh", ".env", ".example"));
        List<String> todas = new ArrayList<>();
        for (Path archivo : archivos) {
            if (Files.isRegularFile(archivo)) {
                todas.addAll(infracciones(raiz.relativize(archivo).toString(), Files.readString(archivo)));
            }
        }
        assertThat(todas).isEmpty();
    }

    private static List<Path> listar(Path carpeta, String... extensiones) throws IOException {
        if (!Files.isDirectory(carpeta)) {
            return List.of();
        }
        try (Stream<Path> recorrido = Files.walk(carpeta)) {
            return recorrido.filter(Files::isRegularFile)
                    .filter(p -> !p.toString().contains("/static/"))
                    .filter(p -> Stream.of(extensiones).anyMatch(e -> p.getFileName().toString().endsWith(e)))
                    .toList();
        }
    }
}
