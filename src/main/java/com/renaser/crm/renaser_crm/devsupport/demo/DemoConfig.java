package com.renaser.crm.renaser_crm.devsupport.demo;

import java.nio.file.Path;
import java.time.Clock;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import com.renaser.crm.renaser_crm.devsupport.DevSupportProperties;
import com.renaser.crm.renaser_crm.devsupport.RegistroMessagingContext;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;

/** El harness sólo se construye en los perfiles de desarrollo y demo. */
@Configuration
@Profile({"dev", "demo"})
public class DemoConfig {

    @Bean
    DemoHarness demoHarness(DevSupportProperties propiedades,
                            RegistroMessagingContext registro,
                            EventConfigSource eventos,
                            ApplicationEventPublisher publicador,
                            Clock reloj) {
        Path raiz = Path.of(propiedades.vaultPath()).toAbsolutePath().normalize();
        return new DemoHarness(raiz, registro, eventos, publicador, reloj);
    }
}
