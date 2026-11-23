package com.renaser.crm.renaser_crm.invitaciones.aplicacion;

import com.renaser.crm.renaser_crm.invitaciones.dominio.Publico.Persona;
import com.renaser.crm.renaser_crm.invitaciones.infraestructura.InvitacionesJdbc;
import com.renaser.crm.renaser_crm.shared.RechazoConCodigoException;
import com.renaser.crm.renaser_crm.shared.RecursoNoEncontradoException;
import com.renaser.crm.renaser_crm.shared.Uuid7;
import com.renaser.crm.renaser_crm.shared.ports.ContactosDelBot;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * El operador presionó «Enviar invitación»: deja una invitación {@code PENDIENTE} por persona del público. No habla con el
 * bot; eso lo hace {@link EnviarInvitaciones} por tandas. Presionar dos veces no duplica a nadie (FR-003, AC-04): la base
 * tiene una sola fila por persona y evento.
 */
@Service
public class InvitarAlEvento {

    public static final String SIN_CAMPANA = "El evento no tiene una campaña activa";
    public static final String SIN_DIA = "El evento no tiene un día por delante";

    private final PublicoDeInvitacion publico;
    private final InvitacionesJdbc jdbc;
    private final Clock reloj;

    public InvitarAlEvento(PublicoDeInvitacion publico, InvitacionesJdbc jdbc, Clock reloj) {
        this.publico = publico;
        this.jdbc = jdbc;
        this.reloj = reloj;
    }

    /** @return cuántas invitaciones nuevas quedaron pendientes */
    public int invitar(UUID eventoId) {
        Instant ahora = reloj.instant();
        var evento = jdbc.evento(eventoId).orElseThrow(() -> new RecursoNoEncontradoException("Evento no encontrado"));
        var campana = jdbc.campanaActiva(eventoId)
                .orElseThrow(() -> new RechazoConCodigoException(409, "sin_campana_activa", SIN_CAMPANA));
        if (jdbc.proximoDia(evento, ahora).isEmpty()) {
            throw new RechazoConCodigoException(409, "sin_dia", SIN_DIA);
        }
        int nuevas = 0;
        try {
            for (Persona p : publico.de(eventoId)) {
                if (jdbc.insertar(Uuid7.nuevo(), eventoId, p.telefono(), p.nombre() == null ? "" : p.nombre(),
                        p.cuentaId(), campana.codigo(), ahora)) {
                    nuevas++;
                }
            }
        } catch (ContactosDelBot.NoDisponible e) {
            throw new RechazoConCodigoException(503, "bot_no_disponible",
                    "No pudimos consultar quién le escribió al bot. Intenta de nuevo en un momento.");
        }
        return nuevas;
    }
}
