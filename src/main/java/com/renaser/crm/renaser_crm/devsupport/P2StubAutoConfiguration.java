package com.renaser.crm.renaser_crm.devsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;

import com.renaser.crm.renaser_crm.attendee.DominioMessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.MessagingContextSource;
import com.renaser.crm.renaser_crm.shared.ports.TicketAssetSource;

/**
 * Stand-ins de los puertos que P1 propuso y que <b>todavía no existen en el dominio</b>.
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

    /**
     * A diferencia de los otros dos, este stand-in lleva {@code @Primary} en vez de
     * {@code @ConditionalOnMissingBean}: desde que existe {@code DominioMessagingContextSource}
     * —la implementación real, que lee el dominio— el condicional apagaría el stub también en
     * {@code demo} y {@code test}, y ahí todavía hace falta. El harness de la demo fabrica
     * contextos que no están en ninguna tabla, y varios IT de P1 mueven el estado de la
     * inscripción a mano para ejercitar las reglas de supresión.
     *
     * <p>Sigue sin cargarse fuera de {@code dev}/{@code demo}/{@code test}, así que en producción
     * manda la implementación real. <b>Deuda:</b> cuando esos IT dejen de necesitar el registro en
     * memoria, esto vuelve a {@code @ConditionalOnMissingBean} y el stub se apaga solo.
     */
    @Bean
    @Primary
    RegistroMessagingContext registroMessagingContext(
            @Value("${renaser.devsupport.contexto-del-dominio:false}") boolean delDominio,
            ObjectProvider<DominioMessagingContextSource> dominio) {
        log.warn("STUB P2 activo: MessagingContextSource en memoria - solo demo y pruebas");
        RegistroMessagingContext registro = new RegistroMessagingContext();
        // Para una pila local que se comporte como producción (la prueba de punta a punta de recordatorios): lo
        // que el registro no conoce se lee del dominio, igual que hacen los IT con leerDelDominio.
        if (delDominio) {
            registro.leerDelDominio(dominio.getObject());
            log.info("STUB P2: lo que no está en memoria se lee del dominio (renaser.devsupport.contexto-del-dominio)");
        }
        return registro;
    }

    /**
     * También {@code @Primary}, y por el mismo motivo que el de arriba: desde que existe
     * {@code QrTicketAssetSource} —que dibuja el QR de verdad leyendo {@code ticket_checkin}— el
     * condicional apagaría el stub en {@code test}, y varios IT de P1 publican {@code TicketEmitido}
     * con identificadores que su harness fabrica y que no están en ninguna tabla. El real devuelve
     * {@code empty} para esos, que es lo correcto según el contrato del puerto, pero deja sin PNG a
     * pruebas que sólo querían ejercitar el camino del envío.
     *
     * <p>En producción el stub no se carga y manda {@code QrTicketAssetSource}.
     */
    @Bean
    @Primary
    TicketAssetSource ticketAssetStub() {
        log.warn("STUB P2 activo: TicketAssetSource devuelve un PNG vacio, sin QR real");
        return new TicketAssetStub();
    }
}
