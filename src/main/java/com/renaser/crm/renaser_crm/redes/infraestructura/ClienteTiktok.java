package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.TiktokProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloTiktok;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El único sitio del módulo {@code redes} que habla HTTP con TikTok (specs/007, research R1 y R5), y solo
 * con los cinco destinos de {@link EndpointTiktok}. {@code SoloLecturaTiktokTest} vigila que ninguna otra
 * clase de {@code redes} use un cliente HTTP.
 *
 * <p>Aquí está la mecánica, no el significado: devuelve el JSON de TikTok tal cual y la traducción a los
 * tipos de la aplicación es de {@code TiktokApi} (T017, después del sondeo real).
 *
 * <p>Los secretos:
 * <ul>
 *   <li>la clave de cliente, el secreto de la app, el código y el permiso de renovación van <b>en el
 *       cuerpo</b> del formulario de {@code /v2/oauth/*}, nunca en la URL [F2];</li>
 *   <li>el permiso de acceso va en {@code Authorization: Bearer}, nunca en la URL [F3][F4];</li>
 *   <li>ningún registro ni mensaje de error lleva un cuerpo, una URL con datos ni el texto de error de
 *       TikTok: solo el destino, el estado HTTP, {@code error.code} y {@code log_id}, que no son secretos y
 *       además se filtran por su forma (un código raro sale como {@code (otro)}).</li>
 * </ul>
 *
 * <p>Los errores [F9][F10]:
 * <ul>
 *   <li>un 429 ({@code rate_limit_exceeded}) o un 5xx se reintentan <b>una vez</b> tras la espera (2 s);
 *       si vuelve a fallar, {@link FalloTiktok.LimiteDeLlamadas} o {@link FalloTiktok.NoDisponible}. El
 *       <b>canje no se reintenta nunca</b>: el código es de un solo uso, y si TikTok lo gastó antes de
 *       fallar, repetirlo solo daría otro error (decisión del 13/10). Quien conecta vuelve a pulsar
 *       «Conectar»;</li>
 *   <li>un 401, o los códigos de un permiso que ya no vale ({@code access_token_invalid},
 *       {@code scope_not_authorized}, {@code scope_permission_missed}, {@code invalid_grant}), son
 *       {@link FalloTiktok.Reconectar}, con el código de TikTok para que quien llama decida si renueva;</li>
 *   <li>lo demás, y no poder conectar, es {@link FalloTiktok.NoDisponible}.</li>
 * </ul>
 * La forma del error de {@code /v2/oauth/*} (plana: {@code error}, {@code error_description},
 * {@code log_id}) y la de las lecturas (un sobre {@code error.code} / {@code error.log_id}, con
 * {@code code = "ok"} cuando todo fue bien) salen de la documentación; el sondeo (T007, V8) las confirma.
 */
public class ClienteTiktok {

    private static final Logger log = LoggerFactory.getLogger(ClienteTiktok.class);

    /** Lo que dice TikTok cuando el permiso ya no vale y hay que renovar o reconectar. */
    static final Set<String> PERMISO_NO_VALE = Set.of("access_token_invalid", "scope_not_authorized",
            "scope_permission_missed", "invalid_grant");
    static final String LIMITE = "rate_limit_exceeded";
    /** TikTok no da más de 20 vídeos por página [F4]. */
    static final int VIDEOS_POR_PAGINA = 20;

    /** Un {@code error.code} de TikTok: minúsculas, cifras, puntos y guiones bajos. */
    private static final Pattern CODIGO = Pattern.compile("[a-z0-9_.]{1,64}");
    /** Un {@code log_id}: letras y cifras. */
    private static final Pattern LOG_ID = Pattern.compile("[A-Za-z0-9]{1,64}");

    private final RestClient cliente;
    private final String base;
    private final String clientKey;
    private final String clientSecret;
    private final ObjectMapper json;
    private final Duration espera;

    /**
     * @param base         origen de la API: {@link EndpointTiktok#API}
     * @param clientKey    la clave de cliente de la app
     * @param clientSecret el secreto de la app
     * @param espera       la espera antes del único reintento; cero en las pruebas
     */
    public ClienteTiktok(RestClient cliente, String base, String clientKey, String clientSecret, ObjectMapper json,
                         Duration espera) {
        this.cliente = cliente;
        this.base = base.replaceAll("/+$", "");
        this.clientKey = clientKey == null ? "" : clientKey;
        this.clientSecret = clientSecret == null ? "" : clientSecret;
        this.json = json;
        this.espera = espera;
    }

    /** El cliente de producción, con los tiempos de {@code renaser.redes.tiktok} y 2 s antes de reintentar. */
    public static ClienteTiktok paraTiktok(TiktokProperties propiedades, ObjectMapper json) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMillis(propiedades.readTimeoutMs()));
        return new ClienteTiktok(RestClient.builder().requestFactory(fabrica).build(), EndpointTiktok.API,
                propiedades.clientKey(), propiedades.clientSecret(), json, Duration.ofSeconds(2));
    }

    // ------------------------------------------------------------------ los cinco destinos

    /**
     * {@link EndpointTiktok#CANJE}: el código de la vuelta por los permisos de la cuenta.
     *
     * @param redirectUri la misma dirección de vuelta que llevó la URL de autorización
     */
    public JsonNode canjear(String codigo, String redirectUri) {
        return llamar(EndpointTiktok.CANJE, null, formulario("code", codigo, "grant_type", "authorization_code",
                "redirect_uri", redirectUri), null);
    }

    /** {@link EndpointTiktok#RENOVACION}: un permiso de acceso nuevo (y quizá otro de renovación). */
    public JsonNode renovar(String renovacion) {
        return llamar(EndpointTiktok.RENOVACION, null, formulario("grant_type", "refresh_token", "refresh_token",
                renovacion), null);
    }

    /** {@link EndpointTiktok#RETIRADA}: retira el permiso del CRM en TikTok. */
    public void retirar(String acceso) {
        llamar(EndpointTiktok.RETIRADA, null, formulario("token", acceso), null);
    }

    /** {@link EndpointTiktok#USUARIO}: el perfil, con los campos pedidos. */
    public JsonNode usuario(String acceso, List<String> campos) {
        return llamar(EndpointTiktok.USUARIO, acceso, null, campos);
    }

    /**
     * {@link EndpointTiktok#VIDEOS}: una página de vídeos.
     *
     * @param cursor nulo para la primera página
     * @param maximo se queda entre 1 y 20
     */
    public JsonNode videos(String acceso, List<String> campos, Long cursor, int maximo) {
        Map<String, Object> cuerpo = new LinkedHashMap<>();
        cuerpo.put("max_count", Math.clamp(maximo, 1, VIDEOS_POR_PAGINA));
        if (cursor != null) cuerpo.put("cursor", cursor);
        return llamar(EndpointTiktok.VIDEOS, acceso, json.writeValueAsString(cuerpo), campos);
    }

    // ------------------------------------------------------------------ la llamada

    /** Lo que llegó: el estado HTTP y el cuerpo como texto. */
    private record Respuesta(int estado, String cuerpo) {
    }

    /**
     * @param acceso el permiso de acceso, para las lecturas; nulo en {@code /v2/oauth/*}
     * @param cuerpo el formulario o el JSON; nulo en el GET
     * @param campos los {@code fields} de la lectura; nulo en {@code /v2/oauth/*}
     */
    private JsonNode llamar(EndpointTiktok destino, String acceso, Object cuerpo, List<String> campos) {
        if (destino.esOauth() && (clientKey.isEmpty() || clientSecret.isEmpty())) throw new FalloTiktok.SinApp();
        URI uri = uri(destino, campos);

        for (int intento = 0; ; intento++) {
            Respuesta respuesta;
            try {
                respuesta = enviar(destino, uri, acceso, cuerpo);
            } catch (RestClientException e) {
                // Ni el mensaje de la excepción: podría citar la URL o lo que se mandó.
                log.warn("redes: TikTok no respondió en {} ({})", destino, e.getClass().getSimpleName());
                throw new FalloTiktok.NoDisponible("No se pudo conectar con TikTok.");
            }
            JsonNode res = leer(respuesta.cuerpo());
            if (res == null && respuesta.estado() < 500) {
                log.warn("redes: TikTok respondió algo que no es JSON en {} (HTTP {})", destino, respuesta.estado());
                throw new FalloTiktok.NoDisponible("TikTok respondió algo que no se entiende.");
            }
            if (res == null) res = json.createObjectNode();

            String codigo = codigoDeError(res);
            boolean bien = respuesta.estado() >= 200 && respuesta.estado() < 300 && codigo == null;
            if (bien) return res;

            String logId = logId(res);
            boolean reintentable = destino != EndpointTiktok.CANJE
                    && (respuesta.estado() == 429 || respuesta.estado() >= 500 || LIMITE.equals(codigo));
            if (reintentable && intento == 0) {
                log.warn("redes: TikTok respondió {} en {} (code={}, log_id={}); se reintenta", respuesta.estado(),
                        destino, limpio(codigo, CODIGO), limpio(logId, LOG_ID));
                esperar(espera);
                continue;
            }
            log.warn("redes: TikTok respondió {} en {} (code={}, log_id={})", respuesta.estado(), destino,
                    limpio(codigo, CODIGO), limpio(logId, LOG_ID));
            throw traducir(respuesta.estado(), limpio(codigo, CODIGO), limpio(logId, LOG_ID));
        }
    }

    private URI uri(EndpointTiktok destino, List<String> campos) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base).path(destino.ruta());
        if (campos != null && !campos.isEmpty()) uri.queryParam("fields", String.join(",", campos));
        return uri.build().encode().toUri();
    }

    private Respuesta enviar(EndpointTiktok destino, URI uri, String acceso, Object cuerpo) {
        RestClient.RequestHeadersSpec<?> pedido;
        if (destino.metodo() == HttpMethod.GET) {
            pedido = cliente.get().uri(uri);
        } else {
            MediaType tipo = destino.cuerpo() == EndpointTiktok.Cuerpo.JSON ? MediaType.APPLICATION_JSON
                    : MediaType.APPLICATION_FORM_URLENCODED;
            pedido = cliente.post().uri(uri).contentType(tipo).body(cuerpo);
        }
        if (!destino.esOauth()) pedido = pedido.header(HttpHeaders.AUTHORIZATION, "Bearer " + acceso);
        return pedido.exchange((p, r) -> new Respuesta(r.getStatusCode().value(),
                new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8)));
    }

    /**
     * El código de error de TikTok, o nulo si no lo hay. En las lecturas viene en un sobre
     * ({@code error.code}, que vale {@code ok} cuando todo fue bien); en {@code /v2/oauth/*}, plano
     * ({@code error}).
     */
    private static String codigoDeError(JsonNode res) {
        JsonNode error = res.path("error");
        String codigo = error.isObject() ? texto(error.path("code")) : texto(error);
        return codigo == null || codigo.isEmpty() || "ok".equals(codigo) ? null : codigo;
    }

    private static String logId(JsonNode res) {
        String dentro = texto(res.path("error").path("log_id"));
        return dentro != null ? dentro : texto(res.path("log_id"));
    }

    private static FalloTiktok traducir(int estado, String codigo, String logId) {
        if (estado == 429 || LIMITE.equals(codigo)) return new FalloTiktok.LimiteDeLlamadas(logId);
        if (estado == 401 || (codigo != null && PERMISO_NO_VALE.contains(codigo))) {
            return new FalloTiktok.Reconectar("TikTok ya no acepta el permiso de la cuenta: hay que reconectar TikTok.",
                    codigo, logId);
        }
        if (estado >= 500) return new FalloTiktok.NoDisponible("TikTok no respondió bien. Prueba más tarde.", codigo, logId);
        return new FalloTiktok.NoDisponible("TikTok devolvió un error.", codigo, logId);
    }

    /** El JSON de la respuesta; vacío si no vino nada (la retirada responde vacío [F2]); nulo si no es JSON. */
    private JsonNode leer(String cuerpo) {
        if (cuerpo == null || cuerpo.isBlank()) return json.createObjectNode();
        try {
            return json.readTree(cuerpo);
        } catch (JacksonException e) {
            return null;
        }
    }

    private static void esperar(Duration tiempo) {
        if (tiempo.isZero()) return;
        try {
            Thread.sleep(tiempo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloTiktok.NoDisponible("Se interrumpió la espera para reintentar con TikTok.");
        }
    }

    // ------------------------------------------------------------------ ayudas

    /** El formulario de {@code /v2/oauth/*}: siempre empieza por la clave de cliente y el secreto. */
    private MultiValueMap<String, String> formulario(String... pares) {
        MultiValueMap<String, String> formulario = new LinkedMultiValueMap<>();
        formulario.add("client_key", clientKey);
        formulario.add("client_secret", clientSecret);
        for (int i = 0; i < pares.length; i += 2) {
            formulario.add(pares[i], pares[i + 1] == null ? "" : pares[i + 1]);
        }
        return formulario;
    }

    private static String texto(JsonNode n) {
        return n == null || !n.isString() ? null : n.asString();
    }

    /** Solo si tiene la forma esperada: así nada raro que TikTok devuelva acaba en un registro. */
    private static String limpio(String valor, Pattern forma) {
        if (valor == null) return null;
        return forma.matcher(valor).matches() ? valor : "(otro)";
    }

    /** Ni la clave de cliente ni el secreto. */
    @Override
    public String toString() {
        return "ClienteTiktok[" + base + "]";
    }
}
