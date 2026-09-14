package com.renaser.crm.renaser_crm.devsupport;

import java.nio.file.Path;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.EventConfigSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;

/**
 * Registro de los stand-ins de P2.
 *
 * <p>Es una {@code @AutoConfiguration} y no una {@code @Configuration} normal por un motivo
 * concreto: las auto-configuraciones se evalúan <b>después</b> del escaneo de componentes, que
 * es lo único que hace fiable a {@code @ConditionalOnMissingBean}. Así, el día que P2 anote su
 * {@code PolicyGate} real con {@code @Service}, estos beans se apagan solos.
 *
 * <p>Fuera de {@code dev}, {@code demo} y {@code test} no se carga nada. En producción, si
 * falta un bean de P2 la aplicación no arranca — mejor eso que arrancar con un gate que
 * autoriza todo.
 */
@AutoConfiguration
@Profile({"dev", "demo", "test"})
@EnableConfigurationProperties(DevSupportProperties.class)
public class P2StubAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(P2StubAutoConfiguration.class);

    @Bean
    @ConditionalOnMissingBean(PolicyGate.class)
    PolicyGate allowAllPolicyGate(ChannelPolicy canal) {
        log.warn("STUB P2 activo: AllowAllPolicyGate - no valida consentimiento ni supresion");
        return new AllowAllPolicyGate(canal);
    }

    @Bean
    @ConditionalOnMissingBean(EventConfigSource.class)
    EventConfigSource vaultEventConfigSource(DevSupportProperties propiedades) {
        Path raiz = Path.of(propiedades.vaultPath()).toAbsolutePath().normalize();
        log.warn("STUB P2 activo: VaultEventConfigSource leyendo {}", raiz);
        return new VaultEventConfigSource(raiz);
    }

    @Bean
    @ConditionalOnMissingBean(MessagingContextSource.class)
    RegistroMessagingContext registroMessagingContext() {
        log.warn("STUB P2 activo: MessagingContextSource en memoria - solo demo y pruebas");
        return new RegistroMessagingContext();
    }

    @Bean
    @ConditionalOnMissingBean(TicketAssetSource.class)
    TicketAssetSource ticketAssetStub() {
        log.warn("STUB P2 activo: TicketAssetSource devuelve un PNG vacio, sin QR real");
        return new TicketAssetStub();
    }

    @Bean
    @ConditionalOnMissingBean(AgentActionSink.class)
    AgentActionSink logAgentActionSink() {
        log.warn("STUB P2 activo: las acciones del agente se registran y NO se ejecutan");
        return new LogAgentActionSink();
    }
}
