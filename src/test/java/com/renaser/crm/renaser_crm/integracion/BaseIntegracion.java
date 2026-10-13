package com.renaser.crm.renaser_crm.integracion;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.renaser.crm.renaser_crm.shared.ports.WhatsAppGateway;

/**
 * Base de las pruebas que tocan PostgreSQL de verdad.
 *
 * <p>Los workers programados se apagan ({@code renaser.agenda.*} muy largos) para que cada
 * prueba controle cuándo se despacha: un {@code @Scheduled} corriendo de fondo convierte una
 * prueba de concurrencia en una lotería.
 */
@SpringBootTest
@ActiveProfiles({"test", "demo"})
@PostgresDisponible
@Import(BaseIntegracion.ConfiguracionDePrueba.class)
@TestPropertySource(properties = {
        // PostgreSQL de verdad, no el H2 del perfil `test`: estas pruebas existen justamente
        // para verificar FOR UPDATE SKIP LOCKED y el comportamiento de las claves unicas, que
        // son de PostgreSQL. Con H2 probarian otra base.
        "spring.datasource.url=jdbc:postgresql://localhost:5434/renaser?currentSchema=crm",
        "spring.datasource.username=crm_app",
        "spring.datasource.password=crm_app",
        "spring.datasource.driver-class-name=org.postgresql.Driver",
        "renaser.canal.proveedor=fake",
        "renaser.agente.modo=fake",
        "renaser.devsupport.vault-path=./vault",
        // Los workers no arrancan solos: cada prueba dispara el ciclo cuando le toca.
        "renaser.agenda.envio-intervalo-ms=3600000",
        "renaser.agenda.inbox-intervalo-ms=3600000",
        "renaser.agenda.reaper-intervalo-ms=3600000"
})
public abstract class BaseIntegracion {

    @DynamicPropertySource
    static void baseAislada(DynamicPropertyRegistry registro) {
        BaseAislada.configurar(registro);
    }

    @TestConfiguration
    static class ConfiguracionDePrueba {

        /** Sustituye al fake que loguea por uno que graba, para poder afirmar sobre el orden. */
        @Bean
        @Primary
        WhatsAppGateway gatewayGrabador() {
            return new GatewayGrabador();
        }
    }
}
