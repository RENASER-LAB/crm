package com.renaser.crm.renaser_crm.invitaciones.web;

import com.renaser.crm.renaser_crm.invitaciones.aplicacion.ConsultarInvitaciones;
import com.renaser.crm.renaser_crm.invitaciones.aplicacion.InvitarAlEvento;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * La pestaña «Invitar» de un evento (spec 034). Misma seguridad que la edición del evento ({@code EventosAdminController}):
 * va bajo {@code /api/admin*}, detrás del {@code basic_auth} de Caddy, y apagada sin {@code RENASER_GESTION_EVENTOS}.
 */
@RestController
@RequestMapping("/api/admin/eventos/{eventoId}/invitaciones")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class InvitacionesController {

    private final ConsultarInvitaciones consultas;
    private final InvitarAlEvento invitar;

    public InvitacionesController(ConsultarInvitaciones consultas, InvitarAlEvento invitar) {
        this.consultas = consultas;
        this.invitar = invitar;
    }

    @GetMapping
    public InvitacionesResponse ver(@PathVariable UUID eventoId) {
        return InvitacionesResponse.de(consultas.panel(eventoId));
    }

    /** Encola una invitación por persona y devuelve lo mismo que el GET; el envío sale por tandas. Repetirlo no duplica. */
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public InvitacionesResponse invitar(@PathVariable UUID eventoId) {
        invitar.invitar(eventoId);
        return InvitacionesResponse.de(consultas.panel(eventoId));
    }
}
