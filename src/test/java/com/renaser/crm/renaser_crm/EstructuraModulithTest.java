package com.renaser.crm.renaser_crm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.modulith.core.ApplicationModules;

/**
 * Verifica los límites entre módulos sin levantar la aplicación.
 *
 * <p>Es la red que impide los tres accidentes que el plan de integración señala como fatales:
 * que {@code whatsapp} alcance un repositorio de {@code attendee}, que {@code scheduling} lea
 * una entidad de {@code consent}, o que {@code agentclient} toque JPA de P2. La comunicación
 * entre módulos va por puertos, eventos y contratos; si alguien abre un atajo, esto se cae.
 */
class EstructuraModulithTest {

    private final ApplicationModules modulos = ApplicationModules.of(RenaserCrmApplication.class);

    @Test
    @DisplayName("ningun modulo alcanza las tripas de otro")
    void losModulosRespetanSusLimites() {
        modulos.verify();
    }

    @Test
    @DisplayName("deja a la vista el mapa de modulos al ejecutar la prueba")
    void imprimeElMapaDeModulos() {
        modulos.forEach(System.out::println);
    }
}
