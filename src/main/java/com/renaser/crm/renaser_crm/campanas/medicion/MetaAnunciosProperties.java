package com.renaser.crm.renaser_crm.campanas.medicion;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.meta-anuncios.*} (specs/025): lo que registró Meta de las landings. Se lee con el token del usuario
 * del sistema «Renaser Lab Backend» (app «Renaser Command Center», {@code ads_read}), que es otro que el de WhatsApp
 * y el de Redes. El token va <b>solo</b> por variable de entorno ({@code RENASER_META_ANUNCIOS_TOKEN}) y nunca llega
 * al navegador: no sale en {@link #toString()}, ni en las respuestas, ni en los registros.
 *
 * @param token              el token; vacío = «Falta conectar la cuenta de Meta» (todo lo demás funciona)
 * @param graphVersion       la versión de la Graph API, la que ya usa el CRM
 * @param baseUrl            el origen de la Graph API; en dev, la simulada del propio CRM
 * @param cuentas            las cuentas publicitarias ({@code act_…}) de donde sale la lista de Pixel; vacío = las que ve
 *                           el token ({@code me/adaccounts})
 * @param lecturaCron        cada cuánto se lee de Meta: cada 30 minutos. {@code -} la apaga
 * @param connectTimeoutMs   espera para conectar con Meta
 * @param readTimeoutMs      espera de cada respuesta de Meta
 * @param simulada           sirve la Graph API simulada en {@code /dev/meta-graph} (solo dev y pruebas)
 */
@ConfigurationProperties(prefix = "renaser.meta-anuncios")
public record MetaAnunciosProperties(String token, String graphVersion, String baseUrl, List<String> cuentas,
                                     String lecturaCron, Integer connectTimeoutMs, Integer readTimeoutMs,
                                     Boolean simulada) {

    /** Meta solo deja leer 7 días hacia atrás: la primera lectura empieza ahí. */
    public static final int DIAS_PRIMERA_LECTURA = 7;
    /** Cada cuánto corre el trabajo programado, para decirlo en la pantalla. */
    public static final int MINUTOS_ENTRE_LECTURAS = 30;

    public MetaAnunciosProperties {
        token = token == null ? "" : token.strip();
        graphVersion = graphVersion == null || graphVersion.isBlank() ? "v26.0" : graphVersion.strip();
        baseUrl = baseUrl == null || baseUrl.isBlank() ? "https://graph.facebook.com" : baseUrl.strip().replaceAll("/+$", "");
        cuentas = cuentas == null ? List.of() : cuentas.stream().filter(c -> c != null && !c.isBlank())
                .map(String::strip).toList();
        lecturaCron = lecturaCron == null || lecturaCron.isBlank() ? "0 */30 * * * *" : lecturaCron.strip();
        connectTimeoutMs = connectTimeoutMs == null ? 3_000 : connectTimeoutMs;
        readTimeoutMs = readTimeoutMs == null ? 15_000 : readTimeoutMs;
        simulada = simulada != null && simulada;
    }

    public boolean tieneToken() {
        return !token.isEmpty();
    }

    /** {@code https://graph.facebook.com/v26.0} */
    public String raiz() {
        return baseUrl + "/" + graphVersion;
    }

    /** Sin el token: esto puede acabar en un registro. */
    @Override
    public String toString() {
        return "MetaAnuncios[token=" + (tieneToken() ? "***" : "(vacío)") + ", graphVersion=" + graphVersion
                + ", baseUrl=" + baseUrl + ", cuentas=" + cuentas + ", lecturaCron=" + lecturaCron
                + ", simulada=" + simulada + "]";
    }
}
