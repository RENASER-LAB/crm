package com.renaser.crm.renaser_crm.shared;

/**
 * El consentimiento versionado de la casilla de la landing (specs/026): además de la entrada y los recordatorios, cubre
 * escribirle a quien dejó sus datos y no se registró. La inscripción por chat conserva el suyo
 * ({@code intake.ConsentimientoWhatsApp}). Lo usa la configuración de la landing y lo exige el endpoint de interesados.
 */
public final class ConsentimientoLanding {

    public static final String VERSION = "2026-11-v1";
    public static final String TEXTO =
            "Autorizo a RENASER a escribirme por WhatsApp y correo sobre estas sesiones: mi entrada, los "
                    + "recordatorios y ayuda para completar mi inscripción. Puedo pedir la baja en cualquier "
                    + "momento respondiendo BAJA.";

    private ConsentimientoLanding() {
    }
}
