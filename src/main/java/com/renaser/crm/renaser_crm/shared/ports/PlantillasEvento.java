package com.renaser.crm.renaser_crm.shared.ports;

/**
 * Nombres de plantilla que usa este evento. Los valores son nombres exactos de
 * {@code contracts/templates.md}; el mapeo lo fija la nota del vault.
 */
public record PlantillasEvento(String confirmacion, String recordatorio, String ubicacion,
                               String qr, String encuesta) {

    /**
     * Los que valen cuando una nota del vault no declara {@code plantillas}.
     *
     * <p>Aquí decía {@code qr_acceso}, el nombre que Meta rechazó y que se renombró a
     * {@code entrada_evento}. Como todas las notas actuales sí declaran el mapeo, el fallo estaba
     * dormido — pero no del todo: {@code whatsapp_outbox} en producción conserva un rechazo con
     * motivo «Plantilla qr_acceso en estado DESCONOCIDA». Un nombre que Meta no conoce nunca puede
     * ser el valor por defecto.
     */
    public static PlantillasEvento porDefecto() {
        return new PlantillasEvento("confirmacion_registro", "recordatorio_evento",
                "ubicacion_evento", "entrada_evento", "encuesta_post_evento");
    }
}
