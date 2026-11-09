package com.renaser.crm.renaser_crm.marcas.aplicacion;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.marcas.*} (spec 029). Apagado por defecto: en producción la carga de cuentas se enciende cuando Ricardo
 * tenga los permisos de Meta aprobados (spec, regla 12).
 *
 * <p>El token es el del usuario del sistema del portafolio. Solo se lee de la configuración del servidor (variable de
 * entorno): nunca va a un registro, a una excepción ni a la API, y {@link Meta#toString()} lo oculta.
 */
@ConfigurationProperties(prefix = "renaser.marcas")
public record MarcasProperties(Meta meta) {

    public MarcasProperties {
        meta = meta == null ? new Meta(null, null, null, null, null, null, null, null, null, null) : meta;
    }

    /**
     * @param habilitado    enciende la sincronización con Meta (el botón y la tarea diaria)
     * @param modo          {@code fake} (dev y pruebas) o {@code meta} (la Graph API real)
     * @param token         clave del usuario del sistema; vacía = «falta el token»
     * @param baseUrl       origen de la Graph API con versión; vacío = {@code https://graph.facebook.com/<graphVersion>}
     * @param portafolioId  el portafolio comercial de Renaser Lab
     * @param cron          la sincronización diaria; {@code -} la apaga
     * @param falsoPermisoFaltante solo para el falso: el permiso que «falta» (los bordes que lo piden salen sin él)
     */
    public record Meta(Boolean habilitado, String modo, String token, String graphVersion, String baseUrl,
                       String portafolioId, String cron, Integer connectTimeoutMs, Integer readTimeoutMs,
                       String falsoPermisoFaltante) {

        public Meta {
            habilitado = habilitado != null && habilitado;
            modo = modo == null || modo.isBlank() ? "fake" : modo.strip();
            token = token == null ? "" : token.strip();
            graphVersion = graphVersion == null || graphVersion.isBlank() ? "v26.0" : graphVersion.strip();
            baseUrl = baseUrl == null || baseUrl.isBlank()
                    ? "https://graph.facebook.com/" + graphVersion : baseUrl.strip().replaceAll("/+$", "");
            portafolioId = portafolioId == null || portafolioId.isBlank() ? "1528892082259280" : portafolioId.strip();
            cron = cron == null || cron.isBlank() ? "0 30 4 * * *" : cron.strip();
            connectTimeoutMs = connectTimeoutMs == null ? 3_000 : connectTimeoutMs;
            readTimeoutMs = readTimeoutMs == null ? 15_000 : readTimeoutMs;
            falsoPermisoFaltante = falsoPermisoFaltante == null ? "" : falsoPermisoFaltante.strip();
        }

        public boolean conMeta() {
            return "meta".equalsIgnoreCase(modo);
        }

        /** Sin el token: esto puede acabar en un registro. */
        @Override
        public String toString() {
            return "Meta[habilitado=" + habilitado + ", modo=" + modo + ", token=" + (token.isEmpty() ? "(vacío)" : "***")
                    + ", portafolioId=" + portafolioId + "]";
        }
    }
}
