package com.renaser.crm.renaser_crm.agentes.infraestructura;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.scheduling.support.CronExpression;

/** Instrucciones por marca (spec 032, FR-011 y D-05) y la hora del trabajo semanal (D-06). Sin Spring. */
class InstruccionesDeMarcaTest {

    @TempDir
    Path vault;

    private InstruccionesDelVault instrucciones() {
        return new InstruccionesDelVault(vault.toString());
    }

    private void escribir(String slug, String contenido) throws IOException {
        Files.createDirectories(vault.resolve("marcas"));
        Files.writeString(vault.resolve("marcas").resolve(slug + ".md"), contenido);
    }

    @Test
    @DisplayName("sin archivo de la marca, valen las genéricas")
    void sinArchivo() {
        var base = instrucciones().actuales();
        var marca = instrucciones().deMarca("escuela-renaser");
        assertThat(marca.texto()).isEqualTo(base.texto());
        assertThat(marca.version()).isEqualTo(base.version());
    }

    @Test
    @DisplayName("con archivo aprobado, se suman a las genéricas y la versión cambia")
    void conArchivo() throws IOException {
        escribir("escuela-renaser", "---\nestado: aprobado\n---\nHabla a emprendedores jóvenes.");
        var base = instrucciones().actuales();
        var marca = instrucciones().deMarca("escuela-renaser");
        assertThat(marca.texto()).startsWith(base.texto()).contains("Habla a emprendedores jóvenes.")
                .doesNotContain("estado:");
        assertThat(marca.version()).isNotEqualTo(base.version());
    }

    @Test
    @DisplayName("sin encabezado también vale")
    void sinEncabezado() throws IOException {
        escribir("kelin-merma", "Tono cercano.");
        assertThat(instrucciones().deMarca("kelin-merma").texto()).contains("Tono cercano.");
    }

    @Test
    @DisplayName("D-05: un borrador sin aprobar no se usa")
    void borrador() throws IOException {
        escribir("paraiso-renaser", "---\nestado: borrador\n---\nBORRADOR: esto no debe llegar a la IA.");
        var marca = instrucciones().deMarca("paraiso-renaser");
        assertThat(marca.texto()).doesNotContain("BORRADOR");
        assertThat(marca.texto()).isEqualTo(instrucciones().actuales().texto());
    }

    @Test
    @DisplayName("un archivo vacío o un slug que no es un nombre seguro se ignoran")
    void vacioOInseguro() throws IOException {
        escribir("vacia", "   ");
        Files.writeString(vault.resolve("secreto.md"), "no se lee");
        assertThat(instrucciones().deMarca("vacia").texto()).isEqualTo(instrucciones().actuales().texto());
        assertThat(instrucciones().deMarca("../secreto").texto()).isEqualTo(instrucciones().actuales().texto());
        assertThat(instrucciones().deMarca(null).texto()).isEqualTo(instrucciones().actuales().texto());
    }

    @Test
    @DisplayName("D-06: el trabajo semanal corre los lunes a las 5:00 de Lima")
    void cronDelLunes() {
        assertThat(TrabajoSemanalDeMarcas.CRON_POR_DEFECTO).isEqualTo("0 0 5 * * MON");
        ZoneId lima = ZoneId.of("America/Lima");
        var siguiente = CronExpression.parse(TrabajoSemanalDeMarcas.CRON_POR_DEFECTO)
                .next(ZonedDateTime.of(2026, 11, 8, 12, 0, 0, 0, lima)); // un domingo
        assertThat(siguiente).isEqualTo(ZonedDateTime.of(2026, 11, 9, 5, 0, 0, 0, lima));
        // Ya pasadas las 5:00 del lunes, el siguiente es el lunes de la otra semana.
        assertThat(CronExpression.parse(TrabajoSemanalDeMarcas.CRON_POR_DEFECTO)
                .next(ZonedDateTime.of(2026, 11, 9, 5, 0, 1, 0, lima)))
                .isEqualTo(ZonedDateTime.of(2026, 11, 16, 5, 0, 0, 0, lima));
    }
}
