package com.renaser.crm.renaser_crm.conversationclient;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

/**
 * El servicio de conversación en loopback para las pruebas del CRM (spec 025): contesta {@code GET /v1/consola} y lo que
 * cada prueba programe con {@link #responder}, y guarda cada petición recibida. Las rutas llevan el método y el camino,
 * con {@code {id}} para un segmento cualquiera ({@code "PATCH /v1/numeros/{id}"}).
 */
public final class BotFalsoHttp {

    public record Fija(int status, String cuerpo) { }

    public record Peticion(String metodo, String ruta, Map<String, String> query, Map<String, String> cabeceras,
                           String cuerpo) { }

    private final HttpServer servidor;
    private final Map<String, Fija> rutas = new ConcurrentHashMap<>();
    public final List<Peticion> recibidas = new CopyOnWriteArrayList<>();

    public BotFalsoHttp(UUID cuenta, UUID consola) {
        try {
            servidor = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        servidor.createContext("/", e -> {
            var query = new LinkedHashMap<String, String>();
            String crudo = e.getRequestURI().getRawQuery();
            if (crudo != null) {
                for (String par : crudo.split("&")) {
                    String[] kv = par.split("=", 2);
                    query.put(kv[0], kv.length > 1 ? URLDecoder.decode(kv[1], StandardCharsets.UTF_8) : "");
                }
            }
            var cabeceras = new LinkedHashMap<String, String>();
            e.getRequestHeaders().forEach((k, v) -> cabeceras.put(k.toLowerCase(), v.getFirst()));
            String cuerpo = new String(e.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String clave = e.getRequestMethod() + " " + e.getRequestURI().getPath();
            Fija f;
            if (clave.equals("GET /v1/consola")) {
                f = new Fija(200, "{\"operador_id\":\"%s\",\"account_id\":\"%s\"}".formatted(consola, cuenta));
            } else {
                recibidas.add(new Peticion(e.getRequestMethod(), e.getRequestURI().getPath(), query, cabeceras, cuerpo));
                f = rutas.entrySet().stream().filter(r -> coincide(r.getKey(), clave)).map(Map.Entry::getValue)
                        .findFirst().orElse(new Fija(404, "{\"code\":\"ruta_no_programada\"}"));
            }
            byte[] b = f.cuerpo().getBytes(StandardCharsets.UTF_8);
            e.getResponseHeaders().add("Content-Type", "application/json");
            e.sendResponseHeaders(f.status(), b.length);
            e.getResponseBody().write(b);
            e.close();
        });
        servidor.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        servidor.start();
    }

    public String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    /** Programa la respuesta de una ruta, por ejemplo {@code responder("GET /v1/numeros", 200, "{...}")}. */
    public void responder(String metodoYRuta, int status, String cuerpo) {
        rutas.put(metodoYRuta, new Fija(status, cuerpo));
    }

    private static boolean coincide(String patron, String clave) {
        return Pattern.compile(Pattern.quote(patron).replace("{id}", "\\E[^/]+\\Q")).matcher(clave).matches();
    }

    /** Las peticiones recibidas de ese método y ruta (o patrón con {@code {id}}). */
    public List<Peticion> de(String metodo, String rutaPrefijo) {
        return recibidas.stream().filter(p -> p.metodo().equals(metodo) && p.ruta().startsWith(rutaPrefijo)).toList();
    }

    public void limpiar() {
        recibidas.clear();
        rutas.clear();
    }
}
