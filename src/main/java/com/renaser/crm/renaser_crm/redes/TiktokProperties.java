package com.renaser.crm.renaser_crm.redes;

import java.net.URI;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * {@code renaser.redes.tiktok.*} (specs/007, data-model §7 y research R5): fake ⇄ real de TikTok por
 * configuración, nunca por código, igual que {@link RedesProperties} con Meta.
 *
 * <p>Las variables llevan el prefijo {@code RENASER_REDES_TIKTOK_}. La clave de cliente, el secreto de
 * la app y la clave de cifrado solo viven aquí, en el servidor: nunca van a un registro, a una respuesta
 * ni al navegador (FR-003). La clave de cliente sí sale en la URL de autorización, porque OAuth lo exige,
 * pero tampoco se registra.
 *
 * <p>Sin la app completa el CRM arranca igual: TikTok sale «No disponible todavía» (FR-013) y
 * {@link #queFalta()} dice por qué, sin ningún valor.
 *
 * @param modo             {@code apagado} (por defecto), {@code tiktok} o {@code fake} (solo lo ponen
 *                         {@code application-dev.yaml} y el perfil de pruebas: producción nunca enseña la
 *                         cuenta ficticia por descuido). Vacío o cualquier otro valor cuenta como
 *                         {@code apagado}: un error al escribirlo no enciende TikTok ni tumba el arranque
 * @param clientKey        la clave de cliente de la app de TikTok
 * @param clientSecret     el secreto de la app. Secreto
 * @param redirectUri      la dirección de vuelta; tiene que coincidir con la del portal de TikTok
 * @param claveCifrado     32 bytes en base64 para cifrar los permisos de la cuenta (research R4). Secreto
 * @param fotoCron         cuándo se intenta la foto diaria, en la hora de Lima; {@code -} la apaga (pruebas)
 * @param videosMaximos    cuántos vídeos recientes se leen (research R9)
 * @param connectTimeoutMs espera para conectar con TikTok
 * @param readTimeoutMs    espera de cada respuesta de TikTok
 */
@ConfigurationProperties(prefix = "renaser.redes.tiktok")
public record TiktokProperties(
        String modo,
        String clientKey,
        String clientSecret,
        String redirectUri,
        String claveCifrado,
        String fotoCron,
        Integer videosMaximos,
        Integer connectTimeoutMs,
        Integer readTimeoutMs) {

    public static final String FAKE = "fake";
    public static final String TIKTOK = "tiktok";
    public static final String APAGADO = "apagado";

    /** La dirección de vuelta de producción (research R2), si nadie pone otra. */
    public static final String VUELTA_POR_DEFECTO = "https://crm.23-21-173-90.sslip.io/api/redes/tiktok/callback";
    /** Cada hora de 06:00 a 23:00 de Lima: la de las 06:00 es la buena y las demás, reintentos (R6). */
    public static final String FOTO_CRON_POR_DEFECTO = "0 0 6-23 * * *";

    /** Lo que TikTok admite en la dirección de vuelta [F1]: menos de 512 caracteres. */
    static final int VUELTA_MAXIMA = 512;
    /** AES-256: la clave de cifrado tiene 32 bytes. */
    static final int BYTES_CLAVE_CIFRADO = 32;

    /**
     * Los vacíos pasan a su valor por defecto: {@code deploy/compose.yaml} manda las variables vacías
     * cuando el {@code .env} no las tiene, y Spring no aplica el valor por defecto a una cadena vacía.
     */
    public TiktokProperties {
        String elegido = modo == null || modo.isBlank() ? APAGADO : modo.strip().toLowerCase(Locale.ROOT);
        modo = FAKE.equals(elegido) || TIKTOK.equals(elegido) ? elegido : APAGADO;
        clientKey = limpio(clientKey);
        clientSecret = limpio(clientSecret);
        redirectUri = redirectUri == null || redirectUri.isBlank() ? VUELTA_POR_DEFECTO : redirectUri.strip();
        claveCifrado = limpio(claveCifrado);
        fotoCron = fotoCron == null || fotoCron.isBlank() ? FOTO_CRON_POR_DEFECTO : fotoCron.strip();
        videosMaximos = videosMaximos == null || videosMaximos < 1 ? 40 : videosMaximos;
        connectTimeoutMs = connectTimeoutMs == null ? 3_000 : connectTimeoutMs;
        readTimeoutMs = readTimeoutMs == null ? 10_000 : readTimeoutMs;
    }

    public boolean esFalso() {
        return FAKE.equals(modo);
    }

    public boolean esTiktok() {
        return TIKTOK.equals(modo);
    }

    public boolean esApagado() {
        return APAGADO.equals(modo);
    }

    /**
     * Si la app de TikTok está completa: la clave de cliente, el secreto, una dirección de vuelta válida y
     * una clave de cifrado de 32 bytes. Solo importa con {@code modo=tiktok}: el falso no la necesita.
     */
    public boolean appLista() {
        return queFalta().isEmpty();
    }

    /**
     * Qué le falta a la app, en palabras para el registro de arranque: nombres de variables y reglas,
     * nunca un valor (ni siquiera la dirección de vuelta, que no es secreta pero sí larga y confusa).
     */
    public List<String> queFalta() {
        List<String> falta = new ArrayList<>();
        if (clientKey.isEmpty()) falta.add("RENASER_REDES_TIKTOK_CLIENT_KEY vacía");
        if (clientSecret.isEmpty()) falta.add("RENASER_REDES_TIKTOK_CLIENT_SECRET vacía");
        String vuelta = problemaDeVuelta(redirectUri);
        if (vuelta != null) falta.add("RENASER_REDES_TIKTOK_REDIRECT_URI " + vuelta);
        if (claveCifrado.isEmpty()) {
            falta.add("RENASER_REDES_TIKTOK_CLAVE_CIFRADO vacía");
        } else if (!claveCifradoValida()) {
            falta.add("RENASER_REDES_TIKTOK_CLAVE_CIFRADO no son 32 bytes en base64");
        }
        return falta;
    }

    /** La clave de cifrado son 32 bytes en base64, como la da {@code openssl rand -base64 32}. */
    public boolean claveCifradoValida() {
        if (claveCifrado.isEmpty()) return false;
        try {
            return Base64.getDecoder().decode(claveCifrado).length == BYTES_CLAVE_CIFRADO;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** La ruta de la dirección de vuelta ({@code /api/redes/tiktok/callback}), la que atiende el CRM. */
    public String rutaDeVuelta() {
        String porDefecto = URI.create(VUELTA_POR_DEFECTO).getPath();
        try {
            String ruta = URI.create(redirectUri).getPath();
            // Nunca la raíz: la vuelta se quedaría con «/» y la consola dejaría de abrir (T028).
            return ruta == null || ruta.isEmpty() || "/".equals(ruta) ? porDefecto : ruta;
        } catch (IllegalArgumentException e) {
            return porDefecto;
        }
    }

    /**
     * La ruta de una dirección de vuelta tal como llega de la configuración (vacía vale la de por defecto). La
     * usa {@code TiktokVueltaController} en su {@code @GetMapping}, que se resuelve antes de poder inyectar este
     * bean (T028).
     */
    public static String rutaDe(String redirectUri) {
        return new TiktokProperties(null, null, null, redirectUri, null, null, null, null, null).rutaDeVuelta();
    }

    /**
     * Las reglas de TikTok para la dirección de vuelta [F1]: absoluta, {@code https}, sin parámetros ni
     * {@code #} y de menos de 512 caracteres. Nulo si las cumple; si no, qué regla rompe.
     */
    static String problemaDeVuelta(String uri) {
        if (uri == null || uri.isEmpty()) return "vacía";
        if (uri.length() >= VUELTA_MAXIMA) return "tiene 512 caracteres o más";
        if (uri.contains("?") || uri.contains("#")) return "no puede llevar ? ni #";
        URI destino;
        try {
            destino = URI.create(uri);
        } catch (IllegalArgumentException e) {
            return "no es una dirección válida";
        }
        if (!destino.isAbsolute() || !"https".equalsIgnoreCase(destino.getScheme())) return "tiene que empezar por https://";
        if (destino.getHost() == null || destino.getHost().isEmpty()) return "no tiene dominio";
        String ruta = destino.getPath();
        if (ruta == null || ruta.isEmpty() || "/".equals(ruta)) return "no tiene ruta (p. ej. /api/redes/tiktok/callback)";
        return null;
    }

    /** Sin ningún secreto: esto puede acabar en un registro o en un mensaje de error (FR-003). */
    @Override
    public String toString() {
        return "TiktokProperties[modo=" + modo + ", clientKey=" + oculto(clientKey) + ", clientSecret="
                + oculto(clientSecret) + ", redirectUri=" + redirectUri + ", claveCifrado=" + oculto(claveCifrado)
                + ", fotoCron=" + fotoCron + ", videosMaximos=" + videosMaximos + ", connectTimeoutMs="
                + connectTimeoutMs + ", readTimeoutMs=" + readTimeoutMs + "]";
    }

    private static String oculto(String valor) {
        return valor.isEmpty() ? "(vacía)" : "***";
    }

    private static String limpio(String valor) {
        return valor == null ? "" : valor.strip();
    }
}
