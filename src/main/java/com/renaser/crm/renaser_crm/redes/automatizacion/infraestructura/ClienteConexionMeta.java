package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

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
 * El <b>único</b> sitio del módulo {@code redes} que escribe en Meta (specs/014, research R4): suscribir la app a una
 * Página. Todo lo demás es lectura. {@code SoloLecturaMetaTest} vigila que solo {@code suscribirWebhooks} haga POST y
 * que nada haga PUT, PATCH ni DELETE.
 *
 * <p>Todo va por {@code graph.facebook.com} con la credencial en la cabecera {@code Authorization}: nunca en la
 * dirección, en un registro ni en una excepción (el texto de error de Meta no se repite: podría traerla).
 *
 * <p>Documentación: developers.facebook.com/docs/instagram-platform/instagram-api-with-facebook-login/get-started
 * ({@code /me/accounts}, {@code instagram_business_account}) y
 * developers.facebook.com/docs/graph-api/reference/page/subscribed_apps.
 */
public class ClienteConexionMeta implements ConexionMeta {

    private static final Logger log = LoggerFactory.getLogger(ClienteConexionMeta.class);

    static final String INSTAGRAM = "INSTAGRAM";
    static final String FACEBOOK = "FACEBOOK";
    /**
     * Campos de la Página. Una misma suscripción sirve a Facebook y a su Instagram vinculado: los campos propios del
     * objeto {@code instagram} (comments, messages, messaging_postbacks, mentions) se eligen en el panel de
     * Webhooks de la app, no aquí (Meta: «no puedes usar subscribed_fields para Instagram»).
     */
    static final String CAMPOS_PAGINA = "messages,messaging_postbacks,feed,mention";
    static final String CAMPOS_CUENTAS = "id,name,access_token,instagram_business_account{id,username}";

    private final RestClient cliente;
    private final AutomatizacionProperties p;
    private final ObjectMapper json;

    public ClienteConexionMeta(RestClient cliente, AutomatizacionProperties propiedades, ObjectMapper json) {
        this.cliente = cliente;
        this.p = propiedades;
        this.json = json;
    }

    public static ClienteConexionMeta paraMeta(AutomatizacionProperties propiedades, ObjectMapper json) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(3));
        fabrica.setReadTimeout(Duration.ofSeconds(10));
        return new ClienteConexionMeta(RestClient.builder().requestFactory(fabrica).build(), propiedades, json);
    }

    private String graph() {
        return "https://graph.facebook.com/" + p.graphVersion();
    }

    // ------------------------------------------------------------------ lectura

    @Override
    public List<CuentaDelToken> cuentas(String red, String tokenSistema) {
        JsonNode r;
        try {
            r = get(graph() + "/me/accounts", "fields=" + CAMPOS_CUENTAS + "&limit=100", tokenSistema);
        } catch (RestClientException e) {
            throw new FalloMeta("No se pudo hablar con Meta. Reintenta en un momento.");
        }
        List<CuentaDelToken> cuentas = new ArrayList<>();
        for (JsonNode pagina : r.path("data")) {
            String paginaId = pagina.path("id").asString("");
            String nombre = pagina.path("name").asString(paginaId);
            String token = pagina.path("access_token").asString("");
            if (paginaId.isBlank() || token.isBlank()) continue;
            if (FACEBOOK.equals(red)) {
                cuentas.add(new CuentaDelToken(FACEBOOK, paginaId, nombre, paginaId, nombre, token));
                continue;
            }
            JsonNode ig = pagina.path("instagram_business_account");
            String igId = ig.path("id").asString("");
            if (igId.isBlank()) continue;
            cuentas.add(new CuentaDelToken(INSTAGRAM, igId, ig.path("username").asString(igId), paginaId, nombre, token));
        }
        return cuentas;
    }

    @Override
    public Optional<List<String>> permisos(String tokenSistema) {
        try {
            JsonNode r = getSinFallar(graph() + "/me/permissions", "limit=200", tokenSistema);
            if (!r.path("error").isMissingNode() || !r.path("data").isArray() || r.path("data").isEmpty()) {
                return Optional.empty();
            }
            List<String> concedidos = new ArrayList<>();
            for (JsonNode d : r.path("data")) {
                if ("granted".equals(d.path("status").asString(""))) concedidos.add(d.path("permission").asString(""));
            }
            return Optional.of(concedidos);
        } catch (RestClientException e) {
            return Optional.empty();
        }
    }

    @Override
    public EstadoToken verificar(String red, String idExterno, String tokenPagina) {
        try {
            JsonNode r = INSTAGRAM.equals(red)
                    ? getSinFallar(graph() + "/" + idExterno, "fields=username", tokenPagina)
                    : getSinFallar(graph() + "/me", "fields=id", tokenPagina);
            return r.path("error").isMissingNode() ? new EstadoToken(true, null)
                    : new EstadoToken(false, motivo(r.path("error")));
        } catch (RestClientException e) {
            throw new FalloMeta("No se pudo consultar a Meta. Se vuelve a intentar en la próxima hora.");
        }
    }

    // ------------------------------------------------------------------ escritura

    @Override
    public boolean suscribirWebhooks(String paginaId, String tokenPagina) {
        var form = new LinkedMultiValueMap<String, String>();
        form.add("subscribed_fields", CAMPOS_PAGINA);
        try {
            String cuerpo = cliente.post().uri(graph() + "/" + paginaId + "/subscribed_apps")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenPagina)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .exchange((q, r) -> new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8));
            return leer(cuerpo).path("success").asBoolean(false);
        } catch (RestClientException e) {
            log.warn("redes.meta: no se pudo suscribir los webhooks de la Página {}", paginaId);
            return false;
        }
    }

    // ------------------------------------------------------------------ mecánica

    private JsonNode get(String base, String consulta, String credencial) {
        JsonNode res = getSinFallar(base, consulta, credencial);
        JsonNode error = res.path("error");
        if (!error.isMissingNode() && !error.isNull()) throw new FalloMeta(motivo(error));
        return res;
    }

    private JsonNode getSinFallar(String base, String consulta, String credencial) {
        URI destino = UriComponentsBuilder.fromUriString(base).query(consulta).build().encode().toUri();
        String cuerpo = cliente.get().uri(destino).header(HttpHeaders.AUTHORIZATION, "Bearer " + credencial)
                .exchange((q, r) -> new String(r.getBody().readAllBytes(), StandardCharsets.UTF_8));
        return leer(cuerpo);
    }

    private JsonNode leer(String cuerpo) {
        try {
            return json.readTree(cuerpo == null || cuerpo.isBlank() ? "{}" : cuerpo);
        } catch (JacksonException e) {
            throw new FalloMeta("Meta respondió algo que no se puede leer.");
        }
    }

    /** Un mensaje llano; nunca el texto crudo de Meta, que podría repetir una clave. */
    private static String motivo(JsonNode error) {
        int codigo = error.path("code").asInt(-1);
        return switch (codigo) {
            case 190, 10, 200 -> "Meta dice que el token venció o ya no tiene permiso (" + codigo + "). Pega uno nuevo.";
            case 4, 17, 32, 613, 80001 -> "Meta pide esperar un momento (límite de uso).";
            default -> "Meta rechazó la solicitud" + (codigo > 0 ? " (código " + codigo + ")" : "") + ".";
        };
    }
}
