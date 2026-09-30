package com.renaser.crm.renaser_crm.campanas;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.campanas.*}. Fake ⇄ real del almacén por configuración, igual que
 * {@code renaser.agente.modo}: nunca por código.
 *
 * @param almacen           {@code disco} (dev, tests) o {@code s3}
 * @param s3Bucket          bucket de las landings (solo con {@code almacen=s3})
 * @param s3Region          región del bucket
 * @param discoDir          carpeta del almacén en disco
 * @param apiBase           origen del CRM que se escribe en el HTML final ({@code https://crm.renaser.pe});
 *                          el registro es {@code apiBase + /api/intake}. Absoluto: el HTML vivirá en otro dominio
 * @param maxBytes          tamaño máximo del HTML subido
 * @param revisionTimeoutMs presupuesto HTTP del revisor con IA (el agente corta a los 45 s)
 * @param revisionAsync     la revisión corre en otro hilo; {@code false} en tests para que sea determinista
 * @param bot               ruta del bot por campaña, enlace {@code (c:…)} y búsqueda de origen. Apagado por
 *                          defecto: el bot se comporta exactamente como antes de esta funcionalidad
 * @param consentimiento    texto y versión que acepta la persona en el HTML final
 * @param prefijoPais       prefijo para un teléfono escrito sin código de país
 * @param whatsapp          botón «Recibir mi entrada por WhatsApp» de la landing: número del bot y saludo.
 *                          Sin número, no hay botón
 */
@ConfigurationProperties(prefix = "renaser.campanas")
public record CampanasProperties(
        String almacen,
        String s3Bucket,
        String s3Region,
        String discoDir,
        String apiBase,
        Integer maxBytes,
        Integer revisionTimeoutMs,
        Boolean revisionAsync,
        Boolean bot,
        Consentimiento consentimiento,
        String prefijoPais,
        Whatsapp whatsapp) {

    public record Consentimiento(String version, String texto) {
    }

    /** @param saludo lo que va antes de {@code (slug) (c:código)} en el mensaje al bot */
    public record Whatsapp(String numero, String saludo) {
    }

    public CampanasProperties {
        almacen = almacen == null || almacen.isBlank() ? "disco" : almacen;
        discoDir = discoDir == null || discoDir.isBlank() ? "target/campanas" : discoDir;
        s3Region = s3Region == null || s3Region.isBlank() ? "us-east-1" : s3Region;
        apiBase = apiBase == null ? "" : apiBase.replaceAll("/+$", "");
        maxBytes = maxBytes == null ? 5 * 1024 * 1024 : maxBytes;
        revisionTimeoutMs = revisionTimeoutMs == null ? 50_000 : revisionTimeoutMs;
        revisionAsync = revisionAsync == null || revisionAsync;
        bot = bot != null && bot;
        prefijoPais = prefijoPais == null || prefijoPais.isBlank() ? "+51" : prefijoPais;
        String numero = whatsapp == null || whatsapp.numero() == null ? "" : whatsapp.numero().replaceAll("\\D", "");
        String saludo = whatsapp == null || whatsapp.saludo() == null || whatsapp.saludo().isBlank()
                ? "Hola, ya me registré, quiero mi entrada" : whatsapp.saludo().strip();
        whatsapp = new Whatsapp(numero, saludo);
        // El mismo texto que acepta quien se inscribe en la landing y en el chat
        // (InscripcionPorWhatsApp.CONSENTIMIENTO_*).
        consentimiento = consentimiento == null
                ? new Consentimiento("2026-09-v1",
                        "Autorizo a RENASER a enviarme por WhatsApp y correo mi entrada, los recordatorios y "
                                + "la información de esta sesión. Puedo pedir la baja en cualquier momento "
                                + "respondiendo BAJA.")
                : consentimiento;
    }

    public String endpointRegistro() {
        return apiBase + "/api/intake";
    }
}
