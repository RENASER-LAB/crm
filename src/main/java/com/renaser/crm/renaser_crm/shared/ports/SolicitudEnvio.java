package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Lo que se quiere mandar. Entrada de {@link PolicyGate#evaluar(SolicitudEnvio)}.
 *
 * <p>Definición congelada en {@code docs/13-plan-integracion.md} §2.4:
 * {@code SolicitudEnvio{telefono, plantilla?, texto?, origen}}.
 *
 * @param telefono  destinatario en E.164 (ej. {@code +51999888777}). Obligatorio.
 * @param plantilla nombre exacto de {@code contracts/templates.md}, o {@code null} si es texto libre.
 * @param texto     cuerpo libre, o {@code null} si es plantilla.
 * @param origen    quién pide el envío, para la auditoría: {@code SCHEDULING}, {@code AGENTE},
 *                  {@code API}, {@code MANUAL}. Texto libre a propósito: lo fija el consumidor.
 */
public record SolicitudEnvio(String telefono, String plantilla, String texto, String origen) {

    public static SolicitudEnvio plantilla(String telefono, String plantilla, String origen) {
        return new SolicitudEnvio(telefono, plantilla, null, origen);
    }

    public static SolicitudEnvio texto(String telefono, String texto, String origen) {
        return new SolicitudEnvio(telefono, null, texto, origen);
    }

    public boolean esPlantilla() {
        return plantilla != null && !plantilla.isBlank();
    }
}
