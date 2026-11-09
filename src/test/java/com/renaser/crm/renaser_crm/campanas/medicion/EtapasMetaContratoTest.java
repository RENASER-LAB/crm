package com.renaser.crm.renaser_crm.campanas.medicion;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Prueba de contrato (specs/025): {@code claveEtapa} y {@code Etapa_<prefijo>_<Nombre>} dan lo mismo en Java que en el
 * kit ({@code landing-service/contratos/src/embudo.ts}). Los ejemplos son los de {@code contracts/etapas-meta.json}, que
 * también lee {@code embudo-contrato.test.ts}.
 */
class EtapasMetaContratoTest {

    @Test
    void losMismosEjemplosQueElKitDanLaMismaClaveYElMismoEvento() throws Exception {
        JsonNode contrato = JsonMapper.builder().build()
                .readTree(Files.readString(Path.of("contracts", "etapas-meta.json")));
        int n = 0;
        for (JsonNode e : contrato.path("ejemplos")) {
            String nombre = e.path("nombre").asString();
            String prefijo = e.path("prefijo").isNull() ? null : e.path("prefijo").asString();
            assertThat(EtapasMeta.clave(nombre)).as("clave de «%s»", nombre).isEqualTo(e.path("clave").asString());
            assertThat(EtapasMeta.evento(prefijo, nombre)).as("evento de «%s»", nombre).isEqualTo(e.path("evento").asString());
            n++;
        }
        assertThat(n).isGreaterThanOrEqualTo(15);
    }

    @Test
    void elPrefijoSeProponeConLaPrimeraYLaUltimaPalabraDelEvento() {
        assertThat(EtapasMeta.prefijoPropuesto("Mujeres que Crean Imperios")).isEqualTo("Mujeres_Imperios");
        assertThat(EtapasMeta.prefijoPropuesto("Crea tu Reino")).isEqualTo("Crea_Reino");
        assertThat(EtapasMeta.prefijoPropuesto("Alquimia")).isEqualTo("Alquimia");
        assertThat(EtapasMeta.prefijoPropuesto("¡¡¡")).isEqualTo("Landing");
        assertThat(EtapasMeta.prefijoPropuesto("Transformación Extraordinaria Extraordinariamente Larga").length())
                .isLessThanOrEqualTo(24);
        assertThat(EtapasMeta.PREFIJO.matcher(EtapasMeta.prefijoPropuesto("Sistema de Alto Rendimiento")).matches()).isTrue();
    }
}
