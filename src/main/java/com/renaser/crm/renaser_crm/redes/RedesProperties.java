package com.renaser.crm.renaser_crm.redes;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.redes.*} (specs/006, research R2). Fake ⇄ real del lector de Instagram por
 * configuración, igual que {@code renaser.agente.modo}: nunca por código.
 *
 * <p>Las variables llevan el prefijo {@code RENASER_REDES_} para no chocar con las {@code META_*} de
 * WhatsApp: es otra app de Meta, con otra clave y otros permisos.
 *
 * @param modo {@code fake} (por defecto, y en dev y tests) o {@code meta}
 * @param meta la conexión con la Graph API; solo se lee con {@code modo=meta}
 */
@ConfigurationProperties(prefix = "renaser.redes")
public record RedesProperties(String modo, Meta meta) {

    /**
     * @param token            clave del usuario del sistema de la app «Renaser Command Center». Vacía no
     *                         impide arrancar: la sección dice que falta (spec, casos borde)
     * @param graphVersion     versión de la Graph API, la del tablero de partida
     * @param cuentaPorDefecto igId que se abre la primera vez; vacío, la de {@code renaser.consulting} o
     *                         la primera que lea la clave
     * @param connectTimeoutMs espera para conectar con Meta
     * @param readTimeoutMs    espera de cada respuesta de Meta
     */
    public record Meta(
            String token,
            String graphVersion,
            String cuentaPorDefecto,
            Integer connectTimeoutMs,
            Integer readTimeoutMs) {

        public Meta {
            token = token == null ? "" : token.strip();
            graphVersion = graphVersion == null || graphVersion.isBlank() ? "v26.0" : graphVersion.strip();
            cuentaPorDefecto = cuentaPorDefecto == null ? "" : cuentaPorDefecto.strip();
            connectTimeoutMs = connectTimeoutMs == null ? 3_000 : connectTimeoutMs;
            readTimeoutMs = readTimeoutMs == null ? 10_000 : readTimeoutMs;
        }

        public boolean tieneClave() {
            return !token.isEmpty();
        }

        /** Sin la clave: esto puede acabar en un registro o en un mensaje de error (FR-005). */
        @Override
        public String toString() {
            return "Meta[token=" + (tieneClave() ? "***" : "(vacía)") + ", graphVersion=" + graphVersion
                    + ", cuentaPorDefecto=" + cuentaPorDefecto + ", connectTimeoutMs=" + connectTimeoutMs
                    + ", readTimeoutMs=" + readTimeoutMs + "]";
        }
    }

    public RedesProperties {
        modo = modo == null || modo.isBlank() ? "fake" : modo.strip();
        meta = meta == null ? new Meta(null, null, null, null, null) : meta;
    }

    public boolean conMeta() {
        return "meta".equals(modo);
    }
}
