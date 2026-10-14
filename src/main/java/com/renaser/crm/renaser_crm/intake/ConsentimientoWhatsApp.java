package com.renaser.crm.renaser_crm.intake;

/**
 * El consentimiento versionado de la inscripción por WhatsApp: el mismo texto que acepta quien se
 * inscribe en la landing ({@code pase-page.ts}).
 *
 * <p>Lo publica el feed al bot de conversación ({@code conversationclient.PublicacionesConversacion}),
 * que lo muestra literal; el CRM lo vuelve a exigir al inscribir. Antes vivía en la inscripción por
 * chat del bot de Spring, que ya no existe (ver {@code docs/limpieza-bot-antiguo.md}).
 */
public final class ConsentimientoWhatsApp {

    public static final String VERSION = "2026-09-v1";
    public static final String TEXTO =
            "Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y la "
                    + "información de esta sesión. Puedo pedir la baja en cualquier momento respondiendo BAJA.";

    private ConsentimientoWhatsApp() {
    }
}
