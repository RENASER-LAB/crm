package com.renaser.crm.renaser_crm.api;

import com.renaser.crm.renaser_crm.api.dto.IntakeRequest;
import com.renaser.crm.renaser_crm.api.dto.IntakeResponse;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import jakarta.validation.Valid;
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
 */
@RestController
@RequestMapping("/api/intake")
public class IntakeController {

    private final IntakeService intake;

    public IntakeController(IntakeService intake) {
        this.intake = intake;
    }

    @PostMapping
    public ResponseEntity<IntakeResponse> registrar(@Valid @RequestBody IntakeRequest peticion) {
        ResultadoIntake resultado = intake.registrar(aSolicitud(peticion));
        IntakeResponse cuerpo = new IntakeResponse(resultado.asistenteId(), resultado.estado(),
                resultado.diasInscritos());
        return ResponseEntity.status(resultado.creado() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(cuerpo);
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
