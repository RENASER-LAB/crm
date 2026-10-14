package com.renaser.crm.renaser_crm.conversationclient;

import java.util.UUID;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * La bandeja de la consola (spec 011, research R2), bajo {@code renaser.conversacion.bandeja}. Se enciende sola: si
 * el CRM ya habla con el bot para sus envíos ({@code renaser.conversacion.envios.base-url} y {@code …token}), la
 * consola usa esa misma conexión y le pregunta al bot ({@code GET /v1/consola}) en nombre de qué operador y en qué
 * cuenta actúa. El bot deja lista esa credencial por su cuenta (operador «consola», permisos, vigencia): no hay
 * script ni variables de la bandeja en el despliegue.
 *
 * <p>Sin conexión con el bot: en {@code dev}, {@link BandejaFalsa}; fuera de {@code dev}, «sin conexión».
 *
 * @param habilitada  vacío = encendida si hay conexión con el bot; {@code false} la apaga
 *                    ({@code RENASER_CONVERSACION_BANDEJA_HABILITADA=false}); {@code true} exige la conexión
 * @param token       otra credencial de servicio solo para la consola (opcional; por defecto, la de envíos)
 * @param operadorId  fija el operador «consola» en vez de preguntárselo al bot (opcional)
 * @param cuentaId    fija la cuenta en vez de preguntársela al bot (opcional)
 * @param timeoutMs   cuánto se espera al bot antes de decir «sin conexión» (3 s; máximo 10 s)
 */
@ConfigurationProperties(prefix = "renaser.conversacion.bandeja")
public record BandejaPropiedades(
        Boolean habilitada,
        String token,
        UUID operadorId,
        UUID cuentaId,
        @DefaultValue("3000") long timeoutMs) {

    public void validar() {
        if (timeoutMs <= 0 || timeoutMs > 10_000) {
            throw new IllegalArgumentException("RENASER_CONVERSACION_BANDEJA_TIMEOUT_MS debe estar entre 1 y 10000");
        }
    }

    /** Apagada a propósito ({@code habilitada=false}). */
    public boolean apagada() {
        return Boolean.FALSE.equals(habilitada);
    }

    /** Encendida a propósito ({@code habilitada=true}): sin conexión con el bot, el CRM no arranca. */
    public boolean exigida() {
        return Boolean.TRUE.equals(habilitada);
    }

    /** La credencial con la que la consola llama al bot: la propia si se configuró, si no la de envíos. */
    public String credencial(String tokenEnvios) {
        return token != null && !token.isBlank() ? token : tokenEnvios;
    }

    /** Sin la credencial: un record la imprimiría entera en cualquier log de configuración. */
    @Override
    public String toString() {
        return "BandejaPropiedades[habilitada=" + habilitada + ", operadorId=" + operadorId + ", cuentaId=" + cuentaId
                + ", timeoutMs=" + timeoutMs + "]";
    }
}
