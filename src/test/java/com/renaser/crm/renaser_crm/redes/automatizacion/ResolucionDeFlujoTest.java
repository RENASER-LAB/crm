package com.renaser.crm.renaser_crm.redes.automatizacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ResolucionDeFlujo;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ResolucionDeFlujo.CuentaProposito;
import com.renaser.crm.renaser_crm.redes.automatizacion.aplicacion.ResolucionDeFlujo.ReglaCampana;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Los mismos casos que pasa el {@code ResolutorDeFlujo} del portero (specs/016, SC-003): si Java y Python
 * discreparan en uno solo, esta prueba o la de Python fallan.
 */
class ResolucionDeFlujoTest {

    private static final Path CASOS = casosDeLaSpec();

    private static Path casosDeLaSpec() {
        var rutas = Stream.of("", "Draft", "Ready", "Done")
                .map(estado -> Path.of("specs", estado, "016-proposito-por-cuenta/contracts/resolucion-casos.json"))
                .filter(Files::isRegularFile).toList();
        assertThat(rutas).as("una sola versión de los casos compartidos de la spec 016").hasSize(1);
        return rutas.getFirst();
    }

    private static String texto(JsonNode n) {
        return n.isNull() || n.isMissingNode() ? null : n.asString();
    }

    @TestFactory
    Stream<DynamicTest> casosCompartidos() throws Exception {
        JsonNode raiz = new ObjectMapper().readTree(Files.readString(CASOS));
        List<DynamicTest> pruebas = new ArrayList<>();
        for (JsonNode caso : raiz.path("casos")) {
            pruebas.add(DynamicTest.dynamicTest(caso.path("id").asString(), () -> {
                JsonNode c = caso.path("cuenta");
                CuentaProposito cuenta = new CuentaProposito(texto(c.path("tipo")), c.path("valido").asBoolean(), texto(c.path("campana")));
                JsonNode r = caso.path("regla");
                JsonNode esperado = caso.path("esperado");
                ResolucionDeFlujo.Flujo flujo;
                if (r.isNull()) {
                    flujo = ResolucionDeFlujo.flujoDeCuenta(cuenta);
                } else {
                    ReglaCampana regla = new ReglaCampana(texto(r.path("campana_modo")), texto(r.path("campana")));
                    var efectiva = ResolucionDeFlujo.campanaEfectiva(regla, cuenta);
                    JsonNode campana = esperado.path("campana");
                    if (campana.isNull()) {
                        assertThat(efectiva).as("campaña efectiva").isNull();
                    } else {
                        assertThat(efectiva).as("campaña efectiva").isNotNull();
                        assertThat(efectiva.codigo()).isEqualTo(campana.path("codigo").asString());
                        assertThat(efectiva.origen()).isEqualTo(campana.path("origen").asString());
                    }
                    flujo = ResolucionDeFlujo.flujoTrasRegla(regla, cuenta);
                }
                JsonNode f = esperado.path("flujo");
                assertThat(flujo.tipo()).as("tipo").isEqualTo(f.path("tipo").asString());
                assertThat(flujo.campana()).as("campaña").isEqualTo(texto(f.path("campana")));
                assertThat(flujo.origen()).as("origen").isEqualTo(f.path("origen").asString());
            }));
        }
        return pruebas.stream();
    }

    @Test
    void hayCasosSuficientes() throws Exception {
        JsonNode raiz = new ObjectMapper().readTree(Files.readString(CASOS));
        assertThat(raiz.path("casos").size()).isGreaterThanOrEqualTo(25);
    }
}
