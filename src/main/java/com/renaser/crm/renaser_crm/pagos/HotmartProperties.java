package com.renaser.crm.renaser_crm.pagos;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuración del webhook de Hotmart, bajo {@code renaser.hotmart}.
 *
 * @param hottok token de verificación de la cuenta de Hotmart (Herramientas → Webhook → Autenticación).
 *               Llega en la cabecera {@code X-HOTMART-HOTTOK}. Vacío, el webhook responde 503 y no
 *               procesa nada: así queda apagado mientras no se configure.
 */
@ConfigurationProperties(prefix = "renaser.hotmart")
public record HotmartProperties(String hottok) {

    public boolean habilitado() {
        return hottok != null && !hottok.isBlank();
    }
}
