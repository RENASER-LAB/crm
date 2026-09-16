package com.renaser.crm.renaser_crm.config;

import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Cableado transversal de P1: sólo lo que no pertenece a ningún módulo en concreto.
 *
 * <p>Deliberadamente casi vacío. Cada módulo define sus propios beans y sus propias
 * propiedades; meterlos todos aquí es como se acaba con una clase de configuración que
 * depende de las tripas de medio sistema.
 */
@Configuration
@EnableScheduling
// El correo de la entrada sale fuera del hilo de la petición: un SMTP lento no puede retrasar
// un registro, y uno caído no puede tumbarlo.
@EnableAsync
@ConfigurationPropertiesScan("com.renaser.crm.renaser_crm")
public class AplicacionConfig {
}
