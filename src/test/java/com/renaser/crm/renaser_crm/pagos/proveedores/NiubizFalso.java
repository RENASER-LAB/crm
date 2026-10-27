package com.renaser.crm.renaser_crm.pagos.proveedores;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Un Niubiz de mentira sobre HTTP real (specs/022), con las rutas, cabeceras y formas de respuesta de la documentación
 * de Pago Link Integrado. Guarda las órdenes, emite tokens, y permite pagarlas, cambiarles el monto o hacerlo fallar.
 */
public class NiubizFalso implements AutoCloseable {

    public static final String USUARIO = "integraciones@niubiz.test";
    public static final String CLAVE = "clave-de-prueba";
    public static final String MERCHANT = "456879852";

    public record Orden(String orderId, String externalId, BigDecimal amount, String status, String link,
                        String expirationDate) {
        Orden con(String estado) {
            return new Orden(orderId, externalId, amount, estado, link, expirationDate);
        }

        Orden con(BigDecimal monto) {
            return new Orden(orderId, externalId, monto, status, link, expirationDate);
        }
    }

    private final ObjectMapper json = JsonMapper.builder().build();
    private final HttpServer servidor;
    private final Map<String, Orden> ordenes = new ConcurrentHashMap<>();
    private final AtomicInteger tokensEmitidos = new AtomicInteger();
    private final AtomicInteger llamadasCrear = new AtomicInteger();
    private final AtomicInteger llamadasConsulta = new AtomicInteger();
    private final List<String> cuerposCrear = new ArrayList<>();
    private volatile String tokenVigente = null;
    private volatile int fallos5xxPendientes = 0;
    private volatile int tokensRevocados = 0;

