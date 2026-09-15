package com.renaser.crm.renaser_crm.devsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;

import com.renaser.crm.renaser_crm.shared.ports.AgentActionSink;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;

/**
 * Stand-ins de los tres puertos que P1 propuso y que <b>todavía no existen en el dominio</b>.
 *
 * <p>{@code PolicyGate} y {@code EventConfigSource} ya no están aquí: P2 entregó
 * {@code PolicyGateImpl} y {@code VaultEventConfigSource} reales el 15/09/2026.
 *
 * <p>Es una {@code @AutoConfiguration} y no una {@code @Configuration} normal por un motivo
 * concreto: las auto-configuraciones se evalúan <b>después</b> del escaneo de componentes, que
 * es lo único que hace fiable a {@code @ConditionalOnMissingBean}. Así, el día que P2 anote su
 * implementación real con {@code @Service}, estos beans se apagan solos.
 *
 * <p>Fuera de {@code dev}, {@code demo} y {@code test} no se carga nada. En producción, si falta
 * un bean de P2 la aplicación no arranca — mejor eso que mandar mensajes con datos inventados.
 */
@AutoConfiguration
@Profile({"dev", "demo", "test"})
public class P2StubAutoConfiguration {

    private static final Logger log = LoggerFactory.getLogger(P2StubAutoConfiguration.class);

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
