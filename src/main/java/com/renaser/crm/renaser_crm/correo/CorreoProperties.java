package com.renaser.crm.renaser_crm.correo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración del correo de la entrada, bajo {@code renaser.correo}.
 *
 * <p>El servidor SMTP en sí se configura con las propiedades estándar de Spring
 * ({@code spring.mail.*}), que valen para Gmail, Brevo, SendGrid o el correo corporativo sin
 * cambiar una línea de código. Aquí sólo va lo que es de este envío.
 *
 * @param habilitado  interruptor. Apagado, no se manda nada y no se rompe nada: el registro
 *                    sigue devolviendo su QR en la respuesta, que es la vía principal.
 * @param remitente   dirección del «De:». En Gmail tiene que ser la misma cuenta autenticada,
 *                    o el proveedor reescribe la cabecera o rechaza el envío.
 * @param nombreRemitente nombre visible junto al remitente.
 * @param responderA  dirección de respuesta, para que las dudas no caigan en un buzón muerto.
 * @param baseEntrada origen absoluto donde vive {@code /entrada}. Sin esto el enlace del correo
 *                    no lleva a ninguna parte, así que si falta se manda igual pero sólo con el QR.
 */
@ConfigurationProperties(prefix = "renaser.correo")
public record CorreoProperties(
        boolean habilitado,
        String remitente,
        String nombreRemitente,
        String responderA,
        String baseEntrada) {

    public CorreoProperties {
        nombreRemitente = nombreRemitente == null || nombreRemitente.isBlank()
                ? "RENASER" : nombreRemitente;
        baseEntrada = baseEntrada == null ? "" : baseEntrada.replaceAll("/+$", "");
    }

    public boolean tieneRemitente() {
        return remitente != null && !remitente.isBlank();
    }

    public boolean tieneBaseEntrada() {
        return !baseEntrada.isBlank();
    }
}
