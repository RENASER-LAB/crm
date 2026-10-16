package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El <b>único</b> sitio del módulo {@code redes} que escribe en Meta (specs/014, research R4): conectar una
 * cuenta (canjear el código por la credencial larga, ampliarla) y suscribir sus webhooks. Todo lo demás es
 * lectura. {@code SoloLecturaMetaTest} vigila que solo los métodos {@code canjear}, {@code ampliar} y
 * {@code suscribirWebhooks} de esta clase hagan POST, y que nada haga PUT, PATCH ni DELETE.
 *
 * <p>Las credenciales y los secretos de las apps nunca van en un registro, una excepción ni la URL que se
 * registra: se borran de todo mensaje antes de crear la excepción. La credencial de la cuenta viaja en la
 * cabecera {@code Authorization} salvo donde Meta exige otra cosa ({@code ig_exchange_token}, {@code debug_token}).
 */
public class ClienteOAuthMeta implements OAuthMeta {

    private static final Logger log = LoggerFactory.getLogger(ClienteOAuthMeta.class);

    static final String INSTAGRAM = "INSTAGRAM";
    static final String FACEBOOK = "FACEBOOK";
    static final String PERMISOS_INSTAGRAM = "instagram_business_basic,instagram_business_manage_comments,instagram_business_manage_messages";
    static final String PERMISOS_FACEBOOK = "pages_show_list,pages_messaging,pages_read_engagement,pages_manage_metadata,pages_read_user_content,pages_manage_engagement";
    static final String CAMPOS_INSTAGRAM = "comments,messages,messaging_postbacks,mentions";
    static final String CAMPOS_FACEBOOK = "messages,messaging_postbacks,feed,mention";

    private final RestClient cliente;
    private final AutomatizacionProperties p;
    private final ObjectMapper json;
    private final Clock reloj;

    public ClienteOAuthMeta(RestClient cliente, AutomatizacionProperties propiedades, ObjectMapper json, Clock reloj) {
        this.cliente = cliente;
        this.p = propiedades;
        this.json = json;
        this.reloj = reloj;
    }

