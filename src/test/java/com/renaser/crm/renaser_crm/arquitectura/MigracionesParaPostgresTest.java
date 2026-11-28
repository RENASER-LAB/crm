package com.renaser.crm.renaser_crm.arquitectura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Las migraciones corren en H2 en las pruebas y en PostgreSQL en producción. H2 acepta un arreglo vacío sin tipo ({@code ARRAY[]}) y PostgreSQL
 * lo rechaza («cannot determine type of empty array»): la V75 de la spec 044 rompía el arranque del CRM sobre PostgreSQL y las pruebas no lo
 * veían. Esta guarda exige el tipo: {@code CAST(ARRAY[] AS text ARRAY)}, que entienden las dos bases.
 */
class MigracionesParaPostgresTest {

    private static final Path CARPETA = Path.of("").toAbsolutePath().resolve("src/main/resources/db/migration");
    private static final Pattern ARREGLO_VACIO_SIN_TIPO = Pattern.compile("(?<!CAST\\()\\bARRAY\\s*\\[\\s*\\]", Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("ninguna migración usa un arreglo vacío sin tipo (H2 lo acepta, PostgreSQL no)")
    void sinArreglosVaciosSinTipo() throws IOException {
        List<String> halladas = new ArrayList<>();
        try (Stream<Path> archivos = Files.list(CARPETA)) {
            for (Path archivo : archivos.filter(p -> p.toString().endsWith(".sql")).sorted().toList()) {
                String[] lineas = Files.readString(archivo).split("\n");
                for (int i = 0; i < lineas.length; i++) {
                    String sinComentario = lineas[i].replaceAll("--.*$", "");
                    if (ARREGLO_VACIO_SIN_TIPO.matcher(sinComentario).find()) {
                        halladas.add(archivo.getFileName() + ":" + (i + 1));
                    }
                }
            }
        }
        assertThat(halladas).as("arreglos vacíos sin tipo: escribe CAST(ARRAY[] AS text ARRAY)").isEmpty();
    }
}
