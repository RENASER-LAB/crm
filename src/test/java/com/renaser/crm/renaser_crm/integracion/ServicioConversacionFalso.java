package com.renaser.crm.renaser_crm.integracion;

import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code POST /v1/envios} y {@code GET /health/ready} del servicio de conversación, en loopback y
 * sin red externa. Aplica la idempotencia del contrato: misma clave y mismo cuerpo devuelven el
 * mismo resultado; misma clave con otro cuerpo, 409. Nunca envía nada.
 */
final class ServicioConversacionFalso {
    record Recibida(String idempotencyKey, String autorizacion, String modo, String cuerpo) { }

    static final List<Recibida> RECIBIDAS = new CopyOnWriteArrayList<>();
    private static final Map<String, String[]> POR_CLAVE = new ConcurrentHashMap<>();
    private static final AtomicInteger SECUENCIA = new AtomicInteger();
    /** Estado HTTP forzado para la próxima petición (0 = comportamiento normal). */
    static volatile int forzar;
    /** execution que devuelve un envío nuevo. */
    static volatile String ejecucion = "ACEPTADO";
    private static final HttpServer SERVIDOR = iniciar();

    private ServicioConversacionFalso() { }

    static String url() { return "http://127.0.0.1:" + SERVIDOR.getAddress().getPort(); }

    static void limpiar() {
        RECIBIDAS.clear(); POR_CLAVE.clear(); forzar = 0; ejecucion = "ACEPTADO";
    }

    private static HttpServer iniciar() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/health/ready", e -> { e.sendResponseHeaders(200, -1); e.close(); });
            s.createContext("/v1/envios", e -> {
                String cuerpo = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String clave = e.getRequestHeaders().getFirst("Idempotency-Key");
                RECIBIDAS.add(new Recibida(clave, e.getRequestHeaders().getFirst("Authorization"),
                        e.getRequestHeaders().getFirst("X-Modo-Envio"), cuerpo));
                int estado;
                String respuesta;
                if (forzar != 0) {
                    estado = forzar; respuesta = "{}";
                } else {
                    String[] previa = POR_CLAVE.computeIfAbsent(clave, k -> new String[] {cuerpo, null});
                    if (!previa[0].equals(cuerpo)) {
                        estado = 409; respuesta = "{\"code\":\"idempotencia_conflicto\"}";
                    } else {
                        if (previa[1] == null) {
                            previa[1] = "{\"envio_id\":\"%s\",\"execution\":\"%s\",\"provider_id\":%s,\"revision\":1}"
                                    .formatted(Uuid7.nuevo(), ejecucion,
                                            ejecucion.equals("ACEPTADO") ? "\"wamid.nuevo." + SECUENCIA.incrementAndGet() + "\"" : "null");
                        }
                        estado = 202; respuesta = previa[1];
                    }
                }
                byte[] b = respuesta.getBytes(StandardCharsets.UTF_8);
                e.getResponseHeaders().add("Content-Type", "application/json");
                e.sendResponseHeaders(estado, b.length);
                e.getResponseBody().write(b);
                e.close();
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