    public static ClienteOAuthMeta paraMeta(AutomatizacionProperties propiedades, ObjectMapper json, Clock reloj) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofSeconds(10));
        return new ClienteOAuthMeta(RestClient.builder().requestFactory(fabrica).build(), propiedades, json, reloj);
    }

    private String graph() {
        return "https://graph.facebook.com/" + p.graphVersion();
    }

    private String graphInstagram() {
        return "https://graph.instagram.com/" + p.graphVersion();
    }

    private String appId(String red) {
        return INSTAGRAM.equals(red) ? p.appIdInstagram() : p.appIdFacebook();
    }

    private String secreto(String red) {
        return INSTAGRAM.equals(red) ? p.appSecretInstagram() : p.appSecretFacebook();
    }

    private void exigirApp(String red) {
        if (!AutomatizacionProperties.hay(appId(red)) || !AutomatizacionProperties.hay(secreto(red))
                || !AutomatizacionProperties.hay(p.redirectUri())) {
            throw new FalloOAuth("Falta configurar la app de Meta de " + (INSTAGRAM.equals(red) ? "Instagram" : "Facebook")
                    + " en el servidor. Mientras tanto, conecta la cuenta con la clave de larga duración.");
        }
    }

    // ------------------------------------------------------------------ OAuth

    @Override
    public String urlAutorizacion(String red, String estado) {
        exigirApp(red);
        UriComponentsBuilder uri = INSTAGRAM.equals(red)
                ? UriComponentsBuilder.fromUriString("https://www.instagram.com/oauth/authorize")
                        .queryParam("scope", PERMISOS_INSTAGRAM).queryParam("response_type", "code")
                        .queryParam("force_reauth", "true")
                : UriComponentsBuilder.fromUriString("https://www.facebook.com/" + p.graphVersion() + "/dialog/oauth")
                        .queryParam("scope", PERMISOS_FACEBOOK).queryParam("response_type", "code");
        return uri.queryParam("client_id", appId(red)).queryParam("redirect_uri", p.redirectUri())
                .queryParam("state", estado).build().encode().toUriString();
    }

    /** POST (instagram: código → corta) y GETs: la credencial larga de cada cuenta autorizada. */
    @Override
    public List<CuentaAutorizada> canjear(String red, String codigo) {
        exigirApp(red);
        if (codigo == null || codigo.isBlank()) throw new FalloOAuth("Meta no devolvió el permiso. Vuelve a intentarlo.");
        try {
            return INSTAGRAM.equals(red) ? canjearInstagram(codigo) : canjearFacebook(codigo);
        } catch (RestClientException e) {
            throw new FalloOAuth("No se pudo hablar con Meta para conectar la cuenta. Reintenta en un momento.");
        }
    }

    private List<CuentaAutorizada> canjearInstagram(String codigo) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("client_id", p.appIdInstagram());
        form.add("client_secret", p.appSecretInstagram());
        form.add("grant_type", "authorization_code");
        form.add("redirect_uri", p.redirectUri());
        form.add("code", codigo.replaceAll("#_$", ""));
        JsonNode corta = leer(cliente.post().uri("https://api.instagram.com/oauth/access_token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .exchange((q, r) -> new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8)));
        String token = texto(corta, "access_token");
        JsonNode larga = get(graphInstagramBase() + "/access_token", Map.of("grant_type", "ig_exchange_token",
                "client_secret", p.appSecretInstagram(), "access_token", token), null);
        String tokenLargo = texto(larga, "access_token");
        JsonNode yo = get(graphInstagram() + "/me", Map.of("fields", "user_id,username"), tokenLargo);
        String id = yo.path("user_id").asString(yo.path("id").asString(""));
        if (id.isBlank()) throw new FalloOAuth("Meta no dijo qué cuenta de Instagram es.");
        return List.of(new CuentaAutorizada(INSTAGRAM, id, yo.path("username").asString(id), tokenLargo,
                reloj.instant().plusSeconds(larga.path("expires_in").asLong(5_184_000))));
    }

    private String graphInstagramBase() {
        return "https://graph.instagram.com";
    }

    private List<CuentaAutorizada> canjearFacebook(String codigo) {
        JsonNode corta = get(graph() + "/oauth/access_token", Map.of("client_id", p.appIdFacebook(),
                "client_secret", p.appSecretFacebook(), "redirect_uri", p.redirectUri(), "code", codigo), null);
        JsonNode larga = get(graph() + "/oauth/access_token", Map.of("grant_type", "fb_exchange_token",
                "client_id", p.appIdFacebook(), "client_secret", p.appSecretFacebook(),
                "fb_exchange_token", texto(corta, "access_token")), null);
        // Con una credencial de usuario de larga duración, la de cada Página no vence.
        JsonNode paginas = get(graph() + "/me/accounts", Map.of("fields", "id,name,access_token", "limit", "100"),
                texto(larga, "access_token"));
        List<CuentaAutorizada> cuentas = new ArrayList<>();
        for (JsonNode pagina : paginas.path("data")) {
            String token = pagina.path("access_token").asString("");
            if (token.isBlank()) continue;
            cuentas.add(new CuentaAutorizada(FACEBOOK, pagina.path("id").asString(), pagina.path("name").asString(), token, null));
        }
        if (cuentas.isEmpty()) throw new FalloOAuth("Esa persona no administra ninguna Página, o no dio el permiso.");
        return cuentas;
    }

    /** GET de renovación. Instagram se alarga con ig_refresh_token; la de una Página no vence. */
    @Override
    public CuentaAutorizada ampliar(String red, String idExterno, String usuario, String credencial) {
        if (!INSTAGRAM.equals(red)) return new CuentaAutorizada(red, idExterno, usuario, credencial, null);
        try {
            JsonNode r = get(graphInstagramBase() + "/refresh_access_token",
                    Map.of("grant_type", "ig_refresh_token", "access_token", credencial), null);
            return new CuentaAutorizada(red, idExterno, usuario, texto(r, "access_token"),
                    reloj.instant().plusSeconds(r.path("expires_in").asLong(5_184_000)));
        } catch (RestClientException e) {
            throw new FalloOAuth("No se pudo renovar la clave con Meta. Reintenta en un momento.");
        }
    }

    @Override
    public EstadoToken depurar(String red, String credencial) {
        try {
            if (INSTAGRAM.equals(red)) {
                // Instagram Login no tiene debug_token público: /me responde 190 si la clave ya no sirve.
                JsonNode yo = get(graphInstagram() + "/me", Map.of("fields", "user_id"), credencial);
                return yo.path("error").isMissingNode()
                        ? new EstadoToken(true, null, List.of(), null)
                        : new EstadoToken(false, null, List.of(), motivo(yo.path("error")));
            }
            exigirApp(red);
            // El secreto de la app va en la cabecera, no en la dirección; solo `input_token` viaja en la consulta (Meta lo pide así).
            JsonNode d = get(graph() + "/debug_token", Map.of("input_token", credencial),
                    p.appIdFacebook() + "|" + p.appSecretFacebook()).path("data");
            boolean valido = d.path("is_valid").asBoolean(false);
            long vence = d.path("expires_at").asLong(0);
            List<String> permisos = new ArrayList<>();
            d.path("scopes").forEach(s -> permisos.add(s.asString()));
            return new EstadoToken(valido, vence > 0 ? java.time.Instant.ofEpochSecond(vence) : null, permisos,
                    valido ? null : motivo(d.path("error")));
        } catch (RestClientException e) {
            throw new FalloOAuth("No se pudo consultar a Meta. Se vuelve a intentar en la próxima hora.");
        }
    }

    /** POST: suscribe los campos del webhook de la cuenta. */
    @Override
    public boolean suscribirWebhooks(String red, String idExterno, String credencial) {
        String url = INSTAGRAM.equals(red)
                ? graphInstagram() + "/" + idExterno + "/subscribed_apps"
                : graph() + "/" + idExterno + "/subscribed_apps";
        var form = new LinkedMultiValueMap<String, String>();
        form.add("subscribed_fields", INSTAGRAM.equals(red) ? CAMPOS_INSTAGRAM : CAMPOS_FACEBOOK);
        try {
            String cuerpo = cliente.post().uri(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + credencial)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .exchange((q, r) -> new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8));
            return leer(cuerpo).path("success").asBoolean(false);
        } catch (RestClientException e) {
            log.warn("redes.oauth: no se pudo suscribir los webhooks de {}:{}", red, idExterno);
            return false;
        }
    }

    // ------------------------------------------------------------------ mecánica

    private JsonNode get(String base, Map<String, String> parametros, String credencial) {
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base);
        new LinkedHashMap<>(parametros).forEach(uri::queryParam);
        URI destino = uri.build().encode().toUri();
        var pedido = cliente.get().uri(destino);
        if (credencial != null) pedido = pedido.header(HttpHeaders.AUTHORIZATION, "Bearer " + credencial);
        String cuerpo = pedido.exchange((q, r) -> new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8));
        JsonNode res = leer(cuerpo);
        JsonNode error = res.path("error");
        if (!error.isMissingNode() && !error.isNull() && !base.endsWith("/me") && !base.endsWith("/debug_token")) {
            throw new FalloOAuth(motivo(error));
        }
        return res;
    }

    private JsonNode leer(String cuerpo) {
        try {
            return json.readTree(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
        } catch (JacksonException e) {
            throw new FalloOAuth("Meta respondió algo que no se puede leer.");
        }
    }

    private String texto(JsonNode n, String campo) {
        String valor = n.path(campo).asString("");
        if (valor.isBlank()) {
            JsonNode error = n.path("error");
            throw new FalloOAuth(error.isMissingNode() ? "Meta no devolvió la clave de la cuenta." : motivo(error));
        }
        return valor;
    }

    /** Un mensaje llano; nunca el texto crudo de Meta, que podría repetir una clave. */
    private static String motivo(JsonNode error) {
        int codigo = error.path("code").asInt(-1);
        return switch (codigo) {
            case 190, 10, 200 -> "Meta dice que la clave venció o ya no tiene permiso (" + codigo + "). Reconecta la cuenta.";
            case 4, 17, 32, 613, 80001 -> "Meta pide esperar un momento (límite de uso).";
            default -> "Meta rechazó la solicitud" + (codigo > 0 ? " (código " + codigo + ")" : "") + ".";
        };
    }
}
