package com.renaser.crm.renaser_crm.devsupport;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.renaser.crm.renaser_crm.shared.ports.ChannelPolicy;
import com.renaser.crm.renaser_crm.shared.ports.Decision;
import com.renaser.crm.renaser_crm.shared.ports.EstadoPlantilla;
import com.renaser.crm.renaser_crm.shared.ports.PolicyGate;
import com.renaser.crm.renaser_crm.shared.ports.SolicitudEnvio;

/**
 * STAND-IN DE P2 — el {@code AllowAllPolicyGate} de la hora 0.
 *
 * <p>No comprueba consentimiento, supresión ni tope: eso es dominio de P2 y P1 tiene
 * prohibido reimplementarlo. Lo único que sí hace es <b>consultar {@link ChannelPolicy}</b>,
 * para que el paso 4-6 del gate quede ejercitado de punta a punta desde el primer día y P2
 * encuentre esa integración ya probada.
 */
public class AllowAllPolicyGate implements PolicyGate {

    private static final Logger log = LoggerFactory.getLogger(AllowAllPolicyGate.class);

    private final ChannelPolicy canal;

    public AllowAllPolicyGate(ChannelPolicy canal) {
        this.canal = canal;
    }

    @Override
    public Decision evaluar(SolicitudEnvio solicitud) {
        if (solicitud.esPlantilla()) {
            EstadoPlantilla estado = canal.estadoDe(solicitud.plantilla());
            if (estado == EstadoPlantilla.RECHAZADA) {
                return Decision.rechazado("plantilla " + solicitud.plantilla() + " RECHAZADA por Meta");
            }
        } else if (!canal.ventanaAbiertaPorTelefono(solicitud.telefono())) {
            return Decision.rechazado("texto libre sin ventana de servicio abierta");
        }
        if (!canal.tierPermite(0)) {
            return Decision.diferido("tier del numero agotado en las ultimas 24 h");
        }
        log.debug("policy.stub.autorizado origen={} plantilla={}", solicitud.origen(), solicitud.plantilla());
        return Decision.autorizado();
    }
}
