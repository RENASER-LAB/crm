package com.renaser.crm.renaser_crm.redes.infraestructura;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.RedesProperties;
import com.renaser.crm.renaser_crm.redes.aplicacion.FalloMeta;
import com.renaser.crm.renaser_crm.redes.aplicacion.PublicacionNoExiste;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El único sitio del módulo {@code redes} que habla con la Graph API de Meta, y <b>solo con GET</b>
 * (specs/008, research R1 y R3). Es la mecánica que en la 006 era privada de {@code LectorInstagramMeta},
 * sacada para que la usen los lectores de Instagram y de Facebook sin copiarla. {@code SoloLecturaMetaTest}
 * vigila que ninguna otra clase de {@code redes} use un cliente HTTP y que esta no llame a nada que no sea
 * GET.
 *
 * <p>La clave:
 * <ul>
 *   <li>va en la cabecera {@code Authorization: Bearer}, nunca en la URL. La única excepción es
 *       {@code debug_token} ({@link #depurarClave()}), donde Meta exige la clave a inspeccionar en
 *       {@code input_token}: viaja cifrada por HTTPS y esta clase nunca registra una URL;</li>
 *   <li>se borra ({@link #borrar}) de todo mensaje de Meta o de red antes de crear una excepción o
 *       escribir un registro. También la de la página, que se pide con {@link #clavePagina} y solo vive
 *       en memoria mientras dura la lectura.</li>
 * </ul>
 *
 * <p>Los errores de Meta:
 * <ul>
 *   <li>con los códigos de límite de uso (4, 17, 32, 613 y 80001, el de las páginas) reintenta dos veces,
 *       esperando 2 s y 4 s; un corte de conexión también, un tiempo agotado no;</li>
 *   <li>el 190 es {@link FalloMeta.ClaveInvalida}, salvo con el subcódigo 2069032: ese dice que la llamada
 *       pedía la clave de la página (sondeo V6 y V12), no que la clave venció;</li>
 *   <li>el 100 con el subcódigo 33 es {@link PublicacionNoExiste}, solo en las llamadas a una publicación
 *       ({@link #getPublicacion}); en las demás es un {@link FalloMeta.NoDisponible} más;</li>
 *   <li>el resto es {@link FalloMeta.NoDisponible}, con el código y el subcódigo de Meta.</li>
 * </ul>
 */
public class ClienteGraphMeta {

    private static final Logger log = LoggerFactory.getLogger(ClienteGraphMeta.class);

    /** Los límites de uso de Meta; 80001 es el de las páginas de Facebook (research R3). */
    static final Set<Integer> LIMITE_DE_USO = Set.of(4, 17, 32, 613, 80001);
    static final int REINTENTOS = 2;
    /** El 190 que en realidad dice «esta llamada pide la clave de la página». */
    static final int PIDE_CLAVE_DE_PAGINA = 2069032;

    private final RestClient cliente;
    private final String base;
    private final String clave;
    private final ObjectMapper json;
    private final Duration espera;

    /**
     * @param base   origen de la Graph API con su versión: {@code https://graph.facebook.com/v26.0}
     * @param clave  la del usuario del sistema; vacía si el servidor no la tiene
     * @param espera la primera espera entre reintentos (la segunda es el doble); cero en las pruebas
     */
    public ClienteGraphMeta(RestClient cliente, String base, String clave, ObjectMapper json, Duration espera) {
        this.cliente = cliente;
        this.base = base.replaceAll("/+$", "");
        this.clave = clave == null ? "" : clave;
        this.json = json;
        this.espera = espera;
    }

    /** El cliente de producción, con los tiempos de {@code renaser.redes.meta} y 2 s de espera. */
    public static ClienteGraphMeta paraMeta(String base, RedesProperties.Meta meta, ObjectMapper json) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(meta.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMillis(meta.readTimeoutMs()));
        return new ClienteGraphMeta(RestClient.builder().requestFactory(fabrica).build(), base, meta.token(), json,
                Duration.ofSeconds(2));
    }

    public boolean tieneClave() {
        return !clave.isEmpty();
    }

    // ------------------------------------------------------------------ las llamadas

    /** Un GET con la clave del usuario del sistema. */
    public JsonNode get(String ruta, Map<String, String> parametros) {
        return llamar(ruta, parametros, clave, false);
    }

    /** Un GET con la clave de una página (la de {@link #clavePagina}). */
    public JsonNode get(String ruta, Map<String, String> parametros, String clavePagina) {
        return llamar(ruta, parametros, clavePagina, false);
    }

    /** Un GET a una publicación, con la clave del usuario del sistema: el 100/33 es {@link PublicacionNoExiste}. */
    public JsonNode getPublicacion(String ruta, Map<String, String> parametros) {
        return llamar(ruta, parametros, clave, true);
    }

    /** Un GET a una publicación de una página, con su clave: el 100/33 es {@link PublicacionNoExiste}. */
    public JsonNode getPublicacion(String ruta, Map<String, String> parametros, String clavePagina) {
        return llamar(ruta, parametros, clavePagina, true);
    }

    /**
     * {@code debug_token} de la clave del servidor: la única llamada que lleva una clave en la URL, porque
     * Meta la exige en {@code input_token}. Devuelve el {@code data} de la respuesta.
     */
    public JsonNode depurarClave() {
        return get("debug_token", parametros("input_token", clave)).path("data");
    }

    /**
     * La clave de una página, pedida a Meta con la del usuario del sistema. Se devuelve <b>solo en
     * memoria</b>: no se guarda en un mapa, en la copia ni en un registro (research R3).
     */
    public String clavePagina(String paginaId) {
        JsonNode token = get(paginaId, parametros("fields", "access_token")).path("access_token");
        String clavePagina = token.isString() ? token.asString() : null;
        if (clavePagina == null || clavePagina.isEmpty()) {
            log.warn("redes: Meta no dio la clave de la página {}", paginaId);
            throw new FalloMeta.NoDisponible("Meta no dio la clave de la página " + paginaId + ".");
        }
        return clavePagina;
    }

    /** {@code graph()} de {@code meta.mjs}: un GET con la clave en la cabecera y los reintentos. */
    private JsonNode llamar(String ruta, Map<String, String> parametros, String conClave, boolean publicacion) {
        if (conClave == null || conClave.isEmpty()) throw new FalloMeta.SinClave();
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base).path("/" + ruta);
        parametros.forEach(uri::queryParam);
        // build() antes que encode(): las llaves de «fields» (instagram_business_account{…}) no son variables.
        URI destino = uri.build().encode().toUri();

        for (int intento = 0; ; intento++) {
            String cuerpo;
            try {
                cuerpo = cliente.get().uri(destino).header(HttpHeaders.AUTHORIZATION, "Bearer " + conClave)
                        .exchange((pedido, respuesta) -> new String(respuesta.getBody().readAllBytes(),
                                StandardCharsets.UTF_8));
            } catch (RestClientException e) {
                String mensaje = "No se pudo conectar con Meta: " + borrar(e.getMessage(), conClave);
                // Un corte de conexión de Meta («Connection reset») suele pasar a la primera: se reintenta
                // como un límite de uso. Un tiempo agotado no, para no multiplicar la espera.
                if (intento < REINTENTOS && !esTiempoAgotado(e)) {
                    log.warn("redes: {} (reintento {})", mensaje, intento + 1);
                    esperar(espera.multipliedBy(intento + 1L));
                    continue;
                }
                log.warn("redes: {}", mensaje);
                throw new FalloMeta.NoDisponible(mensaje);
            }
            JsonNode res = leer(cuerpo);
            JsonNode error = res.path("error");
            if (error.isMissingNode() || error.isNull()) return res;

            int codigo = error.path("code").asInt(-1);
            Integer subcodigo = error.path("error_subcode").isNumber() ? error.path("error_subcode").asInt() : null;
            if (LIMITE_DE_USO.contains(codigo) && intento < REINTENTOS) {
                esperar(espera.multipliedBy(intento + 1L));
                continue;
            }
            if (codigo == 190 && !Integer.valueOf(PIDE_CLAVE_DE_PAGINA).equals(subcodigo)) {
                log.warn("redes: Meta dice que la clave venció o no es válida (190)");
                throw new FalloMeta.ClaveInvalida();
            }
            if (publicacion && codigo == 100 && Integer.valueOf(33).equals(subcodigo)) {
                log.info("redes: Meta dice que la publicación no existe o no se puede leer (100/33)");
                throw new PublicacionNoExiste();
            }
            String mensaje = borrar(error.path("message").asString("Meta devolvió un error."), conClave);
            log.warn("redes: Meta respondió con el código {}{}: {}", codigo,
                    subcodigo == null ? "" : "/" + subcodigo, mensaje);
            throw new FalloMeta.NoDisponible(mensaje, codigo, subcodigo);
        }
    }

    private JsonNode leer(String cuerpo) {
        try {
            return json.readTree(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
        } catch (JacksonException e) {
            // Nunca el cuerpo: podría repetir la clave.
            log.warn("redes: Meta respondió algo que no es JSON");
            throw new FalloMeta.NoDisponible("Respuesta inválida de Meta.");
        }
    }

    private static boolean esTiempoAgotado(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof SocketTimeoutException) return true;
        }
        return false;
    }

    private static void esperar(Duration tiempo) {
        if (tiempo.isZero()) return;
        try {
            Thread.sleep(tiempo);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta.NoDisponible("Se interrumpió la espera para reintentar con Meta.");
        }
    }

    // ------------------------------------------------------------------ ayudas

    /** Quita la clave del servidor y, si la hay, la de la página. Nunca devuelve null. */
    public String borrar(String texto, String otraClave) {
        String limpio = texto == null ? "" : texto;
        if (!clave.isEmpty()) limpio = limpio.replace(clave, "***");
        if (otraClave != null && !otraClave.isEmpty()) limpio = limpio.replace(otraClave, "***");
        return limpio;
    }

    /** Los parámetros de una llamada, en el orden en que se escriben. */
    public static Map<String, String> parametros(String... pares) {
        Map<String, String> mapa = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            mapa.put(pares[i], pares[i + 1]);
        }
        return mapa;
    }
}
