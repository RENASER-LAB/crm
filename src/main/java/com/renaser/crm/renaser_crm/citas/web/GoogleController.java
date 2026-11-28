package com.renaser.crm.renaser_crm.citas.web;

import com.renaser.crm.renaser_crm.citas.aplicacion.ConexionConGoogle;
import java.net.URI;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** La conexión de una agenda con Google Calendar (spec 040, C7). Apagada hasta que el servidor tenga las credenciales de Google. */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class GoogleController {

    private final ConexionConGoogle google;

    public GoogleController(ConexionConGoogle google) {
        this.google = google;
    }

    public record EstadoGoogle(boolean configurado, boolean conectado, String cuenta) {
    }

    public record UrlGoogle(String url) {
    }

    @GetMapping("/agendas/{id}/google")
    public EstadoGoogle estado(@PathVariable UUID id) {
        var e = google.estado(id);
        return new EstadoGoogle(e.configurado(), e.conectado(), e.cuenta());
    }

    /** La dirección de Google a la que la consola redirige al responsable. */
    @PostMapping("/agendas/{id}/google")
    public UrlGoogle conectar(@PathVariable UUID id) {
        return new UrlGoogle(google.urlDeConexion(id));
    }

    @DeleteMapping("/agendas/{id}/google")
    public EstadoGoogle desconectar(@PathVariable UUID id) {
        var e = google.desconectar(id);
        return new EstadoGoogle(e.configurado(), e.conectado(), e.cuenta());
    }

    /** Donde Google devuelve al responsable: guarda el permiso y vuelve a la agenda en la consola. */
    @GetMapping("/google/callback")
    public ResponseEntity<Void> devolucion(@RequestParam String code, @RequestParam String state) {
        UUID agenda = google.completar(code, state);
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, URI.create("/agendas/" + agenda).toString()).build();
    }
}
