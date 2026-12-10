package com.renaser.crm.renaser_crm.difusiones;

import com.renaser.crm.renaser_crm.shared.ports.PlantillasAprobadas;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Lo que comparten las pruebas de integración de la difusión: las plantillas aprobadas de mentira (un solo contexto). */
@TestConfiguration
public class PruebasDeDifusion {

    /** Plantillas aprobadas que cada prueba pone; el resto del CRM no se entera. */
    public static class PlantillasFalsas implements PlantillasAprobadas {
        public final List<Aprobada> aprobadas = new ArrayList<>();
        public volatile UUID ultimaCuenta;

        @Override
        public List<Aprobada> de(UUID cuentaId) {
            ultimaCuenta = cuentaId;
            return List.copyOf(aprobadas);
        }
    }

    @Bean
    @Primary
    PlantillasFalsas plantillasFalsas() {
        return new PlantillasFalsas();
    }
}
