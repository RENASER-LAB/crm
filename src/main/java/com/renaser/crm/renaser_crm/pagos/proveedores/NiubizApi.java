package com.renaser.crm.renaser_crm.pagos.proveedores;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El cliente HTTP de Niubiz (Pago Link Integrado), host a host: token de seguridad, crear una orden y consultarla por
 * su {@code externalId}. Sabe de red, tokens y reintentos; no sabe del núcleo de pagos (eso es {@link NiubizPasarela}).
 *
 * <p>Rutas, todas de https://desarrolladores.niubiz.com.pe (ver specs/022):
 * <ul>
 *   <li>{@code GET  {seguridad}/api.security/v1/security}: Basic usuario:clave, devuelve el token en texto plano (201).</li>
 *   <li>{@code POST {ordenes}/api.ordermgmt/api/v1/order/create/{merchantId}}.</li>
 *   <li>{@code GET  {ordenes}/api.ordermgmt/api/v1/order/query/{merchantId}/external/{externalId}}.</li>
 * </ul>
 *
 * <p>Resiliencia: tiempos de espera de conexión y lectura; red caída, tiempo agotado o 5xx se repiten
 * {@code reintentos} veces con espera creciente; un 401 renueva el token una sola vez; un 4xx de negocio no se repite.
 * Repetir una creación es seguro porque la orden se identifica por {@code externalId}, que Niubiz exige único.
 */
class NiubizApi {

    private static final Logger log = LoggerFactory.getLogger(NiubizApi.class);

    /** Lo que identifica al comercio ante Niubiz. Vive en memoria el tiempo de la llamada; jamás se guarda ni se loguea. */
    record Credenciales(String prefijo, String usuario, String claveSecreta, String merchantId) {
        @Override
        public String toString() {
            return "Credenciales[merchant=" + merchantId + "]";
        }
    }

    /** Una orden de Pago Link tal como la ve Niubiz. */
    record OrdenNiubiz(String orderId, String externalId, String status, BigDecimal amount, String currency,
                       String link, String message) {
        boolean pendiente() {
            return "PENDING".equals(status);
        }

        boolean completada() {
            return "COMPLETED".equals(status);
        }
    }

    /** Niubiz no contestó a tiempo o falló del lado de ellos, aun después de los reintentos. */
    static class PasarelaNoResponde extends RuntimeException {
        PasarelaNoResponde(String mensaje, Throwable causa) {
            super(mensaje, causa);
        }
    }

    /** Niubiz contestó que no (credenciales, comercio o datos inválidos): repetir no sirve. */
    static class PasarelaRechaza extends RuntimeException {
        PasarelaRechaza(String mensaje) {
            super(mensaje);
        }
    }

    private record Respuesta(int estado, String cuerpo) {
    }

    private record TokenGuardado(String valor, Instant venceEn) {
    }

    private final NiubizProperties propiedades;
    private final ObjectMapper json;
    private final RestClient http;
    private final java.time.Clock reloj;
    private final Map<String, TokenGuardado> tokens = new ConcurrentHashMap<>();

    NiubizApi(NiubizProperties propiedades, ObjectMapper json, java.time.Clock reloj) {
        this.propiedades = propiedades;
        this.json = json;
        this.reloj = reloj;
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(propiedades.timeoutConexion());
        fabrica.setReadTimeout(propiedades.timeoutLectura());
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    /**
     * Crea la orden de pago.
     *
     * @return la orden creada, o la que ya existía con ese {@code externalId} si sigue pendiente (idempotencia)
     */
    OrdenNiubiz crear(Credenciales c, String externalId, String descripcion, String vence, BigDecimal monto) {
        var cuerpo = json.createObjectNode().put("externalId", externalId).put("orderType", "SINGLEPAY")
                .put("description", descripcion).put("expirationDate", vence).put("amount", monto);
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseOrdenes()
                + "/api.ordermgmt/api/v1/order/create/" + c.merchantId(), json.writeValueAsBytes(cuerpo));
        OrdenNiubiz creada = r.estado() == 200 ? leerOrden(r.cuerpo(), externalId) : null;
        if (creada != null && creada.pendiente() && creada.link() != null) {
            return creada;
        }
        // Falló o ya existía (externalId repetido): si la orden está viva en Niubiz, esa es la que sirve.
        Optional<OrdenNiubiz> existente = consultar(c, externalId);
        if (existente.isPresent() && existente.get().pendiente() && existente.get().link() != null) {
            log.info("pagos.niubiz.orden_reutilizada externalId={}", externalId);
            return existente.get();
        }
        throw new PasarelaRechaza("Niubiz no creó la orden " + externalId + ": "
                + (creada != null ? creada.message() : "HTTP " + r.estado() + " " + recortar(r.cuerpo())));
    }

