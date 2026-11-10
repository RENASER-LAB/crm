package com.renaser.crm.renaser_crm.seguimiento.dominio;

import java.time.Instant;

/**
 * Lo que el CRM sabe de un interesado y de su evento (spec 031, FR-002). Todo existe hoy: no hay nada inventado.
 *
 * @param etapaDia           llegó a elegir su día en la landing (spec 026: DIA; la otra etapa es DATOS)
 * @param respuesta          lo que contestó al mensaje único del bot
 * @param pagoPendiente      tiene una orden de pago sin pagar en este evento
 * @param asistioAntes       asistió a algún evento anterior
 * @param cuposQueQuedan     cupos libres del evento; {@code null} si no tiene límite
 * @param cuentaQueConvierte la cuenta o campaña que lo trajo convierte bien (más que el umbral, con muestra suficiente)
 * @param ultimaActividad    cuándo escribió o llenó la landing por última vez
 */
public record Senales(boolean etapaDia, Respuesta respuesta, boolean pagoPendiente, boolean asistioAntes,
                      Integer cuposQueQuedan, boolean cuentaQueConvierte, Instant ultimaActividad) {

    public enum Respuesta { SI, NO, NINGUNA }
}
