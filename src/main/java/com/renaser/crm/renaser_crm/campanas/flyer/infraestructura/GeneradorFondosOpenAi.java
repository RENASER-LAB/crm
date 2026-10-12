package com.renaser.crm.renaser_crm.campanas.flyer.infraestructura;

import com.renaser.crm.renaser_crm.campanas.CampanasProperties;
import com.renaser.crm.renaser_crm.campanas.flyer.aplicacion.GeneradorFondos;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * {@code POST /images/generations} de OpenAI, por HTTP directo y sin SDK (R8). Una sola imagen
 * vertical, en la calidad configurada (entrevista de T042). A la escena se le añade siempre que no
 * lleve texto, logos ni personas reconocibles (FR-020). Cualquier fallo es «no disponible», nunca
 * una excepción, y la clave nunca sale en un registro.
 */
public class GeneradorFondosOpenAi implements GeneradorFondos {

    private static final Logger log = LoggerFactory.getLogger(GeneradorFondosOpenAi.class);

    static final String SIEMPRE = "\n\nSin texto, sin letras, sin logos y sin personas reconocibles."
            + " No text, no letters, no logos, no recognizable people.";

    private final RestClient cliente;
    private final CampanasProperties.Fondos config;

    public GeneradorFondosOpenAi(RestClient cliente, CampanasProperties.Fondos config) {
        this.cliente = cliente;
        this.config = config;
    }

    @Override
    public boolean disponible() {
        return config.tieneClave();
    }

    @Override
    public Resultado generar(String escena) {
        if (!config.tieneClave()) {
            return Resultado.sinLlamada("Falta la clave del servicio de imágenes");
        }
        Cuerpo cuerpo = new Cuerpo(config.modelo(), escena + SIEMPRE, config.tamano(), config.calidad(), 1);
        Respuesta r;
        try {
            r = cliente.post().uri(config.url().replaceAll("/+$", "") + "/images/generations")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + config.apiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(cuerpo).retrieve().body(Respuesta.class);
        } catch (RuntimeException e) {
            // Solo la clase y el código: ni la petición, que lleva la clave, ni el cuerpo del error, que
            // a veces la repite en parte.
            log.warn("images/generations no disponible: {}{}", e.getClass().getSimpleName(),
                    e instanceof RestClientResponseException h ? " " + h.getStatusCode().value() : "");
            return sinConexion(e) ? Resultado.sinLlamada("El servicio de imágenes no responde")
                    : Resultado.noDisponible("El servicio de imágenes no respondió", null);
        }
        Uso uso = r == null || r.usage() == null ? null : new Uso(config.modelo(), r.usage().input_tokens(),
                r.usage().input_tokens_details() == null ? null : r.usage().input_tokens_details().cached_tokens(),
                r.usage().output_tokens());
        if (r == null || r.data() == null || r.data().isEmpty() || r.data().getFirst().b64_json() == null) {
            return Resultado.noDisponible("El servicio de imágenes no devolvió ninguna imagen", uso);
        }
        try {
            return Resultado.lista(Base64.getDecoder().decode(r.data().getFirst().b64_json()), uso);
        } catch (IllegalArgumentException e) {
            return Resultado.noDisponible("El servicio de imágenes devolvió una imagen ilegible", uso);
        }
    }

    private static boolean sinConexion(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof ConnectException || t instanceof UnknownHostException || t instanceof NoRouteToHostException) {
                return true;
            }
        }
        return false;
    }

    // ---- el cuerpo y la respuesta, con los nombres de la API

    record Cuerpo(String model, String prompt, String size, String quality, int n) {
    }

    record Respuesta(List<Dato> data, UsoJson usage) {
    }

    record Dato(String b64_json) {
    }

    record UsoJson(Integer input_tokens, Integer output_tokens, Detalle input_tokens_details) {
    }

    record Detalle(Integer cached_tokens) {
    }
}