    public NiubizFalso() {
        try {
            servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        servidor.createContext("/api.security/v1/security", this::seguridad);
        servidor.createContext("/api.ordermgmt/api/v1/order/create/" + MERCHANT, this::crear);
        servidor.createContext("/api.ordermgmt/api/v1/order/query/" + MERCHANT + "/external/", this::consultar);
        servidor.start();
    }

    public String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    // ------------------------------------------------------------------ lo que hace «la persona» y «el banco»

    public void pagar(String externalId) {
        ordenes.computeIfPresent(externalId, (k, o) -> o.con("COMPLETED"));
    }

    public void cambiarMonto(String externalId, String monto) {
        ordenes.computeIfPresent(externalId, (k, o) -> o.con(new BigDecimal(monto).setScale(2)));
    }

    public void expirar(String externalId) {
        ordenes.computeIfPresent(externalId, (k, o) -> o.con("EXPIRED"));
    }

    /** Las próximas {@code n} llamadas a órdenes responden 503. */
    public void fallar(int n) {
        fallos5xxPendientes = n;
    }

    /** El token vigente deja de valer: la siguiente llamada con él recibe 401. */
    public void revocarToken() {
        tokenVigente = null;
        tokensRevocados++;
    }

    /** Vuelve a cero lo que guarda y cuenta (los tests comparten el servidor). */
    public void reiniciar() {
        ordenes.clear();
        cuerposCrear.clear();
        fallos5xxPendientes = 0;
        tokenVigente = null;
    }

    public Orden orden(String externalId) {
        return ordenes.get(externalId);
    }

    public int ordenesCreadas() {
        return ordenes.size();
    }

    public int tokensEmitidos() {
        return tokensEmitidos.get();
    }

    public int llamadasCrear() {
        return llamadasCrear.get();
    }

    public int llamadasConsulta() {
        return llamadasConsulta.get();
    }

    public List<String> cuerposCrear() {
        return cuerposCrear;
    }

    /** El cuerpo del callback que Niubiz mandaría al pagarse esa orden. */
    public byte[] callbackDePago(String externalId) {
        Orden o = ordenes.get(externalId);
        return ("{\"externalId\":\"" + externalId + "\",\"orderId\":\"" + o.orderId() + "\",\"statusOrder\":\"COMPLETED\","
                + "\"amount\":" + o.amount().toPlainString() + ",\"currency\":\"PEN\",\"transactionId\":\"TX"
                + o.orderId() + "\",\"actionCode\":\"000\",\"actionDescription\":\"Aprobado\","
                + "\"transactionDate\":\"261027103000\",\"card\":\"411111******1111\",\"brand\":\"visa\","
                + "\"signature\":\"abc\"}").getBytes(StandardCharsets.UTF_8);
    }

    public byte[] callbackDeExpiracion(String externalId) {
        Orden o = ordenes.get(externalId);
        return ("{\"externalId\":\"" + externalId + "\",\"orderId\":\"" + o.orderId()
                + "\",\"statusOrder\":\"EXPIRED\",\"amount\":" + o.amount().toPlainString() + ",\"currency\":\"PEN\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ rutas

    private void seguridad(HttpExchange x) throws IOException {
        String esperado = "Basic " + Base64.getEncoder()
                .encodeToString((USUARIO + ":" + CLAVE).getBytes(StandardCharsets.UTF_8));
        if (!esperado.equals(x.getRequestHeaders().getFirst("Authorization"))) {
            responder(x, 401, "text/plain", "Unauthorized access");
            return;
        }
        tokenVigente = "token-" + tokensEmitidos.incrementAndGet() + "-r" + tokensRevocados;
        responder(x, 201, "text/plain", tokenVigente);
    }

    private void crear(HttpExchange x) throws IOException {
        llamadasCrear.incrementAndGet();
        if (!autorizado(x)) {
            return;
        }
        String cuerpo = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        cuerposCrear.add(cuerpo);
        JsonNode n = json.readTree(cuerpo);
        String externalId = n.path("externalId").asString();
        if (!"SINGLEPAY".equals(n.path("orderType").asString()) || n.path("description").asString().isBlank()
                || !n.hasNonNull("amount") || externalId.isBlank()) {
            responder(x, 400, "application/json", "{\"responseCode\":400,\"responseMessage\":\"Bad request\",\"data\":{}}");
            return;
        }
        if (ordenes.containsKey(externalId)) {
            responder(x, 200, "application/json", "{\"batchId\":\"ONLINE\",\"externalId\":\"" + externalId
                    + "\",\"status\":\"FAILED\",\"message\":\"externalId already exists\"}");
            return;
        }
        String orderId = String.format("%012d", ordenes.size() + 1);
        Orden o = new Orden(orderId, externalId, n.path("amount").decimalValue().setScale(2), "PENDING",
                "https://pagos.niubiz.test/l/" + orderId, n.path("expirationDate").asString());
        ordenes.put(externalId, o);
        responder(x, 200, "application/json", "{\"batchId\":\"ONLINE\",\"externalId\":\"" + externalId + "\",\"orderId\":\""
                + orderId + "\",\"link\":\"" + o.link() + "\",\"status\":\"PENDING\",\"message\":\"Successfully created\"}");
    }

    private void consultar(HttpExchange x) throws IOException {
        llamadasConsulta.incrementAndGet();
        if (!autorizado(x)) {
            return;
        }
        String ruta = x.getRequestURI().getPath();
        String externalId = ruta.substring(ruta.lastIndexOf('/') + 1);
        Orden o = ordenes.get(externalId);
        if (o == null) {
            responder(x, 400, "application/json", "{\"responseCode\":404,\"responseMessage\":\"Order not found\",\"data\":{}}");
            return;
        }
        responder(x, 200, "application/json", "{\"merchantId\":\"" + MERCHANT + "\",\"batchId\":\"ONLINE\",\"orderId\":\""
                + o.orderId() + "\",\"externalId\":\"" + externalId + "\",\"orderType\":\"SINGLEPAY\",\"amount\":"
                + o.amount().toPlainString() + ",\"status\":\"" + o.status() + "\",\"currencyId\":\"PEN\",\"link\":\""
                + o.link() + "\"}");
    }

    private boolean autorizado(HttpExchange x) throws IOException {
        if (fallos5xxPendientes > 0) {
            fallos5xxPendientes--;
            responder(x, 503, "text/plain", "mantenimiento");
            return false;
        }
        String token = x.getRequestHeaders().getFirst("Authorization");
        if (token == null || !token.equals(tokenVigente)) {
            responder(x, 401, "text/plain", "Unauthorized Access");
            return false;
        }
        return true;
    }

    private static void responder(HttpExchange x, int estado, String tipo, String cuerpo) throws IOException {
        byte[] bytes = cuerpo.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", tipo);
        x.sendResponseHeaders(estado, bytes.length);
        x.getResponseBody().write(bytes);
        x.close();
    }

    @Override
    public void close() {
        servidor.stop(0);
    }
}
