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
    /** Códigos de Yape de la persona: el que vale y el resultado que daría cada uno de los otros. */
    public static final String OTP_BUENO = "731905";
    public static final String OTP_MALO = "000000";
    public static final String OTP_BLOQUEADO = "111111";
    public static final String OTP_CUENTA_INACTIVA = "222222";
    public static final String OTP_SIN_RESPUESTA = "999999";
    public static final String CELULAR = "987654321";
    public static final String TOKEN_AVISO_CIP = "token-del-aviso-cip-de-prueba";
    private final Map<String, String> tokensYape = new ConcurrentHashMap<>();
    private final java.util.Set<String> comprasYape = ConcurrentHashMap.newKeySet();
    private final Map<String, BigDecimal> cobrosYape = new ConcurrentHashMap<>();
    private final Map<String, String> cips = new ConcurrentHashMap<>();
    private final AtomicInteger llamadasYape = new AtomicInteger();
    private final AtomicInteger llamadasAutorizacion = new AtomicInteger();
    private final AtomicInteger siguienteCip = new AtomicInteger(2556869);
    private final List<String> cuerposAutorizacion = new ArrayList<>();
    private final List<String> cuerposCip = new ArrayList<>();
    private volatile boolean rechazarAutorizacion = false;
    public static final String FECHA_YAPE = "261027100000";
    public static final String TRANSACCION_TARJETA = "990172014359425";
    private final Map<String, String> reversas = new ConcurrentHashMap<>();
    private final Map<String, String> devoluciones = new ConcurrentHashMap<>();
    private volatile int fallos5xxPendientes = 0;
    private volatile String monedaDeConsulta = "PEN";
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
        servidor.createContext("/api.yape/v2/yape/transaction/" + MERCHANT, this::yape);
        servidor.createContext("/api.authorization/v3/authorization/ecommerce/" + MERCHANT, this::autorizar);
        servidor.createContext("/api.pagoefectivo/v1/create/" + MERCHANT, this::crearCip);
        servidor.createContext("/api.authorization/v3/reverse/ecommerce/" + MERCHANT, this::reversar);
        servidor.createContext("/api.refund/v1/refund/" + MERCHANT + "/", this::devolver);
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
        tokensYape.clear();
        comprasYape.clear();
        cobrosYape.clear();
        cips.clear();
        cuerposAutorizacion.clear();
        reversas.clear();
        devoluciones.clear();
        cuerposCip.clear();
        rechazarAutorizacion = false;
        llamadasYape.set(0);
        tokensEmitidos.set(0);
        llamadasCrear.set(0);
        llamadasConsulta.set(0);
        llamadasAutorizacion.set(0);
        ordenes.clear();
        cuerposCrear.clear();
        fallos5xxPendientes = 0;
        monedaDeConsulta = "PEN";
        tokenVigente = null;
    }

    /** La moneda que dirá la consulta de una orden (para probar una que el CRM no entiende). */
    public void monedaDeConsulta(String moneda) {
        monedaDeConsulta = moneda;
    }

    /** Compras de Yape reversadas: número de compra → fecha que se mandó. */
    public Map<String, String> reversas() {
        return reversas;
    }

    /** Devoluciones de tarjeta: transactionId → cuerpo recibido. */
    public Map<String, String> devoluciones() {
        return devoluciones;
    }

    public int llamadasYape() {
        return llamadasYape.get();
    }

    public int llamadasAutorizacion() {
        return llamadasAutorizacion.get();
    }

    public void rechazarLaAutorizacion(boolean si) {
        rechazarAutorizacion = si;
    }

    /** Lo cobrado por Yape: número de compra → importe. */
    public Map<String, BigDecimal> cobrosYape() {
        return cobrosYape;
    }

    public List<String> cuerposAutorizacion() {
        return cuerposAutorizacion;
    }

    public List<String> cuerposCip() {
        return cuerposCip;
    }

    /** El CIP que Niubiz creó para ese {@code externalTransactionId}, o null. */
    public String cipDe(String externalTransactionId) {
        return cips.get(externalTransactionId);
    }

    public int cipsCreados() {
        return cips.size();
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
                + "\"amount\":" + o.amount().toPlainString() + ",\"currency\":\"PEN\",\"transactionId\":\"" + TRANSACCION_TARJETA + "\",\"actionCode\":\"000\",\"actionDescription\":\"Aprobado\","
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
        if (!n.path("customer").isObject()) {
            // Como el sandbox real (27/10/2026): sin «customer» no crea la orden.
            responder(x, 200, "application/json", "{\"batchId\":\"ONLINE\",\"externalId\":\"" + externalId
                    + "\",\"status\":\"FAILED\",\"message\":\"Customer cannot be null\"}");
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
                + o.amount().toPlainString() + ",\"status\":\"" + o.status() + "\",\"currencyId\":\"" + monedaDeConsulta + "\",\"link\":\""
                + o.link() + "\"}");
    }

    private void yape(HttpExchange x) throws IOException {
        llamadasYape.incrementAndGet();
        if (!autorizado(x)) {
            return;
        }
        JsonNode n = json.readTree(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
        String compra = n.path("order").path("purchaseNumber").asString();
        String otp = n.path("yape").path("otp").asString();
        if (!comprasYape.add(compra)) {
            responder(x, 406, "text/plain", "duplicado");
            return;
        }
        String accion = switch (otp) {
            case OTP_BUENO -> "000";
            case OTP_BLOQUEADO -> "414";
            case OTP_CUENTA_INACTIVA -> "411";
            case OTP_SIN_RESPUESTA -> "503";
            default -> "410";
        };
        if ("503".equals(accion)) {
            responder(x, 503, "text/plain", "sin servicio");
            return;
        }
        if ("000".equals(accion)) {
            String token = "YT-" + compra;
            tokensYape.put(token, compra);
            responder(x, 200, "application/json", "{\"responseCode\":200,\"responseMessage\":\"ok\",\"data\":{"
                    + "\"YAPE_TRX_TOKEN\":\"" + token + "\",\"MERCHANT\":\"" + MERCHANT + "\",\"YAPE_ID\":\"Y1\","
                    + "\"YAPE_ACTION_CODE\":\"000\",\"YAPE_ACTION_DESCRIPTION\":\"Procesada de forma exitosa\"}}");
            return;
        }
        responder(x, 400, "application/json", "{\"responseCode\":400,\"responseMessage\":\"x\",\"data\":{"
                + "\"MERCHANT\":\"" + MERCHANT + "\",\"YAPE_ACTION_CODE\":\"" + accion
                + "\",\"YAPE_ACTION_DESCRIPTION\":\"rechazado\"}}");
    }

    private void autorizar(HttpExchange x) throws IOException {
        llamadasAutorizacion.incrementAndGet();
        if (!autorizado(x)) {
            return;
        }
        String cuerpo = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        cuerposAutorizacion.add(cuerpo);
        JsonNode n = json.readTree(cuerpo);
        JsonNode orden = n.path("order");
        String compra = orden.path("purchaseNumber").asString();
        if (!tokensYape.containsKey(orden.path("tokenId").asString()) || !compra.equals(tokensYape.get(orden.path("tokenId").asString()))
                || !n.hasNonNull("urlAddress") || !n.hasNonNull("dataMap")) {
            responder(x, 400, "application/json", "{\"errorCode\":400,\"errorMessage\":\"Bad Request\"}");
            return;
        }
        if (rechazarAutorizacion) {
            responder(x, 400, "application/json", "{\"order\":{\"purchaseNumber\":\"" + compra
                    + "\",\"actionCode\":\"101\"},\"dataMap\":{\"STATUS\":\"Not Authorized\","
                    + "\"ACTION_DESCRIPTION\":\"Tarjeta no operativa\"}}");
            return;
        }
        BigDecimal monto = orden.path("amount").decimalValue().setScale(2);
        cobrosYape.put(compra, monto);
        responder(x, 200, "application/json", "{\"order\":{\"purchaseNumber\":\"" + compra + "\",\"amount\":\""
                + monto.toPlainString() + "\",\"currency\":\"PEN\",\"authorizedAmount\":\"" + monto.toPlainString()
                + "\",\"actionCode\":\"000\",\"transactionDate\":\"" + FECHA_YAPE + "\",\"transactionId\":\"990"
                + String.format("%012d", Math.abs(compra.hashCode()) % 1_000_000_000L) + "\"},"
                + "\"dataMap\":{\"STATUS\":\"Authorized\",\"ACTION_CODE\":\"000\",\"YAPE_ID\":\"Y1\"}}");
    }

    private void crearCip(HttpExchange x) throws IOException {
        if (!autorizado(x)) {
            return;
        }
        String cuerpo = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        cuerposCip.add(cuerpo);
        JsonNode n = json.readTree(cuerpo);
        String externo = n.path("externalTransactionId").asString();
        // Como el sandbox real (27/10/2026): el nombre es una sola palabra sin tildes y el importe va como texto
        // con dos decimales; un número da «Amount not found».
        if (externo.isBlank() || n.path("email").asString().isBlank()
                || !n.path("firstName").asString().matches("[A-Za-z]+")) {
            responder(x, 400, "application/json", "{\"errorCode\":400,\"errorMessage\":\"First Name is not valid\"}");
            return;
        }
        if (!n.path("amount").isString() || !n.path("amount").asString().matches("\\d+\\.\\d{2}")) {
            responder(x, 400, "application/json", "{\"errorCode\":400,\"errorMessage\":\"Amount not found\"}");
            return;
        }
        String cip = cips.computeIfAbsent(externo, k -> String.valueOf(siguienteCip.getAndIncrement()));
        responder(x, 200, "application/json", "{\"cip\":" + cip + ",\"cipUrl\":\"https://pre1a.payment.pagoefectivo.test/"
                + cip + ".html\",\"expiryDate\":\"2026-10-28 23:59:59\"}");
    }

    private void reversar(HttpExchange x) throws IOException {
        if (!autorizado(x)) {
            return;
        }
        JsonNode orden = json.readTree(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).path("order");
        String compra = orden.path("purchaseNumber").asString();
        if (!cobrosYape.containsKey(compra) || !FECHA_YAPE.equals(orden.path("transactionDate").asString())) {
            responder(x, 400, "application/json", "{\"errorCode\":400,\"errorMessage\":\"No existe la transaccion\"}");
            return;
        }
        cobrosYape.remove(compra);
        reversas.put(compra, orden.path("transactionDate").asString());
        responder(x, 200, "application/json", "{\"order\":{\"purchaseNumber\":\"" + compra + "\",\"actionCode\":\"000\"}}");
    }

    private void devolver(HttpExchange x) throws IOException {
        if (!autorizado(x)) {
            return;
        }
        String ruta = x.getRequestURI().getPath();
        String transaccion = ruta.substring(ruta.lastIndexOf('/') + 1);
        String cuerpo = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        JsonNode n = json.readTree(cuerpo);
        if (!transaccion.matches("\\d{15}") || n.path("ruc").asString().length() != 11 || !n.hasNonNull("amount")
                || n.path("externalReferenceId").asString().isBlank() || n.path("comment").asString().isBlank()) {
            responder(x, 400, "application/json", "{\"errorCode\":400,\"errorMessage\":\"x\",\"data\":{"
                    + "\"CODERROR\":\"110\",\"DSCERROR\":\"El IDTRANSACCION ingresado no existe\"}}");
            return;
        }
        devoluciones.put(transaccion, cuerpo);
        responder(x, 200, "application/json", "{\"errorCode\":0,\"errorMessage\":\"OK\",\"data\":{\"CODERROR\":\"100\","
                + "\"DSCERROR\":\"Devolución individual procesada con éxito\",\"IDTRANSACCION\":\"" + transaccion + "\"}}");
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
