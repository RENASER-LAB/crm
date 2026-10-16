package com.renaser.crm.renaser_crm.redes.automatizacion.infraestructura;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.renaser.crm.renaser_crm.redes.automatizacion.AutomatizacionProperties;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@link PorteroApi} por HTTP al puerto interno del portero, con su credencial de servicio en la cabecera. */
public class ClientePortero implements PorteroApi {

    private final RestClient cliente;
    /** Para importar: leer de Meta y guardar tarda más que una consulta de salud. */
    private final RestClient lento;
    private final String base;
    private final String token;
    private final ObjectMapper json;

    public ClientePortero(RestClient cliente, String base, String token, ObjectMapper json) {
        this(cliente, cliente, base, token, json);
    }

    public ClientePortero(RestClient cliente, RestClient lento, String base, String token, ObjectMapper json) {
        this.cliente = cliente;
        this.lento = lento;
        this.base = base == null ? "" : base.replaceAll("/+$", "");
        this.token = token == null ? "" : token;
        this.json = json;
    }

    public static ClientePortero para(AutomatizacionProperties p, ObjectMapper json) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        fabrica.setReadTimeout(Duration.ofSeconds(8));
        SimpleClientHttpRequestFactory fabricaLenta = new SimpleClientHttpRequestFactory();
        fabricaLenta.setConnectTimeout(Duration.ofSeconds(2));
        fabricaLenta.setReadTimeout(Duration.ofSeconds(45));
        return new ClientePortero(RestClient.builder().requestFactory(fabrica).build(),
                RestClient.builder().requestFactory(fabricaLenta).build(), p.porteroUrl(), p.porteroToken(), json);
    }

    @Override
    public JsonNode importarRecientes(String cuenta) {
        exigir();
        try {
            return leer(lento.post().uri(base + "/interno/v1/cuentas/{c}/importar-recientes", cuenta)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange((q, r) -> cuerpo(r.getStatusCode().value(), r.getBody().readAllBytes())));
        } catch (RestClientException e) {
            throw new NoDisponible("El portero no responde.");
        }
    }

    @Override
    public JsonNode salud(String cuenta) {
        exigir();
        try {
            return leer(cliente.get().uri(base + "/interno/v1/cuentas/{c}/salud", cuenta)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .exchange((q, r) -> cuerpo(r.getStatusCode().value(), r.getBody().readAllBytes())));
        } catch (RestClientException e) {
            throw new NoDisponible("El portero no responde.");
        }
    }

    @Override
    public JsonNode simular(JsonNode cuerpo) {
        exigir();
        try {
            return leer(cliente.post().uri(base + "/interno/v1/simular").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .contentType(MediaType.APPLICATION_JSON).body(json.writeValueAsString(cuerpo))
                    .exchange((q, r) -> cuerpo(r.getStatusCode().value(), r.getBody().readAllBytes())));
        } catch (RestClientException e) {
            throw new NoDisponible("El portero no responde.");
        }
    }

    private void exigir() {
        if (base.isEmpty() || token.isEmpty()) throw new NoDisponible("El portero no está configurado.");
    }

    private static String cuerpo(int estado, byte[] bytes) {
        if (estado / 100 != 2) return "{\"__error\":" + estado + "}";
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private JsonNode leer(String texto) {
        try {
            JsonNode n = json.readTree(texto == null || texto.isBlank() ? "{}" : texto);
            if (n.has("__error")) throw new NoDisponible("El portero respondió " + n.path("__error").asInt() + ".");
            return n;
        } catch (JacksonException e) {
            throw new NoDisponible("El portero respondió algo que no se puede leer.");
        }
    }
}
