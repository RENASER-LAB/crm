package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.AsistenteDetalle;
import com.renaser.crm.renaser_crm.api.dto.AsistentePage;
import com.renaser.crm.renaser_crm.api.dto.ReenviarQrRequest;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Consola de asistentes: lista con filtros, detalle y reenvío de QR. */
@RestController
@RequestMapping("/api/asistentes")
public class AsistenteController {

    private final AsistenteConsultaService consultas;
    private final TicketService tickets;

    public AsistenteController(AsistenteConsultaService consultas, TicketService tickets) {
        this.consultas = consultas;
        this.tickets = tickets;
    }

    @GetMapping
    public AsistentePage listar(@RequestParam(required = false) UUID eventoId,
                                @RequestParam(required = false) String q,
                                @RequestParam(required = false) Estado estado,
                                @RequestParam(defaultValue = "0") int page,
                                @RequestParam(defaultValue = "50") int size) {
        return consultas.listar(eventoId, q, estado, page, size);
    }

    @GetMapping("/{id}")
    public AsistenteDetalle detalle(@PathVariable UUID id) {
        return consultas.detalle(id);
    }

    /**
     * Invalida el ticket vigente de ese día, emite uno nuevo y publica {@code TicketEmitido}
     * (P1 encola el envío). El token anterior pasa a responder {@code INVALIDO}.
     */
    @PostMapping("/{id}/reenviar-qr")
    public ResponseEntity<Void> reenviarQr(@PathVariable UUID id,
                                           @Valid @RequestBody ReenviarQrRequest peticion) {
        boolean inscrito = consultas.diasDe(id).stream()
                .map(DiaEvento::getId)
                .anyMatch(dia -> dia.equals(peticion.diaEventoId()));
        if (!inscrito) {
            throw new RecursoNoEncontradoException(
                    "El asistente " + id + " no está inscrito al día " + peticion.diaEventoId());
        }
        tickets.reemitir(id, peticion.diaEventoId());
        return ResponseEntity.accepted().build();
    }
}
