package com.renaser.crm.renaser_crm.campanas.dominio;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Los tipos de hallazgo (specs/003, T007). Un tipo sin texto en la consola se ve como su nombre en
 * mayúsculas: el paso 3 del README de campañas pide añadir los dos a la vez, y esto lo vigila.
 */
class HallazgoTipoTest {

    private static final Path TEXTOS_CONSOLA = Path.of("crm-ui/src/app/core/campanas/campanas-api.ts");

    @Test
    @DisplayName("los tipos de antes siguen y CONTACTO_EN_IMAGEN se añade antes de OTRO")
    void tipos() {
        assertThat(Arrays.stream(Hallazgo.Tipo.values()).map(Enum::name)).containsExactly(
                "DIA_SEMANA_INCORRECTO", "FECHA_FUERA_DEL_EVENTO", "ANIO_INCORRECTO", "MES_INCORRECTO",
                "HORA_DISTINTA", "SEDE_DISTINTA", "FORMULARIO_INCOMPLETO", "DIA_DE_CAMPANA_AUSENTE",
                "OFRECE_OTROS_DIAS", "CONTACTO_EN_IMAGEN", "OTRO");
    }

    @Test
    @DisplayName("cada tipo tiene su texto en TIPOS_HALLAZGO de la consola")
    void cadaTipoTieneTextoEnLaConsola() throws IOException {
        String consola = Files.readString(TEXTOS_CONSOLA);
        for (Hallazgo.Tipo tipo : Hallazgo.Tipo.values()) {
            assertThat(consola).as("texto de %s en %s", tipo, TEXTOS_CONSOLA).contains("  " + tipo.name() + ": '");
        }
    }
}
