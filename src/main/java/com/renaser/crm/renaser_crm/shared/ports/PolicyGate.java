package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Filtro único de salida. Implementa <b>P2</b> · consumen P1 {@code scheduling},
 * P1 {@code agentclient} y P2 {@code api}.
 *
 * <p>Seis pasos en orden ({@code docs/09-arquitectura-corregida.md} §6.2):
 * consentimiento → supresión → tope → ventana → plantilla aprobada → tier.
 * Los pasos 4–6 los resuelve con {@link ChannelPolicy}.
 *
 * <p>P1 <b>no lo implementa</b>. En perfil {@code dev} hay un stand-in temporal en
 * {@code devsupport} que cede automáticamente cuando P2 registre el real.
 */
public interface PolicyGate {

    Decision evaluar(SolicitudEnvio solicitud);
}
