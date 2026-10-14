package com.renaser.crm.renaser_crm.conversationclient;

import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * La bandeja de la consola (spec 011, research R2), bajo {@code renaser.conversacion.bandeja}. Apagada por
 * defecto: sin ella {@code /api/bandeja/**} responde 503 y el resto del CRM arranca igual. El origen del bot
 * es el mismo de los envíos ({@code renaser.conversacion.envios.base-url}).
 *
 * <p>Variables de despliegue: {@code RENASER_CONVERSACION_BANDEJA_HABILITADA}, {@code …_TOKEN},
 * {@code …_OPERADOR_ID}, {@code …_CUENTA_ID} y {@code …_TIMEOUT_MS}.
 *
 * @param habilitada  enciende el proxy hacia el bot
 * @param token       credencial de servicio del bot (Bearer). Solo por variable de entorno; nunca en logs
 * @param operadorId  el operador «consola» del bot («Consola del equipo»): en su nombre se toma y se responde
 * @param cuentaId    la cuenta de WhatsApp del bot que atiende la consola (una sola)
 * @param timeoutMs   cuánto se espera al bot antes de decir «sin conexión» (3 s; máximo 10 s)
 */
@ConfigurationProperties(prefix = "renaser.conversacion.bandeja")
public record BandejaPropiedades(
        @DefaultValue("false") boolean habilitada,
        String token,
        UUID operadorId,
        UUID cuentaId,
        @DefaultValue("3000") long timeoutMs) {

    /** Encendida pero incompleta no arranca: es mejor un error claro al desplegar que un 502 en cada pantalla. */
    public void validar() {
        if (!habilitada) return;
        if (token == null || token.isBlank() || operadorId == null || cuentaId == null) {
            throw new IllegalArgumentException(
                    "La bandeja encendida necesita RENASER_CONVERSACION_BANDEJA_TOKEN, _OPERADOR_ID y _CUENTA_ID");
        }
        if (timeoutMs <= 0 || timeoutMs > 10_000) {
            throw new IllegalArgumentException("RENASER_CONVERSACION_BANDEJA_TIMEOUT_MS debe estar entre 1 y 10000");
        }
    }

    /** Sin la credencial: un record la imprimiría entera en cualquier log de configuración. */
    @Override
    public String toString() {
        return "BandejaPropiedades[habilitada=" + habilitada + ", operadorId=" + operadorId + ", cuentaId=" + cuentaId
                + ", timeoutMs=" + timeoutMs + "]";
    }
}
