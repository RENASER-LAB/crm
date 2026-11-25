package com.renaser.crm.renaser_crm.citas.web;

import com.renaser.crm.renaser_crm.citas.aplicacion.AgendarCita;
import com.renaser.crm.renaser_crm.citas.aplicacion.CancelarCita;
import com.renaser.crm.renaser_crm.citas.aplicacion.ConsultaDeCitas;
import com.renaser.crm.renaser_crm.citas.aplicacion.ConsultaDeCitas.CitaConAvisos;
import com.renaser.crm.renaser_crm.citas.aplicacion.ReagendarCita;
import com.renaser.crm.renaser_crm.citas.dominio.EstadoDeCita;
import com.renaser.crm.renaser_crm.citas.dominio.OrigenDeCita;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.Telefonos;
import com.renaser.crm.renaser_crm.shared.ports.ResolvedorDeContactos;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Citas para la consola (spec 040, C7): ver por agenda, agendar desde el panel, reagendar, cancelar y marcar asistencia. */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "renaser.gestion-eventos", havingValue = "true")
public class CitasController {

    private static final String ACTOR = "CONSOLA";

    private final AgendarCita agendar;
    private final ReagendarCita reagendar;
    private final CancelarCita cancelar;
    private final ConsultaDeCitas consulta;
    private final ResolvedorDeContactos contactos;

    public CitasController(AgendarCita agendar, ReagendarCita reagendar, CancelarCita cancelar, ConsultaDeCitas consulta,
                           ResolvedorDeContactos contactos) {
        this.agendar = agendar;
        this.reagendar = reagendar;
        this.cancelar = cancelar;
        this.consulta = consulta;
        this.contactos = contactos;
    }

    public record CitaRequest(String telefono, String nombre, Instant inicio) {
    }

    public record ReagendarRequest(Instant inicio) {
    }

    public record CancelarRequest(Boolean avisar) {
    }

    public record AsistenciaRequest(Boolean asistio) {
    }

    public record AvisoJson(String tipo, String estado, Instant enviarEn, String motivo) {
    }

    public record CitaResponse(UUID id, UUID agendaId, String telefono, UUID contactoId, String nombre, Instant inicio, Instant fin, String estado,
                               String origen, UUID reagendadaDe, String etapa, boolean pagoPendiente, List<AvisoJson> avisos) {
        static CitaResponse de(CitaConAvisos c, ResolvedorDeContactos contactos) {
            var x = c.cita();
            return new CitaResponse(x.id(), x.agendaId(), Telefonos.enmascarar(x.telefono()), contactos.idDe(x.telefono()), x.nombre(),
                    x.inicio(), x.fin(), x.estado().name(), x.origen().name(), x.reagendadaDe(), c.marcaEtapa() ? "CITA" : null, x.pagoPendiente(),
                    c.avisos().stream().map(a -> new AvisoJson(a.tipo().name(), a.estado().name(), a.enviarEn(), a.motivo())).toList());
        }
    }

    @GetMapping("/agendas/{id}/citas")
    public List<CitaResponse> listar(@PathVariable UUID id, @RequestParam(required = false) Instant desde, @RequestParam(required = false) Instant hasta,
                                     @RequestParam(required = false) String estado) {
        EstadoDeCita e = null;
        if (estado != null && !estado.isBlank()) {
            try {
                e = EstadoDeCita.valueOf(estado.strip().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw new RechazoConCodigoException(422, "cita_invalida", "El estado no existe.");
            }
        }
        return consulta.deAgenda(id, desde, hasta, e).stream().map(c -> CitaResponse.de(c, contactos)).toList();
    }

    @PostMapping("/agendas/{id}/citas")
    @ResponseStatus(HttpStatus.CREATED)
    public CitaResponse agendar(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                @RequestBody CitaRequest c) {
        if (c.inicio() == null) throw new RechazoConCodigoException(422, "horario_invalido", "Falta el horario.");
        var cita = agendar.agendar(new AgendarCita.Pedido(id, c.telefono(), c.nombre(), c.inicio(), clave == null || clave.isBlank() ? null
                : "panel:" + clave, OrigenDeCita.PANEL, ACTOR));
        return CitaResponse.de(consulta.detalle(cita.id()), contactos);
    }

    @PostMapping("/citas/{id}/reagendar")
    @ResponseStatus(HttpStatus.CREATED)
    public CitaResponse reagendar(@PathVariable UUID id, @RequestHeader(value = "Idempotency-Key", required = false) String clave,
                                  @RequestBody ReagendarRequest c) {
        if (c.inicio() == null) throw new RechazoConCodigoException(422, "horario_invalido", "Falta el horario.");
        var cita = reagendar.reagendar(id, c.inicio(), clave == null || clave.isBlank() ? null : "panel:" + clave, OrigenDeCita.PANEL, ACTOR);
        return CitaResponse.de(consulta.detalle(cita.id()), contactos);
    }

    @PostMapping("/citas/{id}/cancelar")
    public CitaResponse cancelar(@PathVariable UUID id, @RequestBody(required = false) CancelarRequest c) {
        cancelar.cancelar(id, c != null && Boolean.TRUE.equals(c.avisar()), ACTOR);
        return CitaResponse.de(consulta.detalle(id), contactos);
    }

    @PostMapping("/citas/{id}/asistencia")
    public CitaResponse asistencia(@PathVariable UUID id, @RequestBody AsistenciaRequest c) {
        if (c.asistio() == null) throw new RechazoConCodigoException(422, "cita_invalida", "Falta decir si asistió.");
        cancelar.marcarAsistencia(id, c.asistio(), ACTOR);
        return CitaResponse.de(consulta.detalle(id), contactos);
    }
}
