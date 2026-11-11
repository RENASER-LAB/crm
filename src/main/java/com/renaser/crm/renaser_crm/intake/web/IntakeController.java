package com.renaser.crm.renaser_crm.intake.web;

import com.renaser.crm.renaser_crm.shared.dto.Estado;
import com.renaser.crm.renaser_crm.shared.ports.PruebasDeLanding;
import com.renaser.crm.renaser_crm.attendee.DiaEvento;
import com.renaser.crm.renaser_crm.attendee.DiaEventoRepository;
import com.renaser.crm.renaser_crm.attendee.PoliticaEntrada;
import com.renaser.crm.renaser_crm.correo.CorreoEntradaService;
import com.renaser.crm.renaser_crm.correo.EntradaPorCorreo;
import com.renaser.crm.renaser_crm.intake.IntakeService;
import com.renaser.crm.renaser_crm.intake.ResultadoIntake;
import com.renaser.crm.renaser_crm.intake.SolicitudIntake;
import com.renaser.crm.renaser_crm.shared.dto.CanalOrigen;
import com.renaser.crm.renaser_crm.ticketing.TicketCheckin;
import com.renaser.crm.renaser_crm.ticketing.TicketService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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
 * {@code ticketing.web.CheckinController} — y hacer que {@code intake} lo llamara abriría una dependencia nueva
 * entre módulos para algo que es una necesidad de presentación.
 */
@RestController
@RequestMapping("/api/intake")
public class IntakeController {

    private final IntakeService intake;
    private final TicketService tickets;
    private final DiaEventoRepository dias;
    private final CorreoEntradaService correo;
    private final PoliticaEntrada politica;
    private final PruebasDeLanding pruebas;

    public IntakeController(IntakeService intake, TicketService tickets, DiaEventoRepository dias,
                            CorreoEntradaService correo, PoliticaEntrada politica, PruebasDeLanding pruebas) {
        this.pruebas = pruebas;
        this.intake = intake;
        this.tickets = tickets;
        this.dias = dias;
        this.correo = correo;
        this.politica = politica;
    }

    @PostMapping
    public ResponseEntity<IntakeResponse> registrar(@Valid @RequestBody IntakeRequest peticion,
                                                    @RequestHeader(value = "Origin", required = false) String origen) {
        // La inscripción de prueba del paso 6 de una landing (specs/033): no crea asistente, no emite entrada ni manda
        // nada. A la página se le contesta como a una inscripción correcta para que enseñe su «gracias».
        if (peticion.prueba() != null && pruebas.recibir(peticion.prueba(),
                peticion.origen() == null ? null : peticion.origen().campana(), origen)) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new IntakeResponse(null, Estado.REGISTRADO, List.of(), List.of()));
        }
        ResultadoIntake resultado = intake.registrar(aSolicitud(peticion));
        // Importación (una hoja de cálculo, gente que atiende otro número): queda registrada sin
        // entrada todavía, así que la agenda no le programa el QR. Si escribe al bot y la pide,
        // se le emite en ese momento; en la puerta, el check-in manual la emite si falta.
        // De pago (requierePago, campaña o evento de pago): la entrada sale cuando se confirma el pago (R0).
        List<TicketEmitidoDto> emitidos = esImportacion(peticion) || !politica.puedeTenerEntrada(resultado.asistenteId())
                ? List.of() : emitir(resultado);
        avisarPorCorreo(peticion, emitidos);
        IntakeResponse cuerpo = new IntakeResponse(resultado.asistenteId(), resultado.estado(),
                resultado.diasInscritos(), emitidos);
        return ResponseEntity.status(resultado.creado() ? HttpStatus.CREATED : HttpStatus.OK)
                .body(cuerpo);
    }

    /**
     * Manda la entrada al correo que dejó, si dejó uno.
     *
     * <p><b>Un correo por día inscrito</b>, porque cada día tiene su propio QR y mezclarlos en un
     * solo mensaje es la forma más segura de que alguien enseñe el del martes un miércoles.
     *
     * <p>Se manda también cuando el registro ya existía ({@code 200} en vez de {@code 201}): quien
     * vuelve a enviar el formulario suele estar haciendo justo eso, pedir otra vez su entrada
     * porque perdió el correo. {@code emitirSiFalta} es idempotente, así que recibe el mismo QR
     * que la primera vez y el que ya guardó sigue valiendo.
     */
    private void avisarPorCorreo(IntakeRequest peticion, List<TicketEmitidoDto> emitidos) {
        if (peticion.email() == null || peticion.email().isBlank()) {
            return;
        }
        for (TicketEmitidoDto ticket : emitidos) {
            // Sin etiqueta de sesión: el contrato de intake no la recibe —la landing manda la
            // fecha, no el título— y la fecha ya identifica el día sin ambigüedad. Si algún día
            // se añade al contrato, entra aquí sin tocar nada más.
            correo.enviar(new EntradaPorCorreo(peticion.email(), peticion.nombre(),
                    null, ticket.fecha(), ticket.token()));
        }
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

    private static boolean esImportacion(IntakeRequest peticion) {
        return peticion.consentimiento().canalOrigen() == CanalOrigen.IMPORTACION;
    }

    private SolicitudIntake aSolicitud(IntakeRequest peticion) {
        IntakeRequest.Consentimiento consentimiento = peticion.consentimiento();
        IntakeRequest.Origen origen = peticion.origen();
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
                origen == null ? null : origen.utmSource(),
                origen == null ? null : origen.ctwaClid(),
                origen == null ? null : origen.utmCampaign(),
                origen == null ? null : origen.utmContent(),
                origen == null ? null : origen.campana(),
                origen == null ? null : origen.campanaVersion(),
                Boolean.TRUE.equals(peticion.requierePago()));
    }
}
