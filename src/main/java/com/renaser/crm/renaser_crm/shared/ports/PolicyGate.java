package com.renaser.crm.renaser_crm.shared.ports;

/**
 * <b>Punto único de salida.</b> Ningún mensaje sale sin pasar por aquí.
 *
 * <p>Implementa <b>P2</b> ({@code policy/PolicyGateImpl}). Consumen <b>P1</b> {@code scheduling/} y
 * {@code agentclient/}, y <b>P2</b> {@code api/}.
 *
 * <p>Seis pasos, en este orden, cortando en el primero que falle y auditando todo rechazo con su
 * motivo:
 * <ol>
 *   <li>consentimiento aceptado y vigente</li>
 *   <li>teléfono fuera de {@code supresion_global}</li>
 *   <li>tope de mensajes del día ({@code tope_mensajes_dia} del evento)</li>
 *   <li>ventana de 24 h ({@link ChannelPolicy#ventanaAbierta})</li>
 *   <li>plantilla aprobada ({@link ChannelPolicy#estadoDe})</li>
 *   <li>tier ({@link ChannelPolicy#tierPermite})</li>
 * </ol>
 */
public interface PolicyGate {

    Decision evaluar(SolicitudEnvio solicitud);
}
