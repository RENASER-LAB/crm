package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.IntakeRequest;
import com.renaser.crm.renaser_crm.api.dto.IntakeResponse;
import com.renaser.crm.renaser_crm.api.dto.TicketEmitidoDto;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code POST /api/intake} — entrada desde la landing.
 *
 * <p>{@code 201} si es nuevo, {@code 200} si ya existía (idempotente por teléfono + evento),
 * {@code 422 {code}} si el consentimiento falta, el teléfono está suprimido o el registro cerró.
 *
 * <p>La respuesta lleva el ticket de cada día inscrito para que la landing enseñe el QR en cuanto
 * la persona termina de registrarse. La emisión se orquesta aquí y no dentro de {@code intake}
 * porque este paquete ya depende de {@code ticketing} —lo hacen {@code AsistenteController} y
 * {@code CheckinController}— y hacer que {@code intake} lo llamara abriría una dependencia nueva
 * entre módulos para algo que es una necesidad de presentación.
 */
@RestController
@RequestMapping("/api/intake")
public class IntakeController {

    private final IntakeService intake;
    private final TicketService tickets;
    private final DiaEventoRepository dias;

    public IntakeController(IntakeService intake, TicketService tickets, DiaEventoRepository dias) {
        this.intake = intake;
        this.tickets = tickets;
        this.dias = dias;
    }

    @PostMapping
    public ResponseEntity<IntakeResponse> registrar(@Valid @RequestBody IntakeRequest peticion) {
        ResultadoIntake resultado = intake.registrar(aSolicitud(peticion));
        IntakeResponse cuerpo = new IntakeResponse(resultado.asistenteId(), resultado.estado(),
                resultado.diasInscritos(), emitir(resultado));
        return ResponseEntity.status(resultado.creado() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(cuerpo);
    }

    /**
     * Un ticket por día inscrito.
     *
     * <p>{@code emitirSiFalta} es idempotente, así que recargar la landing y volver a enviar el
     * formulario devuelve el mismo token y no invalida el QR del que ya tomó una captura.
     */
    private List<TicketEmitidoDto> emitir(ResultadoIntake resultado) {
        return resultado.diasInscritos().stream()
                .map(dia -> aDto(dia, tickets.emitirSiFalta(resultado.asistenteId(), dia)))
                .toList();
    }

    private TicketEmitidoDto aDto(UUID diaEventoId, TicketCheckin ticket) {
        return new TicketEmitidoDto(diaEventoId,
                dias.findById(diaEventoId).map(DiaEvento::getFecha).orElse(null),
                ticket.getToken());
    }

    private SolicitudIntake aSolicitud(IntakeRequest peticion) {
        IntakeRequest.Consentimiento consentimiento = peticion.consentimiento();
        return new SolicitudIntake(
                peticion.eventoSlug(),
                peticion.nombre(),
                peticion.telefono(),
                peticion.email(),
                peticion.dias(),
                new SolicitudIntake.DatosConsentimiento(
                        Boolean.TRUE.equals(consentimiento.aceptado()),
                        consentimiento.textoVersion(),
                        consentimiento.textoAceptado(),
                        consentimiento.ip(),
                        consentimiento.canalOrigen()),
                peticion.origen() == null ? null : peticion.origen().utmSource(),
                peticion.origen() == null ? null : peticion.origen().ctwaClid());
    }
}
