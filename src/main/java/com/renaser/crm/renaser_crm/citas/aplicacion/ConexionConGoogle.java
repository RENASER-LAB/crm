package com.renaser.crm.renaser_crm.citas.aplicacion;

import com.renaser.crm.renaser_crm.citas.dominio.Agenda;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.audit.AuditoriaService;
import java.time.Clock;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Conectar y desconectar el Google Calendar del responsable de una agenda (spec 040, C7). El flujo: la consola pide la dirección de Google, el
 * responsable da su permiso, Google devuelve al CRM con un {@code state} firmado y el CRM guarda el permiso <b>cifrado</b> y devuelve a la
 * consola a {@code /agendas/<id>}. Sin credenciales de Google en el servidor, nada se conecta (409 {@code google_no_configurado}).
 */
@Service
public class ConexionConGoogle {

    public record Estado(boolean configurado, boolean conectado, String cuenta) {
    }

    private final RepositorioDeCitas repositorio;
    private final CalendarioDeResponsable calendario;
    private final CifradoDeGoogle cifrado;
    private final AuditoriaService auditoria;
    private final Clock reloj;

    public ConexionConGoogle(RepositorioDeCitas repositorio, CalendarioDeResponsable calendario, CifradoDeGoogle cifrado,
                             AuditoriaService auditoria, Clock reloj) {
        this.repositorio = repositorio;
        this.calendario = calendario;
        this.cifrado = cifrado;
        this.auditoria = auditoria;
        this.reloj = reloj;
    }

    @Transactional(readOnly = true)
    public Estado estado(UUID agendaId) {
        Agenda a = agenda(agendaId);
        return new Estado(calendario.configurado(), a.conGoogle(), a.googleCalendarioId());
    }

    @Transactional(readOnly = true)
    public String urlDeConexion(UUID agendaId) {
        agenda(agendaId);
        if (!calendario.configurado()) {
            throw new RechazoConCodigoException(409, "google_no_configurado", "El servidor todavía no tiene las credenciales de Google Calendar.");
        }
        return calendario.urlDeConexion(agendaId + "." + cifrado.firmar("agenda:" + agendaId));
    }

    /** @return la agenda a la que volvió el responsable */
    @Transactional
    public UUID completar(String codigo, String estado) {
        int punto = estado == null ? -1 : estado.indexOf('.');
        if (punto < 0) throw new RechazoConCodigoException(400, "google_estado_invalido", "La devolución de Google no es válida.");
        UUID agendaId;
        try {
            agendaId = UUID.fromString(estado.substring(0, punto));
        } catch (IllegalArgumentException e) {
            throw new RechazoConCodigoException(400, "google_estado_invalido", "La devolución de Google no es válida.");
        }
        if (!java.security.MessageDigest.isEqual(cifrado.firmar("agenda:" + agendaId).getBytes(), estado.substring(punto + 1).getBytes())) {
            throw new RechazoConCodigoException(400, "google_estado_invalido", "La devolución de Google no es válida.");
        }
        agenda(agendaId);
        CalendarioDeResponsable.Conexion c;
        try {
            c = calendario.completar(codigo);
        } catch (CalendarioDeResponsable.NoDisponible e) {
            throw new RechazoConCodigoException(502, "google_no_disponible", e.getMessage());
        }
        repositorio.guardarGoogle(agendaId, c.calendarioId(), cifrado.cifrar(c.refresco(), agendaId.toString()), reloj.instant());
        auditoria.registrar("CONSOLA", "AGENDA_GOOGLE_CONECTADO", "agenda", agendaId, null, "cuenta=" + c.calendarioId());
        return agendaId;
    }

    @Transactional
    public Estado desconectar(UUID agendaId) {
        agenda(agendaId);
        repositorio.guardarGoogle(agendaId, null, null, reloj.instant());
        auditoria.registrar("CONSOLA", "AGENDA_GOOGLE_DESCONECTADO", "agenda", agendaId, null, null);
        return estado(agendaId);
    }

    private Agenda agenda(UUID id) {
        return repositorio.agenda(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe esa agenda."));
    }
}
