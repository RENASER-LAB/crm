package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Nombres de plantilla que usa este evento. Los valores son nombres exactos de
 * {@code contracts/templates.md}; el mapeo lo fija la nota del vault.
 */
public record PlantillasEvento(String confirmacion, String recordatorio, String ubicacion,
                               String qr, String encuesta) {

    public static PlantillasEvento porDefecto() {
        return new PlantillasEvento("confirmacion_registro", "recordatorio_evento",
                "ubicacion_evento", "qr_acceso", "encuesta_post_evento");
    }
}