    /** @return vacío si Niubiz no conoce ese {@code externalId} */
    Optional<OrdenNiubiz> consultar(Credenciales c, String externalId) {
        Respuesta r = llamar(c, HttpMethod.GET, propiedades.baseOrdenes() + "/api.ordermgmt/api/v1/order/query/"
                + c.merchantId() + "/external/" + externalId, null);
        if (r.estado() == 200) {
            return Optional.ofNullable(leerOrden(r.cuerpo(), externalId));
        }
        if (r.estado() == 404 || r.estado() == 400 && r.cuerpo().toLowerCase().contains("not found")) {
            return Optional.empty();
        }
        throw new PasarelaRechaza("Niubiz no pudo consultar " + externalId + ": HTTP " + r.estado() + " "
                + recortar(r.cuerpo()));
    }

    private OrdenNiubiz leerOrden(String cuerpo, String externalId) {
        try {
            JsonNode n = json.readTree(cuerpo);
            String moneda = n.hasNonNull("currencyId") ? n.path("currencyId").asString() : "PEN";
            return new OrdenNiubiz(texto(n, "orderId"), n.hasNonNull("externalId") ? texto(n, "externalId") : externalId,
                    texto(n, "status"), n.hasNonNull("amount") ? n.path("amount").decimalValue() : null, moneda,
                    texto(n, "link"), texto(n, "message"));
        } catch (JacksonException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible: " + recortar(cuerpo));
        }
    }

    private static String texto(JsonNode n, String campo) {
        return n.hasNonNull(campo) ? n.path(campo).asString() : null;
    }

    // ------------------------------------------------------------------ red, token y reintentos

    private Respuesta llamar(Credenciales c, HttpMethod metodo, String url, byte[] cuerpo) {
        boolean tokenRenovado = false;
        for (int intento = 0; ; intento++) {
            try {
                Respuesta r = enviar(metodo, url, cuerpo, token(c));
                if (r.estado() == 401 && !tokenRenovado) {
                    tokenRenovado = true;
                    tokens.remove(c.prefijo());
                    intento--;
                    continue;
                }
                if (r.estado() >= 500) {
                    throw new PasarelaNoResponde("Niubiz respondió HTTP " + r.estado(), null);
                }
                if (r.estado() == 401 || r.estado() == 403) {
                    throw new PasarelaRechaza("Niubiz rechazó las credenciales (HTTP " + r.estado() + ")");
                }
                return r;
            } catch (PasarelaNoResponde e) {
                if (intento >= propiedades.reintentos()) {
                    throw e;
                }
                log.warn("pagos.niubiz.reintento intento={} causa={}", intento + 1, e.getMessage());
                esperar(intento);
            }
        }
    }

    private String token(Credenciales c) {
        TokenGuardado guardado = tokens.get(c.prefijo());
        if (guardado != null && reloj.instant().isBefore(guardado.venceEn())) {
            return guardado.valor();
        }
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.setBasicAuth(c.usuario(), c.claveSecreta());
        Respuesta r = ejecutar(HttpMethod.GET, propiedades.baseSeguridad() + "/api.security/v1/security", cabeceras, null);
        if (r.estado() == 401) {
            throw new PasarelaRechaza("Niubiz no aceptó el usuario y la clave del comercio " + c.merchantId());
        }
        if (r.estado() != 201 && r.estado() != 200 || r.cuerpo() == null || r.cuerpo().isBlank()) {
            throw new PasarelaNoResponde("El token de Niubiz no llegó (HTTP " + r.estado() + ")", null);
        }
        String valor = r.cuerpo().strip();
        tokens.put(c.prefijo(), new TokenGuardado(valor, reloj.instant().plus(propiedades.vigenciaToken())));
        return valor;
    }

    private Respuesta enviar(HttpMethod metodo, String url, byte[] cuerpo, String token) {
        HttpHeaders cabeceras = new HttpHeaders();
        cabeceras.set(HttpHeaders.AUTHORIZATION, token);
        cabeceras.setContentType(MediaType.APPLICATION_JSON);
        return ejecutar(metodo, url, cabeceras, cuerpo);
    }

    private Respuesta ejecutar(HttpMethod metodo, String url, HttpHeaders cabeceras, byte[] cuerpo) {
        try {
            var peticion = http.method(metodo).uri(url).headers(h -> h.addAll(cabeceras));
            if (cuerpo != null) {
                peticion.body(cuerpo);
            }
            return peticion.exchange((req, res) -> new Respuesta(res.getStatusCode().value(),
                    new String(res.getBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
        } catch (ResourceAccessException | RestClientResponseException e) {
            throw new PasarelaNoResponde("Sin respuesta de Niubiz: " + e.getClass().getSimpleName(), e);
        }
    }

    private void esperar(int intento) {
        try {
            Thread.sleep(propiedades.esperaReintento().toMillis() << intento);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PasarelaNoResponde("Interrumpido esperando a Niubiz", e);
        }
    }

    private static String recortar(String s) {
        return s == null ? "" : s.length() > 200 ? s.substring(0, 200) : s;
    }
}
