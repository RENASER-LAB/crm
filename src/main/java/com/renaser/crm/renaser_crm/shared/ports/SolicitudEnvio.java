package com.renaser.crm.renaser_crm.shared.ports;

import java.util.UUID;

/**
 * Lo que se somete a {@link PolicyGate}.
 *
 * <p>{@code origen} es un enum y no texto libre: el gate audita cada rechazo y con cadenas
 * sueltas no se puede contar ni filtrar por origen. {@code asistenteId} viaja aquí para que P2
 * no tenga que resolverlo otra vez desde el teléfono en cada evaluación.
 *
 * @param telefono    E.164
 * @param plantilla   nombre de plantilla, o {@code null} si es texto libre
 * @param texto       texto libre, o {@code null} si es plantilla
 * @param origen      quién pide el envío
 * @param asistenteId opcional; permite auditar el rechazo contra la persona
 */
public record SolicitudEnvio(
        String telefono,
        String plantilla,
        String texto,
        OrigenEnvio origen,
        UUID asistenteId) {

    public static SolicitudEnvio plantilla(String telefono, String plantilla, OrigenEnvio origen,
                                             UUID asistenteId) {
        return new SolicitudEnvio(telefono, plantilla, null, origen, asistenteId);
    }

    public static SolicitudEnvio texto(String telefono, String texto, OrigenEnvio origen,
                                         UUID asistenteId) {
        return new SolicitudEnvio(telefono, null, texto, origen, asistenteId);
    }

    public boolean esPlantilla() {
        return plantilla != null && !plantilla.isBlank();
    }
}
