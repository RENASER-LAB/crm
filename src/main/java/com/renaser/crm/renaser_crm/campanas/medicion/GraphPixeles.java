package com.renaser.crm.renaser_crm.campanas.medicion;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * La Graph API para la medición (specs/025): <b>solo lee</b>, con {@code GET}.
 *
 * <ul>
 *   <li>{@code GET /{pixel}/stats?aggregation=event&start_time=…&end_time=…}: cuántas veces llegó cada evento al
 *       Pixel, por hora;</li>
 *   <li>{@code GET /me/adaccounts} y {@code GET /{cuenta}/adspixels}: la lista de Pixel que ve la cuenta del CRM, para
 *       el selector de la consola.</li>
 * </ul>
 *
 * <p>El token va en la cabecera {@code Authorization}, nunca en la URL, así que no aparece en los enlaces de paginado
 * ni en un registro. Los errores se resumen en un {@link FalloMeta.Motivo}: la respuesta cruda de Meta no sale de aquí.
 */
@Component
public class GraphPixeles {

    /** Un Pixel que ve la cuenta de Meta del CRM. */
    public record PixelVisto(String id, String nombre) {
    }

    /** Cuántas veces llegó un evento a un Pixel en una hora. */
    public record ConteoHora(String evento, Instant hora, long conteo) {
    }

    private static final ObjectMapper JSON = JsonMapper.builder().build();
    private static final int MAX_PAGINAS = 50;
    private static final DateTimeFormatter FECHA_META = new DateTimeFormatterBuilder()
            .appendPattern("yyyy-MM-dd'T'HH:mm:ss").appendOffset("+HHMM", "+0000").toFormatter();

    private final MetaAnunciosProperties propiedades;
    private final HttpClient http;

    public GraphPixeles(MetaAnunciosProperties propiedades) {
        this.propiedades = propiedades;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(propiedades.connectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    /** Los conteos por hora y evento de un Pixel entre {@code desde} y {@code hasta}. */
    public List<ConteoHora> conteos(String pixelId, Instant desde, Instant hasta) {
        String url = propiedades.raiz() + "/" + codificar(pixelId) + "/stats?aggregation=event&start_time="
                + desde.getEpochSecond() + "&end_time=" + hasta.getEpochSecond();
        List<ConteoHora> conteos = new ArrayList<>();
        for (JsonNode bloque : paginas(url)) {
            Instant hora = instante(bloque.path("start_time").asString(""));
            if (hora == null) {
                continue;
            }
            for (JsonNode e : bloque.path("data")) {
                String evento = e.path("value").asString("");
                if (!evento.isEmpty() && evento.length() <= 200) {
                    conteos.add(new ConteoHora(evento, hora, e.path("count").asLong(0)));
                }
            }
        }
        return conteos;
    }

    /** Los Pixel de las cuentas publicitarias del CRM (las configuradas o las que ve el token). */
    public List<PixelVisto> pixeles() {
        List<String> cuentas = propiedades.cuentas();
        if (cuentas.isEmpty()) {
            cuentas = new ArrayList<>();
            for (JsonNode c : paginas(propiedades.raiz() + "/me/adaccounts?fields=id,name&limit=100")) {
                String id = c.path("id").asString("");
                if (!id.isEmpty()) {
                    cuentas.add(id);
                }
            }
        }
        Map<String, PixelVisto> vistos = new LinkedHashMap<>();
        for (String cuenta : cuentas) {
            for (JsonNode p : paginas(propiedades.raiz() + "/" + codificar(cuenta) + "/adspixels?fields=id,name&limit=100")) {
                String id = p.path("id").asString("");
                if (!id.isEmpty()) {
                    vistos.putIfAbsent(id, new PixelVisto(id, p.path("name").asString(null)));
                }
            }
        }
        return List.copyOf(vistos.values());
    }

    /** Todos los elementos de {@code data}, siguiendo {@code paging.next} solo dentro de la misma Graph API. */
    private List<JsonNode> paginas(String primera) {
        if (!propiedades.tieneToken()) {
            throw new FalloMeta(FalloMeta.Motivo.SIN_TOKEN);
        }
        List<JsonNode> datos = new ArrayList<>();
        String url = primera;
        for (int n = 0; url != null && n < MAX_PAGINAS; n++) {
            JsonNode cuerpo = pedir(url);
            cuerpo.path("data").forEach(datos::add);
            String siguiente = cuerpo.path("paging").path("next").asString(null);
            url = siguiente != null && siguiente.startsWith(propiedades.baseUrl() + "/") ? siguiente : null;
        }
        return datos;
    }

    private JsonNode pedir(String url) {
        HttpRequest pedido = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofMillis(propiedades.readTimeoutMs()))
                .header("Authorization", "Bearer " + propiedades.token())
                .header("Accept", "application/json")
                .GET().build();
        HttpResponse<String> respuesta;
        try {
            respuesta = http.send(pedido, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new FalloMeta(FalloMeta.Motivo.NO_RESPONDE);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new FalloMeta(FalloMeta.Motivo.NO_RESPONDE);
        }
        JsonNode cuerpo;
        try {
            cuerpo = JSON.readTree(respuesta.body() == null ? "" : respuesta.body());
        } catch (RuntimeException e) {
            cuerpo = null;
        }
        if (respuesta.statusCode() / 100 != 2 || cuerpo == null || cuerpo.has("error")) {
            throw new FalloMeta(motivo(respuesta.statusCode(), cuerpo));
        }
        return cuerpo;
    }

    /**
     * 190 (token vencido o inválido) y 102 → falta conectar la cuenta; 10, 200–299, 100/33 (no existe o no se puede
     * leer) y 100 «Missing perms» → sin acceso al Pixel; lo demás (límites, 5xx, sin respuesta) → Meta no respondió.
     */
    static FalloMeta.Motivo motivo(int estado, JsonNode cuerpo) {
        JsonNode error = cuerpo == null ? null : cuerpo.path("error");
        int codigo = error == null ? -1 : error.path("code").asInt(-1);
        int subcodigo = error == null ? -1 : error.path("error_subcode").asInt(-1);
        if (codigo == 190 || codigo == 102) {
            return FalloMeta.Motivo.SIN_TOKEN;
        }
        if (codigo == 10 || (codigo >= 200 && codigo <= 299) || (codigo == 100 && subcodigo == 33)
                || (codigo == 100 && faltaPermiso(error))) {
            return FalloMeta.Motivo.SIN_ACCESO;
        }
        if (codigo < 0 && (estado == 401)) {
            return FalloMeta.Motivo.SIN_TOKEN;
        }
        if (codigo < 0 && estado == 403) {
            return FalloMeta.Motivo.SIN_ACCESO;
        }
        return FalloMeta.Motivo.NO_RESPONDE;
    }

    /**
     * Meta responde {@code (#100) Missing perms} sin subcódigo cuando el token no puede leer ese Pixel (es de otro
     * portafolio): es falta de acceso, no una caída. Visto en producción el 23 nov 2026 con dos pixeles.
     */
    private static boolean faltaPermiso(JsonNode error) {
        String mensaje = error.path("message").asString("");
        return mensaje.toLowerCase(java.util.Locale.ROOT).contains("missing perm");
    }

    private static Instant instante(String texto) {
        if (texto == null || texto.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(texto, FECHA_META).toInstant();
        } catch (RuntimeException e) {
            try {
                return OffsetDateTime.parse(texto).toInstant();
            } catch (RuntimeException otra) {
                return null;
            }
        }
    }

    private static String codificar(String parte) {
        return URLEncoder.encode(parte, StandardCharsets.UTF_8);
    }
}
