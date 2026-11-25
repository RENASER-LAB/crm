package com.renaser.crm.renaser_crm.citas.infraestructura;

import com.renaser.crm.renaser_crm.citas.aplicacion.CalendarioDeResponsable;
import com.renaser.crm.renaser_crm.citas.dominio.GrillaDeHorarios.Intervalo;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Google Calendar por HTTP, sin SDK (spec 040, C7): OAuth con permiso duradero, {@code freeBusy}, y crear, mover y borrar eventos del calendario
 * principal del responsable. Las credenciales llegan de la configuración del servidor ({@code renaser.google.client-id}, {@code client-secret}
 * y {@code redirect-uri}); ninguna está en el código ni en un mensaje de error. Va apagado hasta que existan.
 */
public class GoogleCalendarHttp implements CalendarioDeResponsable {

    static final String AUTORIZAR = "https://accounts.google.com/o/oauth2/v2/auth";
    static final String TOKEN = "https://oauth2.googleapis.com/token";
    static final String API = "https://www.googleapis.com/calendar/v3";
    static final String SCOPES = "https://www.googleapis.com/auth/calendar.events https://www.googleapis.com/auth/calendar.freebusy"
            + " https://www.googleapis.com/auth/calendar.readonly";

    private final String clienteId;
    private final String secreto;
    private final String redirigir;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public GoogleCalendarHttp(String clienteId, String secreto, String redirigir, ObjectMapper json) {
        this.clienteId = clienteId;
        this.secreto = secreto;
        this.redirigir = redirigir;
        this.json = json;
    }

    @Override
    public boolean configurado() {
        return true;
    }

    @Override
    public String urlDeConexion(String estado) {
        return AUTORIZAR + "?client_id=" + url(clienteId) + "&redirect_uri=" + url(redirigir) + "&response_type=code&scope=" + url(SCOPES)
                + "&access_type=offline&prompt=consent&state=" + url(estado);
    }

    @Override
    public Conexion completar(String codigo) {
        JsonNode t = formulario(TOKEN, "code=" + url(codigo) + "&client_id=" + url(clienteId) + "&client_secret=" + url(secreto)
                + "&redirect_uri=" + url(redirigir) + "&grant_type=authorization_code");
        if (!t.path("refresh_token").isString()) throw new NoDisponible("Google no entregó un permiso duradero: vuelve a conectar.");
        JsonNode calendario = llamar("GET", API + "/calendars/primary", t.path("access_token").asString(), null);
        return new Conexion(t.path("refresh_token").asString(), calendario.path("id").asString("primary"));
    }

    private String acceso(String refresco) {
        JsonNode t = formulario(TOKEN, "refresh_token=" + url(refresco) + "&client_id=" + url(clienteId) + "&client_secret=" + url(secreto)
                + "&grant_type=refresh_token");
        return t.path("access_token").asString();
    }

    @Override
    public List<Intervalo> ocupados(String refresco, String calendarioId, Instant desde, Instant hasta) {
        ObjectNode cuerpo = json.createObjectNode().put("timeMin", desde.toString()).put("timeMax", hasta.toString());
        cuerpo.putArray("items").addObject().put("id", calendarioId);
        JsonNode r = llamar("POST", API + "/freeBusy", acceso(refresco), cuerpo);
        List<Intervalo> lista = new ArrayList<>();
        for (JsonNode b : r.path("calendars").path(calendarioId).path("busy")) {
            lista.add(new Intervalo(Instant.parse(b.path("start").asString()), Instant.parse(b.path("end").asString())));
        }
        return lista;
    }

    private ObjectNode cuerpo(Evento e) {
        ObjectNode n = json.createObjectNode().put("summary", e.titulo());
        if (e.descripcion() != null) n.put("description", e.descripcion());
        n.putObject("start").put("dateTime", e.inicio().toString()).put("timeZone", e.zona());
        n.putObject("end").put("dateTime", e.fin().toString()).put("timeZone", e.zona());
        if (e.enlace() != null) n.put("location", e.enlace());
        return n;
    }

    @Override
    public String crearEvento(String refresco, String calendarioId, Evento evento) {
        JsonNode r = llamar("POST", API + "/calendars/" + url(calendarioId) + "/events", acceso(refresco), cuerpo(evento));
        return r.path("id").asString();
    }

    @Override
    public void moverEvento(String refresco, String calendarioId, String eventoId, Evento evento) {
        llamar("PATCH", API + "/calendars/" + url(calendarioId) + "/events/" + url(eventoId), acceso(refresco), cuerpo(evento));
    }

    @Override
    public void borrarEvento(String refresco, String calendarioId, String eventoId) {
        llamar("DELETE", API + "/calendars/" + url(calendarioId) + "/events/" + url(eventoId), acceso(refresco), null);
    }

    private JsonNode formulario(String destino, String cuerpo) {
        return enviar(HttpRequest.newBuilder(URI.create(destino)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(cuerpo)).build());
    }

    private JsonNode llamar(String metodo, String destino, String acceso, ObjectNode cuerpo) {
        var b = HttpRequest.newBuilder(URI.create(destino)).timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + acceso);
        if (cuerpo != null) b.header("Content-Type", "application/json");
        b.method(metodo, cuerpo == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(cuerpo.toString()));
        return enviar(b.build());
    }

    private JsonNode enviar(HttpRequest peticion) {
        try {
            HttpResponse<String> r = http.send(peticion, HttpResponse.BodyHandlers.ofString());
            if (r.statusCode() >= 300) throw new NoDisponible("Google respondió " + r.statusCode() + ".");
            return r.body() == null || r.body().isBlank() ? json.createObjectNode() : json.readTree(r.body());
        } catch (IOException e) {
            throw new NoDisponible("Google no respondió.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new NoDisponible("Google no respondió.");
        }
    }

    private static String url(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
