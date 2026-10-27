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
        /** Yape puede tener su propio código de comercio ({@code <PREFIJO>_MERCHANT_ID_YAPE}); si no, el de siempre. */
        Credenciales paraYape(com.renaser.crm.renaser_crm.pagos.aplicacion.ResolutorSecretos secretos) {
            return secretos.valor(prefijo + "_MERCHANT_ID_YAPE").map(m -> new Credenciales(prefijo, usuario, claveSecreta, m))
                    .orElse(this);
        }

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
        // La doc marca «customer» como opcional, pero el sandbox responde «Customer cannot be null» sin él (probado el
        // 27/10/2026). Va un cliente genérico: el pagador pone sus datos en el checkout de Niubiz y así no mandamos
        // datos personales que la orden no necesita.
        cuerpo.putObject("customer").put("firstName", "Participante").put("lastName", "RENASER");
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

    // ------------------------------------------------------------------ PagoEfectivo (CIP)

    /** Un CIP creado en PagoEfectivo por Niubiz: el número que la persona paga y hasta cuándo vale. */
    record CipNiubiz(String cip, String cipUrl, String expiryDate) {
    }

    /**
     * {@code POST {seguridad}/api.pagoefectivo/v1/create/{merchantId}}. La doc solo muestra los campos del ejemplo
     * ({@code channel, email, firstName, amount, externalTransactionId}) y no documenta un campo de vencimiento: el CIP
     * vence cuando PagoEfectivo lo decide y lo devuelve en {@code expiryDate}.
     */
    CipNiubiz crearCip(Credenciales c, String externalTransactionId, BigDecimal monto, String nombre, String correo) {
        var cuerpo = json.createObjectNode().put("channel", "web").put("email", correo).put("firstName", nombre)
                // Como texto con dos decimales: con número el sandbox responde «Amount not found» (probado el 27/10/2026).
                .put("amount", monto.setScale(2, java.math.RoundingMode.UNNECESSARY).toPlainString())
                .put("externalTransactionId", externalTransactionId);
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseSeguridad() + "/api.pagoefectivo/v1/create/"
                + c.merchantId(), json.writeValueAsBytes(cuerpo));
        try {
            JsonNode n = json.readTree(r.cuerpo());
            if (r.estado() == 200 && n.hasNonNull("cip")) {
                return new CipNiubiz(n.path("cip").asString(), texto(n, "cipUrl"), texto(n, "expiryDate"));
            }
            throw new PasarelaRechaza("Niubiz no creó el CIP de " + externalTransactionId + ": HTTP " + r.estado()
                    + " " + texto(n, "errorMessage"));
        } catch (JacksonException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible al crear el CIP: HTTP " + r.estado());
        }
    }

    // ------------------------------------------------------------------ Yape sin enlace

    /** Lo que respondió la API Yape. {@code token} solo viene si el código se aceptó. */
    record RespuestaYape(boolean aceptado, String codigoAccion, String descripcion, String token, boolean duplicado) {
    }

    /** Lo que respondió la API de Autorización al cobrar el pago de Yape. */
    record Autorizacion(boolean autorizada, String codigoAccion, String descripcion, BigDecimal importe,
                        String moneda, String transaccion, String fecha) {
    }

    /**
     * Paso 1: {@code POST {seguridad}/api.yape/v2/yape/transaction/{merchant}} con el celular y el código de 6 dígitos
     * que la persona generó en su app. El código viaja solo en este cuerpo: no se guarda, no se loguea, no se reintenta.
     */
    RespuestaYape yape(Credenciales c, String purchaseNumber, BigDecimal monto, String moneda, String celular, String otp) {
        var cuerpo = json.createObjectNode().put("channel", "pasarela").put("captureType", "manual").put("countable", true);
        cuerpo.putObject("order").put("purchaseNumber", purchaseNumber).put("amount", monto).put("currency", moneda);
        cuerpo.putObject("yape").put("phoneNumber", celular).put("otp", otp);
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseSeguridad() + "/api.yape/v2/yape/transaction/"
                + c.merchantId(), json.writeValueAsBytes(cuerpo), false);
        if (r.estado() == 406) {
            return new RespuestaYape(false, "406", "petición duplicada", null, true);
        }
        try {
            JsonNode datos = json.readTree(r.cuerpo()).path("data");
            String accion = datos.hasNonNull("YAPE_ACTION_CODE") ? datos.path("YAPE_ACTION_CODE").asString() : "";
            if (r.estado() == 200 && "000".equals(accion) && datos.hasNonNull("YAPE_TRX_TOKEN")) {
                return new RespuestaYape(true, accion, texto(datos, "YAPE_ACTION_DESCRIPTION"),
                        datos.path("YAPE_TRX_TOKEN").asString(), false);
            }
            return new RespuestaYape(false, accion, texto(datos, "YAPE_ACTION_DESCRIPTION"), null, false);
        } catch (JacksonException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible al validar Yape: HTTP " + r.estado());
        }
    }

    /**
     * Paso 2: {@code POST {seguridad}/api.authorization/v3/authorization/ecommerce/{merchantId}} con el token de Yape y el
     * mismo {@code purchaseNumber}, monto y moneda. Los campos de comercio y ubicación son obligatorios en la doc
     * aunque sus ejemplos no los traen; se configuran en {@code renaser.pagos.niubiz}.
     */
    Autorizacion autorizarYape(Credenciales c, String tokenYape, String purchaseNumber, BigDecimal monto, String moneda) {
        var cuerpo = json.createObjectNode().put("channel", "pasarela").put("captureType", "manual").put("countable", true)
                .put("urlAddress", propiedades.urlComercio()).put("serviceLocationCityName", propiedades.ciudad())
                .put("serviceLocationCountrySubdivisionCode", propiedades.subdivision())
                .put("serviceLocationCountryCode", propiedades.pais())
                .put("serviceLocationPostalCode", propiedades.codigoPostal());
        cuerpo.putObject("order").put("tokenId", tokenYape).put("purchaseNumber", purchaseNumber).put("amount", monto)
                .put("currency", moneda);
        cuerpo.putObject("dataMap");
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseSeguridad()
                + "/api.authorization/v3/authorization/ecommerce/" + c.merchantId(), json.writeValueAsBytes(cuerpo), false);
        try {
            JsonNode n = json.readTree(r.cuerpo());
            JsonNode orden = n.path("order");
            JsonNode mapa = n.path("dataMap");
            String accion = orden.hasNonNull("actionCode") ? orden.path("actionCode").asString()
                    : mapa.hasNonNull("ACTION_CODE") ? mapa.path("ACTION_CODE").asString() : "";
            boolean autorizada = r.estado() == 200 && "000".equals(accion)
                    && !"Not Authorized".equalsIgnoreCase(texto(mapa, "STATUS"));
            BigDecimal importe = orden.hasNonNull("authorizedAmount") ? new BigDecimal(orden.path("authorizedAmount").asString())
                    : orden.hasNonNull("amount") ? new BigDecimal(orden.path("amount").asString()) : null;
            return new Autorizacion(autorizada, accion, texto(mapa, "ACTION_DESCRIPTION"), importe,
                    orden.hasNonNull("currency") ? orden.path("currency").asString() : moneda,
                    orden.hasNonNull("transactionId") ? orden.path("transactionId").asString() : texto(mapa, "TRANSACTION_ID"),
                    texto(orden, "transactionDate"));
        } catch (JacksonException | NumberFormatException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible al autorizar Yape: HTTP " + r.estado());
        }
    }

    // ------------------------------------------------------------------ devoluciones

    /**
     * Reversa de un cobro autorizado por nosotros (Yape): {@code POST {seguridad}/api.authorization/v3/reverse/ecommerce/
     * {merchantId}} con el número de compra y la fecha de la transacción (API de Reversa de la doc).
     */
    void reversar(Credenciales c, String purchaseNumber, String transactionDate) {
        var cuerpo = json.createObjectNode().put("channel", "pasarela");
        cuerpo.putObject("order").put("purchaseNumber", purchaseNumber).put("transactionDate", transactionDate);
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseSeguridad()
                + "/api.authorization/v3/reverse/ecommerce/" + c.merchantId(), json.writeValueAsBytes(cuerpo), false);
        try {
            JsonNode orden = json.readTree(r.cuerpo()).path("order");
            if (r.estado() == 200 && "000".equals(texto(orden, "actionCode"))) {
                return;
            }
            throw new PasarelaRechaza("Niubiz no reversó " + purchaseNumber + ": HTTP " + r.estado() + " "
                    + recortar(r.cuerpo()));
        } catch (JacksonException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible al reversar: HTTP " + r.estado());
        }
    }

    /**
     * Devolución de un pago ya abonado (solo Visa y Mastercard, hasta 6 meses): {@code POST {seguridad}/api.refund/v1/
     * refund/{merchantId}/{transactionId}} con el RUC, el motivo, una referencia única y el importe. Solo registra la
     * solicitud: cada banco la procesa a su ritmo.
     */
    void devolver(Credenciales c, String transactionId, String ruc, String motivo, String referencia, BigDecimal monto) {
        var cuerpo = json.createObjectNode().put("ruc", ruc).put("comment", motivo).put("externalReferenceId", referencia)
                .put("amount", monto);
        Respuesta r = llamar(c, HttpMethod.POST, propiedades.baseSeguridad() + "/api.refund/v1/refund/" + c.merchantId()
                + "/" + transactionId, json.writeValueAsBytes(cuerpo), false);
        try {
            JsonNode datos = json.readTree(r.cuerpo()).path("data");
            if (r.estado() == 200 && "100".equals(texto(datos, "CODERROR"))) {
                return;
            }
            throw new PasarelaRechaza("Niubiz no registró la devolución de " + referencia + ": HTTP " + r.estado() + " "
                    + texto(datos, "DSCERROR"));
        } catch (JacksonException e) {
            throw new PasarelaRechaza("Niubiz contestó algo ilegible a la devolución: HTTP " + r.estado());
        }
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
        return llamar(c, metodo, url, cuerpo, true);
    }

    /**
     * @param reintentable si es falso (cobros de Yape) un tiempo agotado o un 5xx NO se repite: no se sabe si Niubiz
     *                     llegó a cobrar, y repetirlo daría un «duplicado» que parecería un rechazo
     */
    private Respuesta llamar(Credenciales c, HttpMethod metodo, String url, byte[] cuerpo, boolean reintentable) {
        int maximo = reintentable ? propiedades.reintentos() : 0;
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
                if (intento >= maximo) {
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
