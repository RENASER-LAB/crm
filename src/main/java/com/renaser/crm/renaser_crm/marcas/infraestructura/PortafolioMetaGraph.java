package com.renaser.crm.renaser_crm.marcas.infraestructura;

import com.renaser.crm.renaser_crm.marcas.aplicacion.MarcasProperties;
import com.renaser.crm.renaser_crm.shared.ports.PortafolioMeta;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El adaptador real de {@link PortafolioMeta}: la Graph API de Meta, <b>solo con GET</b>, con el token del usuario del sistema
 * en la cabecera {@code Authorization} (nunca en la URL). Es un cliente propio del módulo {@code marcas}: el de {@code redes}
 * es privado de ese módulo y reintenta, mientras que aquí un límite de uso detiene el borde y no se insiste.
 *
 * <p>Bordes del portafolio ({@code /{business-id}/…}); referencia:
 * <ul>
 *   <li>{@code owned_pages} y {@code client_pages}, {@code owned_whatsapp_business_accounts} y
 *       {@code client_whatsapp_business_accounts}:
 *       https://developers.facebook.com/docs/marketing-api/reference/business/ (sección «Edges»);</li>
 *   <li>el Instagram de cada página sale del campo {@code instagram_business_account} de la página
 *       (https://developers.facebook.com/docs/instagram-platform/instagram-api-with-facebook-login), así que no hace falta
 *       otra llamada y se respetan los límites;</li>
 *   <li>los números de cada cuenta de WhatsApp: {@code /{waba-id}/phone_numbers}
 *       (https://developers.facebook.com/docs/whatsapp/business-management-api/manage-phone-numbers);</li>
 *   <li>{@code owned_ad_accounts} y {@code client_ad_accounts}: son los bordes que usa la Marketing API para las cuentas de
 *       anuncios de un portafolio; la página de referencia de Business solo documenta su escritura, así que se confirman
 *       con la primera lectura real (ver el riesgo en el PR).</li>
 * </ul>
 * Límites de uso: https://developers.facebook.com/docs/graph-api/overview/rate-limiting/ ({@code X-Business-Use-Case-Usage},
 * {@code X-App-Usage}; {@code estimated_time_to_regain_access} va en minutos; códigos 4, 17, 32, 613 y 80000 a 80014).
 *
 * <p>La paginación usa {@code paging.cursors.after} y no el {@code paging.next} de Meta, porque ese enlace trae el token.
 * Todo mensaje de error sale sin el token ({@link #sinClave}).
 */
public class PortafolioMetaGraph implements PortafolioMeta {

    private static final Logger log = LoggerFactory.getLogger(PortafolioMetaGraph.class);

    private static final Set<Integer> LIMITE_DE_USO = Set.of(4, 17, 32, 613, 80000, 80001, 80002, 80003, 80004, 80005, 80006,
            80008, 80009, 80014);
    private static final Set<Integer> PERMISOS = Set.of(3, 10, 200, 299);
    private static final List<String> CONOCIDOS = List.of("business_management", "pages_show_list", "pages_read_engagement",
            "instagram_basic", "ads_read", "whatsapp_business_management", "whatsapp_business_messaging");
    private static final Pattern PERMISO_EN_MENSAJE = Pattern.compile("\\b(" + String.join("|", CONOCIDOS) + ")\\b");
    /** A partir de aquí (porcentaje de la cuota) se deja de pedir más páginas aunque Meta no haya dicho que esperemos. */
    private static final int TOPE_DE_USO = 95;
    private static final int POR_PAGINA = 100;
    private static final int MAXIMO_DE_PAGINAS = 50;

    private final RestClient cliente;
    private final String base;
    private final String clave;
    private final String portafolio;
    private final ObjectMapper json;

    public PortafolioMetaGraph(RestClient cliente, String base, String clave, String portafolio, ObjectMapper json) {
        this.cliente = cliente;
        this.base = base.replaceAll("/+$", "");
        this.clave = clave == null ? "" : clave;
        this.portafolio = portafolio;
        this.json = json;
    }

    public static PortafolioMetaGraph paraMeta(MarcasProperties.Meta meta, ObjectMapper json) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(meta.connectTimeoutMs()));
        fabrica.setReadTimeout(Duration.ofMillis(meta.readTimeoutMs()));
        return new PortafolioMetaGraph(RestClient.builder().requestFactory(fabrica).build(), meta.baseUrl(), meta.token(),
                meta.portafolioId(), json);
    }

    @Override
    public String idPortafolio() {
        return portafolio;
    }

    @Override
    public boolean configurado() {
        return !clave.isEmpty();
    }

    // ------------------------------------------------------------------ una lectura

    /** Lo que se detiene en medio de un borde: el motivo ya armado como lectura. */
    private static final class Detenida extends RuntimeException {
        final transient Lectura lectura;

        Detenida(Lectura lectura) {
            super(null, null, false, false);
            this.lectura = lectura;
        }
    }

    private record Respuesta(int estado, JsonNode cuerpo, String usoEmpresa, String usoApp) {
    }

    @Override
    public Lectura leer(Borde borde) {
        List<Activo> activos = new ArrayList<>();
        try {
            switch (borde.tipo()) {
                case PAGINA_FACEBOOK -> leerPaginas(borde, activos);
                case NUMERO_WHATSAPP -> leerWhatsApp(borde, activos);
                default -> leerAnuncios(borde, activos);
            }
            return new Lectura(borde, Estado.COMPLETA, activos, null, 0, null);
        } catch (Detenida d) {
            Lectura l = d.lectura;
            // Lo que ya se leyó se conserva: la sincronización lo guarda aunque el borde quede a medias.
            return new Lectura(borde, l.estado(), activos, l.permisoFaltante(), l.esperaSegundos(), l.mensaje());
        }
    }

    private void leerPaginas(Borde borde, List<Activo> activos) {
        paginar(borde, "/" + portafolio + "/" + borde.ruta(),
                new String[] {"id,name,business{id,name},instagram_business_account{id,username,name}",
                        "id,name,instagram_business_account{id,username,name}"},
                nodo -> {
                    String dueno = borde.compartido() ? dueno(nodo, "business") : null;
                    String id = texto(nodo, "id");
                    if (id == null) return;
                    String nombre = textoODefecto(nodo, "name", id);
                    activos.add(new Activo(Tipo.PAGINA_FACEBOOK, id, nombre, null, null, borde.compartido(), dueno));
                    JsonNode ig = nodo.path("instagram_business_account");
                    String igId = texto(ig, "id");
                    if (igId != null) {
                        String usuario = texto(ig, "username");
                        activos.add(new Activo(Tipo.INSTAGRAM, igId, textoODefecto(ig, "name", usuario == null ? igId : usuario),
                                usuario, id, borde.compartido(), dueno));
                    }
                });
    }

    private void leerWhatsApp(Borde borde, List<Activo> activos) {
        List<JsonNode> cuentas = new ArrayList<>();
        paginar(borde, "/" + portafolio + "/" + borde.ruta(),
                new String[] {"id,name,owner_business_info{id,name}", "id,name"}, cuentas::add);
        for (JsonNode waba : cuentas) {
            String wabaId = texto(waba, "id");
            if (wabaId == null) continue;
            String dueno = borde.compartido() ? dueno(waba, "owner_business_info") : null;
            paginar(borde, "/" + wabaId + "/phone_numbers", new String[] {"id,display_phone_number,verified_name"}, nodo -> {
                String id = texto(nodo, "id");
                if (id == null) return;
                String numero = texto(nodo, "display_phone_number");
                activos.add(new Activo(Tipo.NUMERO_WHATSAPP, id, textoODefecto(nodo, "verified_name", numero == null ? id : numero),
                        numero, null, borde.compartido(), dueno));
            });
        }
    }

    private void leerAnuncios(Borde borde, List<Activo> activos) {
        paginar(borde, "/" + portafolio + "/" + borde.ruta(),
                new String[] {"id,account_id,name,account_status,business{id,name}", "id,account_id,name"}, nodo -> {
                    String id = texto(nodo, "id");
                    if (id == null) return;
                    activos.add(new Activo(Tipo.CUENTA_ANUNCIOS, id, textoODefecto(nodo, "name", id), null, null,
                            borde.compartido(), borde.compartido() ? dueno(nodo, "business") : null));
                });
    }

    /**
     * Lee todas las páginas de una lista. Con los {@code campos} más completos primero: si Meta dice que un campo no existe
     * (código 100) se vuelve a pedir con los mínimos, para no perder la carga por un dato de adorno (el dueño).
     */
    private void paginar(Borde borde, String ruta, String[] campos, java.util.function.Consumer<JsonNode> alRecibir) {
        int variante = 0;
        String despues = null;
        for (int pagina = 0; pagina < MAXIMO_DE_PAGINAS; pagina++) {
            Respuesta r = pedir(ruta, campos[variante], despues);
            JsonNode error = r.cuerpo().path("error");
            if (!error.isMissingNode() && !error.isNull()) {
                int codigo = error.path("code").asInt(-1);
                if (codigo == 100 && variante + 1 < campos.length && !hablaDePermiso(error)) {
                    variante++;
                    pagina--;
                    continue;
                }
                throw new Detenida(clasificar(borde, codigo, error, r));
            }
            if (r.estado() == 429) throw new Detenida(limite(borde, r, "Meta pidió esperar."));
            r.cuerpo().path("data").forEach(alRecibir);
            despues = texto(r.cuerpo().path("paging").path("cursors"), "after");
            boolean hayMas = despues != null && !r.cuerpo().path("paging").path("next").isMissingNode();
            int espera = esperaPedida(r);
            if (espera > 0 || (hayMas && usoAlTope(r))) {
                // Se detiene este borde; lo leído se conserva. No es «completa»: hay más y Meta pidió esperar.
                throw new Detenida(limite(borde, r, "Meta pidió esperar antes de seguir."));
            }
            if (!hayMas) return;
        }
        log.warn("marcas.meta: el borde {} tiene más de {} páginas; se cortó la lectura", borde.ruta(), MAXIMO_DE_PAGINAS);
        throw new Detenida(new Lectura(borde, Estado.ERROR, List.of(), null, 0, "La lista es demasiado larga para leerla completa."));
    }

    private Respuesta pedir(String ruta, String campos, String despues) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base).path(ruta).queryParam("fields", campos)
                .queryParam("limit", POR_PAGINA);
        if (despues != null) uri.queryParam("after", despues);
        // build() antes que encode(): las llaves de «fields» no son variables de la plantilla.
        URI destino = uri.build().encode().toUri();
        try {
            return cliente.get().uri(destino).header(HttpHeaders.AUTHORIZATION, "Bearer " + clave).exchange((pedido, resp) -> {
                String cuerpo = new String(resp.getBody().readAllBytes(), StandardCharsets.UTF_8);
                return new Respuesta(resp.getStatusCode().value(), leer(cuerpo),
                        resp.getHeaders().getFirst("X-Business-Use-Case-Usage"), resp.getHeaders().getFirst("X-App-Usage"));
            });
        } catch (RestClientException e) {
            String mensaje = "No se pudo conectar con Meta: " + sinClave(e.getMessage());
            log.warn("marcas.meta: {}", mensaje);
            throw new Detenida(new Lectura(null, Estado.ERROR, List.of(), null, 0, mensaje));
        }
    }

    private JsonNode leer(String cuerpo) {
        try {
            return json.readTree(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
        } catch (JacksonException e) {
            // Nunca el cuerpo: podría repetir la clave.
            throw new Detenida(new Lectura(null, Estado.ERROR, List.of(), null, 0, "Respuesta inválida de Meta."));
        }
    }

    // ------------------------------------------------------------------ errores y límites

    private Lectura clasificar(Borde borde, int codigo, JsonNode error, Respuesta r) {
        String mensaje = sinClave(error.path("message").asString("Meta devolvió un error."));
        log.warn("marcas.meta: borde {} respondió con el código {}", borde.ruta(), codigo);
        if (LIMITE_DE_USO.contains(codigo)) return limite(borde, r, mensaje);
        if (codigo == 190) {
            return new Lectura(borde, Estado.CLAVE_INVALIDA, List.of(), null, 0,
                    "Meta dice que el token venció o no es válido. Genera uno nuevo del usuario del sistema.");
        }
        if (PERMISOS.contains(codigo) || hablaDePermiso(error)) {
            Matcher m = PERMISO_EN_MENSAJE.matcher(mensaje);
            String permiso = m.find() ? m.group(1) : borde.permiso();
            return new Lectura(borde, Estado.PERMISO_FALTANTE, List.of(), permiso, 0,
                    "Falta el permiso " + permiso + " en la app de Meta.");
        }
        return new Lectura(borde, Estado.ERROR, List.of(), null, 0, mensaje);
    }

    private static boolean hablaDePermiso(JsonNode error) {
        String m = error.path("message").asString("").toLowerCase(java.util.Locale.ROOT);
        int c = error.path("code").asInt(-1);
        return PERMISOS.contains(c) || (c == 100 && (m.contains("permission") || m.contains("permiso")));
    }

    private Lectura limite(Borde borde, Respuesta r, String mensaje) {
        int espera = Math.max(esperaPedida(r), 0);
        return new Lectura(borde, Estado.LIMITE, List.of(), null, espera, mensaje);
    }

    /** El mayor {@code estimated_time_to_regain_access} de los encabezados, en segundos (Meta lo da en minutos). */
    private int esperaPedida(Respuesta r) {
        int minutos = 0;
        JsonNode empresa = leerEncabezado(r.usoEmpresa());
        for (JsonNode negocio : empresa) {
            for (JsonNode uso : negocio) minutos = Math.max(minutos, uso.path("estimated_time_to_regain_access").asInt(0));
        }
        return minutos * 60;
    }

    private boolean usoAlTope(Respuesta r) {
        List<JsonNode> usos = new ArrayList<>();
        leerEncabezado(r.usoEmpresa()).forEach(negocio -> negocio.forEach(usos::add));
        usos.add(leerEncabezado(r.usoApp()));
        for (JsonNode u : usos) {
            if (u.path("call_count").asInt(0) >= TOPE_DE_USO || u.path("total_time").asInt(0) >= TOPE_DE_USO
                    || u.path("total_cputime").asInt(0) >= TOPE_DE_USO) {
                return true;
            }
        }
        return false;
    }

    private JsonNode leerEncabezado(String valor) {
        if (valor == null || valor.isBlank()) return json.createObjectNode();
        try {
            return json.readTree(valor);
        } catch (JacksonException e) {
            return json.createObjectNode();
        }
    }

    // ------------------------------------------------------------------ utilidades

    private String sinClave(String texto) {
        if (texto == null) return "";
        return clave.isEmpty() ? texto : texto.replace(clave, "***");
    }

    private static String texto(JsonNode nodo, String campo) {
        JsonNode v = nodo.path(campo);
        return v.isString() && !v.asString().isBlank() ? v.asString() : null;
    }

    private static String textoODefecto(JsonNode nodo, String campo, String defecto) {
        String t = texto(nodo, campo);
        return t == null ? defecto : t;
    }

    /** El nombre del portafolio dueño; «otro portafolio» si Meta no lo da. */
    private static String dueno(JsonNode nodo, String campo) {
        String nombre = texto(nodo.path(campo), "name");
        return nombre == null ? "otro portafolio" : nombre;
    }
}
